/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.session;

import com.halalive.agentic.memory.enums.MemoryLifecycleType;
import com.halalive.agentic.memory.enums.MemoryLoadPolicy;
import com.halalive.agentic.memory.enums.MemoryScopeType;
import com.halalive.agentic.memory.enums.MemorySemanticType;
import com.halalive.agentic.memory.enums.MemorySourceType;
import com.halalive.agentic.memory.enums.MemoryStatus;
import com.halalive.agentic.memory.extract.ExperienceExtractor;
import com.halalive.agentic.memory.extract.MemoryCandidate;
import com.halalive.agentic.memory.model.MemoryBundle;
import com.halalive.agentic.memory.model.MemoryQuery;
import com.halalive.agentic.memory.model.MemoryRecord;
import com.halalive.agentic.memory.model.MemorySpaces;
import com.halalive.agentic.memory.model.MemoryTurn;
import com.halalive.agentic.memory.model.ScopePath;
import com.halalive.agentic.memory.persist.MemoryOutbox;
import com.halalive.agentic.memory.skill.MarkdownSkillWriter;
import com.halalive.agentic.memory.skill.SkillComposer;
import com.halalive.agentic.memory.skill.SkillDraft;
import com.halalive.agentic.memory.skill.SkillWriter;
import com.halalive.agentic.memory.persist.ScheduledMemoryFlusher;
import com.halalive.agentic.memory.runtime.MemoryManager;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * 会话 ⇄ 记忆的桥：把Session 的生命周期（开始/每轮/结束）翻译成记忆系统的取与记。
 *
 * <p>只做翻译，不做存储：</p>
 * <ul>
 *   <li>{@link #beforeTurn}：按会话的作用域取记忆 → 渲染成提示词块 → 写回 {@code session.extensions}</li>
 *   <li>{@link #afterTurn}：把会话历史交给抽取器 → 候选记忆入 outbox（或直接落库）</li>
 *   <li>{@link #onSessionEnd}：刷 outbox + 生成技能草稿（PROCEDURE/REFLECTION）</li>
 * </ul>
 *
 * <p>作用域从 {@code session.extensions} 读，键见 {@link #KEY_SCOPE} / {@link #KEY_SPACE}；
 * 没配就退化为 {@code /agent:<agentId>} + 默认空间，保证老会话也能跑。</p>
 *
 * @author devon
 */
public final class SessionMemoryBridge {

    /** extensions 键：物化作用域路径，如 /t:halalive/team:cs/cust:42 */
    public static final String KEY_SCOPE = "memory.scopePath";
    /** extensions 键：物理空间，默认 default */
    public static final String KEY_SPACE = "memory.space";
    /** extensions 键：内容语言 zh/en/ar */
    public static final String KEY_LANG = "memory.lang";
    /** 写出：渲染好的记忆块 */
    public static final String KEY_BLOCK = "memory.block";
    /** 写出：本轮注入条数 */
    public static final String KEY_LOADED = "memory.loaded";
    /**
     * extensions 键：是否从会话历史抽取记忆（默认 true）。
     *
     * <p>任务型入口（批量写稿 / 背调 / 拆解）把整个任务参数 JSON 当 user 发言塞进历史，
     * 规则抽取器会把 channel=EMAIL、language=en 抽成客户偏好，每次执行新写一条垃圾记忆；
     * 这类入口显式置 {@code false} 关掉抽取（读取仍照常）。</p>
     */
    public static final String KEY_EXTRACT = "memory.extract";

    private static final Map<MemorySemanticType, Integer> IMPORTANCE = Map.of(
            MemorySemanticType.RULE, 950,
            MemorySemanticType.PROCEDURE, 900,
            MemorySemanticType.GOAL, 850,
            MemorySemanticType.FACT, 800,
            MemorySemanticType.DECISION, 800,
            MemorySemanticType.RELATION, 750,
            MemorySemanticType.PLAN, 700,
            MemorySemanticType.PREFERENCE, 600,
            MemorySemanticType.EPISODE, 550,
            MemorySemanticType.REFLECTION, 500);

    private static final Logger log = LoggerFactory.getLogger(SessionMemoryBridge.class);

    private final MemoryManager manager;
    private volatile ExperienceExtractor extractor;
    private final MemoryOutbox outbox;
    private final ScheduledMemoryFlusher flusher;
    private final int charBudget;
    private final SkillWriter skillWriter;
    private final SkillComposer skillComposer;

    public SessionMemoryBridge(MemoryManager manager, ExperienceExtractor extractor, int charBudget) {
        this(manager, extractor, new MemoryOutbox(), null, charBudget);
    }

    public SessionMemoryBridge(MemoryManager manager, ExperienceExtractor extractor,
                               MemoryOutbox outbox, ScheduledMemoryFlusher flusher, int charBudget) {
        this(manager, extractor, outbox, flusher, charBudget, new MarkdownSkillWriter());
    }

    public SessionMemoryBridge(MemoryManager manager, ExperienceExtractor extractor,
                               MemoryOutbox outbox, ScheduledMemoryFlusher flusher, int charBudget,
                               SkillWriter skillWriter) {
        this.manager = manager;
        this.extractor = extractor;
        this.outbox = outbox;
        this.flusher = flusher;
        this.charBudget = charBudget <= 0 ? 2200 : charBudget;
        this.skillWriter = skillWriter == null ? new MarkdownSkillWriter() : skillWriter;
        this.skillComposer = new SkillComposer();
    }

    /** 词表发布后热替换抽取器：规则是运行时数据，不该要求重启进程。 */
    public void reload(ExperienceExtractor next) {
        if (next != null) {
            this.extractor = next;
        }
    }

    public ExperienceExtractor extractor() {
        return extractor;
    }

    // ---------------------------------------------------------------- 每轮开始

    /**
     * 取记忆并渲染；结果同时写回 {@code session.extensions}，供提示词组装直接读。
     *
     * @param userText 本轮用户输入（可为空；为空时不做关键词过滤，只按策略取）
     * @return 记忆块，无记忆返回空串
     */
    public String beforeTurn(Session session, String userText) {
        MemoryQuery query = MemoryQuery.builder()
                .space(space(session))
                .path(scopePath(session))
                .limit(30)
                .build();
        // 走异步接口：DB/Redis 调用落在 memory-io 线程，调用线程只等结果
        MemoryBundle bundle = manager.loadAsync(query).join();
        String block = manager.render(bundle, charBudget);
        if (log.isDebugEnabled()) {
            log.debug("[MEM] read space={} scope={} loaded={} blockChars={}",
                    space(session), scopePath(session).value(), bundle.records().size(), block.length());
        }
        // 会话的 extensions 可能是不可变 Map（builder 里 Map.of），这里换成可变副本再写
        Map<String, Object> ext = new HashMap<>();
        if (session.getExtensions() != null) {
            ext.putAll(session.getExtensions());
        }
        ext.put(KEY_BLOCK, block);
        ext.put(KEY_LOADED, bundle.records().size());
        session.setExtensions(ext);
        return block;
    }

    // ---------------------------------------------------------------- 每轮结束

    /**
     * 从会话历史抽取经验并写入记忆。
     *
     * @return 本轮抽出的候选（已入 outbox 或已落库）
     */
    public List<MemoryCandidate> afterTurn(Session session) {
        if (!extractEnabled(session)) {
            if (log.isDebugEnabled()) {
                log.debug("[MEM] extract disabled space={} scope={}",
                        space(session), scopePath(session).value());
            }
            return List.of();
        }
        List<MemoryCandidate> candidates = extractor.extract(space(session), turns(session));
        if (log.isDebugEnabled()) {
            log.debug("[MEM] write space={} candidates={}", space(session), candidates.size());
        }
        for (MemoryCandidate c : candidates) {
            if (log.isDebugEnabled()) {
                log.debug("[MEM]   candidate meaning={} key={} lifecycle={}",
                        c.meaning(), c.key(), lifecycleOf(c.meaning()));
            }
            MemoryRecord record = toRecord(session, c);
            if (outbox != null) {
                outbox.enqueue(record);
            } else {
                manager.remember(record);
            }
        }
        return candidates;
    }

    // ---------------------------------------------------------------- 会话结束

    /**
     * 收尾：刷出待写记忆；返回本次落库成功的条数（无 flusher 时为 0）。
     */
    public int onSessionEnd(Session session) {
        int n;
        if (flusher != null) {
            n = flusher.flushNow();
        } else if (outbox != null && !outbox.isEmpty()) {
            List<MemoryRecord> rest = outbox.drain();
            int ok = 0;
            for (MemoryRecord r : rest) {
                if (manager.rememberAsync(r).join() > 0) {
                    ok++;
                }
            }
            n = ok;
        } else {
            n = 0;
        }
        if (log.isDebugEnabled()) {
            log.debug("[MEM] flush sessionEnd space={} count={}", space(session), n);
        }
        return n;
    }

    // ---------------------------------------------------------------- 技能

    /**
     * 把当前空间的 PROCEDURE / REFLECTION 记忆提炼成技能文件（SKILL.md）。
     *
     * @return 写出的技能文件路径
     */
    public List<String> createSkills(Session session) {
        List<MemoryRecord> procedures = manager.search(space(session), null, 500).stream()
                .filter(r -> r.meaning() == MemorySemanticType.PROCEDURE
                        || r.meaning() == MemorySemanticType.REFLECTION)
                .toList();
        List<String> written = new ArrayList<>();
        for (SkillDraft draft : skillComposer.composeAll(procedures)) {
            written.add(skillWriter.write(draft));
        }
        return written;
    }

    // ---------------------------------------------------------------- 转换

    /** Session.Message → MemoryTurn（只保留 user/assistant/tool）。 */
    private List<MemoryTurn> turns(Session session) {
        List<MemoryTurn> out = new ArrayList<>();
        if (session.getHistory() == null) {
            return out;
        }
        for (Session.Message m : session.getHistory()) {
            MemoryTurn.Role role = role(m.getRole());
            if (role == null || m.getContent() == null) {
                continue;
            }
            long at = m.getTimestamp() == null ? System.currentTimeMillis() : m.getTimestamp().toEpochMilli();
            out.add(new MemoryTurn(role, m.getContent(), at));
        }
        return out;
    }

    private MemoryTurn.Role role(String role) {
        if (role == null) {
            return null;
        }
        switch (role.toLowerCase(Locale.ROOT)) {
            case "user":
                return MemoryTurn.Role.USER;
            case "assistant":
                return MemoryTurn.Role.ASSISTANT;
            case "tool":
                return MemoryTurn.Role.TOOL;
            default:
                return null;
        }
    }

    /** 候选 → 记录：作用域取当前会话最具体的一段，生命周期/加载策略按意义定。 */
    MemoryRecord toRecord(Session session, MemoryCandidate c) {
        ScopePath path = scopePath(session);
        ScopePath.Segment last = path.segments().isEmpty() ? null : path.segments().get(path.depth() - 1);
        MemoryScopeType scope = last == null ? MemoryScopeType.AGENT : typeOf(last.key());
        long refId = last == null ? 0 : parseId(last.id());

        return MemoryRecord.builder()
                .space(space(session))
                .tenantId(1)
                .scope(scope).scopeRefId(refId)
                .scopePath(path)
                .meaning(c.meaning())
                .lifecycle(lifecycleOf(c.meaning()))
                .loadPolicy(c.meaning() == MemorySemanticType.RULE ? MemoryLoadPolicy.ALWAYS : MemoryLoadPolicy.ON_DEMAND)
                .source(c.source() == null ? MemorySourceType.EXPLICIT : c.source())
                .confidenceK(c.confidenceK() <= 0 ? 800 : c.confidenceK())
                .importanceK(IMPORTANCE.getOrDefault(c.meaning(), 600))
                .status(MemoryStatus.CREATED)
                .version(1)
                .key(c.key())
                .value(c.value())
                .lang(lang(session))
                .evidence(c.evidence())
                .build();
    }

    private MemoryScopeType typeOf(String segmentKey) {
        for (MemoryScopeType t : MemoryScopeType.values()) {
            if (t.segment().equals(segmentKey)) {
                return t;
            }
        }
        return MemoryScopeType.AGENT;
    }

    private MemoryLifecycleType lifecycleOf(MemorySemanticType meaning) {
        switch (meaning) {
            case RULE:
                return MemoryLifecycleType.PERSISTENT;
            case EPISODE:
                return MemoryLifecycleType.SHORT_TERM;
            default:
                return MemoryLifecycleType.LONG_TERM;
        }
    }

    private long parseId(String id) {
        try {
            return Long.parseLong(id);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    // ---------------------------------------------------------------- 会话元数据

    public String space(Session session) {
        Object v = session.getExtensions() == null ? null : session.getExtensions().get(KEY_SPACE);
        return MemorySpaces.normalize(v == null ? null : v.toString());
    }

    public String lang(Session session) {
        Object v = session.getExtensions() == null ? null : session.getExtensions().get(KEY_LANG);
        return v == null ? "" : v.toString();
    }

    /** 是否允许从会话历史抽取记忆：未配置默认开；false / "false" / "0" 关。 */
    private boolean extractEnabled(Session session) {
        Object v = session.getExtensions() == null ? null : session.getExtensions().get(KEY_EXTRACT);
        if (v == null) {
            return true;
        }
        if (v instanceof Boolean b) {
            return b;
        }
        String s = v.toString().trim();
        return !("false".equalsIgnoreCase(s) || "0".equals(s));
    }

    /** 作用域：extensions 里配了就用；否则退化为 /agent:<id>。 */
    public ScopePath scopePath(Session session) {
        Object v = session.getExtensions() == null ? null : session.getExtensions().get(KEY_SCOPE);
        if (v != null && !v.toString().isBlank()) {
            return ScopePath.of(v.toString());
        }
        String agentId = Optional.ofNullable(session.getAgentId())
                .map(Object::toString)
                .orElse("default");
        return ScopePath.builder().append(MemoryScopeType.AGENT, agentId).build();
    }
}

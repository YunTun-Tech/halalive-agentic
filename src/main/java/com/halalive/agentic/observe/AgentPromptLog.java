package com.halalive.agentic.observe;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.halalive.agentic.agent.AgentId;
import com.halalive.agentic.agent.AgentResult;
import com.halalive.agentic.capability.ToolDefinition;
import com.halalive.agentic.protocol.functioncalling.FunctionCallingModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;

/**
 * 开发信写稿 / 审核智能体的专用详细日志：把每次真正提交给模型的完整提示词（system + 全部历史消息 + 工具）、
 * 模型原始响应（正文/工具调用）以及最终落稿工具调用结果单独打到独立文件，方便切换/对比模型时逐字核对。
 *
 * <p>只对 crm-outreach（写稿）和 crm-outreach-reviewer（审核）两个智能体生效，其它智能体不写。
 * 文件输出在 logback-spring.xml 的 OUTREACH_DRAFT_FILE / OUTREACH_REVIEW_FILE。</p>
 */
public final class AgentPromptLog {

    private static final Logger DRAFT = LoggerFactory.getLogger("OUTREACH_DRAFT");
    private static final Logger REVIEW = LoggerFactory.getLogger("OUTREACH_REVIEW");
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final ThreadLocal<String> CURRENT_AGENT = new ThreadLocal<>();

    private AgentPromptLog() {
    }

    public static void setCurrentAgent(AgentId id) {
        if (id != null && ("crm-outreach".equals(id.getType()) || "crm-outreach-reviewer".equals(id.getType()))) {
            CURRENT_AGENT.set(id.getType());
        }
    }

    public static void clearCurrentAgent() {
        CURRENT_AGENT.remove();
    }

    public static String currentAgentType() {
        return CURRENT_AGENT.get();
    }

    /** TextLlmClient 解析默认模型后补一行：实际调用模型名 + 入参原始 model 名。 */
    public static void logResolvedModel(String agentType, String requested, String resolved, String defaultModel) {
        Logger log = "crm-outreach".equals(agentType) ? DRAFT
                : ("crm-outreach-reviewer".equals(agentType) ? REVIEW : null);
        if (log == null || !log.isInfoEnabled()) return;
        try {
            log.info("\n--- [MODEL] agent={} requestedModel={} resolvedModel={} defaultModel={} ---",
                    agentType, requested, resolved, defaultModel);
        } catch (Exception ignore) {
        }
    }

    private static Logger loggerOf(AgentId id) {
        if (id == null || id.getType() == null) return null;
        String type = id.getType();
        if ("crm-outreach".equals(type)) return DRAFT;
        if ("crm-outreach-reviewer".equals(type)) return REVIEW;
        return null;
    }

    private static String tag(AgentId id) {
        if (id == null || id.getType() == null) return "AGENT";
        return "crm-outreach-reviewer".equals(id.getType()) ? "OUTREACH-REVIEW" : "OUTREACH-WRITE";
    }

    /** 每次调模型前：完整 messages（system/user/assistant/tool 历史）+ tools。 */
    public static void logRequest(AgentId id, String sessionId, int step, FunctionCallingModel.ChatRequest req) {
        Logger log = loggerOf(id);
        if (log == null || req == null || !log.isInfoEnabled()) return;
        try {
            StringBuilder sb = new StringBuilder(4096);
            sb.append("\n==================== [").append(tag(id)).append("][REQUEST] ====================\n");
            sb.append("agent=").append(id.getType()).append(" session=").append(sessionId)
              .append(" step=").append(step).append(" model=").append(req.model())
              .append(" temperature=").append(req.temperature()).append("\n");
            List<FunctionCallingModel.Message> msgs = req.messages();
            sb.append("--- messages (").append(msgs == null ? 0 : msgs.size()).append(") ---\n");
            if (msgs != null) {
                for (int i = 0; i < msgs.size(); i++) {
                    FunctionCallingModel.Message m = msgs.get(i);
                    sb.append("[").append(i).append("] role=").append(m.role());
                    if (m.toolCallId() != null) sb.append(" toolCallId=").append(m.toolCallId());
                    sb.append("\n");
                    if (m.content() != null && !m.content().isEmpty()) {
                        sb.append(m.content()).append("\n");
                    }
                    if (m.toolCalls() != null && !m.toolCalls().isEmpty()) {
                        sb.append("  toolCalls: ").append(json(m.toolCalls())).append("\n");
                    }
                    sb.append("\n");
                }
            }
            List<ToolDefinition> tools = req.tools();
            sb.append("--- tools (").append(tools == null ? 0 : tools.size()).append(") ---\n");
            if (tools != null) {
                for (ToolDefinition t : tools) {
                    sb.append("- ").append(t.getName()).append(": ").append(t.getDescription()).append("\n");
                }
            }
            log.info("{}", sb.toString());
        } catch (Exception e) {
            log.warn("[OUTREACH-PROMPT-LOG] log request failed: {}", e.toString());
        }
    }

    /** 每次模型返回后：原始正文 + toolCalls + token 用量。 */
    public static void logResponse(AgentId id, String sessionId, int step, long llmMs, FunctionCallingModel.ChatResponse resp) {
        Logger log = loggerOf(id);
        if (log == null || resp == null || !log.isInfoEnabled()) return;
        try {
            StringBuilder sb = new StringBuilder(2048);
            sb.append("\n==================== [").append(tag(id)).append("][RESPONSE] ====================\n");
            sb.append("agent=").append(id.getType()).append(" session=").append(sessionId)
              .append(" step=").append(step).append(" llmMs=").append(llmMs)
              .append(" promptTokens=").append(resp.promptTokens())
              .append(" completionTokens=").append(resp.completionTokens()).append("\n");
            sb.append("--- content ---\n").append(resp.content() == null ? "" : resp.content()).append("\n");
            if (resp.toolCalls() != null && !resp.toolCalls().isEmpty()) {
                sb.append("--- toolCalls ---\n").append(json(resp.toolCalls())).append("\n");
            }
            log.info("{}", sb.toString());
        } catch (Exception e) {
            log.warn("[OUTREACH-PROMPT-LOG] log response failed: {}", e.toString());
        }
    }

    /** 智能体整轮结束：最终回答 + 全部工具调用（写稿的 create_outreach_draft / 审核最终 JSON）。 */
    public static void logFinal(AgentId id, String sessionId, AgentResult r) {
        Logger log = loggerOf(id);
        if (log == null || r == null || !log.isInfoEnabled()) return;
        try {
            StringBuilder sb = new StringBuilder(4096);
            sb.append("\n==================== [").append(tag(id)).append("][FINAL] ====================\n");
            sb.append("agent=").append(id.getType()).append(" session=").append(sessionId)
              .append(" success=").append(r.isSuccess())
              .append(" durationMs=").append(r.getDurationMs()).append("\n");
            sb.append("--- final message ---\n").append(r.getMessage() == null ? "" : r.getMessage()).append("\n");
            if (r.getOutput() != null) {
                sb.append("--- output ---\n").append(json(r.getOutput())).append("\n");
            }
            List<AgentResult.ToolCallRecord> records = r.getToolCalls();
            sb.append("--- toolCalls (").append(records == null ? 0 : records.size()).append(") ---\n");
            if (records != null) {
                for (AgentResult.ToolCallRecord c : records) {
                    sb.append("- ").append(c.getToolName()).append(" success=").append(c.isSuccess()).append("\n");
                    sb.append("  arguments: ").append(json(c.getArguments())).append("\n");
                    if (c.getResult() != null) {
                        sb.append("  result: ").append(json(c.getResult())).append("\n");
                    }
                    if (c.getErrorMessage() != null) {
                        sb.append("  error: ").append(c.getErrorMessage()).append("\n");
                    }
                }
            }
            log.info("{}", sb.toString());
        } catch (Exception e) {
            log.warn("[OUTREACH-PROMPT-LOG] log final failed: {}", e.toString());
        }
    }

    private static String json(Object o) {
        if (o == null) return "null";
        try {
            return MAPPER.writeValueAsString(o);
        } catch (Exception e) {
            return String.valueOf(o);
        }
    }
}

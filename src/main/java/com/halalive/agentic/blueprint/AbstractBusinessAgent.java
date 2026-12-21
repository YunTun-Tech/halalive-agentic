/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.blueprint;

import com.halalive.agentic.agent.AgentResult;
import com.halalive.agentic.capability.Tool;
import com.halalive.agentic.orchestration.AgentStreamSink;
import com.halalive.agentic.protocol.functioncalling.FunctionCallingModel;
import com.halalive.agentic.session.Session;
import com.halalive.agentic.session.SessionMemoryBridge;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * 继承式接入：子类只回答「我是谁、用什么模式、有哪些工具」，其余由框架装配。
 *
 * <pre>
 * public final class CsAgent extends AbstractBusinessAgent {
 *     public CsAgent(FunctionCallingModel llm) { super(llm); }
 *     protected String id() { return "cs-agent"; }
 *     protected String instructions() { return "你是 HalaLive 客服……"; }
 *     protected ExecutionMode mode() { return ExecutionMode.REACT; }
 *     protected String space() { return "cs"; }
 *     protected List&lt;Tool&gt; tools() { return List.of(orderTool); }
 * }
 * </pre>
 *
 * <p>模板方法：{@link #blueprint()} 在父类构造期被调用，子类字段尚未初始化，
 * 因此子类的依赖（工具等）要放在 {@link #tools()} 里按需创建，不要依赖构造器注入的成员。</p>
 *
 * @author devon
 */
public abstract class AbstractBusinessAgent implements AutoCloseable {

    private final BusinessAgent delegate;

    protected AbstractBusinessAgent(FunctionCallingModel llm) {
        this.delegate = new BusinessAgent(blueprint(), llm);
    }

    // ---------------- 子类实现 ----------------

    protected abstract String id();

    protected abstract String instructions();

    protected abstract ExecutionMode mode();

    protected abstract String space();

    protected List<Tool> tools() {
        return List.of();
    }

    protected String model() {
        return "default";
    }

    protected long tenantId() {
        return 1;
    }

    protected ModeOptions options() {
        return ModeOptions.defaults();
    }

    // ---------------- 框架提供 ----------------

    /** 由上述抽象方法拼出蓝图；需要特殊装配时子类可覆写。 */
    protected AgentBlueprint blueprint() {
        return AgentBlueprint.builder()
                .id(id())
                .model(model())
                .instructions(instructions())
                .mode(mode())
                .space(space())
                .tenantId(tenantId())
                .tools(tools())
                .options(options())
                .build();
    }

    /** 新会话：带上作用域与空间，记忆才能落到正确层级。 */
    protected Session newSession(String scopePath) {
        return Session.builder()
                .extensions(Map.of(
                        SessionMemoryBridge.KEY_SCOPE, scopePath,
                        SessionMemoryBridge.KEY_SPACE, space()))
                .build();
    }

    public AgentResult chat(Session session, String text) {
        return delegate.chat(session, text);
    }

    public AgentResult chat(String scopePath, String text) {
        return delegate.chat(newSession(scopePath), text);
    }

    public CompletableFuture<AgentResult> chatStream(Session session, String text, AgentStreamSink sink) {
        return delegate.chatStream(session, text, sink);
    }

    public CompletableFuture<AgentResult> chatStream(String scopePath, String text, AgentStreamSink sink) {
        return delegate.chatStream(newSession(scopePath), text, sink);
    }

    public BusinessAgent delegate() {
        return delegate;
    }

    @Override
    public void close() {
        delegate.close();
    }
}

/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  lombok.Generated
 *  org.slf4j.Logger
 *  org.slf4j.LoggerFactory
 *  org.springframework.beans.factory.annotation.Value
 *  org.springframework.context.annotation.Primary
 *  org.springframework.stereotype.Component
 */
package com.halalive.agentic.web.service;

import com.halalive.agentic.web.api.PageReader;
import com.halalive.agentic.web.api.WebSearchException;
import com.halalive.agentic.web.api.WebSearchProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.Generated;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

@Primary
@Component
public class PageReaderRouter
implements PageReader {
    @Generated
    private static final Logger log = LoggerFactory.getLogger(PageReaderRouter.class);
    public static final String DEFAULT_ORDER = "deepseek,playwright,browser";
    private final List<PageReader> ordered = new ArrayList<PageReader>();

    public PageReaderRouter(List<PageReader> all, @Value(value="${agentic.web.fetch.order:deepseek,playwright,browser}") String order) {
        for (String name : order.split(",")) {
            String n = name.trim().toLowerCase();
            if (n.isEmpty()) continue;
            all.stream().filter(r -> r != this && n.equals(PageReaderRouter.nameOf(r))).findFirst().ifPresent(this.ordered::add);
        }
        for (PageReader r2 : all) {
            if (r2 == this || this.ordered.contains(r2)) continue;
            this.ordered.add(r2);
        }
        // 全局优先级：任何智能体抓取网页都优先走 DeepSeek 爬取接口（/v1/tools/fetch，URL 作为参数传入），
        // 只有它不可用/空正文/失败才轮到后面的 reader（如 browser 渲染兜底）。配置顺序不能把 deepseek 挪到后面。
        this.ordered.sort(java.util.Comparator.comparingInt(r -> "deepseek".equals(nameOf(r)) ? 0 : 1));
        log.info("[FETCH-ROUTER] candidates={} active={}", this.ordered.stream().map(PageReaderRouter::nameOf).toList(), (Object)(this.active() == null ? "none" : PageReaderRouter.nameOf(this.active())));
    }

    private static String nameOf(PageReader reader) {
        if (reader instanceof WebSearchProvider) {
            WebSearchProvider p = (WebSearchProvider)((Object)reader);
            return p.name().toLowerCase();
        }
        String simple = reader.getClass().getSimpleName().toLowerCase();
        return simple.replace("client", "").replace("reader", "").replace("page", "");
    }

    private PageReader active() {
        for (PageReader r : this.ordered) {
            if (!r.ready()) continue;
            return r;
        }
        return null;
    }

    @Override
    public boolean ready() {
        return this.active() != null;
    }

    @Override
    public String missingHint() {
        PageReader r = this.ordered.isEmpty() ? null : this.ordered.get(0);
        return r == null ? "\u7f51\u9875\u6293\u53d6\u6ca1\u6709\u4efb\u4f55\u53ef\u7528\u540e\u7aef\uff1a\u81f3\u5c11\u914d\u4e00\u4e2a\uff08\u5982 deepseek.api-key\uff09" : r.missingHint();
    }

    @Override
    public Map<String, Object> read(String url) {
        WebSearchException last = null;
        Map<String, Object> lastResult = null;
        for (PageReader r : this.ordered) {
            if (!r.ready()) continue;
            try {
                Map<String, Object> res = r.read(url);
                String content = res == null ? null : String.valueOf(res.get("content"));
                if (content != null && !content.trim().isEmpty()) {
                    log.debug("[FETCH-ROUTER] {} hit url={} chars={}", nameOf(r), url, content.trim().length());
                    return res;
                }
                // 空正文（反爬/JS 渲染页常见）：记下结果，继续试下一个 reader（浏览器兜底）
                lastResult = res;
                log.warn("[FETCH-ROUTER] {} empty content url={}, falling through", nameOf(r), url);
            } catch (WebSearchException e) {
                last = e;
                log.warn("[FETCH-ROUTER] {} failed url={}: {}", nameOf(r), url, e.toString());
            }
        }
        if (lastResult != null) return lastResult;
        if (last != null) throw last;
        throw new WebSearchException(0, this.missingHint(), false);
    }
}


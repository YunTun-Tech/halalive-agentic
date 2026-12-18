package com.halalive.agentic.web.service;

import com.halalive.agentic.web.api.PageReader;
import com.halalive.agentic.web.api.WebSearchException;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/** PageReaderRouter：域名级降级跳过、单 URL 预算、浏览器空正文终止回退。 */
public class PageReaderRouterTest {

    static class FakeReader implements PageReader {
        final boolean ready;
        final List<String> behavior = new ArrayList<>(); // "ok:<text>" | "empty" | "err"
        int calls;

        FakeReader(boolean ready, String... behaviors) {
            this.ready = ready;
            for (String b : behaviors) behavior.add(b);
        }

        @Override public boolean ready() { return ready; }
        @Override public String missingHint() { return "missing"; }

        @Override
        public Map<String, Object> read(String url) {
            String b = behavior.isEmpty() ? "empty" : behavior.get(Math.min(calls, behavior.size() - 1));
            calls++;
            if (b.equals("empty")) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("content", "");
                return m;
            }
            if (b.equals("err")) {
                throw new WebSearchException(500, "boom", false);
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("content", b.substring("ok:".length()));
            return m;
        }
    }

    // 以下类名决定 router 识别到的 reader 名（nameOf 按 simpleName 去后缀）
    static class DeepseekClient extends FakeReader {
        DeepseekClient(String... behaviors) { super(true, behaviors); }
    }

    static class PlaywrightReader extends FakeReader {
        PlaywrightReader(String... behaviors) { super(true, behaviors); }
    }

    static class BrowserReader extends FakeReader {
        BrowserReader(String... behaviors) { super(true, behaviors); }
    }

    @Test
    public void stopsFallbackAfterBrowserEmptyContent() {
        DeepseekClient deepseek = new DeepseekClient("err");
        PlaywrightReader playwright = new PlaywrightReader("empty");
        BrowserReader browser = new BrowserReader("ok:should-not-run");
        List<PageReader> all = List.of(deepseek, playwright, browser);
        PageReaderRouter router = new PageReaderRouter(all, "deepseek,playwright,browser", 60000L, 5, 600000L);

        Map<String, Object> res = router.read("https://example.com/a");
        assertEquals("", String.valueOf(res.get("content")));
        assertEquals(1, deepseek.calls);
        assertEquals(1, playwright.calls);
        // browser（Selenium）不应再被调用：浏览器 reader 空正文已明确终止回退
        assertEquals(0, browser.calls);
    }

    @Test
    public void skipsDegradedReaderForSameHostAfterConsecutiveFailures() {
        DeepseekClient deepseek = new DeepseekClient("err", "err", "err");
        PlaywrightReader playwright = new PlaywrightReader("ok:from-playwright");
        List<PageReader> all = List.of(deepseek, playwright);
        PageReaderRouter router = new PageReaderRouter(all, "deepseek,playwright,browser", 60000L, 2, 600000L);

        // 第一次：deepseek 失败 → playwright 成功
        router.read("https://example.com/1");
        // 第二次：deepseek 失败 → playwright 成功（达到连续失败 2 次）
        router.read("https://example.com/2");
        assertEquals(2, deepseek.calls);
        // 第三次：同域名 deepseek 应被跳过，只剩 playwright 一次调用
        Map<String, Object> res = router.read("https://example.com/3");
        assertEquals("from-playwright", res.get("content"));
        assertEquals(2, deepseek.calls);
        // 另一域名不受影响：deepseek 仍会先试
        router.read("https://iana.org/1");
        assertEquals(3, deepseek.calls);
    }

    @Test
    public void respectsTotalBudgetBeforeStartingNextReader() {
        DeepseekClient slow = new DeepseekClient("err") {
            @Override
            public Map<String, Object> read(String url) {
                calls++;
                try { Thread.sleep(80); } catch (InterruptedException ignored) { }
                throw new WebSearchException(500, "slow err", false);
            }
        };
        PlaywrightReader playwright = new PlaywrightReader("ok:late");
        List<PageReader> all = List.of(slow, playwright);
        PageReaderRouter router = new PageReaderRouter(all, "deepseek,playwright,browser", 50L, 5, 600000L);
        try {
            router.read("https://example.com/slow");
            fail("expected WebSearchException when budget exhausted");
        } catch (WebSearchException e) {
            assertTrue(e.getMessage() != null);
        }
        assertEquals(0, playwright.calls);
    }
}

package com.halalive.agentic.web.browser;

import com.halalive.agentic.web.api.PageReader;
import com.halalive.agentic.web.api.WebSearchException;
import com.halalive.agentic.web.service.FetchStats;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.options.LoadState;
import com.microsoft.playwright.options.WaitUntilState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Playwright（Chromium）渲染抓取兜底 reader，与 {@link BrowserPageReader}（Selenium）并列，
 * 供 PageReaderRouter 按 {@code agentic.web.fetch.order} 排序尝试。
 *
 * <p>与 BrowserPageReader 同一套口径：SSRF 守卫、FetchStats 埋点（路径名 playwright）、
 * 配置项对称（enabled/headless/load-timeout-seconds/settle-millis/executable-path）。</p>
 *
 * <p>浏览器二选一来源：显式 {@code executable-path} → 系统 Chrome（{@code channel}）→
 * Playwright 自带 Chromium（需预先 {@code playwright install chromium}）。</p>
 */
@Component
@ConditionalOnClass(Playwright.class)
public class PlaywrightPageReader implements PageReader {

    private static final Logger log = LoggerFactory.getLogger(PlaywrightPageReader.class);

    private final boolean enabled;
    private final boolean headless;
    private final int loadTimeoutSeconds;
    private final long settleMillis;
    private final String executablePath;
    private final String channel;
    private final boolean ignoreHttpsErrors;

    public PlaywrightPageReader(
            @Value("${agentic.playwright.enabled:true}") boolean enabled,
            @Value("${agentic.playwright.headless:true}") boolean headless,
            @Value("${agentic.playwright.load-timeout-seconds:30}") int loadTimeoutSeconds,
            @Value("${agentic.playwright.settle-millis:1500}") long settleMillis,
            @Value("${agentic.playwright.executable-path:}") String executablePath,
            @Value("${agentic.playwright.channel:}") String channel,
            @Value("${agentic.playwright.ignore-https-errors:true}") boolean ignoreHttpsErrors) {
        this.enabled = enabled;
        this.headless = headless;
        this.loadTimeoutSeconds = loadTimeoutSeconds;
        this.settleMillis = settleMillis;
        this.executablePath = executablePath == null ? "" : executablePath.trim();
        this.channel = channel == null ? "" : channel.trim();
        this.ignoreHttpsErrors = ignoreHttpsErrors;
    }

    @Override
    public boolean ready() {
        return enabled;
    }

    @Override
    public String missingHint() {
        return "Playwright 抓取未启用（agentic.playwright.enabled=false）或未安装浏览器；设置 executable-path/channel 或执行 playwright install chromium";
    }

    @Override
    public Map<String, Object> read(String url) {
        if (!enabled) {
            log.warn("[FETCH-PLAYWRIGHT] 未启用（agentic.playwright.enabled=false），跳过 url={}", url);
            throw new WebSearchException(0, "Playwright 抓取未启用", false);
        }
        if (BrowserPageReader.isPrivateHost(url)) {
            log.warn("[FETCH-PLAYWRIGHT] 拒绝抓取内网/保留地址：{}", url);
            throw new WebSearchException(0, "拒绝抓取内网/保留地址：" + url, false);
        }
        long start = System.currentTimeMillis();
        // 锚点 fragment（如 xxx.pdf#page=16 / #section）对导航无意义，去掉；hash 路由（#/、#!/）保留
        String target = stripAnchorFragment(url);
        log.debug("[FETCH-PLAYWRIGHT] 开始兜底抓取 url={}（headless={}）", target, headless);
        try (Playwright playwright = Playwright.create()) {
            BrowserType.LaunchOptions launch = new BrowserType.LaunchOptions().setHeadless(headless);
            List<String> args = new ArrayList<>();
            args.add("--no-sandbox");
            args.add("--disable-setuid-sandbox");
            args.add("--disable-dev-shm-usage");
            args.add("--disable-gpu");
            launch.setArgs(args);
            if (!executablePath.isEmpty()) {
                launch.setExecutablePath(java.nio.file.Paths.get(executablePath));
            } else if (!channel.isEmpty()) {
                launch.setChannel(channel);
            }
            Browser browser = playwright.chromium().launch(launch);
            try {
                Browser.NewContextOptions ctxOpts = new Browser.NewContextOptions()
                        .setIgnoreHTTPSErrors(ignoreHttpsErrors);
                BrowserContext context = browser.newContext(ctxOpts);
                Page page = context.newPage();
                page.setDefaultTimeout(loadTimeoutSeconds * 1000.0);
                try {
                    page.navigate(target, new Page.NavigateOptions()
                            .setWaitUntil(WaitUntilState.DOMCONTENTLOADED)
                            .setTimeout(loadTimeoutSeconds * 1000.0));
                } catch (PlaywrightException navErr) {
                    // ERR_ABORTED（重定向/下载触发/锚点导航）页面往往已经有内容：不当失败，继续取正文
                    String msg = navErr.getMessage() == null ? "" : navErr.getMessage();
                    if (!msg.contains("ERR_ABORTED")) {
                        throw navErr;
                    }
                    log.debug("[FETCH-PLAYWRIGHT] navigate ERR_ABORTED，继续读当前页面 url={}", target);
                }
                // DOMContentLoaded 后再等一次 networkidle（短超时兜底），比单等 DOM 更稳；超时就继续
                try {
                    long idleMs = Math.min(5000L, Math.max(1000L, loadTimeoutSeconds * 1000L / 3));
                    page.waitForLoadState(LoadState.NETWORKIDLE,
                            new Page.WaitForLoadStateOptions().setTimeout(idleMs));
                } catch (Exception ignored) {
                    // networkidle 等不到（长轮询/广告）不是错误
                }
                if (settleMillis > 0) {
                    page.waitForTimeout(settleMillis);
                }
                String title = safeTitle(page);
                String content = safeInnerText(page);
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("title", title);
                out.put("content", content);
                boolean emptyContent = content == null || content.isEmpty();
                FetchStats.record(FetchStats.PLAYWRIGHT, !emptyContent, emptyContent,
                        System.currentTimeMillis() - start);
                log.debug("[FETCH-PLAYWRIGHT] 成功 url={} title={} chars={} 耗时={}ms",
                        url, title, content.length(), System.currentTimeMillis() - start);
                return out;
            } finally {
                try {
                    browser.close();
                } catch (Exception ignored) {
                }
            }
        } catch (WebSearchException e) {
            FetchStats.record(FetchStats.PLAYWRIGHT, false, false, System.currentTimeMillis() - start);
            log.warn("[FETCH-PLAYWRIGHT] 失败 url={} WebSearchException={} 耗时={}ms",
                    url, e.toString(), System.currentTimeMillis() - start);
            throw e;
        } catch (PlaywrightException e) {
            FetchStats.record(FetchStats.PLAYWRIGHT, false, false, System.currentTimeMillis() - start);
            log.warn("[FETCH-PLAYWRIGHT] 失败 url={} {} 耗时={}ms",
                    url, e.toString(), System.currentTimeMillis() - start);
            throw new WebSearchException(0, "Playwright 抓取失败：" + firstLine(e.getMessage()), false);
        } catch (Exception e) {
            FetchStats.record(FetchStats.PLAYWRIGHT, false, false, System.currentTimeMillis() - start);
            log.warn("[FETCH-PLAYWRIGHT] 失败 url={} {} 耗时={}ms",
                    url, e.toString(), System.currentTimeMillis() - start);
            throw new WebSearchException(0, "Playwright 抓取失败：" + firstLine(e.getMessage()), false);
        }
    }

    /** 去掉锚点 fragment；hash 路由（#/path、#!/path）保留。 */
    static String stripAnchorFragment(String url) {
        if (url == null) return url;
        int i = url.indexOf('#');
        if (i < 0) return url;
        String frag = url.substring(i + 1);
        if (frag.startsWith("/") || frag.startsWith("!/")) return url;
        return url.substring(0, i);
    }

    private static String firstLine(String msg) {
        if (msg == null) {
            return "";
        }
        int i = msg.indexOf('\n');
        return i > 0 ? msg.substring(0, i) : msg;
    }

    private static String safeTitle(Page page) {
        try {
            String t = page.title();
            return t == null ? "" : t;
        } catch (Exception e) {
            return "";
        }
    }

    private static String safeInnerText(Page page) {
        try {
            Object v = page.evaluate("() => document.body ? document.body.innerText : ''");
            return v == null ? "" : String.valueOf(v);
        } catch (Exception e) {
            return "";
        }
    }
}

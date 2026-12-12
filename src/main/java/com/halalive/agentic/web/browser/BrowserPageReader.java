package com.halalive.agentic.web.browser;

import com.halalive.agentic.web.api.PageReader;
import com.halalive.agentic.web.api.WebSearchException;
import com.halalive.agentic.web.service.FetchStats;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.PageLoadStrategy;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeDriverService;
import org.openqa.selenium.chrome.ChromeOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.stereotype.Component;

import java.io.File;
import java.net.URI;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 用真实 headless Chrome 打开并渲染页面，取回正文（title + 渲染后的 innerText）。
 *
 * <p>兜底 DeepSeek fetch 拿不到的页面：JS 渲染的 SPA、基础反爬、服务端 fetch 返回空正文的站点。
 * 作为 {@link PageReader} 实现被 {@code PageReaderRouter} 自动收集，排在 deepseek 之后（
 * 路由 read() 遇「空正文」会继续试下一个 reader，浏览器 reader 才会被轮到）。</p>
 *
 * <p>每次 read 起一个 Chrome 实例、用完 quit（量小、最简；冷启动约 1-2s，兜底场景可接受，
 * 后续量大再改单例复用）。</p>
 */
@Component
@ConditionalOnClass(ChromeDriver.class)
public class BrowserPageReader implements PageReader {

    private static final Logger log = LoggerFactory.getLogger(BrowserPageReader.class);

    private final boolean enabled;
    private final boolean headless;
    private final int loadTimeoutSeconds;
    private final long settleMillis;
    private final String executablePath;
    private final String driverPath;

    public BrowserPageReader(
            @Value("${agentic.browser.enabled:true}") boolean enabled,
            @Value("${agentic.browser.headless:true}") boolean headless,
            @Value("${agentic.browser.load-timeout-seconds:30}") int loadTimeoutSeconds,
            @Value("${agentic.browser.settle-millis:1500}") long settleMillis,
            @Value("${agentic.browser.executable-path:}") String executablePath,
            @Value("${agentic.browser.driver-path:}") String driverPath) {
        this.enabled = enabled;
        this.headless = headless;
        this.loadTimeoutSeconds = loadTimeoutSeconds;
        this.settleMillis = settleMillis;
        this.executablePath = executablePath == null ? "" : executablePath.trim();
        this.driverPath = driverPath == null ? "" : driverPath.trim();
    }

    @Override
    public boolean ready() {
        return enabled;
    }

    @Override
    public String missingHint() {
        return "浏览器抓取未启用（agentic.browser.enabled=false）或本机没有 Chrome/Chromium；装 Chrome 或在配置里打开 agentic.browser.enabled";
    }

    @Override
    public Map<String, Object> read(String url) {
        if (!enabled) {
            log.warn("[FETCH-BROWSER] 未启用（agentic.browser.enabled=false），跳过 url={}", url);
            throw new WebSearchException(0, "浏览器抓取未启用", false);
        }
        if (isPrivateHost(url)) {
            log.warn("[FETCH-BROWSER] 拒绝抓取内网/保留地址：{}", url);
            throw new WebSearchException(0, "拒绝抓取内网/保留地址：" + url, false);
        }
        ChromeDriver driver = null;
        long start = System.currentTimeMillis();
        log.debug("[FETCH-BROWSER] 开始兜底抓取 url={}（headless={}）", url, headless);
        try {
            driver = newDriver();
            driver.manage().timeouts().pageLoadTimeout(Duration.ofSeconds(loadTimeoutSeconds));
            driver.get(url);
            // 等 JS 渲染稳定
            if (settleMillis > 0) {
                try {
                    Thread.sleep(settleMillis);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                }
            }
            String title = safeTitle(driver);
            String content = safeInnerText(driver);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("title", title);
            out.put("content", content);
            boolean emptyContent = content == null || content.isEmpty();
            FetchStats.record(FetchStats.BROWSER, !emptyContent, emptyContent, System.currentTimeMillis() - start);
            log.debug("[FETCH-BROWSER] 成功 url={} title={} chars={} 耗时={}ms", url, title, content.length(), System.currentTimeMillis() - start);
            return out;
        } catch (WebSearchException e) {
            FetchStats.record(FetchStats.BROWSER, false, false, System.currentTimeMillis() - start);
            log.warn("[FETCH-BROWSER] 失败 url={} WebSearchException={} 耗时={}ms", url, e.toString(), System.currentTimeMillis() - start);
            throw e;
        } catch (Exception e) {
            FetchStats.record(FetchStats.BROWSER, false, false, System.currentTimeMillis() - start);
            log.warn("[FETCH-BROWSER] 失败 url={} {} 耗时={}ms", url, e.toString(), System.currentTimeMillis() - start);
            throw new WebSearchException(0, "浏览器抓取失败：" + e.getMessage(), false);
        } finally {
            if (driver != null) {
                try {
                    driver.quit();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private ChromeDriver newDriver() {
        ChromeOptions opts = new ChromeOptions();
        if (headless) {
            opts.addArguments("--headless=new");
        }
        // --no-sandbox / --disable-setuid-sandbox：容器/root 环境下 Chrome 必需，否则报
        // "Running as root without --no-sandbox is not supported"。
        // --disable-dev-shm-usage：容器 /dev/shm 太小（常见 64MB）导致页面崩溃。
        opts.addArguments("--no-sandbox", "--disable-setuid-sandbox", "--disable-dev-shm-usage",
                "--disable-gpu", "--window-size=1600,1000", "--disable-blink-features=AutomationControlled");
        // eager = DOMContentLoaded 即返回，不等图片/广告/第三方脚本，否则很多站点 load 事件永不触发导致 get() 超时
        opts.setPageLoadStrategy(PageLoadStrategy.EAGER);
        if (!executablePath.isEmpty()) {
            opts.setBinary(executablePath);
        }
        // driver-path 留空时交给 Selenium Manager 自动下载匹配版本的 chromedriver（Mac/Linux 通用，缓存 ~/.cache/selenium）。
        // 内网服务器无外网时预置 chromedriver 到磁盘并用 driver-path 显式指定，绕开自动下载。
        if (driverPath.isEmpty()) {
            return new ChromeDriver(opts);
        }
        ChromeDriverService service = new ChromeDriverService.Builder()
                .usingDriverExecutable(new File(driverPath))
                .build();
        return new ChromeDriver(service, opts);
    }

    private static String safeTitle(WebDriver driver) {
        try {
            String t = driver.getTitle();
            return t == null ? "" : t;
        } catch (Exception e) {
            return "";
        }
    }

    private static String safeInnerText(WebDriver driver) {
        try {
            Object v = ((JavascriptExecutor) driver).executeScript(
                    "return document.body ? document.body.innerText : ''");
            return v == null ? "" : String.valueOf(v);
        } catch (Exception e) {
            return "";
        }
    }

    /** SSRF 守卫：与 WebFetchTool.isPrivateHost 同一套口径（那边是 package-private，这里复制一份，改口径时两处同步）。 */
    static boolean isPrivateHost(String url) {
        try {
            String h = URI.create(url).getHost();
            if (h == null) {
                return true;
            }
            String host = h.toLowerCase();
            return host.equals("localhost") || host.equals("0.0.0.0") || host.endsWith(".local")
                    || host.startsWith("127.") || host.startsWith("10.") || host.startsWith("192.168.")
                    || host.matches("^172\\.(1[6-9]|2\\d|3[01])\\..*") || host.startsWith("169.254.");
        } catch (Exception e) {
            return true;
        }
    }
}

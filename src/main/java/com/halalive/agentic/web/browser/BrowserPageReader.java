package com.halalive.agentic.web.browser;

import com.halalive.agentic.web.api.PageReader;
import com.halalive.agentic.web.api.WebSearchException;
import com.halalive.agentic.web.service.FetchStats;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.PageLoadStrategy;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.stereotype.Component;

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
        // 锚点 fragment（#section / #page=16）去掉；hash 路由保留
        String target = PlaywrightPageReader.stripAnchorFragment(url);
        log.debug("[FETCH-BROWSER] 开始兜底抓取 url={}（headless={}）", target, headless);
        try {
            driver = newDriver();
            driver.manage().timeouts().pageLoadTimeout(Duration.ofSeconds(loadTimeoutSeconds));
            driver.get(target);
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
            String raw = e.getMessage() == null ? "" : e.getMessage();
            String concise = conciseReason(raw);
            throw new WebSearchException(0, concise != null ? concise : ("浏览器抓取失败：" + firstLine(raw)), false);
        } finally {
            if (driver != null) {
                try {
                    driver.quit();
                } catch (Exception ignored) {
                }
            }
        }
    }

    /** 把 Selenium 整段 session/driver dump 收成一句可读原因，并提示换来源 */
    private static String conciseReason(String raw) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        String[][] map = {
                {"ERR_NAME_NOT_RESOLVED", "域名无法解析（ERR_NAME_NOT_RESOLVED），站点可能已下线或地址写错；该页面抓不了，换一个来源"},
                {"ERR_CONNECTION_REFUSED", "连接被拒绝（ERR_CONNECTION_REFUSED）；该页面抓不了，换一个来源"},
                {"ERR_CONNECTION_TIMED_OUT", "连接超时（ERR_CONNECTION_TIMED_OUT）；该页面抓不了，换一个来源"},
                {"ERR_TIMED_OUT", "连接超时（ERR_TIMED_OUT）；该页面抓不了，换一个来源"},
                {"ERR_CERT_", "证书校验失败；该页面抓不了，换一个来源"},
                {"ERR_TOO_MANY_REDIRECTS", "重定向过多；该页面抓不了，换一个来源"},
                {"ERR_ABORTED", "页面加载被中断（ERR_ABORTED）；该页面抓不了，换一个来源"},
                {"ERR_INTERNET_DISCONNECTED", "网络不可达（ERR_INTERNET_DISCONNECTED）；请检查网络或换一个来源"},
                {"ERR_BLOCKED_BY_CLIENT", "被浏览器拦截（ERR_BLOCKED_BY_CLIENT）；该页面抓不了，换一个来源"}
        };
        for (String[] kv : map) {
            if (raw.contains(kv[0])) {
                return kv[1];
            }
        }
        return null;
    }

    private static String firstLine(String raw) {
        if (raw == null) {
            return "";
        }
        int idx = raw.indexOf("\n");
        String s = idx >= 0 ? raw.substring(0, idx) : raw;
        int cut = s.indexOf(" (Session info");
        if (cut > 0) {
            s = s.substring(0, cut);
        }
        return s.length() > 300 ? s.substring(0, 300) + "…" : s;
    }

    private ChromeDriver newDriver() {
        // 强制关闭 Selenium Manager 联网更新：内网服务器无外网时，让它别尝试联网下载 chromedriver
        // （否则报 "error decoding response body / code 65"，每次还白等 300s）
        System.setProperty("SE_OFFLINE", "true");
        // Selenium 与 Chromium 的 CDP 版本对不上时 CdpVersionFinder 会用 JUL 刷屏
        // （"Unable to find CDP implementation matching 159"），这里压到 SEVERE 只留错误
        try {
            java.util.logging.Logger.getLogger("org.openqa.selenium.devtools.CdpVersionFinder")
                    .setLevel(java.util.logging.Level.SEVERE);
            java.util.logging.Logger.getLogger("org.openqa.selenium.devtools")
                    .setLevel(java.util.logging.Level.SEVERE);
        } catch (Exception ignored) {
        }
        ChromeOptions opts = new ChromeOptions();
        // 证书 CN 不匹配的站点（如 gulfcryo.ae）：抓取器忽略 HTTPS 证书错误，别整站标成不可抓
        try {
            opts.setAcceptInsecureCerts(true);
        } catch (Exception ignored) {
        }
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
            // 极其重要：指定 Chrome 二进制路径，不依赖 google-chrome 命令
            opts.setBinary(executablePath);
        }
        if (!driverPath.isEmpty()) {
            // 显式指定 chromedriver 路径（webdriver.chrome.driver 系统属性），配合 SE_OFFLINE 绕开联网下载
            System.setProperty("webdriver.chrome.driver", driverPath);
        }
        return new ChromeDriver(opts);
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

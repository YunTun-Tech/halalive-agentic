package com.halalive.agentic.web.browser;

import com.halalive.agentic.web.api.WebSearchException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * PDF 直链抓取：浏览器（Playwright/Selenium）打不开 PDF 会 ERR_ABORTED 或空正文，
 * 这里直接 HTTP 下载 + PDFBox 抽文本，供 PageReaderRouter 在轮到浏览器前处理。
 *
 * <p>依赖 PDFBox（agentic 里 optional、宿主显式引入）；类不存在时 {@link #available()} 返回 false。</p>
 *
 * <p>三项防护（按线上日志补）：
 * ① 先 HEAD 预检 Content-Length，超上限直接拒绝，不再「下载完 20MB 才发现超限」；
 * ② 请求头带 UA/Accept/Accept-Language/Referer（同域首页），403 时再带一次完整头重试一次；
 * ③ 同一域名连续 403 达阈值 → 短期熔断（默认 3 次 / 冷却 10 分钟），避免每个线程都撞墙。</p>
 */
public final class PdfFetcher {

    private static final Logger log = LoggerFactory.getLogger(PdfFetcher.class);
    /** 可配置：-Dagentic.web.fetch.pdf-max-bytes=20971520 */
    private static final int MAX_BYTES = Math.max(1024,
            Integer.getInteger("agentic.web.fetch.pdf-max-bytes", 20 * 1024 * 1024));
    private static final int MAX_PAGES = 80;
    private static final int MAX_CHARS = 300_000;
    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
    private static final String ACCEPT_LANG = "en-US,en;q=0.9,ar;q=0.8";
    /** 连续 403 阈值与熔断冷却 */
    private static final int BREAKER_THRESHOLD = Math.max(1,
            Integer.getInteger("agentic.web.fetch.pdf-403-threshold", 3));
    private static final long BREAKER_COOLDOWN_MS = Math.max(10_000L,
            Long.getLong("agentic.web.fetch.pdf-403-cooldown-ms", 10 * 60_000L));

    /** 按 host 记连续 403 与熔断截止时间 */
    private static final Map<String, Host403> HOST_403 = new ConcurrentHashMap<>();

    private PdfFetcher() {
    }

    public static boolean available() {
        try {
            Class.forName("org.apache.pdfbox.pdmodel.PDDocument");
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 只看路径是否以 .pdf 结尾（去掉 query/fragment），避免把 HTML 预览页误判为 PDF。 */
    public static boolean looksLikePdf(String url) {
        if (url == null || url.isBlank()) {
            return false;
        }
        try {
            URI uri = URI.create(url.trim());
            String path = uri.getPath();
            return path != null && path.toLowerCase().endsWith(".pdf");
        } catch (Exception e) {
            return url.toLowerCase().contains(".pdf");
        }
    }

    /** 该 URL 所属域名是否处于 403 熔断冷却期（供测试/日志用）。 */
    public static boolean isHostBlocked(String url) {
        String host = hostOf(url);
        if (host.isEmpty()) return false;
        Host403 st = HOST_403.get(host);
        if (st == null) return false;
        if (st.blockedUntil > System.currentTimeMillis()) return true;
        if (st.blockedUntil > 0) {
            // 冷却结束：清零重新计数
            HOST_403.remove(host);
        }
        return false;
    }

    private static String hostOf(String url) {
        try {
            String h = URI.create(url).getHost();
            return h == null ? "" : h.toLowerCase();
        } catch (Exception e) {
            return "";
        }
    }

    private static void record403(String host) {
        if (host.isEmpty()) return;
        Host403 st = HOST_403.computeIfAbsent(host, k -> new Host403());
        synchronized (st) {
            st.consecutive403++;
            if (st.consecutive403 >= BREAKER_THRESHOLD) {
                st.blockedUntil = System.currentTimeMillis() + BREAKER_COOLDOWN_MS;
                log.warn("[FETCH-PDF] 域名熔断 {}：连续 403 {} 次，跳过 {} 分钟",
                        host, st.consecutive403, BREAKER_COOLDOWN_MS / 60_000L);
            }
        }
    }

    private static void recordOk(String host) {
        if (host.isEmpty()) return;
        HOST_403.remove(host);
    }

    private static class Host403 {
        int consecutive403;
        long blockedUntil;
    }

    public static Map<String, Object> fetch(String url) throws WebSearchException {
        if (BrowserPageReader.isPrivateHost(url)) {
            log.warn("[FETCH-PDF] 拒绝抓取内网/保留地址：{}", url);
            throw new WebSearchException(0, "拒绝抓取内网/保留地址：" + url, false);
        }
        long start = System.currentTimeMillis();
        String target = stripFragment(url);
        String host = hostOf(target);
        if (isHostBlocked(target)) {
            throw new WebSearchException(0, "PDF 域名连续 403 熔断中，跳过：" + host, false);
        }
        try {
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(15))
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .build();
            String referer = originOf(target);

            // ① HEAD 预检大小：拿得到 Content-Length 且超限就直接拒绝，不下载正文
            HttpRequest headReq = HttpRequest.newBuilder(URI.create(target))
                    .timeout(Duration.ofSeconds(15))
                    .method("HEAD", HttpRequest.BodyPublishers.noBody())
                    .headers("User-Agent", UA,
                            "Accept", "application/pdf,*/*;q=0.8",
                            "Accept-Language", ACCEPT_LANG,
                            "Referer", referer)
                    .build();
            try {
                HttpResponse<Void> head = client.send(headReq, HttpResponse.BodyHandlers.discarding());
                if (head.statusCode() >= 200 && head.statusCode() < 300) {
                    long len = contentLength(head.headers().firstValue("content-length").orElse(""));
                    if (len > MAX_BYTES) {
                        throw new WebSearchException(0, "PDF 超过大小上限（预检 Content-Length=" + len
                                + " bytes > " + MAX_BYTES + "）url=" + target, false);
                    }
                } else if (head.statusCode() == 403) {
                    // 有些站 HEAD 也拦，403 不在这里判死，交给下面的 GET（带完整头）
                    log.debug("[FETCH-PDF] HEAD 403，继续 GET 试探 url={}", target);
                }
            } catch (WebSearchException e) {
                throw e;
            } catch (Exception e) {
                log.debug("[FETCH-PDF] HEAD 预检不可用（{}），跳过大小预检 url={}", e.toString(), target);
            }

            // ② GET：首次基础头；403 时带完整浏览器头再试一次
            HttpResponse<InputStream> resp = sendGet(client, target, referer, false);
            if (resp.statusCode() == 403) {
                log.warn("[FETCH-PDF] 首次 GET 403，带 Referer/完整头重试一次 url={}", target);
                resp = sendGet(client, target, referer, true);
            }
            if (resp.statusCode() == 403) {
                record403(host);
                throw new WebSearchException(403, "PDF HTTP 403（站点拒绝抓取） url=" + target, false);
            }
            if (resp.statusCode() >= 400) {
                throw new WebSearchException(0, "PDF HTTP " + resp.statusCode() + " url=" + target, false);
            }
            long declared = contentLength(resp.headers().firstValue("content-length").orElse(""));
            if (declared > MAX_BYTES) {
                throw new WebSearchException(0, "PDF 超过大小上限（Content-Length=" + declared
                        + " bytes > " + MAX_BYTES + "）url=" + target, false);
            }
            byte[] bytes = readLimited(resp.body(), MAX_BYTES);
            if (!isPdf(bytes)) {
                throw new WebSearchException(0, "响应不是 PDF（content-type="
                        + resp.headers().firstValue("content-type").orElse("") + "）url=" + target, false);
            }
            recordOk(host);
            String content = extractText(bytes);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("title", "");
            out.put("content", content);
            boolean empty = content.isBlank();
            long elapsed = System.currentTimeMillis() - start;
            if (empty) {
                log.warn("[FETCH-PDF] 空正文（扫描件或加密）url={} bytes={} 耗时={}ms", target, bytes.length, elapsed);
            } else {
                log.debug("[FETCH-PDF] 成功 url={} bytes={} chars={} 耗时={}ms", target, bytes.length, content.length(), elapsed);
            }
            return out;
        } catch (WebSearchException e) {
            log.warn("[FETCH-PDF] 失败 url={} {} 耗时={}ms", target, e.toString(), System.currentTimeMillis() - start);
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("[FETCH-PDF] 失败 url={} interrupted 耗时={}ms", target, System.currentTimeMillis() - start);
            throw new WebSearchException(0, "PDF 抓取被中断 url=" + target, false);
        } catch (Exception e) {
            log.warn("[FETCH-PDF] 失败 url={} {} 耗时={}ms", target, e.toString(), System.currentTimeMillis() - start);
            throw new WebSearchException(0, "PDF 抓取失败：" + e.getMessage() + " url=" + target, false);
        }
    }

    private static HttpResponse<InputStream> sendGet(HttpClient client, String target, String referer, boolean fullHeaders)
            throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(target))
                .timeout(Duration.ofSeconds(45))
                .header("User-Agent", UA)
                .header("Accept", "application/pdf,text/html,*/*;q=0.8")
                .header("Accept-Language", ACCEPT_LANG)
                .header("Referer", referer);
        if (fullHeaders) {
            b.header("Accept-Encoding", "identity")   // 正文要自己 readLimited 计大小，别让服务端压缩
                    .header("Cache-Control", "no-cache")
                    .header("Sec-Fetch-Dest", "document")
                    .header("Sec-Fetch-Mode", "navigate")
                    .header("Sec-Fetch-Site", "same-origin")
                    .header("Upgrade-Insecure-Requests", "1");
        }
        return client.send(b.GET().build(), HttpResponse.BodyHandlers.ofInputStream());
    }

    private static String originOf(String url) {
        try {
            URI u = URI.create(url);
            return u.getScheme() + "://" + u.getHost() + "/";
        } catch (Exception e) {
            return "";
        }
    }

    private static long contentLength(String raw) {
        if (raw == null || raw.isBlank()) return -1L;
        try {
            return Long.parseLong(raw.trim());
        } catch (Exception e) {
            return -1L;
        }
    }

    private static String stripFragment(String url) {
        int i = url.indexOf('#');
        return i >= 0 ? url.substring(0, i) : url;
    }

    private static byte[] readLimited(InputStream in, int max) throws Exception {
        try (InputStream stream = in) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int n;
            int total = 0;
            while ((n = stream.read(chunk)) > 0) {
                total += n;
                if (total > max) {
                    throw new WebSearchException(0, "PDF 超过大小上限 " + max + " bytes", false);
                }
                buf.write(chunk, 0, n);
            }
            return buf.toByteArray();
        }
    }

    private static boolean isPdf(byte[] bytes) {
        if (bytes == null || bytes.length < 5) {
            return false;
        }
        // PDF 头前可能有 BOM/空白，取前 1024 字节找 %PDF-
        int limit = Math.min(bytes.length, 1024);
        String head = new String(bytes, 0, limit, StandardCharsets.ISO_8859_1);
        return head.contains("%PDF-");
    }

    private static String extractText(byte[] bytes) {
        try (org.apache.pdfbox.pdmodel.PDDocument doc = org.apache.pdfbox.pdmodel.PDDocument.load(bytes)) {
            int total = doc.getNumberOfPages();
            int limit = Math.min(total, MAX_PAGES);
            org.apache.pdfbox.text.PDFTextStripper stripper = new org.apache.pdfbox.text.PDFTextStripper();
            stripper.setSortByPosition(true);
            StringBuilder sb = new StringBuilder();
            for (int page = 1; page <= limit && sb.length() < MAX_CHARS; page++) {
                try {
                    stripper.setStartPage(page);
                    stripper.setEndPage(page);
                    String text = stripper.getText(doc);
                    if (text != null && !text.isBlank()) {
                        if (sb.length() > 0) {
                            sb.append("\n\n");
                        }
                        sb.append(text.trim());
                    }
                } catch (Exception e) {
                    log.debug("[FETCH-PDF] page {} 抽取失败: {}", page, e.getMessage());
                }
            }
            return sb.length() > MAX_CHARS ? sb.substring(0, MAX_CHARS) : sb.toString();
        } catch (Exception e) {
            log.warn("[FETCH-PDF] 解析 PDF 失败: {}", e.toString());
            return "";
        }
    }
}

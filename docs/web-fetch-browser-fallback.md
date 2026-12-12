# 网页抓取浏览器兜底（BrowserPageReader）

## 定位

给 `halalive-agentic` 的 web 抓取链路加一个「真实浏览器渲染」的兜底 reader，让 `web_fetch` / `web_search_read` 能拿到普通 HTTP / DeepSeek fetch 抓不到的页面：JS 渲染的 SPA、基础反爬、服务端 fetch 返回空正文的站点。

做法对齐 Hermes 的「本地无头 Chromium + 文本优先抽取」思路，不引入新框架——用已在 halalive-parent dependencyManagement 里的 Selenium 4.29。

## 架构

```
DeepSeekSearchClient (PageReader #1, 服务端 fetch, 便宜快)
        │  空正文 / 抛异常（反爬、JS 渲染页）
        ▼
BrowserPageReader (PageReader #2, headless Chrome 渲染后抽 innerText)
```

- SPI：`com.halalive.agentic.web.api.PageReader`（`ready() / missingHint() / read(url)->Map{title,content}`）。
- 路由：`com.halalive.agentic.web.service.PageReaderRouter`（`@Primary`），注入 `List<PageReader>`，按 `agentic.web.fetch.order` 排序，`read()` 里**正文为空也继续下一个 reader**（关键改动，见下）。
- 兜底实现：`com.halalive.agentic.web.browser.BrowserPageReader`（`@Component` + `@ConditionalOnClass(ChromeDriver.class)`），每次 read 起一个 headless Chrome 实例、用完 quit（量小最简；冷启动约 1-2s，兜底场景可接受，量大再改单例复用）。

## 关键缺口（为什么之前兜底不生效）

`PageReaderRouter.read()` 原先只在 `WebSearchException` 时落到下一个 reader。DeepSeek fetch 遇到 JS 渲染页/反爬页是**返回空 content 而不抛异常**，所以路由拿到空结果直接返回，浏览器 reader 永远轮不到。已改为「content 为空也继续尝试下一个 reader」。

## 改动文件

| 文件 | 改动 |
|---|---|
| `halalive-agentic/pom.xml` | 加 `selenium-java`（`<optional>true</optional>`，不传递污染下游） |
| `src/main/java/com/halalive/agentic/web/browser/BrowserPageReader.java` | 新增：headless Chrome 抓正文 |
| `src/main/java/com/halalive/agentic/web/service/PageReaderRouter.java` | `read()` 遇空正文继续 fallback |
| `halalive-admin-starter/pom.xml` | 加 `selenium-java`（宿主运行时提供，框架侧是 optional） |
| `halalive-admin-starter/src/main/resources/application.yml` | 加 `agentic.web.fetch.order` + `agentic.browser.*` + 部署说明 |

> 设计取舍：**不建独立 `halalive-agentic-browser` 模块**。Selenium 作为 optional 依赖挂在框架里，`@ConditionalOnClass` 保证没装 Selenium 的消费方不会注册这个 bean；宿主（admin-starter）显式引入 selenium-java 才激活。避免为 4 个类多一个 jar + 一套版本发版链路。

## 配置

```yaml
agentic:
  web:
    fetch:
      order: deepseek,browser   # deepseek 优先（便宜快），抓不到回落浏览器
  browser:
    enabled: true               # 总开关；false 时 ready()=false，永不启用
    headless: true              # 无头模式
    load-timeout-seconds: 30    # 页面加载超时
    settle-millis: 1500         # 加载后等 JS 渲染稳定的毫秒数
    executable-path: ""         # 留空 = Selenium Manager 自动下载 Chrome for Testing
    driver-path: ""             # 留空 = 自动下载 chromedriver；内网无外网时填绝对路径
```

## 部署前置（服务器兼容性，重点）

### 1. 二进制自动管理（Mac / Linux 通用）

`executable-path` / `driver-path` 都留空时，Selenium 4.11+ 内置的 Selenium Manager 会**自动下载**匹配版本的 Chrome for Testing + chromedriver，缓存到 `~/.cache/selenium`。本机 Mac 和线上 Linux 无需手装二进制。

- 内网服务器无外网：手动放二进制 + 显式填 `executable-path` / `driver-path`。

### 2. Linux 系统库（容器/精简镜像缺了会让 Chrome 起不来）

报 `libnss3.so` / `libgbm.so` / `libatk-1.0.so.0` not found 时安装：

- Debian/Ubuntu：
  ```
  apt-get install -y libnss3 libnspr4 libatk1.0-0 libatk-bridge2.0-0 libcups2 \
    libdrm2 libxkbcommon0 libxcomposite1 libxdamage1 libxfixes3 libxrandr2 libgbm1 libasound2
  ```
- CentOS/RHEL/Alibaba Cloud Linux：
  ```
  yum install -y atk gtk3 cups-libs libXcomposite libXcursor libXdamage \
    libXext libXi libXtst libxkbcommon pango nss alsa-lib
  ```

### 3. Linux arm64 注意

Chrome for Testing 从 153 起才发布 arm64 构建，老版本 chromedriver 没有 arm64。arm64 服务器自动下载失败时，改走系统 chromium + 显式 `executable-path` / `driver-path`。

### 4. root / 容器

代码已带 `--no-sandbox --disable-setuid-sandbox --disable-dev-shm-usage`，无需额外处理。

## 实现细节（BrowserPageReader）

- ChromeOptions：`--headless=new` + `--no-sandbox` + `--disable-setuid-sandbox` + `--disable-dev-shm-usage` + `--disable-gpu` + `--window-size=1600,1000` + `--disable-blink-features=AutomationControlled`。
- `PageLoadStrategy.EAGER`：DOMContentLoaded 即返回，不等图片/广告/第三方脚本。默认 `normal` 会让 load 事件永不触发的站点（第三方脚本挂起）在 `get()` 处 30s 超时——实测踩到的坑。
- 抽取：`document.title` + `document.body.innerText`。
- SSRF 守卫：`isPrivateHost()` 与 `WebFetchTool.isPrivateHost` 同一套口径（localhost / 0.0.0.0 / .local / 127. / 10. / 192.168. / 172.16-31. / 169.254.）。**改口径时两处同步。**

## 验证（实测）

- 后端启动日志：`[FETCH-ROUTER] candidates=[deepseek, browser] active=deepseek`。
- 本机 Mac headless Chrome 真抓 react.dev（纯 JS SPA）：返回 6626 字符正文——服务端 fetch 拿不到的内容。
- example.com：917 字符正常。
- fat jar 内已含 selenium-java 4.29.0 全套 + `BrowserPageReader.class`。

## 边界 / 已知限制

- **反爬仍过不去的部分**：Cloudflare 硬盾、登录墙、CAPTCHA，headless Chrome 也过不去。属边界，不在本方案范围；Hermes 的「真 profile / 云浏览器 / 登录态」是后续可选项。
- **社交站**：`WebFetchTool.isAntiScrape` 在工具层就拦了 linkedin/facebook 等，浏览器 reader 不会被触发。`WebResearchService.read()` 路径不经过 isAntiScrape，浏览器 reader 可能去抓社交页——拿不到就空正文，不额外处理。
- **性能**：浏览器兜底只在 deepseek 空正文/抛异常时触发，正常页仍走 DeepSeek 无额外成本。JS 页每次多 ~1.5-2.5s（冷启动）。
- **合规**：只抓公开、无需登录的页面正文，遵守 robots、限频；不突破验证码/登录墙，不批量抓个人信息。详见安全边界（SSRF 守卫 + isAntiScrape 硬拦）。

## 后续可选项（YAGNI，暂不做）

- 共享单例浏览器 + 空闲超时销毁（摊平冷启动），量大再上。
- 显式 `web_browse` 工具（点击/滚动/截图）——当前是透明兜底，agent 无感知。

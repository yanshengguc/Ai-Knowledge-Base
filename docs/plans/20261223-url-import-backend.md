# Round 75B 后端任务契约：粘贴网页 URL 一键抓取 Markdown 入库（P3-1）

- **任务身份**：`run_id=sprint-20261223-75b-be-dev` / `task_id=FEAT-75B-BE` / `revision=1` / `dispatch_id=75b-url-import-backend-impl`
- **工作区**：`C:\Users\yansheng\IdeaProjects\Ai-Knowledge-Base`（当前唯一写者）
- **状态**：`[x]` 已完成（3 轮安全对抗复核最终 PASS，SSRF + 严格 O(n) 线性 HTML 提取，纳入全量 82 类 / 760 项离线回归）

## 用户目标与验收边界

用户可在任意书目详情页粘贴一篇公开技术文章/文档链接（HTTP/HTTPS），后端在严格安全校验后抓取网页正文、转为干净 Markdown 并直接复用 `KnowledgeService.createNote(..., "web-import")` 完成入库、切片、向量化与大纲索引，**零新增 Maven 依赖、零表结构变更**。

1. **接口与 DTO/VO**：
   - 新增 `src/main/java/com/yansheng/aiknowledgebase/dto/UrlImportDTO.java`：`@NotBlank @Size(max = 2000) String url`、`@Size(max = 200) String title`（可选，用户未填时自动提取网页 `<title>` / `<h1>` 或 host 路径兜底）。
   - 新增 `src/main/java/com/yansheng/aiknowledgebase/vo/UrlImportResultVO.java`：`title`, `sourceUrl`, `contentLength`, `preview`（前 ~240 字摘录）。
   - `KnowledgeController.java` 新增 `POST /api/knowledge/{id}/import-url`：使用 `@Valid @RequestBody(required = false) UrlImportDTO dto`，显式拦截 `id == null || id <= 0` 与 `dto == null` 抛 `BusinessException`。
   - 保持 `KnowledgeController` 既有构造器与单测兼容性（`UrlImportService` 可选注入或兼容原有调用；核查 `ToolLlmMcpAndControllerGuardTest` / `KnowledgeDtoValidationContractTest` 确认控制器实例化方式！）。

2. **前置鉴权、归属校验与限流（必须先于一切出站网络请求！）**：
   - `UrlImportServiceImpl.importUrl(Long knowledgeId, UrlImportDTO dto)`：
     - 校验 `UserContext.get()` 非空、`userId > 0`、`username` 非空；
     - 校验 `knowledgeId > 0`、目标 `knowledge` 存在且满足 `userId.equals(knowledge.getUserId())` 与 `username.equals(knowledge.getAuthor())`（双重归属隔离）；
     - 限流：`rateLimitService.check(userId, "knowledge-import-url", 6)`（每分钟最多 6 次）；
     - 任一前置校验失败必须立即抛 `BusinessException`，**0 次 DNS 解析与 HTTP 出站请求**。

3. **严格纵深 SSRF、重定向与资源上限防线（纯 JDK，0 新增 Maven 依赖）**：
   - 仅允许 `http` / `https` 协议，拒绝 `userinfo`（`user:pass@`）、空 host、非法 URI；
   - 仅允许默认端口（`-1`）、`80`、`443`，拒绝其他端口；
   - 抽象可测试的 `DnsResolver` 与 `PageFetcher`（默认走 `InetAddress.getAllByName` 与 JDK `HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(5)).build()`）：
     - 解析 host 全部 A/AAAA IP，任一命中以下即拒绝：回环（`127.0.0.0/8`, `::1`, `isLoopbackAddress`）、链路本地与云元数据（`169.254.0.0/16`, `fe80::/10`, `isLinkLocalAddress`）、私网（`10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`, `isSiteLocalAddress`）、未指定/任意本地（`0.0.0.0/8`, `::`, `isAnyLocalAddress`）、多播（`isMulticastAddress`）、CGNAT（`100.64.0.0/10`）、IPv6 ULA（`fc00::/7`）、IPv4-mapped IPv6（`::ffff:x.x.x.x`，解包后完整复检 IPv4 规则）；
     - 手动处理 `301/302/303/307/308` 重定向，上限 3 跳，**每一跳对解析后的绝对 `Location` 重新执行完整协议 + 端口 + DNS + IP 黑名单校验**；超 3 跳拒绝；
     - 读取超时 10s；**严禁** `BodyHandlers.ofString()`，采用 `BodyHandlers.ofInputStream()` 流式读取并设 **2 MB（2 * 1024 * 1024 字节）硬上限**，超限立即中断并抛 `BusinessException("网页体积过大（超过 2MB）")`；
     - `Content-Type` 白名单：仅允许 `text/html`、`application/xhtml+xml`、`text/plain`、`text/markdown`（忽略参数如 `; charset=utf-8`），拒绝二进制/图片/PDF/音视频流；
     - 非 2xx HTTP 状态码抛出明确 `BusinessException`（不透传原始内部堆栈）。

4. **轻量化纯 JDK HTML → Markdown 提取器与入库复用**：
   - `text/plain` / `text/markdown` 直接做空白规范化；
   - HTML 优先抽取 `<article>` 或 `<main>` 或 `<body>`（若无则全文），剥离 `<script>`/`<style>`/`<noscript>`/`<svg>`/`<nav>`/`<footer>`/`<aside>`/`<iframe>`/HTML 注释；
   - 转换 `<h1>`-`<h6>` 为 `#`-`######`，`<pre><code>` 为 fenced code block，`<p>`/`<br>`/`<div>` 换行，`<li>` 为 `- `，`<blockquote>` 为 `> `，`<a href="http...">text</a>` 为 `[text](url)`；解码常见 HTML 实体（`&nbsp;/&amp;/&lt;/&gt;/&quot;/&#39;/&#数字;/&#x十六进制;`），合并多余空行；
   - 标题优先用 `dto.getTitle()`，未填时依次取 HTML `<title>` → 首 `<h1>` → URL 路径末段/主机名，清洗并截断至 `<= 120` 字符；
   - 提取正文为空（或不足 10 字符）抛 `BusinessException("未能从该网页提取到有效正文内容")`；
   - 正文前拼入 `> 原文链接：<url>\n\n`，总长度截断上限 `60000` 字符，调用 `knowledgeService.createNote(knowledgeId, finalTitle, finalMarkdown, "web-import")` 完成入库、切片、向量化与大纲构建！

5. **离线专项单测并纳入白名单（严禁连真实外网！）**：
   - 新增 `src/test/java/com/yansheng/aiknowledgebase/UrlImportServiceTest.java` 并纳入 `scripts/test-offline.py` 的 `OFFLINE_TESTS`；
   - 覆盖：
     - 未登录 / 非本人 `knowledgeId` / `author` 不一致（同名重注册旧 JWT）均在调用 `DnsResolver`/`PageFetcher` 前拒绝（`verifyNoInteractions`）；
     - SSRF 全矩阵：非 http(s) 协议（`file://`、`ftp://`）、带 `userinfo`、非法端口（`8080`/`22`/`6379`）、`127.0.0.1`、`169.254.169.254`、`10.0.0.1`、`172.16.0.1`、`192.168.1.1`、`100.64.0.1`、`0.0.0.0`、`::1`、`fc00::1`、`fe80::1`、`::ffff:127.0.0.1`、`::ffff:169.254.169.254` 全部被拒；
     - 302 跳转至内网/云元数据 IP 被拒、合法 302 跳转公网放行、超过 3 跳被拒；
     - 响应体超 2MB 被拒、非文本 `application/pdf` / `image/png` 被拒；
     - HTML → Markdown 正确剥离 `<script>/<style>/<nav>` 并保留标题/代码块/列表/实体解码，提取 `<title>` 并调 `createNote(knowledgeId, title, md, "web-import")`；
     - `text/markdown` 直通入库与自定义标题覆盖；
     - Standalone `MockMvc` 测试 `POST /api/knowledge/{id}/import-url` 空体、非法 `id`、`@Valid` 空 URL 拦截。

## 允许写入文件

- `src/main/java/com/yansheng/aiknowledgebase/dto/UrlImportDTO.java`（新增）
- `src/main/java/com/yansheng/aiknowledgebase/vo/UrlImportResultVO.java`（新增）
- `src/main/java/com/yansheng/aiknowledgebase/service/UrlImportService.java`（新增）
- `src/main/java/com/yansheng/aiknowledgebase/service/impl/UrlImportServiceImpl.java`（新增）
- `src/main/java/com/yansheng/aiknowledgebase/controller/KnowledgeController.java`
- `src/test/java/com/yansheng/aiknowledgebase/UrlImportServiceTest.java`（新增）
- `scripts/test-offline.py`

## 验证命令

- `python scripts/test-offline.py --test UrlImportServiceTest,ToolLlmMcpAndControllerGuardTest,KnowledgeDtoValidationContractTest,OwnershipUserIdIsolationTest,KnowledgeAndFileUserContextGuardTest`
- 严禁新增任何 Maven 依赖，严禁修改 `frontend/`，严禁连外网，不执行 git commit。

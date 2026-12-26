package com.yansheng.aiknowledgebase;

import com.yansheng.aiknowledgebase.controller.KnowledgeController;
import com.yansheng.aiknowledgebase.dto.UrlImportDTO;
import com.yansheng.aiknowledgebase.entity.KnowledgeEntity;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.handler.GlobalExceptionHandler;
import com.yansheng.aiknowledgebase.mapper.KnowledgeMapper;
import com.yansheng.aiknowledgebase.service.KnowledgeService;
import com.yansheng.aiknowledgebase.service.RateLimitService;
import com.yansheng.aiknowledgebase.service.UrlImportService;
import com.yansheng.aiknowledgebase.service.impl.UrlImportServiceImpl;
import com.yansheng.aiknowledgebase.service.impl.UrlImportServiceImpl.DnsResolver;
import com.yansheng.aiknowledgebase.service.impl.UrlImportServiceImpl.FetchedPage;
import com.yansheng.aiknowledgebase.service.impl.UrlImportServiceImpl.PageFetcher;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.UrlImportResultVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * URL 导入服务离线单元测试（全量替身模拟 DNS 与 HTTP，零真实外网请求）。
 */
class UrlImportServiceTest {

    private static final Long USER_ID = 10L;
    private static final String USERNAME = "alice";
    private static final Long KNOWLEDGE_ID = 100L;

    private KnowledgeService knowledgeService;
    private KnowledgeMapper knowledgeMapper;
    private RateLimitService rateLimitService;
    private DnsResolver dnsResolver;
    private PageFetcher pageFetcher;
    private UrlImportServiceImpl service;

    @BeforeEach
    void setUp() throws Exception {
        UserContext.remove();
        knowledgeService = mock(KnowledgeService.class);
        knowledgeMapper = mock(KnowledgeMapper.class);
        rateLimitService = mock(RateLimitService.class);
        dnsResolver = mock(DnsResolver.class);
        pageFetcher = mock(PageFetcher.class);
        service = new UrlImportServiceImpl(
                knowledgeService, knowledgeMapper, rateLimitService, dnsResolver, pageFetcher);

        loginAs(USER_ID, USERNAME);
        when(knowledgeMapper.selectById(KNOWLEDGE_ID)).thenReturn(ownedKnowledge(KNOWLEDGE_ID, USER_ID, USERNAME));
        when(dnsResolver.resolve("docs.example.com"))
                .thenReturn(new InetAddress[]{InetAddress.getByAddress("docs.example.com", new byte[]{93, (byte) 184, (byte) 216, 34})});
    }

    @AfterEach
    void tearDown() {
        UserContext.remove();
    }

    private static void loginAs(Long id, String username) {
        UserEntity user = new UserEntity();
        user.setId(id);
        user.setUsername(username);
        UserContext.set(user);
    }

    private static KnowledgeEntity ownedKnowledge(Long id, Long userId, String author) {
        KnowledgeEntity entity = new KnowledgeEntity();
        entity.setId(id);
        entity.setUserId(userId);
        entity.setAuthor(author);
        entity.setTitle("Test Book");
        return entity;
    }

    private static UrlImportDTO dto(String url, String title) {
        UrlImportDTO dto = new UrlImportDTO();
        dto.setUrl(url);
        dto.setTitle(title);
        return dto;
    }

    private static byte[] ipv4(int a, int b, int c, int d) {
        return new byte[]{(byte) a, (byte) b, (byte) c, (byte) d};
    }

    private static byte[] ipv4MappedIpv6(int a, int b, int c, int d) {
        byte[] bytes = new byte[16];
        bytes[10] = (byte) 0xFF;
        bytes[11] = (byte) 0xFF;
        bytes[12] = (byte) a;
        bytes[13] = (byte) b;
        bytes[14] = (byte) c;
        bytes[15] = (byte) d;
        return bytes;
    }

    private static FetchedPage htmlPage(String html) {
        return new FetchedPage(200, "text/html; charset=utf-8", null,
                new ByteArrayInputStream(html.getBytes(StandardCharsets.UTF_8)));
    }

    // ==================== 1. 前置鉴权、归属隔离与限流 ====================

    @Test
    void prechecks_unauthenticatedRejectedBeforeDnsOrHttp() {
        UserContext.remove();
        assertThrows(BusinessException.class,
                () -> service.importUrl(KNOWLEDGE_ID, dto("https://docs.example.com/post", null)));

        loginAs(0L, USERNAME);
        assertThrows(BusinessException.class,
                () -> service.importUrl(KNOWLEDGE_ID, dto("https://docs.example.com/post", null)));

        loginAs(USER_ID, "   ");
        assertThrows(BusinessException.class,
                () -> service.importUrl(KNOWLEDGE_ID, dto("https://docs.example.com/post", null)));

        verifyNoInteractions(dnsResolver, pageFetcher, knowledgeService);
    }

    @Test
    void prechecks_notOwnerOrStaleJwtAuthorMismatchRejectedBeforeDnsOrHttp() {
        when(knowledgeMapper.selectById(999L)).thenReturn(null);
        assertThrows(BusinessException.class,
                () -> service.importUrl(999L, dto("https://docs.example.com/post", null)));

        when(knowledgeMapper.selectById(KNOWLEDGE_ID))
                .thenReturn(ownedKnowledge(KNOWLEDGE_ID, 99L, USERNAME));
        assertThrows(BusinessException.class,
                () -> service.importUrl(KNOWLEDGE_ID, dto("https://docs.example.com/post", null)));

        when(knowledgeMapper.selectById(KNOWLEDGE_ID))
                .thenReturn(ownedKnowledge(KNOWLEDGE_ID, USER_ID, "other-alice"));
        assertThrows(BusinessException.class,
                () -> service.importUrl(KNOWLEDGE_ID, dto("https://docs.example.com/post", null)));

        verifyNoInteractions(dnsResolver, pageFetcher, rateLimitService, knowledgeService);
    }

    @Test
    void prechecks_rateLimitExceededRejectedBeforeDnsOrHttp() {
        doThrow(new BusinessException("请求太频繁,请稍后再试"))
                .when(rateLimitService).check(USER_ID, "knowledge-import-url", 6);

        assertThrows(BusinessException.class,
                () -> service.importUrl(KNOWLEDGE_ID, dto("https://docs.example.com/post", null)));

        verify(rateLimitService).check(USER_ID, "knowledge-import-url", 6);
        verifyNoInteractions(dnsResolver, pageFetcher, knowledgeService);
    }

    // ==================== 2. SSRF 全矩阵 ====================

    @Test
    void ssrf_disallowedSchemesUserinfoAndPortsRejectedBeforeDns() {
        List<String> badUrls = List.of(
                "file:///etc/passwd",
                "ftp://docs.example.com/file.txt",
                "gopher://docs.example.com/1",
                "https://user:pass@docs.example.com/post",
                "http://@docs.example.com/post",
                "https://docs.example.com:8080/post",
                "http://docs.example.com:22/post",
                "http://docs.example.com:6379/post"
        );
        for (String badUrl : badUrls) {
            assertThrows(BusinessException.class,
                    () -> service.importUrl(KNOWLEDGE_ID, dto(badUrl, null)),
                    "Should reject URL: " + badUrl);
        }
        verifyNoInteractions(dnsResolver, pageFetcher, knowledgeService);
    }

    @Test
    void ssrf_blockedIpRangesIncludingIpv6UlaLinkLocalAndIpv4MappedRejected() throws Exception {
        Map<String, byte[]> blockedHosts = new HashMap<>();
        blockedHosts.put("127.0.0.1", ipv4(127, 0, 0, 1));
        blockedHosts.put("169.254.169.254", ipv4(169, 254, 169, 254));
        blockedHosts.put("10.0.0.1", ipv4(10, 0, 0, 1));
        blockedHosts.put("172.16.0.1", ipv4(172, 16, 0, 1));
        blockedHosts.put("192.168.1.1", ipv4(192, 168, 1, 1));
        blockedHosts.put("100.64.0.1", ipv4(100, 64, 0, 1));
        blockedHosts.put("0.0.0.0", ipv4(0, 0, 0, 0));
        blockedHosts.put("::1", new byte[]{0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1});
        blockedHosts.put("fc00::1", new byte[]{(byte) 0xfc, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1});
        blockedHosts.put("fe80::1", new byte[]{(byte) 0xfe, (byte) 0x80, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1});
        blockedHosts.put("::ffff:127.0.0.1", ipv4MappedIpv6(127, 0, 0, 1));
        blockedHosts.put("::ffff:169.254.169.254", ipv4MappedIpv6(169, 254, 169, 254));

        for (Map.Entry<String, byte[]> entry : blockedHosts.entrySet()) {
            String host = entry.getKey();
            InetAddress addr = InetAddress.getByAddress(host, entry.getValue());
            when(dnsResolver.resolve(host)).thenReturn(new InetAddress[]{addr});
            String urlHost = host.contains(":") ? "[" + host + "]" : host;
            assertThrows(BusinessException.class,
                    () -> service.importUrl(KNOWLEDGE_ID, dto("http://" + urlHost + "/latest", null)),
                    "Should reject blocked IP host: " + host);
        }

        // 双 A/AAAA 记录中只要有一个内网 IP 即拒绝
        when(dnsResolver.resolve("dual.example.com")).thenReturn(new InetAddress[]{
                InetAddress.getByAddress("dual.example.com", ipv4(93, 184, 216, 34)),
                InetAddress.getByAddress("dual.example.com", ipv4(10, 0, 0, 1))
        });
        assertThrows(BusinessException.class,
                () -> service.importUrl(KNOWLEDGE_ID, dto("https://dual.example.com/post", null)));

        // 纯 byte[16] IPv4-mapped IPv6 也直接被 isBlockedAddress 拦截
        assertTrue(UrlImportServiceImpl.isBlockedAddress(
                InetAddress.getByAddress("mapped-loopback", ipv4MappedIpv6(127, 0, 0, 1))));
        assertTrue(UrlImportServiceImpl.isBlockedAddress(
                InetAddress.getByAddress("mapped-metadata", ipv4MappedIpv6(169, 254, 169, 254))));

        verifyNoInteractions(pageFetcher, knowledgeService);
    }

    // ==================== 3. 重定向校验 ====================

    @Test
    void redirect_toMetadataOrInternalIpRejectedWithoutFetchingTarget() throws Exception {
        when(dnsResolver.resolve("169.254.169.254"))
                .thenReturn(new InetAddress[]{InetAddress.getByAddress("169.254.169.254", ipv4(169, 254, 169, 254))});
        when(pageFetcher.fetch(URI.create("https://docs.example.com/redir")))
                .thenReturn(new FetchedPage(302, null, "http://169.254.169.254/latest/meta-data/", InputStream.nullInputStream()));

        assertThrows(BusinessException.class,
                () -> service.importUrl(KNOWLEDGE_ID, dto("https://docs.example.com/redir", null)));

        verify(pageFetcher, times(1)).fetch(any());
        verify(pageFetcher, never()).fetch(URI.create("http://169.254.169.254/latest/meta-data/"));
        verifyNoInteractions(knowledgeService);
    }

    @Test
    void redirect_validPublicHopSucceedsAndExceedingMaxHopsRejected() throws Exception {
        when(dnsResolver.resolve("cdn.example.com"))
                .thenReturn(new InetAddress[]{InetAddress.getByAddress("cdn.example.com", ipv4(93, 184, 216, 35))});

        when(pageFetcher.fetch(URI.create("https://docs.example.com/start")))
                .thenReturn(new FetchedPage(302, null, "https://cdn.example.com/final", InputStream.nullInputStream()));
        when(pageFetcher.fetch(URI.create("https://cdn.example.com/final")))
                .thenReturn(htmlPage("<html><head><title>Redirected Guide</title></head>"
                        + "<body><article><p>This is a valid redirected technical article body.</p></article></body></html>"));

        UrlImportResultVO vo = service.importUrl(KNOWLEDGE_ID, dto("https://docs.example.com/start", null));
        assertEquals("Redirected Guide", vo.getTitle());
        assertEquals("https://cdn.example.com/final", vo.getSourceUrl());
        verify(knowledgeService).createNote(eq(KNOWLEDGE_ID), eq("Redirected Guide"), anyString(), eq("web-import"));

        // 超过 3 跳被拒
        when(pageFetcher.fetch(any())).thenAnswer(inv ->
                new FetchedPage(302, null, "https://docs.example.com/loop", InputStream.nullInputStream()));
        assertThrows(BusinessException.class,
                () -> service.importUrl(KNOWLEDGE_ID, dto("https://docs.example.com/loop", null)));
        verify(pageFetcher, times(4)).fetch(URI.create("https://docs.example.com/loop"));
    }

    // ==================== 4. 体积上限与 Content-Type 白名单 ====================

    @Test
    void fetch_oversizedBodyOver2MbRejected() throws Exception {
        byte[] overLimit = new byte[UrlImportServiceImpl.MAX_BODY_BYTES + 1];
        java.util.Arrays.fill(overLimit, (byte) 'a');
        when(pageFetcher.fetch(URI.create("https://docs.example.com/huge")))
                .thenReturn(new FetchedPage(200, "text/plain; charset=utf-8", null, new ByteArrayInputStream(overLimit)));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.importUrl(KNOWLEDGE_ID, dto("https://docs.example.com/huge", null)));
        assertTrue(ex.getMessage().contains("2MB"));
        verifyNoInteractions(knowledgeService);
    }

    @Test
    void fetch_disallowedContentTypesAndHttpErrorRejected() throws Exception {
        when(pageFetcher.fetch(URI.create("https://docs.example.com/doc.pdf")))
                .thenReturn(new FetchedPage(200, "application/pdf", null, new ByteArrayInputStream(new byte[]{1, 2, 3})));
        assertThrows(BusinessException.class,
                () -> service.importUrl(KNOWLEDGE_ID, dto("https://docs.example.com/doc.pdf", null)));

        when(pageFetcher.fetch(URI.create("https://docs.example.com/img.png")))
                .thenReturn(new FetchedPage(200, "image/png", null, new ByteArrayInputStream(new byte[]{1, 2, 3})));
        assertThrows(BusinessException.class,
                () -> service.importUrl(KNOWLEDGE_ID, dto("https://docs.example.com/img.png", null)));

        when(pageFetcher.fetch(URI.create("https://docs.example.com/missing")))
                .thenReturn(new FetchedPage(404, "text/html", null, InputStream.nullInputStream()));
        assertThrows(BusinessException.class,
                () -> service.importUrl(KNOWLEDGE_ID, dto("https://docs.example.com/missing", null)));

        verifyNoInteractions(knowledgeService);
    }

    // ==================== 5. HTML→Markdown 提取与 text/markdown 直通 ====================

    @Test
    void htmlExtraction_stripsNoiseTagsPreservesMarkdownAndCallsCreateNote() throws Exception {
        String html = """
                <!DOCTYPE html>
                <html>
                <head>
                  <title>Java Virtual Threads &amp; Concurrency</title>
                  <style>.nav { color: red; }</style>
                </head>
                <body>
                  <nav><a href="https://docs.example.com/home">Home Nav</a></nav>
                  <aside>Sidebar ads should disappear</aside>
                  <article>
                    <!-- secret comment -->
                    <h1>Virtual Threads Overview</h1>
                    <script>alert('xss');</script>
                    <p>Learn &lt;JDK 21&gt;&nbsp;&#39;Loom&#39; &#x4E2D;&#x6587; in <a href="https://docs.example.com/spec">the spec</a>.</p>
                    <h2>Code Example</h2>
                    <pre><code class="language-java">var t = Thread.ofVirtual().start(() -&gt; System.out.println("ok"));</code></pre>
                    <ul>
                      <li>Lightweight &amp; fast</li>
                      <li>Blocking friendly</li>
                    </ul>
                    <blockquote>Keep it simple.</blockquote>
                  </article>
                  <footer>Copyright 2026</footer>
                </body>
                </html>
                """;
        when(pageFetcher.fetch(URI.create("https://docs.example.com/loom")))
                .thenReturn(htmlPage(html));

        UrlImportResultVO vo = service.importUrl(KNOWLEDGE_ID, dto("https://docs.example.com/loom", null));

        assertEquals("Java Virtual Threads & Concurrency", vo.getTitle());
        assertEquals("https://docs.example.com/loom", vo.getSourceUrl());
        assertTrue(vo.getContentLength() > 0);
        assertNotNull(vo.getPreview());

        ArgumentCaptor<String> mdCaptor = ArgumentCaptor.forClass(String.class);
        verify(knowledgeService).createNote(eq(KNOWLEDGE_ID), eq("Java Virtual Threads & Concurrency"),
                mdCaptor.capture(), eq("web-import"));
        String md = mdCaptor.getValue();

        assertTrue(md.startsWith("> 原文链接：https://docs.example.com/loom\n\n"));
        assertTrue(md.contains("# Virtual Threads Overview"));
        assertTrue(md.contains("## Code Example"));
        assertTrue(md.contains("```java\nvar t = Thread.ofVirtual().start(() -> System.out.println(\"ok\"));\n```"));
        assertTrue(md.contains("- Lightweight & fast"));
        assertTrue(md.contains("> Keep it simple."));
        assertTrue(md.contains("[the spec](https://docs.example.com/spec)"));
        assertTrue(md.contains("<JDK 21> 'Loom' 中文"));
        assertFalse(md.contains("alert('xss')"));
        assertFalse(md.contains(".nav { color: red; }"));
        assertFalse(md.contains("Home Nav"));
        assertFalse(md.contains("Sidebar ads"));
        assertFalse(md.contains("Copyright 2026"));
        assertFalse(md.contains("secret comment"));
    }

    @Test
    void markdownDirectPassThroughAndCustomTitleOverride() throws Exception {
        String rawMd = "# Raw Heading\r\n\r\nSome direct markdown content here.\r\n\r\n\r\n- Item A";
        when(pageFetcher.fetch(URI.create("https://docs.example.com/readme.md")))
                .thenReturn(new FetchedPage(200, "text/markdown; charset=utf-8", null,
                        new ByteArrayInputStream(rawMd.getBytes(StandardCharsets.UTF_8))));

        UrlImportResultVO vo = service.importUrl(
                KNOWLEDGE_ID, dto("https://docs.example.com/readme.md", "自定义标题"));

        assertEquals("自定义标题", vo.getTitle());
        ArgumentCaptor<String> mdCaptor = ArgumentCaptor.forClass(String.class);
        verify(knowledgeService).createNote(eq(KNOWLEDGE_ID), eq("自定义标题"), mdCaptor.capture(), eq("web-import"));
        assertEquals("> 原文链接：https://docs.example.com/readme.md\n\n# Raw Heading\n\nSome direct markdown content here.\n\n- Item A",
                mdCaptor.getValue());
    }

    @Test
    void emptyExtractedContentRejected() throws Exception {
        when(pageFetcher.fetch(URI.create("https://docs.example.com/empty")))
                .thenReturn(htmlPage("<html><head><title>Empty</title></head><body><script>var x=1;</script><p>hi</p></body></html>"));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.importUrl(KNOWLEDGE_ID, dto("https://docs.example.com/empty", null)));
        assertEquals("未能从该网页提取到有效正文内容", ex.getMessage());
        verifyNoInteractions(knowledgeService);
    }

    // ==================== 6. Controller MockMvc 契约 ====================

    @Test
    void controller_standaloneMockMvcValidationAndSuccessContract() throws Exception {
        UrlImportService mockImportService = mock(UrlImportService.class);
        KnowledgeController controller = new KnowledgeController(knowledgeService);
        controller.setUrlImportService(mockImportService);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        // 空请求体被拦截
        mvc.perform(post("/api/knowledge/1/import-url")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500));

        // 非法 id 被拦截
        mvc.perform(post("/api/knowledge/0/import-url")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://docs.example.com/post\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500));

        // @Valid 空 URL 被拦截
        mvc.perform(post("/api/knowledge/1/import-url")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"   \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500));

        verifyNoInteractions(mockImportService);

        // 合法请求透传并返回 VO
        UrlImportResultVO result = new UrlImportResultVO();
        result.setTitle("Guide");
        result.setSourceUrl("https://docs.example.com/post");
        result.setContentLength(128);
        result.setPreview("Guide summary...");
        when(mockImportService.importUrl(eq(1L), any(UrlImportDTO.class))).thenReturn(result);

        mvc.perform(post("/api/knowledge/1/import-url")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://docs.example.com/post\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.title").value("Guide"))
                .andExpect(jsonPath("$.data.sourceUrl").value("https://docs.example.com/post"))
                .andExpect(jsonPath("$.data.contentLength").value(128))
                .andExpect(jsonPath("$.data.preview").value("Guide summary..."));
    }

    // ==================== 7. ReDoS O(n) 线性性能护栏与实体/截断边界 ====================

    @Test
    void htmlToMarkdown_redosMaliciousPayloadsCompleteInLinearTime() {
        String validBody = "<article><p>Valid technical article body content for testing.</p></article>";
        List<String> payloads = List.of(
                "<".repeat(300_000) + validBody,
                "<script>".repeat(60_000) + validBody,
                "<a ".repeat(120_000) + validBody,
                "<!--".repeat(80_000) + validBody,
                "<pre>".repeat(60_000) + "<h1>".repeat(60_000) + validBody
        );

        for (int i = 0; i < payloads.size(); i++) {
            String payload = payloads.get(i);
            long startNanos = System.nanoTime();
            UrlImportServiceImpl.HtmlExtraction extraction = assertTimeoutPreemptively(
                    Duration.ofSeconds(2),
                    () -> UrlImportServiceImpl.extractHtmlToMarkdown(payload),
                    "ReDoS payload #" + (i + 1) + " exceeded 2s");
            long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000;
            assertNotNull(extraction);
            assertTrue(elapsedMs < 2000, "Payload #" + (i + 1) + " took too long: " + elapsedMs + "ms");
        }
    }

    @Test
    void htmlToMarkdown_entitiesDecodedExactlyOnceWithoutDoubleUnescape() {
        String html = """
                <html>
                <head><title>Title &amp;lt;script&amp;gt;</title></head>
                <body>
                  <article>
                    <h1>&amp;lt;script&amp;gt;</h1>
                    <blockquote>&amp;lt;img src=x&amp;gt;</blockquote>
                    <p>Normal paragraph with enough content length here.</p>
                  </article>
                </body>
                </html>
                """;

        UrlImportServiceImpl.HtmlExtraction extraction = UrlImportServiceImpl.extractHtmlToMarkdown(html);
        assertEquals("Title &lt;script&gt;", extraction.title());
        assertTrue(extraction.markdown().contains("# &lt;script&gt;"));
        assertTrue(extraction.markdown().contains("> &lt;img src=x&gt;"));
        assertFalse(extraction.markdown().contains("# <script>"));
        assertFalse(extraction.markdown().contains("> <img"));
    }

    @Test
    void htmlToMarkdown_manyCodeBlocksAndNestedArticlesCompleteInLinearTime() {
        String manyPrePayload = "<pre>a</pre>".repeat(120_000);
        UrlImportServiceImpl.HtmlExtraction preResult = assertTimeoutPreemptively(
                Duration.ofSeconds(2),
                () -> UrlImportServiceImpl.extractHtmlToMarkdown(manyPrePayload),
                "120k <pre>a</pre> exceeded 2s");
        assertNotNull(preResult);
        assertTrue(preResult.markdown().contains("```\na\n```"));

        String nestedArticlePayload = "<article>".repeat(200_000) + "<p>valid body text</p></article>";
        UrlImportServiceImpl.HtmlExtraction articleResult = assertTimeoutPreemptively(
                Duration.ofSeconds(2),
                () -> UrlImportServiceImpl.extractHtmlToMarkdown(nestedArticlePayload),
                "200k nested <article> exceeded 2s");
        assertNotNull(articleResult);
        assertTrue(articleResult.markdown().contains("valid body text"));
    }

    @Test
    void contentLengthSafelyAndUtf16SurrogateSafeTruncation() {
        assertEquals(-1L, UrlImportServiceImpl.parseContentLengthSafely(null));
        assertEquals(-1L, UrlImportServiceImpl.parseContentLengthSafely(""));
        assertEquals(-1L, UrlImportServiceImpl.parseContentLengthSafely("not-a-number"));
        assertEquals(-1L, UrlImportServiceImpl.parseContentLengthSafely("-10"));
        assertEquals(1024L, UrlImportServiceImpl.parseContentLengthSafely(" 1024 "));

        String textWithEmoji = "abc\uD83D\uDE00xyz"; // emoji at indices 3..4
        assertEquals("", UrlImportServiceImpl.truncateUtf16Safe(textWithEmoji, 0));
        assertEquals("", UrlImportServiceImpl.truncateUtf16Safe(textWithEmoji, -1));
        assertEquals(textWithEmoji, UrlImportServiceImpl.truncateUtf16Safe(textWithEmoji, textWithEmoji.length() + 10));
        assertEquals("abc", UrlImportServiceImpl.truncateUtf16Safe(textWithEmoji, 4));
        assertEquals("abc\uD83D\uDE00", UrlImportServiceImpl.truncateUtf16Safe(textWithEmoji, 5));
        assertFalse(Character.isHighSurrogate(
                UrlImportServiceImpl.truncateUtf16Safe(textWithEmoji, 4).charAt(2)));
    }
}

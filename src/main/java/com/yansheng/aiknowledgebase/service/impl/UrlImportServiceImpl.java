package com.yansheng.aiknowledgebase.service.impl;

import com.yansheng.aiknowledgebase.dto.UrlImportDTO;
import com.yansheng.aiknowledgebase.entity.KnowledgeEntity;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.KnowledgeMapper;
import com.yansheng.aiknowledgebase.service.KnowledgeService;
import com.yansheng.aiknowledgebase.service.RateLimitService;
import com.yansheng.aiknowledgebase.service.UrlImportService;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.UrlImportResultVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 网页 URL 一键抓取转 Markdown 入库服务（纯 JDK 实现，零新增依赖）。
 * 纵深安全边界：前置鉴权与双重归属校验 -> 限流 -> 全量 SSRF + 端口 + 重定向重检 -> 2MB 流式硬上限 -> O(n) 线性 HTML→Markdown 提取。
 */
@Slf4j
@Service
public class UrlImportServiceImpl implements UrlImportService {

    public static final int MAX_BODY_BYTES = 2 * 1024 * 1024;
    public static final int MAX_REDIRECTS = 3;
    public static final int MAX_TITLE_LENGTH = 120;
    public static final int MAX_MARKDOWN_LENGTH = 60000;
    public static final int MIN_BODY_LENGTH = 10;
    public static final int PREVIEW_LENGTH = 240;
    public static final int RATE_LIMIT_PER_MINUTE = 6;
    public static final String IMPORT_SOURCE = "web-import";

    private static final int MAX_TAG_HEAD_LENGTH = 4096;

    private static final Set<String> ALLOWED_CONTENT_TYPES = Set.of(
            "text/html",
            "application/xhtml+xml",
            "text/plain",
            "text/markdown"
    );

    private static final Set<Integer> REDIRECT_STATUS_CODES = Set.of(301, 302, 303, 307, 308);

    private static final List<String> NOISE_TAGS = List.of(
            "script", "style", "noscript", "svg", "nav", "footer", "aside", "iframe"
    );

    private static final Set<String> BLOCK_BREAK_TAGS = Set.of(
            "p", "div", "section", "header", "tr", "table", "thead", "tbody",
            "dl", "dt", "dd", "figcaption", "figure"
    );

    private static final Pattern HTML_ENTITY_PATTERN = Pattern.compile(
            "&(#x[0-9a-fA-F]{1,8}|#\\d{1,7}|nbsp|amp|lt|gt|quot|apos);");
    private static final Pattern NEWLINE_COLLAPSE_PATTERN = Pattern.compile("\n{3,}");
    private static final Pattern WHITESPACE_COLLAPSE_PATTERN = Pattern.compile("\\s+");

    @FunctionalInterface
    public interface DnsResolver {
        InetAddress[] resolve(String host) throws UnknownHostException;
    }

    public record FetchedPage(int statusCode, String contentType, String locationHeader, InputStream bodyStream) {
    }

    @FunctionalInterface
    public interface PageFetcher {
        FetchedPage fetch(URI uri) throws IOException, InterruptedException;
    }

    private final KnowledgeService knowledgeService;
    private final KnowledgeMapper knowledgeMapper;
    private final RateLimitService rateLimitService;
    private final DnsResolver dnsResolver;
    private final PageFetcher pageFetcher;

    @Autowired
    public UrlImportServiceImpl(KnowledgeService knowledgeService,
                                KnowledgeMapper knowledgeMapper,
                                RateLimitService rateLimitService) {
        this(knowledgeService, knowledgeMapper, rateLimitService,
                InetAddress::getAllByName, new JdkPageFetcher());
    }

    public UrlImportServiceImpl(KnowledgeService knowledgeService,
                                KnowledgeMapper knowledgeMapper,
                                RateLimitService rateLimitService,
                                DnsResolver dnsResolver,
                                PageFetcher pageFetcher) {
        this.knowledgeService = knowledgeService;
        this.knowledgeMapper = knowledgeMapper;
        this.rateLimitService = rateLimitService;
        this.dnsResolver = dnsResolver;
        this.pageFetcher = pageFetcher;
    }

    @Override
    public UrlImportResultVO importUrl(Long knowledgeId, UrlImportDTO dto) {
        // 1. 前置鉴权、参数校验、双重归属隔离与限流（必须先于一切 DNS 解析与 HTTP 出站请求）
        UserEntity user = UserContext.get();
        Long userId = UserContext.getUserId();
        if (user == null || userId == null || userId <= 0
                || user.getUsername() == null || user.getUsername().isBlank()) {
            throw new BusinessException("权限不足");
        }
        if (knowledgeId == null || knowledgeId <= 0) {
            throw new BusinessException("知识库 ID 非法");
        }
        if (dto == null || dto.getUrl() == null || dto.getUrl().isBlank()) {
            throw new BusinessException("URL 不能为空");
        }
        String rawUrl = dto.getUrl().trim();
        if (rawUrl.length() > 2000) {
            throw new BusinessException("URL 长度不能超过 2000 个字符");
        }

        KnowledgeEntity knowledge = knowledgeMapper.selectById(knowledgeId);
        if (knowledge == null) {
            throw new BusinessException("不存在");
        }
        if (!userId.equals(knowledge.getUserId()) || !user.getUsername().equals(knowledge.getAuthor())) {
            throw new BusinessException("权限不足");
        }

        rateLimitService.check(userId, "knowledge-import-url", RATE_LIMIT_PER_MINUTE);

        // 2. 纵深 SSRF 校验 + 手动重定向循环（最多 3 跳，每跳重检完整规则）
        FetchOutcome outcome = fetchWithSafeRedirects(rawUrl);

        // 3. 文本 / Markdown 或 HTML 提取
        String rawText = new String(outcome.bodyBytes(), outcome.charset());
        String extractedTitle = null;
        String bodyMarkdown;
        if ("text/plain".equals(outcome.mimeType()) || "text/markdown".equals(outcome.mimeType())) {
            bodyMarkdown = normalizePlainText(rawText);
        } else {
            HtmlExtraction extraction = extractHtmlToMarkdown(rawText);
            extractedTitle = extraction.title();
            bodyMarkdown = extraction.markdown();
        }

        if (bodyMarkdown == null || bodyMarkdown.trim().length() < MIN_BODY_LENGTH) {
            throw new BusinessException("未能从该网页提取到有效正文内容");
        }
        String cleanBody = bodyMarkdown.trim();

        // 4. 确定标题与最终 Markdown 并入库
        String finalTitle = resolveFinalTitle(dto.getTitle(), extractedTitle, outcome.finalUri());
        String prefix = "> 原文链接：" + outcome.finalUri().toString() + "\n\n";
        String finalMarkdown = truncateUtf16Safe(prefix + cleanBody, MAX_MARKDOWN_LENGTH);

        knowledgeService.createNote(knowledgeId, finalTitle, finalMarkdown, IMPORT_SOURCE);

        UrlImportResultVO vo = new UrlImportResultVO();
        vo.setTitle(finalTitle);
        vo.setSourceUrl(outcome.finalUri().toString());
        vo.setContentLength(finalMarkdown.length());
        vo.setPreview(buildPreview(cleanBody));
        return vo;
    }

    private FetchOutcome fetchWithSafeRedirects(String initialUrl) {
        String currentUrl = initialUrl;
        for (int hop = 0; ; hop++) {
            URI validatedUri = validateAndResolveUri(currentUrl);
            FetchedPage page;
            try {
                page = pageFetcher.fetch(validatedUri);
            } catch (BusinessException e) {
                throw e;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new BusinessException("网页抓取被中断");
            } catch (IOException e) {
                log.warn("网页抓取 IO 异常: url={}, error={}", validatedUri, e.getMessage());
                throw new BusinessException("网页抓取失败，请检查目标地址是否可访问");
            } catch (RuntimeException e) {
                log.warn("网页抓取异常: url={}, error={}", validatedUri, e.getMessage());
                throw new BusinessException("网页抓取失败");
            }

            if (page == null) {
                throw new BusinessException("网页抓取返回空响应");
            }

            int status = page.statusCode();
            if (REDIRECT_STATUS_CODES.contains(status)) {
                closeQuietly(page.bodyStream());
                if (hop >= MAX_REDIRECTS) {
                    throw new BusinessException("网页重定向次数过多");
                }
                String location = page.locationHeader();
                if (location == null || location.isBlank()) {
                    throw new BusinessException("网页重定向目标无效");
                }
                URI nextUri;
                try {
                    nextUri = validatedUri.resolve(location.trim());
                } catch (IllegalArgumentException e) {
                    throw new BusinessException("网页重定向目标无效");
                }
                currentUrl = nextUri.toString();
                continue;
            }

            if (status < 200 || status >= 300) {
                closeQuietly(page.bodyStream());
                throw new BusinessException("网页抓取失败，HTTP 状态码: " + status);
            }

            String contentType = page.contentType();
            if (contentType == null || contentType.isBlank()) {
                closeQuietly(page.bodyStream());
                throw new BusinessException("不支持的网页内容类型");
            }
            String mimeType = contentType.split(";")[0].trim().toLowerCase(Locale.ROOT);
            if (!ALLOWED_CONTENT_TYPES.contains(mimeType)) {
                closeQuietly(page.bodyStream());
                throw new BusinessException("不支持的网页内容类型: " + mimeType);
            }

            byte[] bodyBytes = readBodyWithLimit(page.bodyStream());
            Charset charset = resolveCharset(contentType, bodyBytes, mimeType);
            return new FetchOutcome(validatedUri, mimeType, charset, bodyBytes);
        }
    }

    private byte[] readBodyWithLimit(InputStream bodyStream) {
        if (bodyStream == null) {
            return new byte[0];
        }
        try (InputStream in = bodyStream) {
            byte[] buffer = new byte[8192];
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            int total = 0;
            int n;
            while ((n = in.read(buffer)) != -1) {
                total += n;
                if (total > MAX_BODY_BYTES) {
                    throw new BusinessException("网页体积过大（超过 2MB）");
                }
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        } catch (BusinessException e) {
            throw e;
        } catch (IOException e) {
            throw new BusinessException("读取网页内容失败");
        }
    }

    private Charset resolveCharset(String contentType, byte[] bodyBytes, String mimeType) {
        String headerCharset = extractCharsetParam(contentType);
        if (headerCharset != null) {
            try {
                return Charset.forName(headerCharset);
            } catch (Exception ignored) {
                // fallback below
            }
        }
        if ("text/html".equals(mimeType) || "application/xhtml+xml".equals(mimeType)) {
            int headLen = Math.min(bodyBytes.length, 4096);
            String headAscii = new String(bodyBytes, 0, headLen, StandardCharsets.ISO_8859_1);
            String metaCharset = findMetaCharsetLinear(headAscii);
            if (metaCharset != null) {
                try {
                    return Charset.forName(metaCharset);
                } catch (Exception ignored) {
                    // fallback to UTF-8
                }
            }
        }
        return StandardCharsets.UTF_8;
    }

    private static String extractCharsetParam(String input) {
        if (input == null) {
            return null;
        }
        String lower = toAsciiLower(input);
        int idx = lower.indexOf("charset");
        while (idx >= 0) {
            int eq = skipWhitespace(lower, idx + 7);
            if (eq < lower.length() && lower.charAt(eq) == '=') {
                int valStart = skipWhitespace(lower, eq + 1);
                if (valStart < lower.length()) {
                    char quote = input.charAt(valStart);
                    if (quote == '"' || quote == '\'') {
                        int end = input.indexOf(quote, valStart + 1);
                        if (end > valStart + 1) {
                            return input.substring(valStart + 1, end).trim();
                        }
                    } else {
                        int end = valStart;
                        while (end < input.length()) {
                            char c = input.charAt(end);
                            if (c == ';' || c == '"' || c == '\'' || Character.isWhitespace(c)) {
                                break;
                            }
                            end++;
                        }
                        if (end > valStart) {
                            return input.substring(valStart, end).trim();
                        }
                    }
                }
            }
            idx = lower.indexOf("charset", idx + 7);
        }
        return null;
    }

    private static String findMetaCharsetLinear(String headAscii) {
        String lower = toAsciiLower(headAscii);
        int pos = 0;
        int n = headAscii.length();
        while (pos < n) {
            int lt = lower.indexOf("<meta", pos);
            if (lt < 0) {
                return null;
            }
            if (lt + 5 < n && !isTagNameBoundary(lower.charAt(lt + 5))) {
                pos = lt + 5;
                continue;
            }
            int tagEnd = findTagEnd(headAscii, lt + 5);
            if (tagEnd < 0) {
                pos = lt + 5;
                continue;
            }
            String metaTag = headAscii.substring(lt, tagEnd + 1);
            String cs = extractAttributeLinear(metaTag, toAsciiLower(metaTag), "charset");
            if (cs != null && !cs.isBlank()) {
                return cs.trim();
            }
            String contentAttr = extractAttributeLinear(metaTag, toAsciiLower(metaTag), "content");
            if (contentAttr != null) {
                String extracted = extractCharsetParam(contentAttr);
                if (extracted != null && !extracted.isBlank()) {
                    return extracted;
                }
            }
            pos = tagEnd + 1;
        }
        return null;
    }

    URI validateAndResolveUri(String rawUrl) {
        URI uri;
        try {
            uri = URI.create(rawUrl);
        } catch (IllegalArgumentException e) {
            throw new BusinessException("URL 格式不正确");
        }

        String scheme = uri.getScheme();
        if (scheme == null || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))) {
            throw new BusinessException("仅支持 HTTP/HTTPS 协议");
        }
        if (uri.getRawUserInfo() != null || uri.getUserInfo() != null
                || (uri.getRawAuthority() != null && uri.getRawAuthority().contains("@"))) {
            throw new BusinessException("URL 不允许包含用户信息");
        }

        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new BusinessException("URL 缺少有效主机名");
        }
        if (host.startsWith("[") && host.endsWith("]") && host.length() > 2) {
            host = host.substring(1, host.length() - 1);
        }
        if (host.contains("%") || host.chars().anyMatch(Character::isWhitespace)) {
            throw new BusinessException("URL 主机名非法");
        }

        int port = uri.getPort();
        if (port != -1 && port != 80 && port != 443) {
            throw new BusinessException("不允许访问该端口");
        }

        InetAddress[] addresses;
        try {
            addresses = dnsResolver.resolve(host);
        } catch (UnknownHostException e) {
            throw new BusinessException("域名解析失败");
        }
        if (addresses == null || addresses.length == 0) {
            throw new BusinessException("域名解析失败");
        }
        for (InetAddress address : addresses) {
            if (address == null || isBlockedAddress(address)) {
                throw new BusinessException("出于安全限制，不允许访问内网或受限地址");
            }
        }
        return uri;
    }

    public static boolean isBlockedAddress(InetAddress address) {
        if (address.isAnyLocalAddress()
                || address.isLoopbackAddress()
                || address.isLinkLocalAddress()
                || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return true;
        }
        byte[] bytes = address.getAddress();
        if (bytes.length == 4) {
            return isBlockedIpv4Bytes(bytes);
        }
        if (bytes.length == 16) {
            boolean zeroPrefix10 = true;
            for (int i = 0; i < 10; i++) {
                if (bytes[i] != 0) {
                    zeroPrefix10 = false;
                    break;
                }
            }
            if (zeroPrefix10 && bytes[10] == (byte) 0xFF && bytes[11] == (byte) 0xFF) {
                byte[] ipv4 = new byte[]{bytes[12], bytes[13], bytes[14], bytes[15]};
                return isBlockedIpv4Bytes(ipv4);
            }
            if (zeroPrefix10 && bytes[10] == 0 && bytes[11] == 0) {
                byte[] ipv4 = new byte[]{bytes[12], bytes[13], bytes[14], bytes[15]};
                return isBlockedIpv4Bytes(ipv4);
            }
            if ((bytes[0] & 0xFE) == 0xFC) {
                return true;
            }
            if ((bytes[0] & 0xFF) == 0xFE && (bytes[1] & 0xC0) == 0x80) {
                return true;
            }
            if ((bytes[0] & 0xFF) == 0xFF) {
                return true;
            }
        }
        return false;
    }

    private static boolean isBlockedIpv4Bytes(byte[] b) {
        int b0 = b[0] & 0xFF;
        int b1 = b[1] & 0xFF;
        if (b0 == 0) return true;
        if (b0 == 10) return true;
        if (b0 == 100 && b1 >= 64 && b1 <= 127) return true;
        if (b0 == 127) return true;
        if (b0 == 169 && b1 == 254) return true;
        if (b0 == 172 && b1 >= 16 && b1 <= 31) return true;
        if (b0 == 192 && b1 == 168) return true;
        if (b0 >= 224) return true;
        return false;
    }

    private static String normalizePlainText(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.replace("\r\n", "\n").replace("\r", "\n").replace('\u00A0', ' ');
        String[] lines = text.split("\n", -1);
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) sb.append('\n');
            sb.append(lines[i].stripTrailing());
        }
        return NEWLINE_COLLAPSE_PATTERN.matcher(sb.toString()).replaceAll("\n\n").trim();
    }

    public static HtmlExtraction extractHtmlToMarkdown(String rawHtml) {
        if (rawHtml == null || rawHtml.isBlank()) {
            return new HtmlExtraction(null, "");
        }
        String html = rawHtml.replace("\u0000", "").replace("\r\n", "\n").replace("\r", "\n");
        String htmlLower = toAsciiLower(html);

        // 在选择作用域前提取 <title> 与首个 <h1>（只解码一次实体）
        String titleTag = extractFirstPairedTagTextLinear(html, htmlLower, "title");
        String h1Tag = extractFirstPairedTagTextLinear(html, htmlLower, "h1");

        String scoped = selectMainScope(html, htmlLower);
        scoped = stripCommentsLinear(scoped);
        scoped = stripNoiseTagsLinear(scoped);

        // 提取 <pre> 代码块并替换为占位符（代码块内独立单次解码，后续正文不再二次解码）
        List<String> codeBlocks = new ArrayList<>();
        String work = extractPreBlocksLinear(scoped, codeBlocks);

        // 正文各块级/行内元素转换：此处均不提前解码实体，留给文末全局单次 decodeHtmlEntities
        work = convertHeadingsLinear(work);
        work = convertInlineCodeLinear(work);
        work = convertLinksLinear(work);
        work = convertBlockquotesLinear(work);
        work = convertSimpleTagsAndStripRestLinear(work);

        // 正文全局单次 HTML 实体解码 + 空白规范化
        work = decodeHtmlEntities(work);
        work = normalizePlainText(work);

        // 还原代码块占位符（单遍 O(n) 线性扫描）
        work = restoreCodeBlocksLinear(work, codeBlocks);
        work = NEWLINE_COLLAPSE_PATTERN.matcher(work).replaceAll("\n\n").trim();

        String resolvedTitle = (titleTag != null && !titleTag.isBlank()) ? titleTag : h1Tag;
        return new HtmlExtraction(resolvedTitle, work);
    }

    private static String restoreCodeBlocksLinear(String work, List<String> codeBlocks) {
        if (codeBlocks.isEmpty()) {
            return work;
        }
        final String prefix = "\u0000CODE_BLOCK_";
        int n = work.length();
        StringBuilder out = new StringBuilder(n);
        int pos = 0;
        while (pos < n) {
            int marker = work.indexOf(prefix, pos);
            if (marker < 0) {
                out.append(work, pos, n);
                break;
            }
            out.append(work, pos, marker);
            int numStart = marker + prefix.length();
            int numEnd = numStart;
            while (numEnd < n && work.charAt(numEnd) >= '0' && work.charAt(numEnd) <= '9') {
                numEnd++;
            }
            if (numEnd > numStart && numEnd < n && work.charAt(numEnd) == '\u0000') {
                try {
                    int idx = Integer.parseInt(work, numStart, numEnd, 10);
                    if (idx >= 0 && idx < codeBlocks.size()) {
                        out.append(codeBlocks.get(idx));
                        pos = numEnd + 1;
                        continue;
                    }
                } catch (NumberFormatException ignored) {
                    // fall through
                }
            }
            out.append(prefix);
            pos = numStart;
        }
        return out.toString();
    }

    // ==================== 严格 O(n) 线性 HTML 扫描工具 ====================

    /** 仅转换 ASCII A-Z -> a-z，保证与原串 char 下标 1:1 严格对齐 */
    static String toAsciiLower(String s) {
        int n = s.length();
        char[] chars = new char[n];
        for (int i = 0; i < n; i++) {
            char c = s.charAt(i);
            chars[i] = (c >= 'A' && c <= 'Z') ? (char) (c + 32) : c;
        }
        return new String(chars);
    }

    private static boolean isTagNameBoundary(char c) {
        return c == '>' || c == '/' || Character.isWhitespace(c);
    }

    /** 从 openStart（标签名之后）向后寻找 '>'，遇到 '<' 或超过 MAX_TAG_HEAD_LENGTH 返回 -1 */
    private static int findTagEnd(String s, int openStart) {
        int limit = Math.min(s.length(), openStart + MAX_TAG_HEAD_LENGTH);
        for (int i = openStart; i < limit; i++) {
            char c = s.charAt(i);
            if (c == '>') {
                return i;
            }
            if (c == '<') {
                return -1;
            }
        }
        return -1;
    }

    /** 寻找闭合标签 </tagName ...> 的结束位置，返回 [closeStart, closeEnd] 或 null */
    private static int[] findClosingTag(String lower, String tagName, int fromIndex) {
        String prefix = "</" + tagName;
        int n = lower.length();
        int searchFrom = fromIndex;
        while (searchFrom < n) {
            int idx = lower.indexOf(prefix, searchFrom);
            if (idx < 0) {
                return null;
            }
            int after = idx + prefix.length();
            if (after < n && (lower.charAt(after) == '>' || Character.isWhitespace(lower.charAt(after)))) {
                int end = skipWhitespace(lower, after);
                if (end < n && lower.charAt(end) == '>') {
                    return new int[]{idx, end};
                }
            }
            searchFrom = after;
        }
        return null;
    }

    private static int skipWhitespace(String s, int pos) {
        int n = s.length();
        while (pos < n && Character.isWhitespace(s.charAt(pos))) {
            pos++;
        }
        return pos;
    }

    private static String stripCommentsLinear(String html) {
        int n = html.length();
        int first = html.indexOf("<!--");
        if (first < 0) {
            return html;
        }
        StringBuilder out = new StringBuilder(n);
        int pos = 0;
        while (pos < n) {
            int start = html.indexOf("<!--", pos);
            if (start < 0) {
                out.append(html, pos, n);
                break;
            }
            out.append(html, pos, start);
            int end = html.indexOf("-->", start + 4);
            if (end < 0) {
                // 未闭合注释截断至末尾并终止，避免重复扫描尾部
                break;
            }
            pos = end + 3;
        }
        return out.toString();
    }

    private static String stripNoiseTagsLinear(String html) {
        int n = html.length();
        String lower = toAsciiLower(html);
        Set<String> unclosedTags = new HashSet<>();
        StringBuilder out = new StringBuilder(n);
        int pos = 0;
        while (pos < n) {
            int lt = html.indexOf('<', pos);
            if (lt < 0) {
                out.append(html, pos, n);
                break;
            }
            out.append(html, pos, lt);
            String matchedTag = matchTagAt(lower, lt, NOISE_TAGS);
            if (matchedTag == null) {
                out.append('<');
                pos = lt + 1;
                continue;
            }
            int afterName = lt + 1 + matchedTag.length();
            int tagEnd = findTagEnd(html, afterName);
            if (tagEnd < 0) {
                out.append('<');
                pos = lt + 1;
                continue;
            }
            if (tagEnd > lt + 1 && html.charAt(tagEnd - 1) == '/') {
                pos = tagEnd + 1;
                continue;
            }
            if (unclosedTags.contains(matchedTag)) {
                pos = tagEnd + 1;
                continue;
            }
            int[] closing = findClosingTag(lower, matchedTag, tagEnd + 1);
            if (closing == null) {
                unclosedTags.add(matchedTag);
                pos = tagEnd + 1;
            } else {
                pos = closing[1] + 1;
            }
        }
        return out.toString();
    }

    private static String matchTagAt(String lower, int lt, List<String> candidates) {
        int n = lower.length();
        int nameStart = lt + 1;
        if (nameStart >= n) {
            return null;
        }
        for (String tag : candidates) {
            int end = nameStart + tag.length();
            if (end <= n && lower.startsWith(tag, nameStart)) {
                if (end == n || isTagNameBoundary(lower.charAt(end))) {
                    return tag;
                }
            }
        }
        return null;
    }

    private static String selectMainScope(String html, String lower) {
        String article = extractTagBlockLinear(html, lower, "article");
        if (article != null && hasMeaningfulText(article)) {
            return article;
        }
        String main = extractTagBlockLinear(html, lower, "main");
        if (main != null && hasMeaningfulText(main)) {
            return main;
        }
        String body = extractTagBlockLinear(html, lower, "body");
        if (body != null && hasMeaningfulText(body)) {
            return body;
        }
        return html;
    }

    private static String extractTagBlockLinear(String html, String lower, String tagName) {
        int n = html.length();
        String openPrefix = "<" + tagName;
        int pos = 0;
        int contentStart = -1;
        while (pos < n) {
            int lt = lower.indexOf(openPrefix, pos);
            if (lt < 0) {
                return null;
            }
            int afterName = lt + openPrefix.length();
            if (afterName < n && isTagNameBoundary(lower.charAt(afterName))) {
                int tagEnd = findTagEnd(html, afterName);
                if (tagEnd >= 0) {
                    if (html.charAt(tagEnd - 1) == '/') {
                        pos = tagEnd + 1;
                        continue;
                    }
                    contentStart = tagEnd + 1;
                    break;
                }
            }
            pos = afterName;
        }
        if (contentStart < 0) {
            return null;
        }

        int depth = 1;
        int cursor = contentStart;
        String closePrefix = "</" + tagName;
        int nextOpen = lower.indexOf(openPrefix, cursor);
        int nextClose = lower.indexOf(closePrefix, cursor);
        while (cursor < n) {
            if (nextOpen >= 0 && nextOpen < cursor) {
                nextOpen = lower.indexOf(openPrefix, cursor);
            }
            if (nextClose >= 0 && nextClose < cursor) {
                nextClose = lower.indexOf(closePrefix, cursor);
            }
            if (nextClose < 0) {
                return html.substring(contentStart);
            }
            if (nextOpen >= 0 && nextOpen < nextClose) {
                int after = nextOpen + openPrefix.length();
                if (after < n && isTagNameBoundary(lower.charAt(after))) {
                    int tagEnd = findTagEnd(html, after);
                    if (tagEnd >= 0 && html.charAt(tagEnd - 1) != '/') {
                        depth++;
                        cursor = tagEnd + 1;
                        continue;
                    }
                }
                cursor = after;
            } else {
                int after = nextClose + closePrefix.length();
                if (after < n) {
                    int wsEnd = skipWhitespace(lower, after);
                    if (wsEnd < n && lower.charAt(wsEnd) == '>') {
                        depth--;
                        if (depth == 0) {
                            return html.substring(contentStart, nextClose);
                        }
                        cursor = wsEnd + 1;
                        continue;
                    }
                }
                cursor = after;
            }
        }
        return html.substring(contentStart);
    }

    private static boolean hasMeaningfulText(String htmlFragment) {
        String noComments = stripCommentsLinear(htmlFragment);
        String noNoise = stripNoiseTagsLinear(noComments);
        String stripped = stripAllTagsLinear(noNoise, " ").trim();
        return stripped.length() >= MIN_BODY_LENGTH;
    }

    private static String extractFirstPairedTagTextLinear(String html, String lower, String tagName) {
        int n = html.length();
        String openPrefix = "<" + tagName;
        int pos = 0;
        while (pos < n) {
            int lt = lower.indexOf(openPrefix, pos);
            if (lt < 0) {
                return null;
            }
            int afterName = lt + openPrefix.length();
            if (afterName < n && isTagNameBoundary(lower.charAt(afterName))) {
                int tagEnd = findTagEnd(html, afterName);
                if (tagEnd >= 0 && html.charAt(tagEnd - 1) != '/') {
                    int[] closing = findClosingTag(lower, tagName, tagEnd + 1);
                    if (closing == null) {
                        return null;
                    }
                    String inner = html.substring(tagEnd + 1, closing[0]);
                    String text = collapseInlineWhitespace(decodeHtmlEntities(stripAllTagsLinear(inner, " ")));
                    return text.isEmpty() ? null : text;
                }
            }
            pos = afterName;
        }
        return null;
    }

    private static String extractPreBlocksLinear(String html, List<String> codeBlocks) {
        int n = html.length();
        String lower = toAsciiLower(html);
        StringBuilder out = new StringBuilder(n);
        boolean unclosedPre = false;
        int pos = 0;
        while (pos < n) {
            int lt = lower.indexOf("<pre", pos);
            if (lt < 0) {
                out.append(html, pos, n);
                break;
            }
            out.append(html, pos, lt);
            int afterName = lt + 4;
            if (afterName >= n || !isTagNameBoundary(lower.charAt(afterName))) {
                out.append("<pre");
                pos = afterName;
                continue;
            }
            int tagEnd = findTagEnd(html, afterName);
            if (tagEnd < 0 || html.charAt(tagEnd - 1) == '/') {
                out.append("<pre");
                pos = afterName;
                continue;
            }
            if (unclosedPre) {
                pos = tagEnd + 1;
                continue;
            }
            int[] closing = findClosingTag(lower, "pre", tagEnd + 1);
            if (closing == null) {
                unclosedPre = true;
                pos = tagEnd + 1;
                continue;
            }
            String rawPre = html.substring(tagEnd + 1, closing[0]);
            String lang = extractCodeLanguageLinear(rawPre);
            String codeText = replaceBrTagsLinear(rawPre);
            codeText = stripAllTagsLinear(codeText, "");
            codeText = decodeHtmlEntities(codeText).replace('\u00A0', ' ');
            codeText = trimBlankEdges(codeText);
            String fenced = "\n\n```" + lang + "\n" + codeText + "\n```\n\n";
            String placeholder = "\u0000CODE_BLOCK_" + codeBlocks.size() + "\u0000";
            codeBlocks.add(fenced);
            out.append(placeholder);
            pos = closing[1] + 1;
        }
        return out.toString();
    }

    private static String extractCodeLanguageLinear(String rawPre) {
        String lower = toAsciiLower(rawPre);
        int lt = lower.indexOf("<code");
        while (lt >= 0) {
            int after = lt + 5;
            if (after < lower.length() && isTagNameBoundary(lower.charAt(after))) {
                int tagEnd = findTagEnd(rawPre, after);
                if (tagEnd >= 0) {
                    String tag = rawPre.substring(lt, tagEnd + 1);
                    String cls = extractAttributeLinear(tag, toAsciiLower(tag), "class");
                    if (cls != null) {
                        int idx = cls.indexOf("language-");
                        if (idx >= 0) {
                            int start = idx + 9;
                            int end = start;
                            while (end < cls.length()) {
                                char c = cls.charAt(end);
                                if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                                        || (c >= '0' && c <= '9') || c == '_' || c == '+' || c == '-') {
                                    end++;
                                } else {
                                    break;
                                }
                            }
                            if (end > start) {
                                return cls.substring(start, end);
                            }
                        }
                    }
                    return "";
                }
            }
            lt = lower.indexOf("<code", after);
        }
        return "";
    }

    private static String convertHeadingsLinear(String html) {
        int n = html.length();
        String lower = toAsciiLower(html);
        StringBuilder out = new StringBuilder(n);
        int unclosedMask = 0;
        int pos = 0;
        while (pos < n) {
            int lt = html.indexOf('<', pos);
            if (lt < 0) {
                out.append(html, pos, n);
                break;
            }
            out.append(html, pos, lt);
            if (lt + 3 < n && lower.charAt(lt + 1) == 'h') {
                char digit = lower.charAt(lt + 2);
                if (digit >= '1' && digit <= '6' && isTagNameBoundary(lower.charAt(lt + 3))) {
                    int tagEnd = findTagEnd(html, lt + 3);
                    if (tagEnd >= 0 && html.charAt(tagEnd - 1) != '/') {
                        int level = digit - '0';
                        int bit = 1 << level;
                        if ((unclosedMask & bit) != 0) {
                            pos = tagEnd + 1;
                            continue;
                        }
                        String tag = "h" + level;
                        int[] closing = findClosingTag(lower, tag, tagEnd + 1);
                        if (closing == null) {
                            unclosedMask |= bit;
                            pos = tagEnd + 1;
                            continue;
                        }
                        String inner = html.substring(tagEnd + 1, closing[0]);
                        String headingText = collapseInlineWhitespace(stripAllTagsLinear(inner, " "));
                        if (!headingText.isEmpty()) {
                            out.append("\n\n").append("#".repeat(level)).append(' ').append(headingText).append("\n\n");
                        }
                        pos = closing[1] + 1;
                        continue;
                    }
                }
            }
            out.append('<');
            pos = lt + 1;
        }
        return out.toString();
    }

    private static String convertInlineCodeLinear(String html) {
        int n = html.length();
        String lower = toAsciiLower(html);
        StringBuilder out = new StringBuilder(n);
        boolean unclosed = false;
        int pos = 0;
        while (pos < n) {
            int lt = lower.indexOf("<code", pos);
            if (lt < 0) {
                out.append(html, pos, n);
                break;
            }
            out.append(html, pos, lt);
            int after = lt + 5;
            if (after >= n || !isTagNameBoundary(lower.charAt(after))) {
                out.append(html, lt, after);
                pos = after;
                continue;
            }
            int tagEnd = findTagEnd(html, after);
            if (tagEnd < 0 || html.charAt(tagEnd - 1) == '/') {
                out.append(html, lt, after);
                pos = after;
                continue;
            }
            if (unclosed) {
                pos = tagEnd + 1;
                continue;
            }
            int[] closing = findClosingTag(lower, "code", tagEnd + 1);
            if (closing == null) {
                unclosed = true;
                pos = tagEnd + 1;
                continue;
            }
            String inner = html.substring(tagEnd + 1, closing[0]);
            String code = collapseInlineWhitespace(stripAllTagsLinear(inner, ""));
            if (!code.isEmpty()) {
                out.append('`').append(code).append('`');
            }
            pos = closing[1] + 1;
        }
        return out.toString();
    }

    private static String convertLinksLinear(String html) {
        int n = html.length();
        String lower = toAsciiLower(html);
        StringBuilder out = new StringBuilder(n);
        boolean unclosed = false;
        int pos = 0;
        while (pos < n) {
            int lt = lower.indexOf("<a", pos);
            if (lt < 0) {
                out.append(html, pos, n);
                break;
            }
            out.append(html, pos, lt);
            int after = lt + 2;
            if (after >= n || !isTagNameBoundary(lower.charAt(after))) {
                out.append(html, lt, after);
                pos = after;
                continue;
            }
            int tagEnd = findTagEnd(html, after);
            if (tagEnd < 0 || html.charAt(tagEnd - 1) == '/') {
                out.append(html, lt, after);
                pos = after;
                continue;
            }
            if (unclosed) {
                pos = tagEnd + 1;
                continue;
            }
            int[] closing = findClosingTag(lower, "a", tagEnd + 1);
            if (closing == null) {
                unclosed = true;
                pos = tagEnd + 1;
                continue;
            }
            String openTag = html.substring(lt, tagEnd + 1);
            String href = extractAttributeLinear(openTag, lower.substring(lt, tagEnd + 1), "href");
            String inner = html.substring(tagEnd + 1, closing[0]);
            String text = collapseInlineWhitespace(stripAllTagsLinear(inner, ""));
            if (href != null) {
                String trimmedHref = href.trim();
                if (trimmedHref.regionMatches(true, 0, "http://", 0, 7)
                        || trimmedHref.regionMatches(true, 0, "https://", 0, 8)) {
                    if (text.isEmpty()) {
                        out.append(trimmedHref);
                    } else {
                        out.append('[').append(text).append("](").append(trimmedHref).append(')');
                    }
                    pos = closing[1] + 1;
                    continue;
                }
            }
            out.append(text);
            pos = closing[1] + 1;
        }
        return out.toString();
    }

    private static String convertBlockquotesLinear(String html) {
        int n = html.length();
        String lower = toAsciiLower(html);
        StringBuilder out = new StringBuilder(n);
        boolean unclosed = false;
        int pos = 0;
        while (pos < n) {
            int lt = lower.indexOf("<blockquote", pos);
            if (lt < 0) {
                out.append(html, pos, n);
                break;
            }
            out.append(html, pos, lt);
            int after = lt + 11;
            if (after >= n || !isTagNameBoundary(lower.charAt(after))) {
                out.append(html, lt, after);
                pos = after;
                continue;
            }
            int tagEnd = findTagEnd(html, after);
            if (tagEnd < 0 || html.charAt(tagEnd - 1) == '/') {
                out.append(html, lt, after);
                pos = after;
                continue;
            }
            if (unclosed) {
                pos = tagEnd + 1;
                continue;
            }
            int[] closing = findClosingTag(lower, "blockquote", tagEnd + 1);
            if (closing == null) {
                unclosed = true;
                pos = tagEnd + 1;
                continue;
            }
            String inner = html.substring(tagEnd + 1, closing[0]);
            inner = normalizePlainText(convertSimpleTagsAndStripRestLinear(inner));
            if (!inner.isEmpty()) {
                String[] lines = inner.split("\n");
                out.append("\n\n");
                for (String line : lines) {
                    String trimmed = line.trim();
                    if (!trimmed.isEmpty()) {
                        out.append("> ").append(trimmed).append('\n');
                    }
                }
                out.append('\n');
            }
            pos = closing[1] + 1;
        }
        return out.toString();
    }

    private static String convertSimpleTagsAndStripRestLinear(String input) {
        int n = input.length();
        StringBuilder out = new StringBuilder(n);
        int tagStart = -1;
        for (int i = 0; i < n; i++) {
            char c = input.charAt(i);
            if (tagStart < 0) {
                if (c == '<') {
                    tagStart = i;
                } else {
                    out.append(c);
                }
            } else {
                if (c == '<') {
                    out.append(input, tagStart, i);
                    tagStart = i;
                } else if (c == '>') {
                    String tagBody = input.substring(tagStart + 1, i).trim();
                    String replacement = mapSimpleTagReplacement(tagBody);
                    out.append(replacement);
                    tagStart = -1;
                }
            }
        }
        if (tagStart >= 0) {
            out.append(input, tagStart, n);
        }
        return out.toString();
    }

    private static String mapSimpleTagReplacement(String tagBody) {
        if (tagBody.isEmpty()) {
            return "";
        }
        boolean closing = tagBody.charAt(0) == '/';
        int nameStart = closing ? 1 : 0;
        while (nameStart < tagBody.length() && Character.isWhitespace(tagBody.charAt(nameStart))) {
            nameStart++;
        }
        int nameEnd = nameStart;
        while (nameEnd < tagBody.length()) {
            char c = tagBody.charAt(nameEnd);
            if (c == '/' || Character.isWhitespace(c)) {
                break;
            }
            nameEnd++;
        }
        if (nameEnd <= nameStart) {
            return "";
        }
        String name = toAsciiLower(tagBody.substring(nameStart, nameEnd));
        if (!closing && "li".equals(name)) {
            return "\n- ";
        }
        if (closing && "li".equals(name)) {
            return "\n";
        }
        if (closing && ("ul".equals(name) || "ol".equals(name))) {
            return "\n\n";
        }
        if (!closing && "br".equals(name)) {
            return "\n";
        }
        if (!closing && "hr".equals(name)) {
            return "\n\n---\n\n";
        }
        if (BLOCK_BREAK_TAGS.contains(name)) {
            return "\n";
        }
        return "";
    }

    private static String replaceBrTagsLinear(String input) {
        int n = input.length();
        StringBuilder out = new StringBuilder(n);
        int tagStart = -1;
        for (int i = 0; i < n; i++) {
            char c = input.charAt(i);
            if (tagStart < 0) {
                if (c == '<') {
                    tagStart = i;
                } else {
                    out.append(c);
                }
            } else {
                if (c == '<') {
                    out.append(input, tagStart, i);
                    tagStart = i;
                } else if (c == '>') {
                    String tagBody = input.substring(tagStart + 1, i).trim();
                    String lower = toAsciiLower(tagBody);
                    if ("br".equals(lower) || lower.startsWith("br/") || lower.startsWith("br ")) {
                        out.append('\n');
                    } else {
                        out.append(input, tagStart, i + 1);
                    }
                    tagStart = -1;
                }
            }
        }
        if (tagStart >= 0) {
            out.append(input, tagStart, n);
        }
        return out.toString();
    }

    static String stripAllTagsLinear(String input, String tagReplacement) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        int n = input.length();
        StringBuilder out = new StringBuilder(n);
        int tagStart = -1;
        for (int i = 0; i < n; i++) {
            char c = input.charAt(i);
            if (tagStart < 0) {
                if (c == '<') {
                    tagStart = i;
                } else {
                    out.append(c);
                }
            } else {
                if (c == '<') {
                    out.append(input, tagStart, i);
                    tagStart = i;
                } else if (c == '>') {
                    out.append(tagReplacement);
                    tagStart = -1;
                }
            }
        }
        if (tagStart >= 0) {
            out.append(input, tagStart, n);
        }
        return out.toString();
    }

    private static String extractAttributeLinear(String tag, String lowerTag, String attrName) {
        int n = tag.length();
        int pos = 0;
        while (pos < n) {
            int idx = lowerTag.indexOf(attrName, pos);
            if (idx < 0) {
                return null;
            }
            if (idx == 0 || !Character.isWhitespace(lowerTag.charAt(idx - 1))) {
                pos = idx + attrName.length();
                continue;
            }
            int eq = skipWhitespace(lowerTag, idx + attrName.length());
            if (eq >= n || lowerTag.charAt(eq) != '=') {
                pos = idx + attrName.length();
                continue;
            }
            int valStart = skipWhitespace(tag, eq + 1);
            if (valStart >= n) {
                return null;
            }
            char quote = tag.charAt(valStart);
            if (quote == '"' || quote == '\'') {
                int valEnd = tag.indexOf(quote, valStart + 1);
                if (valEnd >= 0) {
                    return tag.substring(valStart + 1, valEnd);
                }
                return null;
            }
            int valEnd = valStart;
            while (valEnd < n) {
                char c = tag.charAt(valEnd);
                if (c == '>' || c == '/' || Character.isWhitespace(c)) {
                    break;
                }
                valEnd++;
            }
            return tag.substring(valStart, valEnd);
        }
        return null;
    }

    static String decodeHtmlEntities(String input) {
        if (input == null || input.indexOf('&') < 0) {
            return input == null ? "" : input;
        }
        Matcher m = HTML_ENTITY_PATTERN.matcher(input);
        StringBuilder sb = new StringBuilder(input.length());
        while (m.find()) {
            String entity = m.group(1);
            String replacement = switch (entity) {
                case "nbsp" -> " ";
                case "amp" -> "&";
                case "lt" -> "<";
                case "gt" -> ">";
                case "quot" -> "\"";
                case "apos" -> "'";
                default -> decodeNumericEntity(entity);
            };
            m.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static String decodeNumericEntity(String entity) {
        try {
            int codePoint;
            if (entity.startsWith("#x") || entity.startsWith("#X")) {
                codePoint = Integer.parseInt(entity.substring(2), 16);
            } else if (entity.startsWith("#")) {
                codePoint = Integer.parseInt(entity.substring(1), 10);
            } else {
                return "&" + entity + ";";
            }
            if (codePoint > 0 && Character.isValidCodePoint(codePoint)) {
                return new String(Character.toChars(codePoint));
            }
        } catch (NumberFormatException ignored) {
            // keep original
        }
        return "&" + entity + ";";
    }

    private static String collapseInlineWhitespace(String s) {
        if (s == null) return "";
        return WHITESPACE_COLLAPSE_PATTERN.matcher(s.replace('\u00A0', ' ')).replaceAll(" ").trim();
    }

    private static String trimBlankEdges(String s) {
        String[] lines = s.split("\n", -1);
        int start = 0;
        int end = lines.length - 1;
        while (start <= end && lines[start].isBlank()) start++;
        while (end >= start && lines[end].isBlank()) end--;
        if (start > end) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = start; i <= end; i++) {
            if (i > start) sb.append('\n');
            sb.append(lines[i].stripTrailing());
        }
        return sb.toString();
    }

    public static String truncateUtf16Safe(String s, int maxChars) {
        if (s == null) {
            return null;
        }
        if (maxChars <= 0) {
            return "";
        }
        if (s.length() <= maxChars) {
            return s;
        }
        int end = maxChars;
        if (Character.isHighSurrogate(s.charAt(end - 1))) {
            end--;
        }
        return s.substring(0, end);
    }

    private static String resolveFinalTitle(String userTitle, String extractedTitle, URI finalUri) {
        String candidate;
        if (userTitle != null && !userTitle.isBlank()) {
            candidate = userTitle;
        } else if (extractedTitle != null && !extractedTitle.isBlank()) {
            candidate = extractedTitle;
        } else {
            candidate = extractTitleFromUri(finalUri);
        }
        String sanitized = collapseInlineWhitespace(
                stripAllTagsLinear(stripNoiseTagsLinear(candidate), ""));
        if (sanitized.isEmpty()) {
            sanitized = finalUri.getHost() != null ? finalUri.getHost() : "网页笔记";
        }
        if (sanitized.length() > MAX_TITLE_LENGTH) {
            sanitized = truncateUtf16Safe(sanitized, MAX_TITLE_LENGTH).trim();
        }
        return sanitized;
    }

    private static String extractTitleFromUri(URI uri) {
        String path = uri.getPath();
        if (path != null && !path.isBlank() && !"/".equals(path)) {
            String[] segments = path.split("/");
            for (int i = segments.length - 1; i >= 0; i--) {
                if (!segments[i].isBlank()) {
                    try {
                        String decoded = URLDecoder.decode(segments[i], StandardCharsets.UTF_8);
                        if (!decoded.isBlank()) {
                            return decoded;
                        }
                    } catch (IllegalArgumentException ignored) {
                        return segments[i];
                    }
                }
            }
        }
        return uri.getHost() != null ? uri.getHost() : "网页笔记";
    }

    private static String buildPreview(String cleanBody) {
        String normalized = WHITESPACE_COLLAPSE_PATTERN.matcher(cleanBody).replaceAll(" ").trim();
        if (normalized.length() <= PREVIEW_LENGTH) {
            return normalized;
        }
        return truncateUtf16Safe(normalized, PREVIEW_LENGTH) + "...";
    }

    public static long parseContentLengthSafely(String headerValue) {
        if (headerValue == null || headerValue.isBlank()) {
            return -1L;
        }
        try {
            long parsed = Long.parseLong(headerValue.trim());
            return parsed >= 0 ? parsed : -1L;
        } catch (NumberFormatException ignored) {
            return -1L;
        }
    }

    private static void closeQuietly(InputStream stream) {
        if (stream != null) {
            try {
                stream.close();
            } catch (IOException ignored) {
                // ignore
            }
        }
    }

    private record FetchOutcome(URI finalUri, String mimeType, Charset charset, byte[] bodyBytes) {
    }

    public record HtmlExtraction(String title, String markdown) {
    }

    private static final class JdkPageFetcher implements PageFetcher {
        private final HttpClient httpClient = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(5))
                .build();

        @Override
        public FetchedPage fetch(URI uri) throws IOException, InterruptedException {
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(10))
                    .header("User-Agent", "Ai-Knowledge-Base/1.0 (+url-import)")
                    .header("Accept", "text/html,application/xhtml+xml,text/plain,text/markdown;q=0.9,*/*;q=0.1")
                    .GET()
                    .build();
            HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
            InputStream body = response.body();
            try {
                Optional<String> contentLengthHeader = response.headers().firstValue("Content-Length");
                long contentLength = parseContentLengthSafely(contentLengthHeader.orElse(null));
                if (contentLength > MAX_BODY_BYTES) {
                    closeQuietly(body);
                    throw new BusinessException("网页体积过大（超过 2MB）");
                }
                String contentType = response.headers().firstValue("Content-Type").orElse(null);
                String location = response.headers().firstValue("Location").orElse(null);
                return new FetchedPage(response.statusCode(), contentType, location, body);
            } catch (RuntimeException e) {
                closeQuietly(body);
                throw e;
            }
        }
    }
}

package com.yansheng.aiknowledgebase;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.yansheng.aiknowledgebase.common.RedisKey;
import com.yansheng.aiknowledgebase.dto.KnowledgeAddDTO;
import com.yansheng.aiknowledgebase.dto.KnowledgeUpdateDTO;
import com.yansheng.aiknowledgebase.entity.ChunkEntity;
import com.yansheng.aiknowledgebase.entity.FileEntity;
import com.yansheng.aiknowledgebase.entity.KnowledgeEntity;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.ChunkMapper;
import com.yansheng.aiknowledgebase.mapper.FileMapper;
import com.yansheng.aiknowledgebase.mapper.KnowledgeMapper;
import com.yansheng.aiknowledgebase.service.DocumentService;
import com.yansheng.aiknowledgebase.service.VectorStoreService;
import com.yansheng.aiknowledgebase.service.impl.KnowledgeServiceImpl;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.KnowledgeDetailVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

/**
 * 防脏数据回归:addKnowledge 空标题/空内容必须拒绝(防 F1 类"POST /knowledge {action:list}"写空数据)。
 * createNote:校验 + 归属 + 同步索引(写优先)。
 */
class KnowledgeAddValidationTest {

    private KnowledgeMapper knowledgeMapper;
    private FileMapper fileMapper;
    private DocumentService documentService;
    private ChunkMapper chunkMapper;
    private RedisTemplate<String, Object> redisTemplate;
    private KnowledgeServiceImpl knowledgeService;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        knowledgeMapper = mock(KnowledgeMapper.class);
        fileMapper = mock(FileMapper.class);
        documentService = mock(DocumentService.class);
        chunkMapper = mock(ChunkMapper.class);
        redisTemplate = mock(RedisTemplate.class);
        knowledgeService = new KnowledgeServiceImpl(
                knowledgeMapper,
                fileMapper,
                chunkMapper,
                mock(VectorStoreService.class),
                documentService,
                redisTemplate);
    }

    @AfterEach
    void tearDown() {
        UserContext.remove();
    }

    @Test
    void emptyTitleShouldBeRejected() {
        KnowledgeAddDTO dto = new KnowledgeAddDTO();
        dto.setTitle("  ");
        dto.setContent("内容");
        assertThrows(BusinessException.class, () -> knowledgeService.addKnowledge(dto));
        verify(knowledgeMapper, never()).insert(any());
    }

    @Test
    void emptyContentShouldBeRejected() {
        KnowledgeAddDTO dto = new KnowledgeAddDTO();
        dto.setTitle("标题");
        dto.setContent(null);
        assertThrows(BusinessException.class, () -> knowledgeService.addKnowledge(dto));
        verify(knowledgeMapper, never()).insert(any());
    }

    @Test
    void nullDtoShouldBeRejected() {
        assertThrows(BusinessException.class, () -> knowledgeService.addKnowledge(null));
        verify(knowledgeMapper, never()).insert(any());
    }

    @Test
    void scriptTagsInTitleStrippedOnCreate() {
        // XSS 纵深防御:标题是纯文本展示位,入库前剥离 HTML 标签
        UserEntity user = new UserEntity();
        user.setId(1L);
        user.setUsername("xss-test");
        UserContext.set(user);

        KnowledgeAddDTO dto = new KnowledgeAddDTO();
        dto.setTitle("XSS<script>alert(1)</script>标题");
        dto.setContent("内容");
        knowledgeService.addKnowledge(dto);

        org.mockito.ArgumentCaptor<KnowledgeEntity> captor =
                org.mockito.ArgumentCaptor.forClass(KnowledgeEntity.class);
        verify(knowledgeMapper).insert(captor.capture());
        org.junit.jupiter.api.Assertions.assertEquals("XSS标题", captor.getValue().getTitle());
    }

    @Test
    void titleOfOnlyTagsRejectedAfterStrip() {
        KnowledgeAddDTO dto = new KnowledgeAddDTO();
        dto.setTitle("<img src=x onerror=alert(1)>");
        dto.setContent("内容");
        assertThrows(BusinessException.class, () -> knowledgeService.addKnowledge(dto));
        verify(knowledgeMapper, never()).insert(any());
    }

    @Test
    void noteEmptyTitleOrContentShouldBeRejected() {
        assertThrows(BusinessException.class, () -> knowledgeService.createNote(1L, " ", "内容", null));
        assertThrows(BusinessException.class, () -> knowledgeService.createNote(1L, "标题", null, null));
        verify(documentService, never()).indexPlainText(any(), any());
    }

    @Test
    void noteShouldCheckOwnershipAndIndexContent() {
        UserEntity user = new UserEntity();
        user.setId(1L);
        user.setUsername("tester");
        UserContext.set(user);

        KnowledgeEntity knowledge = new KnowledgeEntity();
        knowledge.setId(10L);
        knowledge.setUserId(1L);
        when(knowledgeMapper.selectById(10L)).thenReturn(knowledge);

        // Model the generated key and one updated row, as the real mapper does.
        doAnswer(invocation -> {
            invocation.<FileEntity>getArgument(0).setId(100L);
            return null;
        }).when(fileMapper).saveFile(any());
        when(fileMapper.updateStatus(100L, "SUCCESS", null)).thenReturn(1);

        knowledgeService.createNote(10L, "我的笔记", "这是一篇关于 RAG 的笔记内容,记录我的学习心得。", null);

        // 归属校验通过 + 同步索引(写优先:写完立刻可检索)
        verify(fileMapper).saveFile(any());
        verify(documentService).indexPlainText(eq(100L), eq("这是一篇关于 RAG 的笔记内容,记录我的学习心得。"));
        verify(fileMapper).updateStatus(100L, "SUCCESS", null);

        // 越权:别人建笔记必须拒绝
        UserEntity other = new UserEntity();
        other.setId(2L);
        other.setUsername("hacker");
        UserContext.set(other);
        assertThrows(BusinessException.class, () -> knowledgeService.createNote(10L, "hack", "x", null));
    }

    @Test
    void exportShouldContainNoteContentAsBlockquote() {
        UserEntity user = new UserEntity();
        user.setId(1L);
        user.setUsername("tester");
        UserContext.set(user);

        KnowledgeEntity knowledge = new KnowledgeEntity();
        knowledge.setId(10L);
        knowledge.setUserId(1L);
        knowledge.setTitle("我的知识");
        knowledge.setAuthor("tester");
        when(knowledgeMapper.selectByUserId(1L)).thenReturn(List.of(knowledge));

        // 一条 AI 来源笔记(SUCCESS,带切片)+ 一条普通 md 上传文件(不应导出正文,只有清单行)
        FileEntity note = new FileEntity();
        note.setId(100L);
        note.setFileName("AI 总结笔记");
        note.setFileType("text/markdown;source=ai-chat");
        note.setStatus("SUCCESS");
        FileEntity uploadedMd = new FileEntity();
        uploadedMd.setId(101L);
        uploadedMd.setFileName("讲义.md");
        uploadedMd.setFileType("text/markdown");
        uploadedMd.setStatus("SUCCESS");
        when(fileMapper.selectFileByKnowledgeId(10L)).thenReturn(List.of(note, uploadedMd));

        ChunkEntity c1 = new ChunkEntity();
        c1.setChunkIndex(0);
        c1.setContent("第一段:RAG 的召回阶段。");
        ChunkEntity c2 = new ChunkEntity();
        c2.setChunkIndex(1);
        c2.setContent("第二段:重排与生成。");
        when(chunkMapper.selectByFileId(100L)).thenReturn(List.of(c2, c1)); // 乱序给,验证按 chunkIndex 拼
        when(chunkMapper.selectByFileId(101L)).thenReturn(null);

        String md = knowledgeService.exportMarkdown();

        // 笔记正文以引用块形式出现在导出中,且切片按序拼接
        assertTrue(md.contains("> 第一段:RAG 的召回阶段。"), "笔记第一段应以引用块导出");
        assertTrue(md.contains("> 第二段:重排与生成。"), "笔记第二段应以引用块导出");
        assertTrue(md.indexOf("第一段") < md.indexOf("第二段"), "切片应按 chunkIndex 顺序拼接");
        // 普通上传的 md 文件:只有清单行,不拼正文(无 chunk)
        assertTrue(md.contains("讲义.md [SUCCESS]"), "上传文件应保留清单行");
    }

    @Test
    void updateShouldRejectNullDtoOrBlankFields() {
        assertThrows(BusinessException.class, () -> knowledgeService.updateKnowledge(10L, null));

        KnowledgeUpdateDTO blankTitle = new KnowledgeUpdateDTO();
        blankTitle.setTitle("   ");
        blankTitle.setContent("正文");
        assertThrows(BusinessException.class, () -> knowledgeService.updateKnowledge(10L, blankTitle));

        KnowledgeUpdateDTO blankContent = new KnowledgeUpdateDTO();
        blankContent.setTitle("标题");
        blankContent.setContent("  ");
        assertThrows(BusinessException.class, () -> knowledgeService.updateKnowledge(10L, blankContent));

        verify(knowledgeMapper, never()).update(any());
    }

    @Test
    void updateShouldRejectTitleOfOnlyHtmlTagsAfterStrip() {
        UserEntity user = new UserEntity();
        user.setId(1L);
        user.setUsername("tester");
        UserContext.set(user);

        KnowledgeEntity owned = new KnowledgeEntity();
        owned.setId(10L);
        owned.setUserId(1L);
        owned.setAuthor("tester");
        when(knowledgeMapper.selectById(10L)).thenReturn(owned);

        KnowledgeUpdateDTO scriptOnly = new KnowledgeUpdateDTO();
        scriptOnly.setTitle("<script>alert(1)</script>");
        scriptOnly.setContent("正文");
        BusinessException ex1 = assertThrows(BusinessException.class,
                () -> knowledgeService.updateKnowledge(10L, scriptOnly));
        assertEquals("标题不能为空", ex1.getMessage());

        KnowledgeUpdateDTO tagsOnly = new KnowledgeUpdateDTO();
        tagsOnly.setTitle("<b></b>");
        tagsOnly.setContent("正文");
        BusinessException ex2 = assertThrows(BusinessException.class,
                () -> knowledgeService.updateKnowledge(10L, tagsOnly));
        assertEquals("标题不能为空", ex2.getMessage());

        verify(knowledgeMapper, never()).update(any());
    }

    @Test
    void updateShouldStripHtmlTagsAndPersistSanitizedTitle() {
        UserEntity user = new UserEntity();
        user.setId(1L);
        user.setUsername("tester");
        UserContext.set(user);

        KnowledgeEntity owned = new KnowledgeEntity();
        owned.setId(10L);
        owned.setUserId(1L);
        owned.setAuthor("tester");
        when(knowledgeMapper.selectById(10L)).thenReturn(owned);
        when(knowledgeMapper.update(any())).thenReturn(1);

        KnowledgeUpdateDTO dto = new KnowledgeUpdateDTO();
        dto.setTitle("<b>Clean</b><script>x</script>Title");
        dto.setContent("body");
        dto.setCategory("cat");

        knowledgeService.updateKnowledge(10L, dto);

        ArgumentCaptor<KnowledgeEntity> captor = ArgumentCaptor.forClass(KnowledgeEntity.class);
        verify(knowledgeMapper).update(captor.capture());
        assertEquals("CleanTitle", captor.getValue().getTitle());
        assertEquals("body", captor.getValue().getContent());
        verify(redisTemplate).delete(RedisKey.knowledge(10L));
    }

    @Test
    void updateShouldRejectMissingUserContext() {
        UserContext.remove();

        KnowledgeEntity existing = new KnowledgeEntity();
        existing.setId(10L);
        existing.setUserId(1L);
        existing.setAuthor("tester");
        when(knowledgeMapper.selectById(10L)).thenReturn(existing);

        KnowledgeUpdateDTO dto = new KnowledgeUpdateDTO();
        dto.setTitle("Valid Title");
        dto.setContent("Valid Content");

        BusinessException ex = assertThrows(BusinessException.class,
                () -> knowledgeService.updateKnowledge(10L, dto));
        assertEquals("权限不足", ex.getMessage());
        verify(knowledgeMapper, never()).update(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void detailReadShouldIncludeCategoryInReturnedAndCachedVo() throws Exception {
        UserEntity user = new UserEntity();
        user.setId(1L);
        user.setUsername("tester");
        UserContext.set(user);

        ValueOperations<String, Object> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(RedisKey.knowledge(10L))).thenReturn(null);
        when(valueOps.setIfAbsent(eq("lock:" + RedisKey.knowledge(10L)), anyString(), anyLong(), any(TimeUnit.class)))
                .thenReturn(true);

        KnowledgeEntity entity = new KnowledgeEntity();
        entity.setId(10L);
        entity.setUserId(1L);
        entity.setTitle("Java Note");
        entity.setContent("Java Content");
        entity.setCategory("Java");
        entity.setAuthor("tester");
        when(knowledgeMapper.selectById(10L)).thenReturn(entity);

        KnowledgeDetailVO vo = knowledgeService.getKnowledgeById(10L);
        assertEquals("Java", vo.getCategory());

        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        JsonNode json = mapper.valueToTree(vo);
        assertTrue(json.has("category") && "Java".equals(json.get("category").asText()),
                "detail JSON must include category=Java");

        ArgumentCaptor<Object> cachedCaptor = ArgumentCaptor.forClass(Object.class);
        verify(valueOps).set(eq(RedisKey.knowledge(10L)), cachedCaptor.capture(), anyLong(), any(TimeUnit.class));
        assertTrue(cachedCaptor.getValue() instanceof KnowledgeDetailVO);
        assertEquals("Java", ((KnowledgeDetailVO) cachedCaptor.getValue()).getCategory());
        JsonNode cachedJson = mapper.valueToTree(cachedCaptor.getValue());
        assertTrue(cachedJson.has("category") && "Java".equals(cachedJson.get("category").asText()),
                "cached KnowledgeDetailVO JSON must include category=Java");
    }

    @Test
    @SuppressWarnings("unchecked")
    void detailReadRedisDegradedShouldPreserveCategoryAndFeedUpdateWithoutWiping() throws Exception {
        UserEntity user = new UserEntity();
        user.setId(1L);
        user.setUsername("tester");
        UserContext.set(user);

        ValueOperations<String, Object> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(RedisKey.knowledge(10L))).thenReturn(null);
        when(valueOps.setIfAbsent(eq("lock:" + RedisKey.knowledge(10L)), anyString(), anyLong(), any(TimeUnit.class)))
                .thenThrow(new RuntimeException("redis down"));

        KnowledgeEntity entity = new KnowledgeEntity();
        entity.setId(10L);
        entity.setUserId(1L);
        entity.setTitle("Backend Note");
        entity.setContent("Backend Content");
        entity.setCategory("Backend");
        entity.setAuthor("tester");
        when(knowledgeMapper.selectById(10L)).thenReturn(entity);
        when(knowledgeMapper.update(any())).thenReturn(1);

        KnowledgeDetailVO degradedVo = knowledgeService.getKnowledgeById(10L);
        assertEquals("Backend", degradedVo.getCategory());

        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        JsonNode json = mapper.valueToTree(degradedVo);
        assertTrue(json.has("category") && "Backend".equals(json.get("category").asText()),
                "degraded detail JSON must include category=Backend");

        KnowledgeUpdateDTO dto = new KnowledgeUpdateDTO();
        dto.setTitle("Updated Title");
        dto.setContent("Updated Content");
        String roundTrippedCategory = json.has("category") && !json.get("category").isNull()
                ? json.get("category").asText()
                : null;
        dto.setCategory(roundTrippedCategory);

        knowledgeService.updateKnowledge(10L, dto);

        ArgumentCaptor<KnowledgeEntity> updatedCaptor = ArgumentCaptor.forClass(KnowledgeEntity.class);
        verify(knowledgeMapper).update(updatedCaptor.capture());
        assertEquals("Backend", updatedCaptor.getValue().getCategory());
    }

    @Test
    @SuppressWarnings("unchecked")
    void detailReadShouldPreserveNullCategoryWhenUnset() throws Exception {
        UserEntity user = new UserEntity();
        user.setId(1L);
        user.setUsername("tester");
        UserContext.set(user);

        ValueOperations<String, Object> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(RedisKey.knowledge(10L))).thenReturn(null);
        when(valueOps.setIfAbsent(eq("lock:" + RedisKey.knowledge(10L)), anyString(), anyLong(), any(TimeUnit.class)))
                .thenReturn(true);

        KnowledgeEntity entity = new KnowledgeEntity();
        entity.setId(10L);
        entity.setUserId(1L);
        entity.setTitle("Uncategorized Note");
        entity.setContent("Some Content");
        entity.setCategory(null);
        entity.setAuthor("tester");
        when(knowledgeMapper.selectById(10L)).thenReturn(entity);

        KnowledgeDetailVO nullCatVo = knowledgeService.getKnowledgeById(10L);
        assertNull(nullCatVo.getCategory());

        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        JsonNode json = mapper.valueToTree(nullCatVo);
        assertTrue(json.get("category") == null || json.get("category").isNull(),
                "unset category must serialize as null or be absent");
    }
}

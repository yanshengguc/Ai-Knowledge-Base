package com.yansheng.aiknowledgebase;

import com.yansheng.aiknowledgebase.common.RedisKey;
import com.yansheng.aiknowledgebase.dto.KnowledgeUpdateDTO;
import com.yansheng.aiknowledgebase.entity.FileEntity;
import com.yansheng.aiknowledgebase.entity.KnowledgeEntity;
import com.yansheng.aiknowledgebase.entity.OutlineChunkRefEntity;
import com.yansheng.aiknowledgebase.entity.OutlineNodeEntity;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.ChunkMapper;
import com.yansheng.aiknowledgebase.mapper.FileMapper;
import com.yansheng.aiknowledgebase.mapper.KnowledgeMapper;
import com.yansheng.aiknowledgebase.mapper.OutlineMapper;
import com.yansheng.aiknowledgebase.service.DocumentService;
import com.yansheng.aiknowledgebase.service.OssService;
import com.yansheng.aiknowledgebase.service.RetrievalService;
import com.yansheng.aiknowledgebase.service.VectorStoreService;
import com.yansheng.aiknowledgebase.service.impl.FileServiceImpl;
import com.yansheng.aiknowledgebase.service.impl.KnowledgeServiceImpl;
import com.yansheng.aiknowledgebase.service.impl.OutlineIndexServiceImpl;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.FileContentVO;
import com.yansheng.aiknowledgebase.vo.FileVO;
import com.yansheng.aiknowledgebase.vo.KnowledgeDetailVO;
import com.yansheng.aiknowledgebase.vo.OutlineNodeDetailVO;
import com.yansheng.aiknowledgebase.vo.OutlineTreeVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Same-username, different-userId cross-user isolation tests (stale JWT regression).
 * Verifies that a stale JWT (id=10L, username="alice") cannot access resources
 * owned by a newly registered user with the same username (id=11L, username="alice").
 */
class OwnershipUserIdIsolationTest {

    private static final Long STALE_ALICE_ID = 10L;
    private static final Long NEW_ALICE_ID = 11L;
    private static final Long KNOWLEDGE_ID = 100L;
    private static final Long FILE_ID = 200L;
    private static final Long NODE_ID = 300L;
    private static final String USERNAME = "alice";

    private KnowledgeMapper knowledgeMapper;
    private FileMapper fileMapper;
    private ChunkMapper chunkMapper;
    private OutlineMapper outlineMapper;
    private OssService ossService;
    private RedisTemplate<String, Object> redisTemplate;
    private ValueOperations<String, Object> valueOperations;

    private KnowledgeServiceImpl knowledgeService;
    private FileServiceImpl fileService;
    private OutlineIndexServiceImpl outlineIndexService;

    private UserEntity staleAlice;
    private UserEntity newAlice;
    private KnowledgeEntity knowledge;
    private FileEntity file;
    private OutlineNodeEntity outlineNode;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        UserContext.remove();
        knowledgeMapper = mock(KnowledgeMapper.class);
        fileMapper = mock(FileMapper.class);
        chunkMapper = mock(ChunkMapper.class);
        outlineMapper = mock(OutlineMapper.class);
        ossService = mock(OssService.class);
        redisTemplate = mock(RedisTemplate.class);
        valueOperations = mock(ValueOperations.class);

        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(anyString(), anyString(), anyLong(), any(TimeUnit.class)))
                .thenReturn(true);

        knowledgeService = new KnowledgeServiceImpl(
                knowledgeMapper,
                fileMapper,
                chunkMapper,
                mock(VectorStoreService.class),
                mock(DocumentService.class),
                redisTemplate);
        fileService = new FileServiceImpl(
                mock(DocumentService.class),
                ossService,
                knowledgeMapper,
                fileMapper,
                chunkMapper,
                Runnable::run,
                mock(RetrievalService.class),
                mock(VectorStoreService.class));
        outlineIndexService = new OutlineIndexServiceImpl(
                outlineMapper,
                chunkMapper,
                fileMapper,
                knowledgeMapper,
                ossService,
                mock(PlatformTransactionManager.class));

        staleAlice = new UserEntity();
        staleAlice.setId(STALE_ALICE_ID);
        staleAlice.setUsername(USERNAME);

        newAlice = new UserEntity();
        newAlice.setId(NEW_ALICE_ID);
        newAlice.setUsername(USERNAME);

        knowledge = new KnowledgeEntity();
        knowledge.setId(KNOWLEDGE_ID);
        knowledge.setUserId(NEW_ALICE_ID);
        knowledge.setAuthor(USERNAME);
        knowledge.setTitle("Alice Guide");
        knowledge.setCategory("Docs");
        knowledge.setContent("Private content");

        file = new FileEntity();
        file.setId(FILE_ID);
        file.setKnowledgeId(KNOWLEDGE_ID);
        file.setUserId(NEW_ALICE_ID);
        file.setFileName("guide.md");
        file.setStatus("SUCCESS");
        file.setFileUrl("memory://guide.md");

        outlineNode = new OutlineNodeEntity();
        outlineNode.setId(NODE_ID);
        outlineNode.setFileId(FILE_ID);
        outlineNode.setNodeIndex(0);
        outlineNode.setLevel(1);
        outlineNode.setTitle("Intro");
        outlineNode.setHeadingPath("Intro");
    }

    @AfterEach
    void tearDown() {
        UserContext.remove();
    }

    @Test
    void knowledgeGetByIdFromDbRejectsSameUsernameDifferentUserId() {
        when(valueOperations.get(RedisKey.knowledge(KNOWLEDGE_ID))).thenReturn(null);
        when(knowledgeMapper.selectById(KNOWLEDGE_ID)).thenReturn(knowledge);
        UserContext.set(staleAlice);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> knowledgeService.getKnowledgeById(KNOWLEDGE_ID));
        assertEquals("权限不足", ex.getMessage());
        verify(valueOperations, never()).set(anyString(), any(), anyLong(), any());
    }

    @Test
    void knowledgeGetByIdLegacyCachedVoWithoutUserIdFallsBackToDbAndRejectsSameUsernameDifferentUserId() {
        KnowledgeDetailVO legacyCached = new KnowledgeDetailVO();
        legacyCached.setId(KNOWLEDGE_ID);
        legacyCached.setTitle("Alice Guide");
        legacyCached.setContent("Private content");
        legacyCached.setAuthor(USERNAME);
        when(valueOperations.get(RedisKey.knowledge(KNOWLEDGE_ID))).thenReturn(legacyCached);
        when(knowledgeMapper.selectById(KNOWLEDGE_ID)).thenReturn(knowledge);
        UserContext.set(staleAlice);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> knowledgeService.getKnowledgeById(KNOWLEDGE_ID));
        assertEquals("权限不足", ex.getMessage());
        verify(knowledgeMapper).selectById(KNOWLEDGE_ID);
        verify(valueOperations, never()).set(anyString(), any(), anyLong(), any());
    }

    @Test
    void knowledgeGetByIdCachedVoWithDifferentUserIdRejectsWithoutTouchingDb() {
        KnowledgeDetailVO cached = new KnowledgeDetailVO();
        cached.setId(KNOWLEDGE_ID);
        cached.setUserId(NEW_ALICE_ID);
        cached.setTitle("Alice Guide");
        cached.setContent("Private content");
        cached.setAuthor(USERNAME);
        when(valueOperations.get(RedisKey.knowledge(KNOWLEDGE_ID))).thenReturn(cached);
        UserContext.set(staleAlice);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> knowledgeService.getKnowledgeById(KNOWLEDGE_ID));
        assertEquals("权限不足", ex.getMessage());
        verify(knowledgeMapper, never()).selectById(any());
        verify(valueOperations, never()).set(anyString(), any(), anyLong(), any());
    }

    @Test
    void knowledgeUpdateRejectsSameUsernameDifferentUserId() {
        when(knowledgeMapper.selectById(KNOWLEDGE_ID)).thenReturn(knowledge);
        UserContext.set(staleAlice);

        KnowledgeUpdateDTO dto = new KnowledgeUpdateDTO();
        dto.setTitle("Tampered Title");
        dto.setCategory("Docs");
        dto.setContent("Tampered Body");

        BusinessException ex = assertThrows(BusinessException.class,
                () -> knowledgeService.updateKnowledge(KNOWLEDGE_ID, dto));
        assertEquals("权限不足", ex.getMessage());
        verify(knowledgeMapper, never()).update(any());
    }

    @Test
    void fileReadListAndContentRejectSameUsernameDifferentUserId() {
        when(fileMapper.selectById(FILE_ID)).thenReturn(file);
        when(knowledgeMapper.selectById(KNOWLEDGE_ID)).thenReturn(knowledge);
        UserContext.set(staleAlice);

        BusinessException getEx = assertThrows(BusinessException.class,
                () -> fileService.getFileById(FILE_ID));
        assertEquals("权限不足", getEx.getMessage());

        BusinessException listEx = assertThrows(BusinessException.class,
                () -> fileService.listByKnowledgeId(KNOWLEDGE_ID));
        assertEquals("权限不足", listEx.getMessage());

        BusinessException contentEx = assertThrows(BusinessException.class,
                () -> fileService.getFileContent(FILE_ID));
        assertEquals("权限不足", contentEx.getMessage());
        verify(ossService, never()).getContent(any());
    }

    @Test
    void fileDeleteRejectsSameUsernameDifferentUserId() {
        when(fileMapper.selectById(FILE_ID)).thenReturn(file);
        when(knowledgeMapper.selectById(KNOWLEDGE_ID)).thenReturn(knowledge);
        UserContext.set(staleAlice);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> fileService.deleteFile(FILE_ID));
        assertEquals("无权删除该文件", ex.getMessage());
        verify(fileMapper, never()).deleteById(any());
    }

    @Test
    void outlineTreeNodeAndRebuildRejectSameUsernameDifferentUserId() {
        when(fileMapper.selectById(FILE_ID)).thenReturn(file);
        when(outlineMapper.selectNodeById(NODE_ID)).thenReturn(outlineNode);
        when(knowledgeMapper.selectById(KNOWLEDGE_ID)).thenReturn(knowledge);
        UserContext.set(staleAlice);

        BusinessException treeEx = assertThrows(BusinessException.class,
                () -> outlineIndexService.getTree(FILE_ID));
        assertEquals("权限不足", treeEx.getMessage());

        BusinessException nodeEx = assertThrows(BusinessException.class,
                () -> outlineIndexService.getNodeDetail(NODE_ID));
        assertEquals("权限不足", nodeEx.getMessage());

        BusinessException rebuildEx = assertThrows(BusinessException.class,
                () -> outlineIndexService.rebuild(FILE_ID));
        assertEquals("权限不足", rebuildEx.getMessage());
        verify(ossService, never()).getContent(any());
    }

    @Test
    void newAliceCanReadAndUpdateOwnKnowledge() throws Exception {
        when(valueOperations.get(RedisKey.knowledge(KNOWLEDGE_ID))).thenReturn(null);
        when(knowledgeMapper.selectById(KNOWLEDGE_ID)).thenReturn(knowledge);
        when(knowledgeMapper.update(any())).thenReturn(1);
        UserContext.set(newAlice);

        KnowledgeDetailVO detail = knowledgeService.getKnowledgeById(KNOWLEDGE_ID);
        assertEquals(KNOWLEDGE_ID, detail.getId());
        assertEquals(USERNAME, detail.getAuthor());

        KnowledgeUpdateDTO dto = new KnowledgeUpdateDTO();
        dto.setTitle("Updated Title");
        dto.setCategory("Docs");
        dto.setContent("Updated Body");
        knowledgeService.updateKnowledge(KNOWLEDGE_ID, dto);
        verify(knowledgeMapper).update(any());
    }

    @Test
    void newAliceCanReadAndListOwnFile() {
        when(fileMapper.selectById(FILE_ID)).thenReturn(file);
        when(fileMapper.selectFileByKnowledgeId(KNOWLEDGE_ID)).thenReturn(List.of(file));
        when(knowledgeMapper.selectById(KNOWLEDGE_ID)).thenReturn(knowledge);
        when(ossService.getContent("memory://guide.md")).thenReturn("# Guide");
        UserContext.set(newAlice);

        FileVO vo = fileService.getFileById(FILE_ID);
        assertEquals("guide.md", vo.getFileName());

        List<FileVO> list = fileService.listByKnowledgeId(KNOWLEDGE_ID);
        assertEquals(1, list.size());

        FileContentVO contentVO = fileService.getFileContent(FILE_ID);
        assertEquals("# Guide", contentVO.getContent());
    }

    @Test
    void newAliceCanReadOwnOutlineTree() {
        when(fileMapper.selectById(FILE_ID)).thenReturn(file);
        when(outlineMapper.selectNodeById(NODE_ID)).thenReturn(outlineNode);
        when(outlineMapper.selectNodesByFileId(FILE_ID)).thenReturn(List.of(outlineNode));
        when(outlineMapper.selectRefsByFileId(FILE_ID)).thenReturn(List.<OutlineChunkRefEntity>of());
        when(outlineMapper.selectRefsByNodeId(NODE_ID)).thenReturn(List.of());
        when(knowledgeMapper.selectById(KNOWLEDGE_ID)).thenReturn(knowledge);
        UserContext.set(newAlice);

        OutlineTreeVO tree = outlineIndexService.getTree(FILE_ID);
        assertEquals(FILE_ID, tree.getFileId());
        assertEquals(1, tree.getNodeCount());

        OutlineNodeDetailVO nodeDetail = outlineIndexService.getNodeDetail(NODE_ID);
        assertEquals(NODE_ID, nodeDetail.getId());
    }
}

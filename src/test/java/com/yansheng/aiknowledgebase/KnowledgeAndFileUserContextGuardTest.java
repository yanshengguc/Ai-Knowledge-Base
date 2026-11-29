package com.yansheng.aiknowledgebase;

import com.yansheng.aiknowledgebase.common.RedisKey;
import com.yansheng.aiknowledgebase.dto.KnowledgeAddDTO;
import com.yansheng.aiknowledgebase.entity.FileEntity;
import com.yansheng.aiknowledgebase.entity.KnowledgeEntity;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.ChunkMapper;
import com.yansheng.aiknowledgebase.mapper.FileMapper;
import com.yansheng.aiknowledgebase.mapper.KnowledgeMapper;
import com.yansheng.aiknowledgebase.service.DocumentService;
import com.yansheng.aiknowledgebase.service.OssService;
import com.yansheng.aiknowledgebase.service.RetrievalService;
import com.yansheng.aiknowledgebase.service.VectorStoreService;
import com.yansheng.aiknowledgebase.service.impl.FileServiceImpl;
import com.yansheng.aiknowledgebase.service.impl.KnowledgeServiceImpl;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.KnowledgeDetailVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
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
 * Offline unit tests verifying UserContext / username / null-file guards across
 * KnowledgeServiceImpl and FileServiceImpl throw BusinessException instead of NPE.
 */
class KnowledgeAndFileUserContextGuardTest {

    private KnowledgeMapper knowledgeMapper;
    private FileMapper fileMapper;
    private ChunkMapper chunkMapper;
    private VectorStoreService vectorStoreService;
    private DocumentService documentService;
    private OssService ossService;
    private RetrievalService retrievalService;
    private RedisTemplate<String, Object> redisTemplate;
    private KnowledgeServiceImpl knowledgeService;
    private FileServiceImpl fileService;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        UserContext.remove();
        knowledgeMapper = mock(KnowledgeMapper.class);
        fileMapper = mock(FileMapper.class);
        chunkMapper = mock(ChunkMapper.class);
        vectorStoreService = mock(VectorStoreService.class);
        documentService = mock(DocumentService.class);
        ossService = mock(OssService.class);
        retrievalService = mock(RetrievalService.class);
        redisTemplate = mock(RedisTemplate.class);

        knowledgeService = new KnowledgeServiceImpl(
                knowledgeMapper,
                fileMapper,
                chunkMapper,
                vectorStoreService,
                documentService,
                redisTemplate);
        fileService = new FileServiceImpl(
                documentService,
                ossService,
                knowledgeMapper,
                fileMapper,
                chunkMapper,
                Runnable::run,
                retrievalService,
                vectorStoreService);
    }

    @AfterEach
    void tearDown() {
        UserContext.remove();
    }

    private static UserEntity userWithNullUsername(Long id) {
        UserEntity user = new UserEntity();
        user.setId(id);
        user.setUsername(null);
        return user;
    }

    private static KnowledgeEntity ownedKnowledge(Long id, Long userId, String author) {
        KnowledgeEntity entity = new KnowledgeEntity();
        entity.setId(id);
        entity.setUserId(userId);
        entity.setAuthor(author);
        return entity;
    }

    @Test
    @SuppressWarnings("unchecked")
    void getKnowledgeById_loadFromDb_missingUserContextAndNullUsernameThrowBusinessException() {
        ValueOperations<String, Object> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(RedisKey.knowledge(10L))).thenReturn(null);
        when(valueOps.setIfAbsent(eq("lock:" + RedisKey.knowledge(10L)), anyString(), anyLong(), any(TimeUnit.class)))
                .thenThrow(new RuntimeException("redis down"));
        when(knowledgeMapper.selectById(10L)).thenReturn(ownedKnowledge(10L, 1L, "owner"));

        UserContext.remove();
        BusinessException missingCtxEx = assertThrows(BusinessException.class,
                () -> knowledgeService.getKnowledgeById(10L));
        assertEquals("权限不足", missingCtxEx.getMessage());

        UserContext.set(userWithNullUsername(1L));
        BusinessException nullNameEx = assertThrows(BusinessException.class,
                () -> knowledgeService.getKnowledgeById(10L));
        assertEquals("权限不足", nullNameEx.getMessage());
    }

    @Test
    @SuppressWarnings("unchecked")
    void getKnowledgeById_readCache_missingUserContextAndNullUsernameThrowBusinessException() {
        KnowledgeDetailVO cached = new KnowledgeDetailVO();
        cached.setId(10L);
        cached.setUserId(1L);
        cached.setAuthor("owner");

        ValueOperations<String, Object> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(RedisKey.knowledge(10L))).thenReturn(cached);

        UserContext.remove();
        BusinessException missingCtxEx = assertThrows(BusinessException.class,
                () -> knowledgeService.getKnowledgeById(10L));
        assertEquals("权限不足", missingCtxEx.getMessage());

        UserContext.set(userWithNullUsername(1L));
        BusinessException nullNameEx = assertThrows(BusinessException.class,
                () -> knowledgeService.getKnowledgeById(10L));
        assertEquals("权限不足", nullNameEx.getMessage());

        verify(knowledgeMapper, never()).selectById(any());
    }

    @Test
    void addKnowledge_missingUserContextOrNullUsernameOrNullIdThrowsBusinessException() {
        KnowledgeAddDTO dto = new KnowledgeAddDTO();
        dto.setTitle("有效标题");
        dto.setContent("有效内容");

        UserContext.remove();
        BusinessException missingCtxEx = assertThrows(BusinessException.class,
                () -> knowledgeService.addKnowledge(dto));
        assertEquals("权限不足", missingCtxEx.getMessage());

        UserContext.set(userWithNullUsername(1L));
        BusinessException nullNameEx = assertThrows(BusinessException.class,
                () -> knowledgeService.addKnowledge(dto));
        assertEquals("权限不足", nullNameEx.getMessage());

        UserEntity unsetIdUser = new UserEntity();
        unsetIdUser.setUsername("u");
        UserContext.set(unsetIdUser);
        BusinessException nullIdEx = assertThrows(BusinessException.class,
                () -> knowledgeService.addKnowledge(dto));
        assertEquals("权限不足", nullIdEx.getMessage());

        verify(knowledgeMapper, never()).insert(any());
    }

    @Test
    void deleteKnowledge_nullUsernameThrowsBusinessException() {
        UserContext.set(userWithNullUsername(1L));
        when(knowledgeMapper.selectById(10L)).thenReturn(ownedKnowledge(10L, 1L, "owner"));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> knowledgeService.deleteKnowledge(10L));
        assertEquals("权限不足", ex.getMessage());

        verify(knowledgeMapper, never()).delete(any());
    }

    @Test
    void createNote_missingUserContextThrowsBusinessException() {
        UserContext.remove();
        when(knowledgeMapper.selectById(10L)).thenReturn(ownedKnowledge(10L, 1L, "owner"));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> knowledgeService.createNote(10L, "笔记标题", "笔记正文", null));
        assertEquals("权限不足", ex.getMessage());

        verify(fileMapper, never()).saveFile(any());
    }

    @Test
    void uploadFile_nullFileThrowsBusinessException() {
        UserEntity user = new UserEntity();
        user.setId(1L);
        user.setUsername("owner");
        UserContext.set(user);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> fileService.uploadFile(null, 10L));
        assertEquals("文件不能为空", ex.getMessage());

        verify(ossService, never()).upload(any());
    }

    @Test
    void uploadFile_missingUserContextThrowsBusinessException() {
        UserContext.remove();
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "note.md",
                "text/markdown",
                "# hello".getBytes(StandardCharsets.UTF_8));
        when(knowledgeMapper.selectById(10L)).thenReturn(ownedKnowledge(10L, 1L, "owner"));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> fileService.uploadFile(file, 10L));
        assertEquals("无权上传", ex.getMessage());

        verify(ossService, never()).upload(any());
        verify(fileMapper, never()).saveFile(any());
    }

    @Test
    void deleteFile_nullUsernameThrowsBusinessException() {
        UserContext.set(userWithNullUsername(1L));

        FileEntity file = new FileEntity();
        file.setId(50L);
        file.setKnowledgeId(10L);
        file.setStatus("SUCCESS");
        when(fileMapper.selectById(50L)).thenReturn(file);
        when(knowledgeMapper.selectById(10L)).thenReturn(ownedKnowledge(10L, 1L, "owner"));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> fileService.deleteFile(50L));
        assertEquals("无权删除该文件", ex.getMessage());

        verify(fileMapper, never()).deleteById(any());
    }
}

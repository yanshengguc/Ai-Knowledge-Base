package com.yansheng.aiknowledgebase;

import com.yansheng.aiknowledgebase.dto.AdminUserCreateDTO;
import com.yansheng.aiknowledgebase.dto.NoteDTO;
import com.yansheng.aiknowledgebase.dto.UserRegisterDTO;
import com.yansheng.aiknowledgebase.entity.FileEntity;
import com.yansheng.aiknowledgebase.entity.KnowledgeEntity;
import com.yansheng.aiknowledgebase.entity.MemoryEntity;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.AdminMapper;
import com.yansheng.aiknowledgebase.mapper.ChunkMapper;
import com.yansheng.aiknowledgebase.mapper.FileMapper;
import com.yansheng.aiknowledgebase.mapper.KnowledgeMapper;
import com.yansheng.aiknowledgebase.mapper.UserMapper;
import com.yansheng.aiknowledgebase.service.DocumentService;
import com.yansheng.aiknowledgebase.service.DurableMemoryService;
import com.yansheng.aiknowledgebase.service.DurableMemoryVectorStore;
import com.yansheng.aiknowledgebase.service.EmbeddingService;
import com.yansheng.aiknowledgebase.service.MemoryPersistence;
import com.yansheng.aiknowledgebase.service.VectorStoreService;
import com.yansheng.aiknowledgebase.service.impl.AdminServiceImpl;
import com.yansheng.aiknowledgebase.service.impl.KnowledgeServiceImpl;
import com.yansheng.aiknowledgebase.service.impl.UserServiceImpl;
import com.yansheng.aiknowledgebase.utils.JwtUtil;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.MemoryRecordVO;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.RedisTemplate;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BackendInputBoundaryAndConcurrencyTest {

    @AfterEach
    void tearDown() {
        UserContext.remove();
    }

    private static void loginAsAdmin(String username) {
        UserEntity admin = new UserEntity();
        admin.setId(1L);
        admin.setUsername(username);
        UserContext.set(admin);
    }

    @SuppressWarnings("unchecked")
    private static UserServiceImpl newUserService(UserMapper userMapper) {
        return new UserServiceImpl(userMapper, mock(JwtUtil.class), mock(RedisTemplate.class));
    }

    @Test
    void userRegisterRejectsOversizedUsernameAndNickname() {
        UserMapper userMapper = mock(UserMapper.class);
        UserServiceImpl userService = newUserService(userMapper);

        UserRegisterDTO longUsername = new UserRegisterDTO();
        longUsername.setUsername("u".repeat(51));
        longUsername.setPassword("secret123");
        longUsername.setNickname("nick");
        BusinessException userEx = assertThrows(BusinessException.class, () -> userService.register(longUsername));
        assertEquals("用户名长度不能超过50个字符", userEx.getMessage());

        UserRegisterDTO longNickname = new UserRegisterDTO();
        longNickname.setUsername("alice");
        longNickname.setPassword("secret123");
        longNickname.setNickname("n".repeat(51));
        BusinessException nickEx = assertThrows(BusinessException.class, () -> userService.register(longNickname));
        assertEquals("昵称长度不能超过50个字符", nickEx.getMessage());

        verify(userMapper, never()).insert(any());
    }

    @Test
    void userRegisterTrimsUsernameAndAcceptsFiftyCharBoundary() {
        UserMapper userMapper = mock(UserMapper.class);
        UserServiceImpl userService = newUserService(userMapper);

        UserRegisterDTO padded = new UserRegisterDTO();
        padded.setUsername(" alice ");
        padded.setPassword("secret123");
        padded.setNickname("Alice");
        userService.register(padded);

        verify(userMapper).getUserByName("alice");
        ArgumentCaptor<UserEntity> paddedCaptor = ArgumentCaptor.forClass(UserEntity.class);
        verify(userMapper).insert(paddedCaptor.capture());
        assertEquals("alice", paddedCaptor.getValue().getUsername());

        String username50 = "u".repeat(50);
        String nickname50 = "n".repeat(50);
        UserRegisterDTO boundary = new UserRegisterDTO();
        boundary.setUsername(username50);
        boundary.setPassword("secret123");
        boundary.setNickname(nickname50);
        userService.register(boundary);

        verify(userMapper).getUserByName(username50);
        ArgumentCaptor<UserEntity> allCaptors = ArgumentCaptor.forClass(UserEntity.class);
        verify(userMapper, times(2)).insert(allCaptors.capture());
        UserEntity insertedBoundary = allCaptors.getAllValues().get(1);
        assertEquals(username50, insertedBoundary.getUsername());
        assertEquals(nickname50, insertedBoundary.getNickname());
    }

    @Test
    void userRegisterTranslatesConcurrentDuplicateKeyException() {
        UserMapper userMapper = mock(UserMapper.class);
        UserServiceImpl userService = newUserService(userMapper);
        when(userMapper.getUserByName("bob")).thenReturn(null);
        doThrow(new DuplicateKeyException("dup")).when(userMapper).insert(any());

        UserRegisterDTO dto = new UserRegisterDTO();
        dto.setUsername("bob");
        dto.setPassword("secret123");
        dto.setNickname("Bob");

        BusinessException ex = assertThrows(BusinessException.class, () -> userService.register(dto));
        assertEquals("用户已经存在", ex.getMessage());
    }

    @Test
    void adminCreateUserRejectsOversizedUsernameAndNickname() {
        AdminMapper adminMapper = mock(AdminMapper.class);
        UserMapper userMapper = mock(UserMapper.class);
        AdminServiceImpl adminService = new AdminServiceImpl("admin", adminMapper, userMapper);
        loginAsAdmin("admin");

        AdminUserCreateDTO longUsername = new AdminUserCreateDTO();
        longUsername.setUsername("u".repeat(51));
        longUsername.setPassword("secret123");
        longUsername.setNickname("nick");
        BusinessException userEx = assertThrows(BusinessException.class, () -> adminService.createUser(longUsername));
        assertEquals("用户名长度不能超过50个字符", userEx.getMessage());

        AdminUserCreateDTO longNickname = new AdminUserCreateDTO();
        longNickname.setUsername("alice");
        longNickname.setPassword("secret123");
        longNickname.setNickname("n".repeat(51));
        BusinessException nickEx = assertThrows(BusinessException.class, () -> adminService.createUser(longNickname));
        assertEquals("昵称长度不能超过50个字符", nickEx.getMessage());

        verify(adminMapper, never()).insertUser(anyString(), anyString(), any(), anyString());
    }

    @Test
    void adminCreateUserTranslatesConcurrentDuplicateKeyExceptionAndAcceptsFiftyCharBoundary() {
        AdminMapper adminMapper = mock(AdminMapper.class);
        UserMapper userMapper = mock(UserMapper.class);
        AdminServiceImpl adminService = new AdminServiceImpl("admin", adminMapper, userMapper);
        loginAsAdmin("admin");

        String username50 = "u".repeat(50);
        String nickname50 = "n".repeat(50);

        when(adminMapper.selectRoleByUsername("concurrent")).thenReturn(null);
        doThrow(new DuplicateKeyException("dup")).when(adminMapper)
                .insertUser(eq("concurrent"), anyString(), any(), eq("user"));

        AdminUserCreateDTO concurrentDto = new AdminUserCreateDTO();
        concurrentDto.setUsername("concurrent");
        concurrentDto.setPassword("secret123");
        concurrentDto.setNickname("Concurrent");

        BusinessException dupEx = assertThrows(BusinessException.class, () -> adminService.createUser(concurrentDto));
        assertEquals("用户已经存在", dupEx.getMessage());

        when(adminMapper.selectRoleByUsername(username50)).thenReturn(null);
        when(adminMapper.insertUser(eq(username50), anyString(), eq(nickname50), eq("user"))).thenReturn(1);

        AdminUserCreateDTO boundaryDto = new AdminUserCreateDTO();
        boundaryDto.setUsername(username50);
        boundaryDto.setPassword("secret123");
        boundaryDto.setNickname(nickname50);

        adminService.createUser(boundaryDto);
        verify(adminMapper).insertUser(eq(username50), anyString(), eq(nickname50), eq("user"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void noteDtoAndCreateNoteRejectOversizedSourceAndAccept233Chars() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();

            NoteDTO oversizedDto = new NoteDTO();
            oversizedDto.setTitle("Title");
            oversizedDto.setContent("Body");
            oversizedDto.setSource("s".repeat(234));
            Set<ConstraintViolation<NoteDTO>> tooLongViolations = validator.validate(oversizedDto);
            assertFalse(tooLongViolations.isEmpty());

            NoteDTO boundaryDto = new NoteDTO();
            boundaryDto.setTitle("Title");
            boundaryDto.setContent("Body");
            boundaryDto.setSource("s".repeat(233));
            Set<ConstraintViolation<NoteDTO>> validViolations = validator.validate(boundaryDto);
            assertTrue(validViolations.isEmpty());
        }

        KnowledgeMapper knowledgeMapper = mock(KnowledgeMapper.class);
        FileMapper fileMapper = mock(FileMapper.class);
        ChunkMapper chunkMapper = mock(ChunkMapper.class);
        DocumentService documentService = mock(DocumentService.class);
        KnowledgeServiceImpl knowledgeService = new KnowledgeServiceImpl(
                knowledgeMapper,
                fileMapper,
                chunkMapper,
                mock(VectorStoreService.class),
                documentService,
                mock(RedisTemplate.class));

        loginAsAdmin("tester");
        KnowledgeEntity knowledge = new KnowledgeEntity();
        knowledge.setId(10L);
        knowledge.setUserId(1L);
        when(knowledgeMapper.selectById(10L)).thenReturn(knowledge);

        BusinessException tooLongEx = assertThrows(BusinessException.class,
                () -> knowledgeService.createNote(10L, "Title", "Body", "s".repeat(234)));
        assertEquals("笔记来源长度不能超过 233 个字符", tooLongEx.getMessage());
        verify(fileMapper, never()).saveFile(any());

        doAnswer(invocation -> {
            invocation.<FileEntity>getArgument(0).setId(100L);
            return null;
        }).when(fileMapper).saveFile(any());
        when(fileMapper.updateStatus(100L, "SUCCESS", null)).thenReturn(1);

        knowledgeService.createNote(10L, "Title", "Body", "s".repeat(233));

        ArgumentCaptor<FileEntity> savedNote = ArgumentCaptor.forClass(FileEntity.class);
        verify(fileMapper).saveFile(savedNote.capture());
        String fileType = savedNote.getValue().getFileType();
        assertNotNull(fileType);
        assertEquals(254, fileType.length());
        assertTrue(fileType.length() <= 255);
    }

    @Test
    void durableMemoryDeleteRejectsNonAsciiBlankAndOverlongIdsBeforePersistence() {
        MemoryPersistence persistence = mock(MemoryPersistence.class);
        DurableMemoryVectorStore vectors = mock(DurableMemoryVectorStore.class);
        EmbeddingService embeddings = mock(EmbeddingService.class);
        DurableMemoryService service = new DurableMemoryService(
                persistence, vectors, embeddings,
                true, true, 0.92f, 500, 180, 200, 300);

        when(persistence.available()).thenReturn(true);
        doNothing().when(persistence).requireUser(1L);

        for (String invalidId : new String[]{"测试", "id-🚀", "   ", "a".repeat(37)}) {
            BusinessException ex = assertThrows(BusinessException.class, () -> service.delete(1L, invalidId));
            assertEquals("记忆不存在或无权访问", ex.getMessage());
        }
        verify(persistence, never()).delete(any(), any());

        String uuid = "22222222-2222-4222-8222-222222222222";
        for (String validId : new String[]{uuid, "id"}) {
            MemoryEntity deletedRow = new MemoryEntity();
            deletedRow.setId(validId);
            deletedRow.setUserId(1L);
            deletedRow.setSyncState("DELETE_PENDING");
            deletedRow.setDeletedReason("USER");
            when(persistence.current(validId)).thenReturn(deletedRow);

            MemoryRecordVO result = service.delete(1L, validId);
            assertEquals(validId, result.id());
            verify(persistence).delete(1L, validId);
        }

        doThrow(new BusinessException("用户不存在或已失效")).when(persistence).requireUser(1L);
        BusinessException missingUserEx = assertThrows(BusinessException.class, () -> service.delete(1L, "测试"));
        assertEquals("用户不存在或已失效", missingUserEx.getMessage());
    }
}

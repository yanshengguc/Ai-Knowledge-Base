package com.yansheng.aiknowledgebase;

import com.yansheng.aiknowledgebase.controller.WaypointController;
import com.yansheng.aiknowledgebase.dto.WaypointCreateDTO;
import com.yansheng.aiknowledgebase.dto.WaypointUpdateDTO;
import com.yansheng.aiknowledgebase.entity.FileEntity;
import com.yansheng.aiknowledgebase.entity.KnowledgeEntity;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.entity.WaypointEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.handler.GlobalExceptionHandler;
import com.yansheng.aiknowledgebase.mapper.ChunkMapper;
import com.yansheng.aiknowledgebase.mapper.FileMapper;
import com.yansheng.aiknowledgebase.mapper.KnowledgeMapper;
import com.yansheng.aiknowledgebase.mapper.LearningAttemptMapper;
import com.yansheng.aiknowledgebase.mapper.LearningRecordMapper;
import com.yansheng.aiknowledgebase.mapper.WaypointMapper;
import com.yansheng.aiknowledgebase.service.DocumentService;
import com.yansheng.aiknowledgebase.service.VectorStoreService;
import com.yansheng.aiknowledgebase.service.WaypointService;
import com.yansheng.aiknowledgebase.service.impl.KnowledgeServiceImpl;
import com.yansheng.aiknowledgebase.service.impl.WaypointServiceImpl;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.KnowledgePageVO;
import com.yansheng.aiknowledgebase.vo.KnowledgeVO;
import com.yansheng.aiknowledgebase.vo.WaypointVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class WaypointServiceTest {

    @Mock
    private WaypointMapper waypointMapper;
    @Mock
    private FileMapper fileMapper;
    @Mock
    private KnowledgeMapper knowledgeMapper;

    private WaypointServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new WaypointServiceImpl(waypointMapper, fileMapper, knowledgeMapper);
        UserEntity user = new UserEntity();
        user.setId(1L);
        user.setUsername("ys");
        UserContext.set(user);
        when(waypointMapper.schemaAvailable()).thenReturn(true);
    }

    @AfterEach
    void tearDown() {
        UserContext.remove();
    }

    private WaypointCreateDTO validCreateDto(Long fileId, Long targetWaypointId) {
        WaypointCreateDTO dto = new WaypointCreateDTO();
        dto.setFileId(fileId);
        dto.setTitle("  B+树页分裂  ");
        dto.setExcerpt("当叶子节点写满时触发页分裂");
        dto.setTag("PITFALL");
        dto.setTargetWaypointId(targetWaypointId);
        return dto;
    }

    private WaypointVO waypointVo(long id, Long targetWaypointId) {
        WaypointVO vo = new WaypointVO();
        vo.setId(id);
        vo.setTitle("W" + id);
        vo.setTag("concept");
        vo.setTargetWaypointId(targetWaypointId);
        return vo;
    }

    private FileEntity ownedFile(long fileId, long userId, long knowledgeId) {
        FileEntity file = new FileEntity();
        file.setId(fileId);
        file.setUserId(userId);
        file.setKnowledgeId(knowledgeId);
        return file;
    }

    private KnowledgeEntity ownedKnowledge(long knowledgeId, long userId, String author) {
        KnowledgeEntity knowledge = new KnowledgeEntity();
        knowledge.setId(knowledgeId);
        knowledge.setUserId(userId);
        knowledge.setAuthor(author);
        return knowledge;
    }

    @Test
    void testCreateOwnedWaypointAndLink() {
        when(fileMapper.selectById(10L)).thenReturn(ownedFile(10L, 1L, 100L));
        when(knowledgeMapper.selectById(100L)).thenReturn(ownedKnowledge(100L, 1L, "ys"));

        WaypointVO targetVo = waypointVo(88L, null);
        targetVo.setTitle("前置概念");
        when(waypointMapper.selectOwnedById(88L, 1L)).thenReturn(targetVo);

        doAnswer(inv -> {
            WaypointEntity wp = inv.getArgument(0);
            wp.setId(99L);
            return 1;
        }).when(waypointMapper).insert(any(WaypointEntity.class));

        WaypointVO created = waypointVo(99L, 88L);
        created.setTitle("B+树页分裂");
        when(waypointMapper.selectOwnedById(99L, 1L)).thenReturn(created);

        WaypointVO vo = service.create(validCreateDto(10L, 88L));
        assertEquals(99L, vo.getId());
        assertEquals(88L, vo.getTargetWaypointId());
    }

    @Test
    void testCreateRejectsOtherUsersFile() {
        when(fileMapper.selectById(10L)).thenReturn(ownedFile(10L, 2L, 200L));
        when(knowledgeMapper.selectById(200L)).thenReturn(ownedKnowledge(200L, 2L, "other"));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.create(validCreateDto(10L, null)));
        assertTrue(ex.getMessage().contains("无权"));
    }

    @Test
    void testCreateRejectsStaleJwtWithSameUsernameButMismatchedAuthorOrFileOwner() {
        // 同名重注册/作者不一致：userId 相同但 knowledge.author 不一致
        when(fileMapper.selectById(10L)).thenReturn(ownedFile(10L, 1L, 100L));
        when(knowledgeMapper.selectById(100L)).thenReturn(ownedKnowledge(100L, 1L, "other_user"));

        BusinessException authorEx = assertThrows(BusinessException.class,
                () -> service.create(validCreateDto(10L, null)));
        assertTrue(authorEx.getMessage().contains("无权"));
        verify(waypointMapper, never()).insert(any());

        // file.userId 与当前用户不一致
        when(fileMapper.selectById(11L)).thenReturn(ownedFile(11L, 2L, 100L));
        when(knowledgeMapper.selectById(100L)).thenReturn(ownedKnowledge(100L, 1L, "ys"));

        BusinessException fileOwnerEx = assertThrows(BusinessException.class,
                () -> service.create(validCreateDto(11L, null)));
        assertTrue(fileOwnerEx.getMessage().contains("无权"));
        verify(waypointMapper, never()).insert(any());
    }

    @Test
    void testCreateAndUpdateRejectCrossUserTargetWaypointIdor() {
        when(fileMapper.selectById(10L)).thenReturn(ownedFile(10L, 1L, 100L));
        when(knowledgeMapper.selectById(100L)).thenReturn(ownedKnowledge(100L, 1L, "ys"));
        when(waypointMapper.selectOwnedById(999L, 1L)).thenReturn(null);

        BusinessException createEx = assertThrows(BusinessException.class,
                () -> service.create(validCreateDto(10L, 999L)));
        assertTrue(createEx.getMessage().contains("不存在或无权限"));
        verify(waypointMapper, never()).insert(any());

        when(waypointMapper.selectOwnedById(55L, 1L)).thenReturn(waypointVo(55L, null));
        WaypointUpdateDTO updateDto = new WaypointUpdateDTO();
        updateDto.setTargetWaypointId(999L);
        BusinessException updateEx = assertThrows(BusinessException.class,
                () -> service.update(55L, updateDto));
        assertTrue(updateEx.getMessage().contains("不存在或无权限"));
        verify(waypointMapper, never()).updateOwned(any(), anyLong());
    }

    @Test
    void testAllFourMethodsFailClosedWhenIdentityInvalid() {
        WaypointCreateDTO createDto = validCreateDto(10L, null);
        WaypointUpdateDTO updateDto = new WaypointUpdateDTO();
        updateDto.setTitle("new");

        // 1. 未登录 (UserContext 为空)
        UserContext.remove();
        assertAllFourThrowNotLoggedIn(createDto, updateDto);

        // 2. userId <= 0
        UserEntity zeroId = new UserEntity();
        zeroId.setId(0L);
        zeroId.setUsername("ys");
        UserContext.set(zeroId);
        assertAllFourThrowNotLoggedIn(createDto, updateDto);

        UserEntity negativeId = new UserEntity();
        negativeId.setId(-3L);
        negativeId.setUsername("ys");
        UserContext.set(negativeId);
        assertAllFourThrowNotLoggedIn(createDto, updateDto);

        // 3. username == null 或空白
        UserEntity nullName = new UserEntity();
        nullName.setId(1L);
        nullName.setUsername(null);
        UserContext.set(nullName);
        assertAllFourThrowNotLoggedIn(createDto, updateDto);

        UserEntity blankName = new UserEntity();
        blankName.setId(1L);
        blankName.setUsername("   ");
        UserContext.set(blankName);
        assertAllFourThrowNotLoggedIn(createDto, updateDto);

        verifyNoInteractions(fileMapper, knowledgeMapper);
        verify(waypointMapper, never()).selectByUser(any(), any(), any(), any(), any());
        verify(waypointMapper, never()).insert(any());
        verify(waypointMapper, never()).updateOwned(any(), any());
        verify(waypointMapper, never()).deleteOwned(any(), any());
    }

    private void assertAllFourThrowNotLoggedIn(WaypointCreateDTO createDto, WaypointUpdateDTO updateDto) {
        assertEquals("未登录", assertThrows(BusinessException.class,
                () -> service.list(null, null, null, null)).getMessage());
        assertEquals("未登录", assertThrows(BusinessException.class,
                () -> service.create(createDto)).getMessage());
        assertEquals("未登录", assertThrows(BusinessException.class,
                () -> service.update(1L, updateDto)).getMessage());
        assertEquals("未登录", assertThrows(BusinessException.class,
                () -> service.delete(1L)).getMessage());
    }

    @Test
    void testUpdateBlocksSelfLoop() {
        when(waypointMapper.selectOwnedById(55L, 1L)).thenReturn(waypointVo(55L, null));

        WaypointUpdateDTO dto = new WaypointUpdateDTO();
        dto.setTargetWaypointId(55L);

        BusinessException ex = assertThrows(BusinessException.class, () -> service.update(55L, dto));
        assertTrue(ex.getMessage().contains("自身"));
    }

    @Test
    void testUpdateBlocksTwoStepAndThreeStepCycles() {
        // 2 步环路: A(1) -> B(2) -> A(1)
        when(waypointMapper.selectOwnedById(1L, 1L)).thenReturn(waypointVo(1L, null));
        when(waypointMapper.selectOwnedById(2L, 1L)).thenReturn(waypointVo(2L, 1L));

        WaypointUpdateDTO twoStepDto = new WaypointUpdateDTO();
        twoStepDto.setTargetWaypointId(2L);
        BusinessException twoStepEx = assertThrows(BusinessException.class, () -> service.update(1L, twoStepDto));
        assertEquals("不能形成循环跳转链", twoStepEx.getMessage());
        verify(waypointMapper, never()).updateOwned(any(), anyLong());

        // 3 步环路: A(10) -> B(20) -> C(30) -> A(10)
        when(waypointMapper.selectOwnedById(10L, 1L)).thenReturn(waypointVo(10L, null));
        when(waypointMapper.selectOwnedById(20L, 1L)).thenReturn(waypointVo(20L, 30L));
        when(waypointMapper.selectOwnedById(30L, 1L)).thenReturn(waypointVo(30L, 10L));

        WaypointUpdateDTO threeStepDto = new WaypointUpdateDTO();
        threeStepDto.setTargetWaypointId(20L);
        BusinessException threeStepEx = assertThrows(BusinessException.class, () -> service.update(10L, threeStepDto));
        assertEquals("不能形成循环跳转链", threeStepEx.getMessage());
        verify(waypointMapper, never()).updateOwned(any(), anyLong());
    }

    @Test
    void testUpdateAllowsValidAcyclicChain() {
        // 合法链: A(10) -> B(20) -> C(30) -> null
        when(waypointMapper.selectOwnedById(10L, 1L)).thenReturn(waypointVo(10L, null));
        when(waypointMapper.selectOwnedById(20L, 1L)).thenReturn(waypointVo(20L, 30L));
        when(waypointMapper.selectOwnedById(30L, 1L)).thenReturn(waypointVo(30L, null));
        when(waypointMapper.updateOwned(any(WaypointEntity.class), eq(1L))).thenReturn(1);

        WaypointVO updated = waypointVo(10L, 20L);
        when(waypointMapper.selectOwnedById(10L, 1L))
                .thenReturn(waypointVo(10L, null))
                .thenReturn(updated);

        WaypointUpdateDTO dto = new WaypointUpdateDTO();
        dto.setTargetWaypointId(20L);

        WaypointVO result = service.update(10L, dto);
        assertEquals(20L, result.getTargetWaypointId());
        verify(waypointMapper).updateOwned(any(WaypointEntity.class), eq(1L));
    }

    @Test
    void testUpdateRejectsNullDtoAndTranslatesConcurrentDataIntegrityViolation() {
        BusinessException nullDtoEx = assertThrows(BusinessException.class, () -> service.update(1L, null));
        assertEquals("请求参数不能为空", nullDtoEx.getMessage());

        when(fileMapper.selectById(10L)).thenReturn(ownedFile(10L, 1L, 100L));
        when(knowledgeMapper.selectById(100L)).thenReturn(ownedKnowledge(100L, 1L, "ys"));
        when(waypointMapper.selectOwnedById(88L, 1L)).thenReturn(waypointVo(88L, null));
        doThrow(new DataIntegrityViolationException("fk violation"))
                .when(waypointMapper).insert(any(WaypointEntity.class));

        BusinessException createFkEx = assertThrows(BusinessException.class,
                () -> service.create(validCreateDto(10L, 88L)));
        assertTrue(createFkEx.getMessage().contains("保存跳转点失败"));

        when(waypointMapper.selectOwnedById(55L, 1L)).thenReturn(waypointVo(55L, null));
        when(waypointMapper.updateOwned(any(WaypointEntity.class), eq(1L)))
                .thenThrow(new DataIntegrityViolationException("fk violation"));
        WaypointUpdateDTO dto = new WaypointUpdateDTO();
        dto.setTargetWaypointId(88L);
        BusinessException updateFkEx = assertThrows(BusinessException.class,
                () -> service.update(55L, dto));
        assertTrue(updateFkEx.getMessage().contains("更新跳转点失败"));
    }

    @Test
    void testControllerGuardsNullBodyAndInvalidIdViaStandaloneMockMvc() throws Exception {
        WaypointService mockService = mock(WaypointService.class);
        MockMvc mvc = MockMvcBuilders
                .standaloneSetup(new WaypointController(mockService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        mvc.perform(post("/api/waypoints").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.message").value("请求参数不能为空"));

        mvc.perform(post("/api/waypoints").contentType(MediaType.APPLICATION_JSON).content("null"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.message").value("请求参数不能为空"));

        mvc.perform(put("/api/waypoints/1").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.message").value("请求参数不能为空"));

        mvc.perform(put("/api/waypoints/0").contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"a\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.message").value("跳转点ID无效"));

        mvc.perform(delete("/api/waypoints/-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.message").value("跳转点ID无效"));

        verifyNoInteractions(mockService);
    }

    @Test
    void testListDegradesGracefullyWhenSchemaUnavailable() {
        when(waypointMapper.schemaAvailable()).thenReturn(false);
        assertEquals(List.of(), service.list(null, null, null, null));
    }

    @Test
    void testDeleteOwnedNotFoundRejected() {
        when(waypointMapper.deleteOwned(eq(777L), eq(1L))).thenReturn(0);
        assertThrows(BusinessException.class, () -> service.delete(777L));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testKnowledgeCardsEnrichmentSkipsNullRowsAndDegradesWhenAttemptSchemaUnavailable() {
        KnowledgeMapper km = mock(KnowledgeMapper.class);
        FileMapper fm = mock(FileMapper.class);
        WaypointMapper wm = mock(WaypointMapper.class);
        LearningRecordMapper lrm = mock(LearningRecordMapper.class);
        LearningAttemptMapper lam = mock(LearningAttemptMapper.class);

        KnowledgeServiceImpl ks = new KnowledgeServiceImpl(
                km, fm, mock(ChunkMapper.class),
                mock(VectorStoreService.class), mock(DocumentService.class), mock(RedisTemplate.class));
        ks.setWaypointMapper(wm);
        ks.setLearningRecordMapper(lrm);
        ks.setLearningAttemptMapper(lam);

        KnowledgeEntity k1 = ownedKnowledge(10L, 1L, "ys");
        k1.setTitle("K1");
        when(km.countPageByUserId(1L, null, null)).thenReturn(1L);
        when(km.selectPageByUserId(1L, null, null, 10, 0)).thenReturn(List.of(k1));
        when(km.countFilesByKnowledgeForUser(1L))
                .thenReturn(Arrays.asList(null, Map.of("knowledgeId", 10L, "cnt", 3)));
        when(wm.schemaAvailable()).thenReturn(true);
        when(wm.countByKnowledgeForUser(1L))
                .thenReturn(Arrays.asList(null, Map.of("knowledgeId", 10L, "cnt", 4)));

        // learning_answer_attempt 尚未初始化时安全降级，不调用 selectQuestProgressByUser
        when(lrm.schemaAvailable()).thenReturn(true);
        when(lam.schemaAvailable()).thenReturn(false);

        KnowledgePageVO degraded = ks.getKnowledgePage(1, 10, null, null);
        assertEquals(1, degraded.getList().size());
        KnowledgeVO degradedCard = degraded.getList().get(0);
        assertEquals(3, degradedCard.getFileCount());
        assertEquals(4, degradedCard.getWaypointCount());
        assertEquals(0, degradedCard.getQuestTotal());
        assertEquals(0, degradedCard.getQuestMastered());
        verify(lrm, never()).selectQuestProgressByUser(anyLong());

        // attempt 表就绪后，包含 null 行的任务书统计也能安全跳过并聚合有效行
        when(lam.schemaAvailable()).thenReturn(true);
        when(lrm.selectQuestProgressByUser(1L)).thenReturn(Arrays.asList(
                null,
                Map.of("knowledgeId", 10L, "recordCount", 5, "masteredCount", 2)
        ));

        KnowledgePageVO enriched = ks.getKnowledgePage(1, 10, null, null);
        KnowledgeVO enrichedCard = enriched.getList().get(0);
        assertEquals(5, enrichedCard.getQuestTotal());
        assertEquals(2, enrichedCard.getQuestMastered());
    }
}

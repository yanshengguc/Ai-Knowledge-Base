package com.yansheng.aiknowledgebase;
import com.yansheng.aiknowledgebase.config.JwtAuthenticationFilter;
import com.yansheng.aiknowledgebase.controller.MemoryController;
import com.yansheng.aiknowledgebase.handler.GlobalExceptionHandler;
import com.yansheng.aiknowledgebase.mapper.*;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.service.*;
import com.yansheng.aiknowledgebase.service.impl.AdminServiceImpl;
import com.yansheng.aiknowledgebase.utils.*;
import org.junit.jupiter.api.*;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
class MemoryControllerTest {
 final JwtUtil jwt=new JwtUtil("offline-memory-fixture-secret-at-least-32-bytes");DurableMemoryServiceTest.Fixture f;MockMvc mvc;RateLimitService limits;
 @BeforeEach void setup(){f=new DurableMemoryServiceTest.Fixture();UserMapper users=mock(UserMapper.class);when(users.getUserByName(anyString())).thenAnswer(c->{UserEntity u=new UserEntity();u.setUsername(c.getArgument(0));u.setRole("user");return u;});AdminServiceImpl admin=new AdminServiceImpl("admin",mock(AdminMapper.class),users);limits=mock(RateLimitService.class);mvc=MockMvcBuilders.standaloneSetup(new MemoryController(f.service,admin,limits)).setControllerAdvice(new GlobalExceptionHandler()).addFilter(new JwtAuthenticationFilter(jwt)).build();}
 @AfterEach void close(){f.close();UserContext.remove();}
 @Test void anonymousCannotManageMemory()throws Exception{mvc.perform(get("/api/memory")).andExpect(status().isUnauthorized());verifyNoInteractions(f.provider,f.embeddings);}
 @Test void authenticatedOwnerSeesPersistenceAvailability()throws Exception{mvc.perform(get("/api/memory/status").header("Authorization","Bearer "+jwt.generateToken(1L,"owner"))).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200)).andExpect(jsonPath("$.data.enabled").value(true)).andExpect(jsonPath("$.data.available").value(true)).andExpect(jsonPath("$.data.reason").isEmpty()).andExpect(jsonPath("$.data.maxLength").value(200)).andExpect(jsonPath("$.data.maxPerUser").value(2)).andExpect(jsonPath("$.data.governanceEnabled").value(false));}
 @Test void foreignDeleteIsRejectedWithoutChangingPersistedBody()throws Exception{String id="22222222-2222-4222-8222-222222222222";f.store.seed(id,2L,"foreign body","READY");mvc.perform(delete("/api/memory/"+id).header("Authorization","Bearer "+jwt.generateToken(1L,"owner"))).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(500)).andExpect(jsonPath("$.message").value("记忆不存在或无权访问"));org.junit.jupiter.api.Assertions.assertEquals("foreign body",f.store.rows.get(id).getContent());verifyNoInteractions(f.provider,f.embeddings);}
 @Test void deletedJwtAndDeletedWhitelistedAdminCannotReachAnyProvider() throws Exception {
  f.store.users.remove(1L);String token="Bearer "+jwt.generateToken(1L,"owner");
  for(var request:java.util.List.of(get("/api/memory"),get("/api/memory/status"),post("/api/memory/retry"),delete("/api/memory/id")))mvc.perform(request.header("Authorization",token)).andExpect(status().isOk()).andExpect(jsonPath("$.message").value("用户不存在或已失效"));
  f.store.users.remove(9L);mvc.perform(post("/api/admin/memory/retry-deletions").header("Authorization","Bearer "+jwt.generateToken(9L,"admin"))).andExpect(jsonPath("$.message").value("用户不存在或已失效"));verifyNoInteractions(f.provider,f.embeddings,limits);
 }
 @Test void realAdminAuthorizationRejectsRegularUserAndAdminCleansOnlyTombstones() throws Exception {
  String id="22222222-2222-4222-8222-222222222222";f.store.seed(id,2L,"hidden","PENDING");f.persistence.delete(2L,id);f.store.users.remove(2L);
  mvc.perform(post("/api/admin/memory/retry-deletions").header("Authorization","Bearer "+jwt.generateToken(1L,"owner"))).andExpect(jsonPath("$.message").value("权限不足"));verifyNoInteractions(f.provider,f.embeddings);
  when(f.provider.ensureAvailable(anyBoolean())).thenReturn(true);when(f.provider.delete(id)).thenReturn(true);
  mvc.perform(post("/api/admin/memory/retry-deletions").param("limit","1").header("Authorization","Bearer "+jwt.generateToken(9L,"admin"))).andExpect(jsonPath("$.code").value(200)).andExpect(jsonPath("$.data.deleted").value(1));verify(limits).check(9L,"memory-delete-retry",3);verifyNoInteractions(f.embeddings);org.junit.jupiter.api.Assertions.assertNull(f.store.rows.get(id).getContent());
 }
 @Test void listAndRetryUseOnlyCurrentUserHideTokensAndBoundWork() throws Exception {
  for(int i=0;i<25;i++)f.store.seed("own-"+i,1L,"own body "+i,"PENDING");f.store.seed("foreign",2L,"foreign body","PENDING");
  mvc.perform(get("/api/memory").param("userId","2").param("size","1000").header("Authorization","Bearer "+jwt.generateToken(1L,"owner"))).andExpect(jsonPath("$.data.size").value(100)).andExpect(jsonPath("$.data.total").value(25)).andExpect(jsonPath("$.data.list[0].content_hash").doesNotExist()).andExpect(jsonPath("$.data.list[0].contentHash").doesNotExist()).andExpect(jsonPath("$.data.list[0].claimToken").doesNotExist());
  mvc.perform(post("/api/memory/retry").param("limit","999").param("userId","2").header("Authorization","Bearer "+jwt.generateToken(1L,"owner"))).andExpect(jsonPath("$.data.processed").value(20));verify(limits).check(1L,"memory-retry",3);verify(f.provider,times(20)).ensureAvailable(anyBoolean());verifyNoInteractions(f.embeddings);org.junit.jupiter.api.Assertions.assertEquals(0,f.store.rows.get("foreign").getAttemptCount());
 }
 @Test void listReturnsDegradedAvailableFalseAndSupportsSearchKeyword() throws Exception {
  String token = "Bearer " + jwt.generateToken(1L, "owner");
  f.store.seed("match", 1L, "100% pass_case", "READY");
  f.store.seed("other", 1L, "100X pass case", "READY");
  mvc.perform(get("/api/memory").param("q", "100% pass_").header("Authorization", token))
          .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200))
          .andExpect(jsonPath("$.data.available").value(true))
          .andExpect(jsonPath("$.data.total").value(1))
          .andExpect(jsonPath("$.data.list[0].content").value("100% pass_case"));

  f.store.present = false;
  mvc.perform(get("/api/memory").header("Authorization", token))
          .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200))
          .andExpect(jsonPath("$.data.available").value(false))
          .andExpect(jsonPath("$.data.total").value(0))
          .andExpect(jsonPath("$.data.list").isEmpty());
 }
 @Test void createAndUpdateMemoryUseWriteRateLimitAndValidateBoundaries() throws Exception {
  String token = "Bearer " + jwt.generateToken(1L, "owner");
  when(f.provider.ensureAvailable(anyBoolean())).thenReturn(true);
  when(f.provider.upsert(any(), any())).thenReturn(true);

  mvc.perform(post("/api/memory").header("Authorization", token)
                  .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"  new durable note  \"}"))
          .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200))
          .andExpect(jsonPath("$.data.content").value("new durable note"))
          .andExpect(jsonPath("$.data.state").value("READY"));
  verify(limits).check(1L, "memory-write", 20);

  String createdId = f.store.rows.keySet().iterator().next();
  mvc.perform(put("/api/memory/" + createdId).header("Authorization", token)
                  .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"  updated durable note  \"}"))
          .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200))
          .andExpect(jsonPath("$.data.id").value(createdId))
          .andExpect(jsonPath("$.data.content").value("updated durable note"))
          .andExpect(jsonPath("$.data.state").value("READY"));
  verify(limits, times(2)).check(1L, "memory-write", 20);

  mvc.perform(post("/api/memory").header("Authorization", token)
                  .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"   \"}"))
          .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(500))
          .andExpect(jsonPath("$.message").value("记忆内容不能为空"));

  f.store.present = false;
  mvc.perform(post("/api/memory").header("Authorization", token)
                  .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"blocked\"}"))
          .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(500))
          .andExpect(jsonPath("$.message").value("记忆持久化暂不可用"));
 }
 @Test void blankQueryPreservesLegacyFourArgListCallContract() throws Exception {
  DurableMemoryService mockedService = mock(DurableMemoryService.class);
  AdminService admin = mock(AdminService.class);
  RateLimitService rate = mock(RateLimitService.class);
  when(mockedService.list(1L, 1, 10, false)).thenReturn(new com.yansheng.aiknowledgebase.vo.MemoryPageVO(true, 1, 10, 0L, java.util.List.of()));
  when(mockedService.list(1L, 1, 10, false, "kw")).thenReturn(new com.yansheng.aiknowledgebase.vo.MemoryPageVO(true, 1, 10, 0L, java.util.List.of()));

  MockMvc isolated = MockMvcBuilders.standaloneSetup(new MemoryController(mockedService, admin, rate))
          .setControllerAdvice(new GlobalExceptionHandler())
          .addFilter(new JwtAuthenticationFilter(jwt))
          .build();
  String token = "Bearer " + jwt.generateToken(1L, "owner");

  isolated.perform(get("/api/memory").param("q", "   ").header("Authorization", token)).andExpect(status().isOk());
  verify(mockedService).list(1L, 1, 10, false);
  verify(mockedService, never()).list(anyLong(), anyInt(), anyInt(), anyBoolean(), anyString());

  isolated.perform(get("/api/memory").param("q", "kw").header("Authorization", token)).andExpect(status().isOk());
  verify(mockedService).list(1L, 1, 10, false, "kw");
 }
}

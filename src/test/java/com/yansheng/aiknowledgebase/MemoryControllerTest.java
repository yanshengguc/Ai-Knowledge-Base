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
 @Test void authenticatedOwnerSeesPersistenceAvailability()throws Exception{mvc.perform(get("/api/memory/status").header("Authorization","Bearer "+jwt.generateToken(1L,"owner"))).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200)).andExpect(jsonPath("$.data.available").value(true));}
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
}

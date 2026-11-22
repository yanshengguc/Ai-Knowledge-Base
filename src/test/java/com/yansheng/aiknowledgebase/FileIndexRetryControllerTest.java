package com.yansheng.aiknowledgebase;
import com.yansheng.aiknowledgebase.config.JwtAuthenticationFilter;
import com.yansheng.aiknowledgebase.controller.FileController;
import com.yansheng.aiknowledgebase.handler.GlobalExceptionHandler;
import com.yansheng.aiknowledgebase.utils.JwtUtil;
import com.yansheng.aiknowledgebase.utils.UserContext;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import java.util.Map;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.mockito.Mockito.*;

/** Real JWT filter/controller/service, controlled local storage and providers only. */
class FileIndexRetryControllerTest {
    private final JwtUtil jwt = new JwtUtil("offline-index-retry-fixture-key-at-least-32-bytes");
    private IndexingCompletionStateTest.Fixture f;
    private MockMvc mvc;
    private FileController controller;
    @BeforeEach void setup() {
        f = new IndexingCompletionStateTest.Fixture(); f.old(7L);
        controller = new FileController(); ReflectionTestUtils.setField(controller,"fileService",f.uploadsService);
        mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new GlobalExceptionHandler())
                .addFilter(new JwtAuthenticationFilter(jwt)).build();
    }
    @AfterEach void cleanup() { UserContext.remove(); }
    @Test void successIsAnAuthenticatedIdempotentPostWithoutRestartingIndex() throws Exception {
        mvc.perform(post("/api/file/7/retry-index").header("Authorization","Bearer "+jwt.generateToken(1L,"owner")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.status").value("SUCCESS"));
        verifyNoInteractions(f.embeddings,f.store);
    }
    @Test void noTokenCannotStartRetry() throws Exception {
        mvc.perform(post("/api/file/7/retry-index")).andExpect(status().isUnauthorized());
    }
    @Test void foreignUserReceivesBusinessRejectionRatherThanStartingWork() throws Exception {
        mvc.perform(post("/api/file/7/retry-index").header("Authorization","Bearer "+jwt.generateToken(2L,"other")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.message").value("权限不足"));
        verifyNoInteractions(f.embeddings,f.store);
        org.junit.jupiter.api.Assertions.assertEquals("SUCCESS",f.rows.get(7L).getStatus());
    }
    private AnnotationConfigApplicationContext enableRecovery() {
        var context=new AnnotationConfigApplicationContext();var props=context.getEnvironment().getPropertySources();props.remove("systemEnvironment");props.remove("systemProperties");props.addFirst(new MapPropertySource("controlled-recovery",Map.of("indexing.retry-recovery.enabled","true","indexing.retry-recovery.lease-seconds","900")));context.registerBean(com.yansheng.aiknowledgebase.service.FileOperationClaims.class,()->f.operations.ops);context.refresh();return context;
    }
    @Test void recoveryJwtChecksCurrentUserAndFileOwnerEvenForAnOldSuccessToken() throws Exception {
        try(var context=enableRecovery()) {
            f.operations.ownerAlive=false;
            mvc.perform(post("/api/file/7/retry-index").header("Authorization","Bearer "+jwt.generateToken(1L,"owner")))
                    .andExpect(jsonPath("$.code").value(500)).andExpect(jsonPath("$.message").value("权限不足或用户已失效"));
            f.operations.ownerAlive=true;f.rows.get(7L).setUserId(2L);
            mvc.perform(post("/api/file/7/retry-index").header("Authorization","Bearer "+jwt.generateToken(1L,"owner")))
                    .andExpect(jsonPath("$.code").value(500)).andExpect(jsonPath("$.message").value("权限不足"));
            verifyNoInteractions(f.embeddings,f.store);
        }
    }
    @Test void recoveryAnonymousAndForeignJwtCannotChangeTaskOrStartProvider() throws Exception {
        try(var context=enableRecovery()) {
            f.rows.get(7L).setStatus("FAILED");f.rows.get(7L).setFailureStage("INDEX");
            mvc.perform(post("/api/file/7/retry-index")).andExpect(status().isUnauthorized());
            mvc.perform(post("/api/file/7/retry-index").header("Authorization","Bearer "+jwt.generateToken(2L,"other")))
                    .andExpect(jsonPath("$.code").value(500)).andExpect(jsonPath("$.message").value("权限不足或用户已失效"));
            org.junit.jupiter.api.Assertions.assertEquals("FAILED",f.rows.get(7L).getStatus());org.junit.jupiter.api.Assertions.assertNull(f.rows.get(7L).getClaimToken());verifyNoInteractions(f.embeddings,f.store);
        }
    }
    private java.util.List<Runnable> queueRecovery() {
        java.util.List<Runnable> queue=new java.util.ArrayList<>();
        var service=new com.yansheng.aiknowledgebase.service.impl.FileServiceImpl(mock(com.yansheng.aiknowledgebase.service.DocumentService.class),f.oss,f.knowledge,f.files,f.chunks,queue::add,f.retrieval,f.store);
        service.setFileOperations(f.operations.ops);service.setIndexingService(new com.yansheng.aiknowledgebase.service.impl.IndexingServiceImpl(f.embeddings,f.store,f.chunks,1));ReflectionTestUtils.setField(controller,"fileService",service);
        when(f.files.hasSavedChunks(7L)).thenAnswer(c->!f.local.getOrDefault(7L,java.util.List.of()).isEmpty());
        return queue;
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"foreign","deleted"})
    void emptySourceStillRequiresCurrentDatabasePermissionBeforeAnySourceQuery(String actor) throws Exception {
        try(var context=enableRecovery()) {
            var queue=queueRecovery();f.rows.get(7L).setStatus("FAILED");f.rows.get(7L).setFailureStage("INDEX");f.local.clear();if(actor.equals("deleted"))f.operations.ownerAlive=false;
            mvc.perform(post("/api/file/7/retry-index").header("Authorization","Bearer "+jwt.generateToken(actor.equals("foreign")?2L:1L,actor.equals("foreign")?"other":"owner")))
                    .andExpect(jsonPath("$.code").value(500)).andExpect(jsonPath("$.message").value("权限不足或用户已失效"));
            org.junit.jupiter.api.Assertions.assertTrue(queue.isEmpty());org.junit.jupiter.api.Assertions.assertEquals("FAILED",f.rows.get(7L).getStatus());org.junit.jupiter.api.Assertions.assertNull(f.rows.get(7L).getClaimToken());
            verify(f.files,never()).hasSavedChunks(anyLong());verifyNoInteractions(f.chunks,f.embeddings,f.store);
        }
    }
    @Test void authorizedEmptySourceAndAnonymousCannotClaimOrQueue() throws Exception {
        try(var context=enableRecovery()) {
            var queue=queueRecovery();f.rows.get(7L).setStatus("FAILED");f.rows.get(7L).setFailureStage("INDEX");f.local.clear();
            mvc.perform(post("/api/file/7/retry-index")).andExpect(status().isUnauthorized());
            mvc.perform(post("/api/file/7/retry-index").header("Authorization","Bearer "+jwt.generateToken(1L,"owner")))
                    .andExpect(jsonPath("$.code").value(500)).andExpect(jsonPath("$.message").value("没有已保存切片，无法重试索引"));
            org.junit.jupiter.api.Assertions.assertTrue(queue.isEmpty());org.junit.jupiter.api.Assertions.assertEquals("FAILED",f.rows.get(7L).getStatus());org.junit.jupiter.api.Assertions.assertNull(f.rows.get(7L).getClaimToken());
            verify(f.files).hasSavedChunks(7L);verify(f.files,never()).claimRetryRecovery(anyLong(),anyLong(),anyLong(),nullable(String.class),anyString(),anyInt());verifyNoInteractions(f.chunks,f.embeddings,f.store);
        }
    }
}

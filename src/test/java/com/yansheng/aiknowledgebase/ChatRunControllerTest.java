package com.yansheng.aiknowledgebase;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yansheng.aiknowledgebase.common.chat.ChatRunRegistry;
import com.yansheng.aiknowledgebase.controller.ChatController;
import com.yansheng.aiknowledgebase.dto.ChatDTO;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.service.*;
import com.yansheng.aiknowledgebase.utils.UserContext;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.springframework.http.MediaType;

class ChatRunControllerTest {
    @Test void plainAndAgentStreamsSerializeEveryWhitespacePreservingTokenLine() throws Exception {
        for (boolean agent : new boolean[]{false, true}) {
            ChatService service = mock(ChatService.class);
            String token = " first  \r\n\tindented\r\n\r\n  last \t\r";
            doAnswer(call -> {
                call.<java.util.function.Consumer<String>>getArgument(2).accept(token);
                call.<java.util.function.Consumer<java.util.List<com.yansheng.aiknowledgebase.entity.SearchResult>>>getArgument(agent ? 4 : 3).accept(java.util.List.of());
                return null;
            }).when(service).streamAsk(anyLong(), anyString(), any(), any(), anyBoolean(), any());
            doAnswer(call -> {
                call.<java.util.function.Consumer<String>>getArgument(2).accept(token);
                call.<java.util.function.Consumer<java.util.List<com.yansheng.aiknowledgebase.entity.SearchResult>>>getArgument(4).accept(java.util.List.of());
                return null;
            }).when(service).streamAskWithAgent(anyLong(), anyString(), any(), any(), any(), any());
            ChatRunRegistry runs = new ChatRunRegistry(300000);
            ChatController controller = new ChatController(service, mock(RateLimitService.class),
                    mock(ChatQuotaService.class), new ObjectMapper(), runs);
            Long userId = 27L;
            String runId = runs.reserve(userId).id();
            MockMvc mvc = MockMvcBuilders.standaloneSetup(controller).build();
            UserEntity user = new UserEntity(); user.setId(userId); user.setUsername("learner");
            UserContext.set(user);
            try {
                String requestBody = "{\"message\":\"question\",\"enableAgent\":" + agent + ",\"runId\":\"" + runId + "\"}";
                MvcResult initial = mvc.perform(post("/api/chat/stream").contentType(MediaType.APPLICATION_JSON).content(requestBody))
                        .andExpect(request().asyncStarted()).andReturn();
                initial.getAsyncResult(5000);
                String body = mvc.perform(asyncDispatch(initial)).andReturn().getResponse().getContentAsString().replace("\r\n", "\n");
                assertTrue(body.contains("event:run\n"), body);
                assertTrue(body.contains("event:refs\ndata:[]\n\n"), body);
                assertTrue(body.contains("event:token\ndata:  first  \ndata: \tindented\ndata: \ndata:   last \t\ndata: \n\n"), body);
            } finally { UserContext.remove(); runs.close(); }
        }
    }

    @Test void agentStreamReturnsBeforeModelWorkFinishesSoTheBrowserCanInterruptIt() {
        ChatService service = mock(ChatService.class);
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(call -> { release.await(); return null; }).when(service)
                .streamAskWithAgent(anyLong(), anyString(), any(), any(), any(), any());
        ChatRunRegistry runs = new ChatRunRegistry(300000);
        ChatController controller = new ChatController(service, mock(RateLimitService.class),
                mock(ChatQuotaService.class), new ObjectMapper(), runs);
        ChatDTO dto = new ChatDTO(); dto.setMessage("question"); dto.setEnableAgent(true);
        try {
            assertTimeoutPreemptively(Duration.ofSeconds(1), () -> {
                UserEntity user = new UserEntity(); user.setId(5L); user.setUsername("learner");
                UserContext.set(user);
                try { assertNotNull(controller.stream(dto)); }
                finally { UserContext.remove(); }
            });
        } finally { release.countDown(); runs.close(); }
    }
}

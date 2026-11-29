package com.yansheng.aiknowledgebase;

import com.yansheng.aiknowledgebase.entity.FileEntity;
import com.yansheng.aiknowledgebase.entity.KnowledgeEntity;
import com.yansheng.aiknowledgebase.entity.OutlineNodeEntity;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.ChunkMapper;
import com.yansheng.aiknowledgebase.mapper.FileMapper;
import com.yansheng.aiknowledgebase.mapper.KnowledgeMapper;
import com.yansheng.aiknowledgebase.mapper.OutlineMapper;
import com.yansheng.aiknowledgebase.service.DocumentService;
import com.yansheng.aiknowledgebase.service.FileOperationClaims;
import com.yansheng.aiknowledgebase.service.OssService;
import com.yansheng.aiknowledgebase.service.RetrievalService;
import com.yansheng.aiknowledgebase.service.VectorStoreService;
import com.yansheng.aiknowledgebase.service.impl.FileServiceImpl;
import com.yansheng.aiknowledgebase.service.impl.GenerationServiceImpl;
import com.yansheng.aiknowledgebase.service.impl.OutlineIndexServiceImpl;
import com.yansheng.aiknowledgebase.utils.HttpRetryUtil;
import com.yansheng.aiknowledgebase.utils.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.multipart.MultipartFile;
import reactor.core.publisher.Flux;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class UploadGenerationAndOutlineGuardTest {

    private DocumentService documentService;
    private OssService ossService;
    private KnowledgeMapper knowledgeMapper;
    private FileMapper fileMapper;
    private ChunkMapper chunkMapper;
    private Executor executor;
    private RetrievalService retrievalService;
    private VectorStoreService vectorStoreService;
    private FileServiceImpl fileService;

    private OpenAiChatModel openAiChatModel;
    private GenerationServiceImpl generationService;

    private OutlineMapper outlineMapper;
    private OutlineIndexServiceImpl outlineIndexService;

    @BeforeEach
    void setUp() {
        documentService = mock(DocumentService.class);
        ossService = mock(OssService.class);
        knowledgeMapper = mock(KnowledgeMapper.class);
        fileMapper = mock(FileMapper.class);
        chunkMapper = mock(ChunkMapper.class);
        executor = mock(Executor.class);
        retrievalService = mock(RetrievalService.class);
        vectorStoreService = mock(VectorStoreService.class);

        fileService = new FileServiceImpl(
                documentService,
                ossService,
                knowledgeMapper,
                fileMapper,
                chunkMapper,
                executor,
                retrievalService,
                vectorStoreService
        );
        fileService.setFileOperations(new FileOperationClaims(fileMapper, null));

        UserEntity user = new UserEntity();
        user.setId(1L);
        user.setUsername("tester");
        UserContext.set(user);

        KnowledgeEntity knowledge = new KnowledgeEntity();
        knowledge.setId(10L);
        knowledge.setUserId(1L);
        knowledge.setAuthor("tester");
        when(knowledgeMapper.selectById(10L)).thenReturn(knowledge);
        when(fileMapper.selectFileByKnowledgeId(10L)).thenReturn(List.of());
        when(fileMapper.hasFailureStageColumn()).thenReturn(1);
        when(fileMapper.updateStatusWithStage(anyLong(), anyString(), any(), any())).thenReturn(1);
        when(fileMapper.updateStatus(anyLong(), anyString(), any())).thenReturn(1);
        doAnswer(inv -> {
            FileEntity entity = inv.getArgument(0);
            entity.setId(100L);
            return null;
        }).when(fileMapper).saveFile(any());

        openAiChatModel = mock(OpenAiChatModel.class);
        generationService = new GenerationServiceImpl(openAiChatModel, new HttpRetryUtil());

        outlineMapper = mock(OutlineMapper.class);
        outlineIndexService = new OutlineIndexServiceImpl(
                outlineMapper,
                chunkMapper,
                fileMapper,
                knowledgeMapper,
                ossService,
                mock(PlatformTransactionManager.class)
        );
        when(outlineMapper.insertNodes(anyList())).thenAnswer(inv -> {
            List<OutlineNodeEntity> nodes = inv.getArgument(0);
            for (int i = 0; i < nodes.size(); i++) {
                nodes.get(i).setId(500L + i);
            }
            return nodes.size();
        });
    }

    @AfterEach
    void tearDown() {
        UserContext.remove();
    }

    private MultipartFile mockFile(String name, String contentType, byte[] bytes) throws IOException {
        MultipartFile file = mock(MultipartFile.class);
        when(file.isEmpty()).thenReturn(false);
        when(file.getSize()).thenReturn(128L);
        when(file.getOriginalFilename()).thenReturn(name);
        when(file.getContentType()).thenReturn(contentType);
        when(file.getBytes()).thenReturn(bytes);
        return file;
    }

    @Test
    void uploadFile_overlongFilenameRejectedBeforeOssUpload() throws IOException {
        MultipartFile tooLong = mockFile("a".repeat(253) + ".md", "text/markdown", new byte[]{1, 2});

        assertThrows(BusinessException.class, () -> fileService.uploadFile(tooLong, 10L));
        verifyNoInteractions(ossService);
        verify(fileMapper, never()).saveFile(any());

        MultipartFile exactBoundary = mockFile("a".repeat(252) + ".md", "text/markdown", new byte[]{1, 2});
        when(ossService.upload(exactBoundary)).thenReturn("https://cdn.example/exact.md");
        doAnswer(inv -> null).when(executor).execute(any());

        FileEntity saved = fileService.uploadFile(exactBoundary, 10L);
        assertNotNull(saved);
        assertEquals(255, saved.getFileName().length());
        verify(ossService).upload(exactBoundary);
        verify(fileMapper).saveFile(any());
    }

    @Test
    void uploadFile_overlongContentTypeRejectedBeforeOssUpload() throws IOException {
        MultipartFile tooLongType = mockFile("doc.md", "text/" + "x".repeat(251), new byte[]{1, 2});

        assertThrows(BusinessException.class, () -> fileService.uploadFile(tooLongType, 10L));
        verifyNoInteractions(ossService);
        verify(fileMapper, never()).saveFile(any());
    }

    @Test
    void uploadFile_overlongOssUrlCleansUpOssAndRejectsBeforeSaveFile() throws IOException {
        MultipartFile file = mockFile("doc.md", "text/markdown", new byte[]{1, 2});
        String overlongUrl = "https://cdn.example/" + "x".repeat(490);
        when(ossService.upload(file)).thenReturn(overlongUrl);

        assertThrows(BusinessException.class, () -> fileService.uploadFile(file, 10L));
        verify(ossService).delete(overlongUrl);
        verify(fileMapper, never()).saveFile(any());
    }

    @Test
    void uploadFile_executorRejectionMarksFileFailedAndThrowsBusinessException() throws IOException {
        MultipartFile file = mockFile("doc.md", "text/markdown", new byte[]{1, 2});
        when(ossService.upload(file)).thenReturn("https://cdn.example/doc.md");
        doThrow(new RejectedExecutionException("queue full")).when(executor).execute(any());

        assertThrows(BusinessException.class, () -> fileService.uploadFile(file, 10L));
        verify(fileMapper).updateStatusWithStage(eq(100L), eq("FAILED"), anyString(), eq("UNKNOWN"));
    }

    @Test
    void uploadFile_readBytesIoExceptionMarksFileFailedAndThrowsBusinessException() throws IOException {
        MultipartFile file = mockFile("doc.md", "text/markdown", new byte[]{1, 2});
        when(ossService.upload(file)).thenReturn("https://cdn.example/doc.md");
        when(file.getBytes()).thenThrow(new IOException("disk read error"));

        BusinessException ex = assertThrows(BusinessException.class, () -> fileService.uploadFile(file, 10L));
        assertEquals("文件读取失败", ex.getMessage());
        verify(fileMapper).updateStatusWithStage(eq(100L), eq("FAILED"), eq("文件读取失败"), eq("UNKNOWN"));
    }

    @Test
    void generate_partialUsageWithNullCompletionTokensReturnsAnswerWithoutNpe() {
        Usage usage = mock(Usage.class);
        when(usage.getPromptTokens()).thenReturn(12);
        when(usage.getCompletionTokens()).thenReturn(null);
        ChatResponseMetadata metadata = mock(ChatResponseMetadata.class);
        when(metadata.getUsage()).thenReturn(usage);
        ChatResponse response = new ChatResponse(List.of(new Generation(new AssistantMessage("ok-answer"))), metadata);
        when(openAiChatModel.call(any(Prompt.class))).thenReturn(response);

        AtomicLong promptTokens = new AtomicLong(-1);
        AtomicLong completionTokens = new AtomicLong(-1);
        String answer = generationService.generate("question", (p, c) -> {
            promptTokens.set(p);
            completionTokens.set(c);
        });

        assertEquals("ok-answer", answer);
        assertEquals(12L, promptTokens.get());
        assertEquals(0L, completionTokens.get());
    }

    @Test
    void generate_partialUsageWithNullPromptTokensReturnsAnswerWithoutNpe() {
        Usage usage = mock(Usage.class);
        when(usage.getPromptTokens()).thenReturn(null);
        when(usage.getCompletionTokens()).thenReturn(25);
        ChatResponseMetadata metadata = mock(ChatResponseMetadata.class);
        when(metadata.getUsage()).thenReturn(usage);
        ChatResponse response = new ChatResponse(List.of(new Generation(new AssistantMessage("ok-answer-2"))), metadata);
        when(openAiChatModel.call(any(Prompt.class))).thenReturn(response);

        AtomicLong promptTokens = new AtomicLong(-1);
        AtomicLong completionTokens = new AtomicLong(-1);
        String answer = generationService.generate("question", (p, c) -> {
            promptTokens.set(p);
            completionTokens.set(c);
        });

        assertEquals("ok-answer-2", answer);
        assertEquals(0L, promptTokens.get());
        assertEquals(25L, completionTokens.get());
    }

    @Test
    void generateStream_nullMetadataAndPartialUsageCompleteWithoutNpe() {
        ChatResponse nullMetaChunk = mock(ChatResponse.class);
        when(nullMetaChunk.getMetadata()).thenReturn(null);
        when(nullMetaChunk.getResult()).thenReturn(null);

        ChatResponse textChunk = new ChatResponse(List.of(new Generation(new AssistantMessage("stream-ok"))));

        Usage finalUsage = mock(Usage.class);
        when(finalUsage.getTotalTokens()).thenReturn(15);
        when(finalUsage.getPromptTokens()).thenReturn(15);
        when(finalUsage.getCompletionTokens()).thenReturn(null);
        ChatResponseMetadata finalMetadata = mock(ChatResponseMetadata.class);
        when(finalMetadata.getUsage()).thenReturn(finalUsage);
        ChatResponse usageChunk = new ChatResponse(List.of(), finalMetadata);

        when(openAiChatModel.stream(any(Prompt.class))).thenReturn(Flux.just(nullMetaChunk, textChunk, usageChunk));

        AtomicLong promptTokens = new AtomicLong(-1);
        AtomicLong completionTokens = new AtomicLong(-1);
        List<String> collected = generationService.generateStream("question", (p, c) -> {
            promptTokens.set(p);
            completionTokens.set(c);
        }).collectList().block();

        assertEquals(List.of("stream-ok"), collected);
        assertEquals(15L, promptTokens.get());
        assertEquals(0L, completionTokens.get());
    }

    @Test
    void outlineIndexFile_truncatesOverlongTitleAndHeadingPathSafely() {
        String surrogateBoundaryTitle = "a".repeat(499) + "\uD83D\uDE00" + "b".repeat(20);
        String h1 = "H1_" + "x".repeat(340);
        String h2 = "H2_" + "y".repeat(340);
        String h3 = "H3_" + "z".repeat(340);
        String markdown = String.join("\n",
                "# " + h1,
                "## " + h2,
                "### " + h3,
                "# " + surrogateBoundaryTitle,
                "body"
        );
        when(chunkMapper.selectByFileId(11L)).thenReturn(List.of());

        outlineIndexService.indexFile(11L, markdown);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<OutlineNodeEntity>> captor = ArgumentCaptor.forClass(List.class);
        verify(outlineMapper).insertNodes(captor.capture());
        List<OutlineNodeEntity> inserted = captor.getValue();
        assertEquals(4, inserted.size());

        for (OutlineNodeEntity node : inserted) {
            assertTrue(node.getTitle().length() <= 500, "title exceeds 500: " + node.getTitle().length());
            assertTrue(node.getHeadingPath().length() <= 1000, "headingPath exceeds 1000: " + node.getHeadingPath().length());
            assertFalse(Character.isHighSurrogate(node.getTitle().charAt(node.getTitle().length() - 1)),
                    "title ends with lone high surrogate");
            assertFalse(Character.isHighSurrogate(node.getHeadingPath().charAt(node.getHeadingPath().length() - 1)),
                    "headingPath ends with lone high surrogate");
        }
        assertEquals(499, inserted.get(3).getTitle().length());
        assertEquals(1000, inserted.get(2).getHeadingPath().length());
    }

    @Test
    void outlineRebuild_withOverlongHeadingSucceedsWithTruncatedFields() {
        FileEntity file = new FileEntity();
        file.setId(7L);
        file.setKnowledgeId(10L);
        file.setFileName("long.md");
        file.setFileUrl("https://cdn.example/long.md");
        when(fileMapper.selectById(7L)).thenReturn(file);
        when(chunkMapper.selectByFileId(7L)).thenReturn(List.of());
        when(ossService.getContent("https://cdn.example/long.md")).thenReturn("# " + "t".repeat(600) + "\nbody");

        int count = outlineIndexService.rebuild(7L);

        assertEquals(1, count);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<OutlineNodeEntity>> captor = ArgumentCaptor.forClass(List.class);
        verify(outlineMapper).insertNodes(captor.capture());
        OutlineNodeEntity node = captor.getValue().get(0);
        assertEquals(500, node.getTitle().length());
        assertTrue(node.getHeadingPath().length() <= 1000);
    }
}

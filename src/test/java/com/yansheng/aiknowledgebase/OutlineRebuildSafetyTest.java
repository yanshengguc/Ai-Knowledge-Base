package com.yansheng.aiknowledgebase;

import com.yansheng.aiknowledgebase.entity.*;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.*;
import com.yansheng.aiknowledgebase.service.OssService;
import com.yansheng.aiknowledgebase.service.impl.OutlineIndexServiceImpl;
import com.yansheng.aiknowledgebase.utils.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OutlineRebuildSafetyTest {
    private final OutlineMapper outlines = mock(OutlineMapper.class);
    private final ChunkMapper chunks = mock(ChunkMapper.class);
    private final FileMapper files = mock(FileMapper.class);
    private final KnowledgeMapper knowledge = mock(KnowledgeMapper.class);
    private final OssService oss = mock(OssService.class);
    private final OutlineIndexServiceImpl service = new OutlineIndexServiceImpl(outlines, chunks, files, knowledge, oss,
            mock(org.springframework.transaction.PlatformTransactionManager.class));
    private FileEntity file;

    @BeforeEach
    void ownerAndOriginal() {
        UserEntity owner = new UserEntity();
        owner.setId(1L);
        owner.setUsername("owner");
        UserContext.set(owner);
        KnowledgeEntity entry = new KnowledgeEntity();
        entry.setUserId(1L);
        entry.setAuthor("owner");
        when(knowledge.selectById(3L)).thenReturn(entry);
        file = new FileEntity();
        file.setId(7L);
        file.setKnowledgeId(3L);
        file.setFileName("学习.md");
        file.setFileUrl("https://bucket.example/learning.md");
        when(files.selectById(7L)).thenReturn(file);
        when(oss.getContent(file.getFileUrl())).thenReturn("# 入门\n正文。");
        when(outlines.insertNodes(anyList())).thenAnswer(call -> {
            List<OutlineNodeEntity> nodes = call.getArgument(0);
            for (int i = 0; i < nodes.size(); i++) nodes.get(i).setId(501L + i);
            return nodes.size();
        });
    }

    @AfterEach
    void clearOwner() { UserContext.remove(); }

    @Test
    void unchangedNavigationPreservesNodeIdsAndReferences() {
        OutlineNodeEntity node = existingNode();
        when(outlines.selectNodesByFileId(7L)).thenReturn(List.of(node));
        when(chunks.selectByFileId(7L)).thenReturn(List.of(existingChunk()));
        OutlineChunkRefEntity ref = new OutlineChunkRefEntity();
        ref.setNodeId(100L); ref.setChunkId(1001L); ref.setChunkIndex(0);
        when(outlines.selectRefsByFileId(7L)).thenReturn(List.of(ref));

        assertEquals(1, service.rebuild(7L));

        verify(outlines, never()).deleteNodesByFileId(anyLong());
        verify(outlines, never()).insertNodes(anyList());
        verify(outlines, never()).insertRefs(anyList());
        assertEquals(100L, node.getId());
    }

    @Test
    void sourceWithoutHeadingsCannotEraseExistingNavigation() {
        when(oss.getContent(file.getFileUrl())).thenReturn("正文但没有标题。");

        assertThrows(BusinessException.class, () -> service.rebuild(7L));

        verifyNoInteractions(outlines, chunks);
    }

    @Test
    void noteWithoutOriginalHasActionableFailureInsteadOfOssNullRead() {
        file.setFileType("text/markdown;source=manual");
        file.setFileUrl(null);

        BusinessException failure = assertThrows(BusinessException.class, () -> service.rebuild(7L));

        assertTrue(failure.getMessage().contains("原文"));
        assertTrue(failure.getMessage().contains("上传"));
        verifyNoInteractions(outlines, chunks);
        verify(oss, never()).getContent(any());
    }

    @Test
    void missingReferencesAreRepairedInsteadOfAcceptingMatchingTitlesAlone() {
        when(outlines.selectNodesByFileId(7L)).thenReturn(List.of(existingNode()));
        when(outlines.selectRefsByFileId(7L)).thenReturn(List.of());
        when(chunks.selectByFileId(7L)).thenReturn(List.of(existingChunk()));

        assertEquals(1, service.rebuild(7L));

        verify(outlines).insertRefs(argThat(refs -> refs.size() == 1
                && refs.get(0).getNodeId().equals(501L)
                && refs.get(0).getChunkId().equals(1001L)
                && refs.get(0).getChunkIndex().equals(0)));
    }

    @Test
    void nonOwnerIsRejectedBeforeAnyOriginalOrNavigationAccess() {
        UserEntity stranger = new UserEntity(); stranger.setId(2L); stranger.setUsername("stranger"); UserContext.set(stranger);

        assertThrows(BusinessException.class, () -> service.rebuild(7L));

        verifyNoInteractions(oss, outlines, chunks);
    }

    @Test
    void unreadableOriginalDoesNotClearNavigation() {
        when(oss.getContent(file.getFileUrl())).thenThrow(new BusinessException("原文读取失败"));

        assertThrows(BusinessException.class, () -> service.rebuild(7L));

        verifyNoInteractions(outlines, chunks);
    }

    private OutlineNodeEntity existingNode() {
        OutlineNodeEntity node = new OutlineNodeEntity();
        node.setId(100L); node.setFileId(7L); node.setNodeIndex(0); node.setLevel(1);
        node.setTitle("入门"); node.setHeadingPath("入门"); node.setSourceStartOffset(0); node.setSourceEndOffset(4);
        return node;
    }

    private ChunkEntity existingChunk() {
        ChunkEntity chunk = new ChunkEntity();
        chunk.setId(1001L); chunk.setFileId(7L); chunk.setChunkIndex(0);
        chunk.setContent("# 入门\n正文。"); chunk.setContentLength(8);
        return chunk;
    }
}

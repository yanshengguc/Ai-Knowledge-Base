package com.yansheng.aiknowledgebase;

import com.yansheng.aiknowledgebase.entity.ChunkEntity;
import com.yansheng.aiknowledgebase.service.*;
import com.yansheng.aiknowledgebase.service.impl.DocumentServiceImpl;
import com.yansheng.aiknowledgebase.service.parser.ParserFactory;
import com.yansheng.aiknowledgebase.service.splitter.DocumentSplitter;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DocumentNoteOutlineTest {
    private final DocumentSplitter splitter = mock(DocumentSplitter.class);
    private final ChunkService chunks = mock(ChunkService.class);
    private final IndexingService indexing = mock(IndexingService.class);
    private final OutlineIndexService outlines = mock(OutlineIndexService.class);
    private final DocumentServiceImpl service = new DocumentServiceImpl(
            mock(ParserFactory.class), splitter, chunks, indexing, outlines);
    private final String markdown = "# 认证与授权\n\n身份验证通过后，仍须核对资源属于谁。";

    private List<ChunkEntity> prepare() {
        List<String> text = List.of(markdown);
        List<ChunkEntity> saved = List.of(new ChunkEntity());
        when(splitter.split(markdown)).thenReturn(text);
        when(chunks.saveChunks(7L, text)).thenReturn(saved);
        return saved;
    }

    @Test void newMarkdownNoteBecomesAChapterAfterItsChunksAreStored() {
        List<ChunkEntity> saved = prepare();
        service.indexPlainText(7L, markdown);
        var order = inOrder(chunks, indexing, outlines);
        order.verify(chunks).saveChunks(7L, List.of(markdown));
        order.verify(indexing).indexChunks(7L, saved);
        order.verify(outlines).indexFile(7L, markdown);
    }

    @Test void optionalOutlineFailureKeepsSuccessfullyIndexedNoteUsable() {
        List<ChunkEntity> saved = prepare();
        when(outlines.indexFile(7L, markdown)).thenThrow(new IllegalStateException("outline unavailable"));
        assertDoesNotThrow(() -> service.indexPlainText(7L, markdown));
        verify(indexing).indexChunks(7L, saved);
        verify(outlines).indexFile(7L, markdown);
    }

    @Test void failedMainIndexDoesNotPretendThatTheNoteHasBeenCompleted() {
        List<ChunkEntity> saved = prepare();
        doThrow(new IllegalStateException("index failed")).when(indexing).indexChunks(7L, saved);
        assertThrows(IllegalStateException.class, () -> service.indexPlainText(7L, markdown));
        verifyNoInteractions(outlines);
    }
}

package com.yansheng.aiknowledgebase;

import com.yansheng.aiknowledgebase.entity.ChunkEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.ChunkMapper;
import com.yansheng.aiknowledgebase.service.impl.ChunkServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class ChunkServiceSaveTest {

    private ChunkMapper chunkMapper;
    private ChunkServiceImpl chunkService;

    @BeforeEach
    void setUp() {
        chunkMapper = mock(ChunkMapper.class);
        chunkService = new ChunkServiceImpl(chunkMapper);
    }

    @Test
    void saveChunksShouldRejectListOfOnlyBlankAndNullStrings() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> chunkService.saveChunks(1L, Arrays.asList(null, "", "   ", "\t\n")));
        assertEquals("切片内容不能为空", ex.getMessage());
        verify(chunkMapper, never()).insertBatch(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void saveChunksShouldSkipBlankEntriesAndInsertRemainingWithContiguousIndexes() {
        List<ChunkEntity> saved = chunkService.saveChunks(1L, Arrays.asList(" ", "first", null, "second"));

        ArgumentCaptor<List<ChunkEntity>> captor = ArgumentCaptor.forClass(List.class);
        verify(chunkMapper).insertBatch(captor.capture());

        List<ChunkEntity> inserted = captor.getValue();
        assertEquals(2, inserted.size());
        assertEquals(0, inserted.get(0).getChunkIndex());
        assertEquals("first", inserted.get(0).getContent());
        assertEquals(1, inserted.get(1).getChunkIndex());
        assertEquals("second", inserted.get(1).getContent());
        assertEquals(2, saved.size());
    }

    @Test
    void saveChunksShouldRejectNullFileIdAndEmptyList() {
        assertThrows(BusinessException.class, () -> chunkService.saveChunks(null, List.of("a")));
        assertThrows(BusinessException.class, () -> chunkService.saveChunks(1L, List.of()));
        verify(chunkMapper, never()).insertBatch(any());
    }
}

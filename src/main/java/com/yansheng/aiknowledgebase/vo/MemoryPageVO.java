package com.yansheng.aiknowledgebase.vo;

import java.util.List;

public record MemoryPageVO(boolean available, int page, int size, long total, List<MemoryRecordVO> list) {
}

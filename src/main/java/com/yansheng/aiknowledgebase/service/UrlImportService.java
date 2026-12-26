package com.yansheng.aiknowledgebase.service;

import com.yansheng.aiknowledgebase.dto.UrlImportDTO;
import com.yansheng.aiknowledgebase.vo.UrlImportResultVO;

/** 网页 URL 抓取并转为 Markdown 笔记入库 */
public interface UrlImportService {

    UrlImportResultVO importUrl(Long knowledgeId, UrlImportDTO dto);
}

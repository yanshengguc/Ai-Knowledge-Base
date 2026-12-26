package com.yansheng.aiknowledgebase.controller;

import com.yansheng.aiknowledgebase.common.Result;
import com.yansheng.aiknowledgebase.dto.KnowledgeAddDTO;
import com.yansheng.aiknowledgebase.dto.KnowledgeUpdateDTO;
import com.yansheng.aiknowledgebase.dto.NoteDTO;
import com.yansheng.aiknowledgebase.dto.UrlImportDTO;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.service.KnowledgeService;
import com.yansheng.aiknowledgebase.service.UrlImportService;
import com.yansheng.aiknowledgebase.vo.KnowledgeDetailVO;
import com.yansheng.aiknowledgebase.vo.KnowledgePageVO;
import com.yansheng.aiknowledgebase.vo.KnowledgeVO;
import com.yansheng.aiknowledgebase.vo.UrlImportResultVO;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api")
public class KnowledgeController {

    private final KnowledgeService knowledgeService;
    private UrlImportService urlImportService;

    public KnowledgeController(KnowledgeService knowledgeService) {
        this.knowledgeService = knowledgeService;
    }

    @Autowired(required = false)
    public void setUrlImportService(UrlImportService urlImportService) {
        this.urlImportService = urlImportService;
    }

    @GetMapping("/knowledge")
    public Result<List<KnowledgeVO>> getKnowledgeList() {
        return Result.success(knowledgeService.getKnowledgeList());
    }

    /** B-104 服务端分页:关键词/分类过滤下移,返回一页(默认 10 / 上限 50;旧接口保持全量不变) */
    @GetMapping("/knowledge/page")
    public Result<KnowledgePageVO> getKnowledgePage(@RequestParam(defaultValue = "1") int page,
                                                    @RequestParam(defaultValue = "10") int size,
                                                    @RequestParam(required = false) String keyword,
                                                    @RequestParam(required = false) String category) {
        return Result.success(knowledgeService.getKnowledgePage(page, size, keyword, category));
    }

    /** B-130 分类下拉候选:当前用户去重非空分类(只返回字符串数组,免为聚合选项拉全量知识) */
    @GetMapping("/knowledge/categories")
    public Result<List<String>> getKnowledgeCategories() {
        return Result.success(knowledgeService.getCategories());
    }

    @GetMapping("/knowledge/{id}")
    public Result<KnowledgeDetailVO> getKnowledgeDetail(@PathVariable Long id) throws InterruptedException {
        return Result.success(knowledgeService.getKnowledgeById(id));
    }

    @PostMapping("/knowledge")
    public Result<Void> addKnowledge(@Valid @RequestBody KnowledgeAddDTO dto) {
        knowledgeService.addKnowledge(dto);
        return Result.success();
    }

    @PutMapping("/knowledge/{id}")
    public Result<Void> updateKnowledge(@PathVariable Long id, @Valid @RequestBody KnowledgeUpdateDTO dto) {
        knowledgeService.updateKnowledge(id, dto);
        return Result.success();
    }

    @DeleteMapping("/knowledge/{id}")
    public Result<Void> deleteKnowledge(@PathVariable Long id) {
        knowledgeService.deleteKnowledge(id);
        return Result.success();
    }

    /** 写优先:在知识条目下新建 Markdown 笔记(内容同步切片+向量化,立刻可检索) */
    @PostMapping("/knowledge/{id}/note")
    public Result<Void> createNote(@PathVariable Long id, @Valid @RequestBody NoteDTO dto) {
        if (dto == null) {
            throw new BusinessException("笔记参数不能为空");
        }
        knowledgeService.createNote(id, dto.getTitle(), dto.getContent(), dto.getSource());
        return Result.success();
    }

    /** 粘贴网页 URL 一键抓取正文并转为 Markdown 笔记入库 */
    @PostMapping("/knowledge/{id}/import-url")
    public Result<UrlImportResultVO> importUrl(@PathVariable Long id,
                                               @Valid @RequestBody(required = false) UrlImportDTO dto) {
        if (id == null || id <= 0) {
            throw new BusinessException("知识库 ID 非法");
        }
        if (dto == null) {
            throw new BusinessException("导入参数不能为空");
        }
        if (urlImportService == null) {
            throw new BusinessException("URL 导入服务未启用");
        }
        return Result.success(urlImportService.importUrl(id, dto));
    }

    /** 一键导出当前用户全部知识 + 文件/笔记清单为 Markdown(数据主权) */
    @GetMapping("/knowledge/export")
    public org.springframework.http.ResponseEntity<byte[]> exportKnowledge() {
        String md = knowledgeService.exportMarkdown();
        String filename = "knowledge-export-"
                + java.time.LocalDateTime.now()
                        .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
                + ".md";
        return org.springframework.http.ResponseEntity.ok()
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + filename + "\"")
                .contentType(org.springframework.http.MediaType.TEXT_MARKDOWN)
                .body(md.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

}

package com.yansheng.aiknowledgebase.service.impl;

import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.exception.IndexingFailureException;
import com.yansheng.aiknowledgebase.service.FileOperationClaims;
import com.yansheng.aiknowledgebase.service.IndexingService;
import org.springframework.beans.factory.annotation.Autowired;
import com.yansheng.aiknowledgebase.entity.ChunkEntity;
import com.yansheng.aiknowledgebase.entity.FileEntity;
import com.yansheng.aiknowledgebase.entity.FileStatus;
import com.yansheng.aiknowledgebase.entity.KnowledgeEntity;
import com.yansheng.aiknowledgebase.mapper.ChunkMapper;
import com.yansheng.aiknowledgebase.mapper.FileMapper;
import com.yansheng.aiknowledgebase.mapper.KnowledgeMapper;
import com.yansheng.aiknowledgebase.service.DocumentService;
import com.yansheng.aiknowledgebase.service.FileService;
import com.yansheng.aiknowledgebase.service.OssService;
import com.yansheng.aiknowledgebase.service.RetrievalService;
import com.yansheng.aiknowledgebase.service.VectorStoreService;
import com.yansheng.aiknowledgebase.utils.ByteArrayMultipartFile;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.FilePageVO;
import com.yansheng.aiknowledgebase.vo.FileVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@Service
public class FileServiceImpl implements FileService {

    /** B-104 分页护栏:与管理端 admin/users 口径一致(默认 10 / 上限 50) */
    private static final int DEFAULT_PAGE_SIZE = 10;
    private static final int MAX_PAGE_SIZE = 50;
    private static final int MAX_FILE_NAME_LENGTH = 255;
    private static final int MAX_FILE_TYPE_LENGTH = 255;
    private static final int MAX_FILE_URL_LENGTH = 500;

    private final DocumentService documentService;
    private final OssService ossService;
    private final KnowledgeMapper knowledgeMapper;
    private final FileMapper fileMapper;
    private final ChunkMapper chunkMapper;
    /** 文档处理专用线程池(IO 密集长任务,避免占用 ForkJoinPool.commonPool) */
    private final Executor docProcessExecutor;
    /** 检索结果缓存失效:知识内容更新后,让旧检索结果过期 */
    private final RetrievalService retrievalService;
    /** 向量库清理:删除/覆盖时同步删 DashVector 数据,防"删了还能搜到" */
    private final VectorStoreService vectorStoreService;

    public FileServiceImpl(DocumentService documentService,
                           OssService ossService,
                           KnowledgeMapper knowledgeMapper,
                           FileMapper fileMapper,
                           ChunkMapper chunkMapper,
                           @Qualifier("docProcessExecutor") Executor docProcessExecutor,
                           RetrievalService retrievalService,
                           VectorStoreService vectorStoreService) {
        this.documentService = documentService;
        this.ossService = ossService;
        this.knowledgeMapper = knowledgeMapper;
        this.fileMapper = fileMapper;
        this.fileOperations = new FileOperationClaims(fileMapper, null);
        this.chunkMapper = chunkMapper;
        this.docProcessExecutor = docProcessExecutor;
        this.retrievalService = retrievalService;
        this.vectorStoreService = vectorStoreService;
    }

    private FileOperationClaims fileOperations;
    private IndexingService indexingService;
    @Autowired public void setFileOperations(FileOperationClaims claims) { this.fileOperations=claims; }
    @Autowired public void setIndexingService(IndexingService indexing) { this.indexingService=indexing; }

    @Override public FileVO retryIndex(Long id) {
        FileEntity file=fileMapper.selectById(id);
        if(file==null)throw new BusinessException("文件不存在");
        if (fileOperations.isRecoveryEnabled()) return retryRecoverable(id, file);
        verifyOwnership(file.getKnowledgeId());
        if("SUCCESS".equals(file.getStatus()))return getFileById(id);
        if("PROCESSING".equals(file.getStatus()))throw new BusinessException("文件处理中，请等待完成后重新查询状态");
        if(indexingService==null)throw new BusinessException("索引重试暂不可用");
        List<ChunkEntity> existing=chunkMapper.selectByFileId(id);
        if(existing==null||existing.isEmpty())throw new BusinessException("没有已保存切片，无法重试索引");
        FileEntity original=fileOperations.claimRetry(id,file.getKnowledgeId());
        if(original==null)return getFileById(id);
        Long userId=UserContext.getUserId();
        final List<ChunkEntity> saved;
        try {
            // A cleanup may have removed chunks before this claim; only the current saved source is eligible.
            saved=chunkMapper.selectByFileId(id);
            if(saved==null||saved.isEmpty())throw new BusinessException("没有已保存切片，无法重试索引");
        } catch(Exception readError) {
            log.error("索引重试占用后无法确认已保存切片，fileId={}",id,readError);
            String reason=readError instanceof BusinessException?readError.getMessage():"已保存切片读取失败，请稍后重试";
            try { fileOperations.finishRetry(id,original.getKnowledgeId(),"FAILED",reason); }
            finally { retrievalService.invalidate(userId); }
            throw new BusinessException(reason);
        }
        try {
            docProcessExecutor.execute(()->{
                try {
                    indexingService.indexChunks(id,saved);
                    fileOperations.finishRetry(id,original.getKnowledgeId(),"SUCCESS",null);
                } catch(Exception e) {
                    log.error("文件索引重试失败，fileId={}",id,e);
                    try { fileOperations.finishRetry(id,original.getKnowledgeId(),"FAILED","索引重试未完成，请稍后重试"); }
                    catch(Exception statusError) { log.error("索引重试终态写入失败，fileId={}",id,statusError); }
                } finally { retrievalService.invalidate(userId); }
            });
        } catch(RuntimeException rejected) {
            log.error("索引重试提交失败，fileId={}",id,rejected);
            fileOperations.finishRetry(id,original.getKnowledgeId(),"FAILED","索引重试未启动，请稍后重试");
            retrievalService.invalidate(userId);
            throw new BusinessException("索引重试未启动，请稍后重试");
        }
        return getFileById(id);
    }

    private FileVO retryRecoverable(Long id, FileEntity file) {
        if (indexingService == null) throw new BusinessException("索引重试暂不可用");
        Long userId = UserContext.getUserId();
        FileOperationClaims.RetryClaim claim = fileOperations.claimRecovery(id, file.getKnowledgeId(), userId);
        if (claim != null) try {
            docProcessExecutor.execute(() -> {
                try {
                    fileOperations.checkActive(claim);
                    List<ChunkEntity> current = chunkMapper.selectByFileId(id);
                    if (current == null || current.isEmpty()) throw new BusinessException("没有当前已保存切片，索引重试未完成");
                    fileOperations.checkActive(claim);
                    indexingService.indexChunks(id, current, () -> fileOperations.checkActive(claim));
                    fileOperations.finishRecovery(claim, "SUCCESS", null);
                } catch (java.util.concurrent.CancellationException cancelled) {
                    log.info("索引任务已失效，停止后续处理，fileId={}", id);
                } catch (Exception failure) {
                    log.warn("索引恢复未完成，fileId={}, type={}", id, failure.getClass().getSimpleName());
                    try { fileOperations.finishRecovery(claim, "FAILED", "已保存切片读取或索引未完成，请显式重试"); }
                    catch (Exception unavailable) { log.warn("索引恢复终态暂不可写，保留租约恢复定位，fileId={}", id); }
                } finally { retrievalService.invalidate(userId); }
            });
        } catch (RuntimeException rejected) {
            fileOperations.finishRecovery(claim, "FAILED", "索引重试未启动，请稍后重试");
            retrievalService.invalidate(userId);
            throw new BusinessException("索引重试未启动，请稍后重试");
        }
        FileEntity current = fileMapper.selectById(id);
        if (current == null) throw new BusinessException("文件不存在");
        return toVO(current, fileOperations.populateStages(List.of(current)));
    }

    @Override
    public FileVO getFileById(Long id) {
        FileEntity entity = fileMapper.selectById(id);

        if (entity == null) {
            throw new BusinessException("文件不存在");
        }
        verifyOwnership(entity.getKnowledgeId());
        return toVO(entity, fileOperations.populateStages(List.of(entity)));
    }

    /**
     * 越权防护(IDOR 修复):文件与文件清单只能由所属知识的作者访问。
     * 与 deleteFile 的校验口径一致:knowledge.author 必须等于当前登录用户名。
     */
    private void verifyOwnership(Long knowledgeId) {
        KnowledgeEntity knowledge = knowledgeMapper.selectById(knowledgeId);
        com.yansheng.aiknowledgebase.entity.UserEntity user = UserContext.get();
        Long ownerId = UserContext.getUserId();
        if (knowledge == null) {
            throw new BusinessException("知识不存在");
        }
        if (user == null || ownerId == null || ownerId <= 0 || user.getUsername() == null
                || !ownerId.equals(knowledge.getUserId())
                || !user.getUsername().equals(knowledge.getAuthor())) {
            throw new BusinessException("权限不足");
        }
    }

    private FileVO toVO(FileEntity entity, boolean retryAvailable) {
        FileVO vo = new FileVO();
        vo.setId(entity.getId());
        vo.setFileName(entity.getFileName());
        vo.setFileUrl(entity.getFileUrl());
        vo.setFileSize(entity.getFileSize());
        vo.setKnowledgeId(entity.getKnowledgeId());
        vo.setStatus(entity.getStatus());
        vo.setErrorMsg(entity.getErrorMsg());
        vo.setFileType(entity.getFileType());
        vo.setUpdateTime(entity.getUpdateTime());
        boolean allowed=fileOperations.retryAllowed(entity,retryAvailable);
        vo.setIndexRetryAllowed(allowed);
        vo.setIndexRetryReason(!retryAvailable?"索引重试暂不可用":allowed?("PROCESSING".equals(entity.getStatus())?"复用已保存切片恢复索引，可能重复向量化费用":"复用已保存切片重新向量化"):
                "PROCESSING".equals(entity.getStatus())?"当前任务尚未到期或没有可恢复标识，请等待或单独调查":
                "INDEX_REPLACEMENT".equals(entity.getFailureStage())||"CLEANUP".equals(entity.getFailureStage())?
                "覆盖流程尚未完成，请重新上传或删除失败记录":"失败阶段未知或当前状态不支持重试索引");
        return vo;
    }

    @Override
    public List<FileVO> listByKnowledgeId(Long knowledgeId) {
        verifyOwnership(knowledgeId);
        List<FileEntity> rows=fileMapper.selectFileByKnowledgeId(knowledgeId);
        boolean available=fileOperations.populateStages(rows);
        return rows.stream().map(row->toVO(row,available)).collect(Collectors.toList());
    }

    /**
     * B-104 服务端分页:归属校验后按知识 id 取一页(护栏口径同 listByKnowledgeId)。
     * 越权语义与既有文件清单接口一致:非作者 -> BusinessException("权限不足")。
     */
    @Override
    public FilePageVO getFilePage(Long knowledgeId, int page, int size) {
        verifyOwnership(knowledgeId);
        int safePage = Math.max(page, 1);
        int safeSize = size <= 0 ? DEFAULT_PAGE_SIZE : Math.min(size, MAX_PAGE_SIZE);

        FilePageVO pageVO = new FilePageVO();
        pageVO.setPage(safePage);
        pageVO.setSize(safeSize);
        pageVO.setTotal(fileMapper.countByKnowledgeId(knowledgeId));
        List<FileEntity> rows=fileMapper.selectPageByKnowledgeId(knowledgeId, safeSize, (long) (safePage - 1) * safeSize);
        boolean available=fileOperations.populateStages(rows);
        pageVO.setList(rows.stream().map(row->toVO(row,available)).collect(Collectors.toList()));
        return pageVO;
    }
    @Override
    public FileEntity uploadFile(
            MultipartFile file,
            Long knowledgeId
    ) {

        Long userId = UserContext.getUserId();
if (file == null || file.isEmpty()) {
    throw new BusinessException("文件不能为空");
}
long maxSize = 20*1024*1024;
if (file.getSize() > maxSize) {
    throw new BusinessException("文件大小不能超过20MB");
}
// 文件类型白名单(安全加固:与 ParserFactory 支持的解析类型一致,防止上传任意恶意文件到 OSS)
String originalName = file.getOriginalFilename();
if (originalName == null
        || !(originalName.toLowerCase().endsWith(".pdf")
             || originalName.toLowerCase().endsWith(".docx")
             || originalName.toLowerCase().endsWith(".md"))) {
    throw new BusinessException("仅支持 pdf/docx/md 格式文件");
}
if (originalName.length() > MAX_FILE_NAME_LENGTH) {
    throw new BusinessException("文件名长度不能超过255个字符");
}
String rawContentType = file.getContentType();
if (rawContentType != null && rawContentType.length() > MAX_FILE_TYPE_LENGTH) {
    throw new BusinessException("文件类型长度不能超过255个字符");
}
        log.info("开始上传文件,userId={},knowledgeId={},fileName={}",
                userId,
                knowledgeId,
                file.getOriginalFilename());


        KnowledgeEntity knowledge =
                knowledgeMapper.selectById(knowledgeId);

        if (knowledge == null) {
            throw new BusinessException("知识不存在");
        }


        if (userId == null || !userId.equals(knowledge.getUserId())) {
            throw new BusinessException("无权上传");
        }

        log.info("文件权限校验通过,userId={},knowledgeId={}",
                userId,
                knowledgeId);

        // ===== 版本管理:同名文件重新上传 = 覆盖更新 =====
        // 一致性设计:先入库新版本(PROCESSING),处理成功后先确认全部旧向量清空，再清理旧版切片/记录/OSS;
        // 若新版本处理失败,旧版本保留,知识不丢(避免"先删后插"的窗口期)
        List<FileEntity> existing = fileMapper.selectFileByKnowledgeId(knowledgeId);
        String newFileName = file.getOriginalFilename();
        List<FileEntity> sameNameOldFiles = new ArrayList<>();
        for (FileEntity old : existing) {
            if (old.getFileName() != null && old.getFileName().equals(newFileName)) {
                if (FileStatus.PROCESSING.name().equals(old.getStatus())) {
                    throw new BusinessException("同名文件处理中,完成后才能覆盖");
                }
                sameNameOldFiles.add(old);
                log.info("检测到同名文件,将在新版本处理成功后清理: oldFileId={}, fileName={}",
                        old.getId(), newFileName);
            }
        }

        String url = ossService.upload(file);
        if (url != null && url.length() > MAX_FILE_URL_LENGTH) {
            try {
                ossService.delete(url);
            } catch (Exception ignore) {
                log.warn("超长URL清理OSS文件失败,urlLen={}", url.length(), ignore);
            }
            throw new BusinessException("文件存储地址长度超过限制");
        }

        log.info("文件上传OSS成功,fileName={}",
                file.getOriginalFilename());


        FileEntity entity = new FileEntity();
entity.setStatus(FileStatus.PROCESSING.name());
        entity.setUserId(userId);
        entity.setKnowledgeId(knowledgeId);

        entity.setFileName(file.getOriginalFilename());
        entity.setFileType(file.getContentType());
        entity.setFileSize(file.getSize());

        entity.setFileUrl(url);

        LocalDateTime now = LocalDateTime.now();
        entity.setCreateTime(now);
        entity.setUpdateTime(now);


        fileMapper.saveFile(entity);

        // 异步处理文档(解析/切片/向量化):请求立即返回,前端轮询文件状态
        // 先同步读出字节(快),避免请求结束后 MultipartFile 临时文件被清理
        final byte[] content;
        final String fileName = entity.getFileName();
        final String contentType = entity.getFileType();
        final Long fileId = entity.getId();
        try {
            content = file.getBytes();
        } catch (IOException e) {
            markUploadStartFailed(fileId, "文件读取失败");
            throw new BusinessException("文件读取失败");
        }
        try {
            java.util.concurrent.CompletableFuture.runAsync(() -> {
                boolean indexed = false;
                FileOperationClaims.Claim oldClaim = null;
                try {
                    documentService.handleDocument(
                            new ByteArrayMultipartFile(content, fileName, contentType),
                            fileId);
                    indexed = true;
                    oldClaim = fileOperations.claimCleanup(sameNameOldFiles.stream().map(FileEntity::getId).toList(),knowledgeId);
                    // 必须先确认所有旧版向量清空，任一失败都保留全部旧版本地定位信息。
                    for (FileEntity old : oldClaim.originals()) {
                        try {
                            vectorStoreService.deleteByFileId(old.getId());
                        } catch (Exception cleanupError) {
                            log.error("新索引已完成，旧版本向量清理失败，oldFileId={}", old.getId(), cleanupError);
                            throw new BusinessException("新索引已完成，旧版本向量清理未完成，本地资料保留，可稍后重试删除旧版本");
                        }
                    }
                    for (FileEntity old : oldClaim.originals()) {
                        chunkMapper.deleteByFileId(old.getId());
                        fileMapper.deleteById(old.getId());
                        deleteOssBestEffort(old);
                        log.info("旧版本已清理,fileId={}", old.getId());
                    }
                    fileOperations.updateStatus(fileId, FileStatus.SUCCESS.name(), null, null);
                    log.info("文件处理完成,fileId={}", fileId);
                } catch (Exception e) {
                    if(oldClaim!=null) {
                        try { fileOperations.restore(oldClaim); }
                        catch(Exception restoreError) { log.error("旧版本状态恢复失败，fileId={}",fileId,restoreError); }
                    }
                    String stage=indexed?"CLEANUP":e instanceof IndexingFailureException?
                            (sameNameOldFiles.isEmpty()?"INDEX":"INDEX_REPLACEMENT"):"UNKNOWN";
                    // 索引/旧向量清理失败时保留旧版本地记录；部分旧向量可能已清理。新记录置 FAILED
                    log.error("文件处理失败,fileId={}, 保留旧版本", fileId, e);
                    String reason = e.getMessage() == null ? "处理失败" : e.getMessage();
                    // 码点安全截断:直接 substring 可能切断裂代理对,产生 MySQL 无法接受的字符串
                    if (reason.length() > 500) {
                        reason = reason.substring(0, reason.offsetByCodePoints(0,
                                Character.codePointCount(reason, 0, 500)));
                    }
                    markFailedWithFallback(fileId, reason, stage);
                } finally {
                    // 处理/旧版清理失败前也可能已改变 chunk/向量来源。
                    retrievalService.invalidate(userId);
                }
            }, docProcessExecutor);
        } catch (RuntimeException rejected) {
            log.error("提交文档处理任务失败,fileId={}", fileId, rejected);
            markUploadStartFailed(fileId, "文件处理队列繁忙，请稍后重试");
            throw new BusinessException("文件处理队列繁忙，请稍后重试");
        }

        return entity;
    }

    private void markUploadStartFailed(Long fileId, String reason) {
        if (fileId == null) {
            return;
        }
        markFailedWithFallback(fileId, reason, "UNKNOWN");
    }

    private void markFailedWithFallback(Long fileId, String reason, String stage) {
        // 失败原因落库:用户在文件列表能看到"为什么 FAILED"(否则扫描件被拒时无从下手)。
        // 二级故障兜底:置 FAILED 自身再失败也不能让状态卡死在 PROCESSING(PROCESSING 禁删,会卡死用户)
        try {
            fileOperations.updateStatus(fileId, FileStatus.FAILED.name(), reason, stage);
        } catch (Exception statusEx) {
            log.error("置 FAILED(带原因)失败,fileId={}, 降级为仅置状态", fileId, statusEx);
            try {
                fileOperations.updateStatus(fileId, FileStatus.FAILED.name(), null, stage);
            } catch (Exception ignore) {
                log.error("置 FAILED 完全失败,fileId={} 状态将保持 PROCESSING", fileId, ignore);
            }
        }
    }

    @Override
    public void deleteFile(Long id) {
        FileEntity file = fileMapper.selectById(id);
        if (file == null) {
            throw new BusinessException("文件不存在");
        }
        // 权限校验:文件所属知识必须是当前用户的
        KnowledgeEntity knowledge = knowledgeMapper.selectById(file.getKnowledgeId());
        com.yansheng.aiknowledgebase.entity.UserEntity user = UserContext.get();
        Long ownerId = UserContext.getUserId();
        if (knowledge == null || user == null || ownerId == null || ownerId <= 0 || user.getUsername() == null
                || !ownerId.equals(knowledge.getUserId())
                || !user.getUsername().equals(knowledge.getAuthor())) {
            throw new BusinessException("无权删除该文件");
        }
        // PROCESSING 禁删:状态机未到终态时删除会留下孤儿 chunk/向量(与前端 FileListPanel 处理中禁删一致)
        if (FileStatus.PROCESSING.name().equals(file.getStatus())) {
            throw new BusinessException("文件处理中,完成后才能删除");
        }
        FileOperationClaims.Claim claim=fileOperations.claimCleanup(List.of(id),file.getKnowledgeId());
        FileEntity current=claim.originals().get(0);
        try {
            try { vectorStoreService.deleteByFileId(id); }
            catch(Exception cleanupError) {
                log.error("文件向量清理失败，保留本地资料，fileId={}",id,cleanupError);
                throw new BusinessException("向量清理未完成，本地资料保留，可稍后重试");
            }
            chunkMapper.deleteByFileId(id);
            if(fileMapper.deleteById(id)!=1)throw new BusinessException("文件删除未完成，请重新查询状态");
            deleteOssBestEffort(current);
        } catch(RuntimeException e) {
            fileOperations.restore(claim); throw e;
        } finally {
            retrievalService.invalidate(current.getUserId()!=null?current.getUserId():knowledge.getUserId());
        }
        log.info("文件已删除,fileId={},knowledgeId={}", id, file.getKnowledgeId());
    }

    private void deleteOssBestEffort(FileEntity file) {
        try {
            ossService.delete(file.getFileUrl());
        } catch (Exception e) {
            log.warn("OSS清理失败，不影响已确认的向量清理，fileId={}, error={}", file.getId(), e.getMessage());
        }
    }

    /**
     * B-112 文件在线预览:作者归属校验(与 getFileById/deleteFile 同口径)后读 OSS 原文。
     * 类型判断按文件名后缀(与上传白名单一致,contentType 因浏览器而异不可靠):
     * md → 返回 content;pdf/docx → content=null,前端提示不支持在线预览。
     */
    @Override
    public com.yansheng.aiknowledgebase.vo.FileContentVO getFileContent(Long id) {
        FileEntity file = fileMapper.selectById(id);
        if (file == null) {
            throw new BusinessException("文件不存在");
        }
        verifyOwnership(file.getKnowledgeId());

        com.yansheng.aiknowledgebase.vo.FileContentVO vo =
                new com.yansheng.aiknowledgebase.vo.FileContentVO();
        vo.setId(file.getId());
        vo.setFileName(file.getFileName());
        vo.setFileType(file.getFileType());

        // 笔记(createNote 创建):fileUrl=null 无 OSS 对象、正文只存在 chunk 表,fileType 以 text/markdown 开头;
        // 需在按后缀判 .md 之前处理,否则 content=null 会让前端误报"暂不支持在线预览"。
        String fileType = file.getFileType();
        String fileUrl = file.getFileUrl();
        if (fileType != null && fileType.startsWith("text/markdown")
                && (fileUrl == null || fileUrl.isBlank())) {
            List<ChunkEntity> chunks = chunkMapper.selectByFileId(file.getId());
            String noteContent = (chunks == null || chunks.isEmpty())
                    ? ""
                    : chunks.stream()
                            .sorted(Comparator.comparingInt(ChunkEntity::getChunkIndex))
                            .map(ChunkEntity::getContent)
                            .collect(Collectors.joining("\n"));
            vo.setContent(noteContent);
            return vo;
        }
        String name = file.getFileName() == null ? "" : file.getFileName().toLowerCase();
        if (!name.endsWith(".md")) {
            // pdf/docx 不返回内容:二进制预览不在 MVP 范围(前端渲染降级提示)
            log.info("非 md 文件不返回原文,fileId={},fileName={}", id, file.getFileName());
            return vo;
        }
        vo.setContent(ossService.getContent(file.getFileUrl()));
        return vo;
    }
}

package com.aic4j.controller.knowledge;

import com.aic4j.service.KnowledgeManagementService;
import com.aic4j.service.KnowledgeUploadPreviewService;
import com.aic4j.service.RetrievalModelService;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/** 独立知识库管理接口。 */
@RestController
@RequestMapping("/api/knowledge")
public class KnowledgeController {
    private final KnowledgeManagementService service;
    private final RetrievalModelService models;
    private final KnowledgeUploadPreviewService previews;

    public KnowledgeController(
            KnowledgeManagementService service,
            RetrievalModelService models,
            KnowledgeUploadPreviewService previews) {
        this.service = service;
        this.models = models;
        this.previews = previews;
    }

    /** 按条件分页查询知识库。 */
    @GetMapping
    public Map<String, Object> list(
            @RequestParam(defaultValue = "") String keyword,
            @RequestParam(defaultValue = "") String status,
            @RequestParam(defaultValue = "1") int pageNo,
            @RequestParam(defaultValue = "20") int pageSize) {
        return service.list(keyword, status, pageNo, pageSize);
    }

    /** 创建知识库及其检索配置。 */
    @PostMapping
    public Map<String, Object> create(@RequestBody JsonNode body) {
        return service.save(null, body);
    }

    /** 更新知识库及其检索配置。 */
    @PutMapping("/{id}")
    public Map<String, Object> update(@PathVariable long id, @RequestBody JsonNode body) {
        return service.save(id, body);
    }

    /** 删除知识库及关联的文档数据。 */
    @DeleteMapping("/{id}")
    public void delete(@PathVariable long id) {
        service.delete(id);
    }

    /** 启用或停用知识库。 */
    @PostMapping("/{id}/status")
    public Map<String, Object> status(@PathVariable long id, @RequestBody JsonNode body) {
        return service.status(id, body.path("status").asText());
    }

    /** 分页查询知识库中的文档。 */
    @GetMapping("/documents")
    public Map<String, Object> documents(
            @RequestParam long knowledgeId,
            @RequestParam(defaultValue = "1") int pageNo,
            @RequestParam(defaultValue = "20") int pageSize) {
        return service.documents(knowledgeId, pageNo, pageSize);
    }

    /** 创建知识库文档。 */
    @PostMapping("/documents")
    public Map<String, Object> createDocument(@RequestBody JsonNode body) {
        return service.saveDocument(null, body);
    }

    /** 更新知识库文档元数据。 */
    @PutMapping("/documents/{id}")
    public Map<String, Object> updateDocument(@PathVariable long id, @RequestBody JsonNode body) {
        return service.saveDocument(id, body);
    }

    /** 使用已保存的原文预览新的分片，当前版本不受影响。 */
    @PostMapping("/documents/{id}/rechunk/preview")
    public Map<String, Object> previewRechunk(@PathVariable long id, @RequestBody JsonNode body) {
        return service.previewRechunk(id, body);
    }

    /** 将已确认的分片保存为新草稿版本。 */
    @PostMapping("/documents/{id}/rechunk")
    public Map<String, Object> rechunk(@PathVariable long id, @RequestBody JsonNode body) {
        return service.createRechunkVersion(id, body);
    }

    /** 删除文档及其版本、分片和索引。 */
    @DeleteMapping("/documents/{id}")
    public void deleteDocument(@PathVariable long id) {
        service.deleteDocument(id);
    }

    /** 读取文档上传和预览限制。 */
    @GetMapping("/upload-policy")
    public Map<String, Object> policy() {
        return Map.of(
                "asyncPreview", true, "maxFileBytes", 32 * 1024 * 1024, "maxFileLabel", "32MB");
    }

    /** 解析上传文件并生成可审阅的预览内容。 */
    @PostMapping("/documents/upload/preview")
    public Map<String, Object> preview(
            @RequestPart("file") MultipartFile file, @RequestParam Map<String, String> params) {
        return service.preview(file, params);
    }

    /** 读取已暂存文件并生成预览内容。 */
    @PostMapping("/documents/upload/preview/resource")
    public Map<String, Object> previewResource(@RequestBody JsonNode body) {
        return previews.resource(body);
    }

    /** 为暂存文档启动解析任务。 */
    @PostMapping("/documents/upload/parse")
    public Map<String, Object> parse(
            @RequestPart("file") MultipartFile file, @RequestParam Map<String, String> params) {
        return previews.submit(file, params);
    }

    /** 读取暂存文档的解析结果。 */
    @PostMapping("/documents/upload/parse/{token}")
    public Map<String, Object> parsed(@PathVariable String token) {
        return previews.poll(token);
    }

    /** 确认预览结果并正式写入知识库。 */
    @PostMapping("/documents/upload/commit")
    public Map<String, Object> commit(@RequestBody JsonNode body) {
        return previews.commit(body.path("previewToken").asText(""));
    }

    /** 取消并清理尚未提交的文档预览。 */
    @DeleteMapping("/preview/{token}")
    public void cancelPreview(@PathVariable String token) {
        previews.cancel(token);
    }

    /** 上传文件并创建知识库文档版本。 */
    @PostMapping("/documents/upload")
    public Map<String, Object> upload(
            @RequestPart(value = "file", required = false) MultipartFile file,
            @RequestParam Map<String, String> params) {
        return service.upload(file, params);
    }

    /** 分页查询文档的历史版本。 */
    @GetMapping("/documents/{id}/versions")
    public Map<String, Object> versions(
            @PathVariable long id,
            @RequestParam(defaultValue = "1") int pageNo,
            @RequestParam(defaultValue = "20") int pageSize) {
        return service.versions(id, pageNo, pageSize);
    }

    /** 发布指定文档版本，使其参与知识召回。 */
    @PostMapping("/versions/{id}/publish")
    public Map<String, Object> publish(@PathVariable long id, @RequestBody JsonNode body) {
        return service.versionAction(id, "PUBLISHED", body);
    }

    /** 下线指定文档版本，使其停止参与知识召回。 */
    @PostMapping("/versions/{id}/offline")
    public Map<String, Object> offline(@PathVariable long id, @RequestBody JsonNode body) {
        return service.versionAction(id, "OFFLINE", body);
    }

    /** 分页查看指定文档版本的文本分片。 */
    @GetMapping("/versions/{id}/chunks")
    public Map<String, Object> chunks(
            @PathVariable long id,
            @RequestParam(defaultValue = "1") int pageNo,
            @RequestParam(defaultValue = "20") int pageSize) {
        return service.chunks(id, pageNo, pageSize);
    }

    /** 按关键词检索知识库文本分片。 */
    @GetMapping("/chunks/search")
    public Map<String, Object> search(
            @RequestParam long knowledgeId,
            @RequestParam String keyword,
            @RequestParam(defaultValue = "1") int pageNo,
            @RequestParam(defaultValue = "20") int pageSize) {
        return service.searchChunks(knowledgeId, keyword, pageNo, pageSize);
    }

    /** 执行向量召回、重排序或文本降级召回。 */
    @PostMapping("/recall")
    public Map<String, Object> recall(@RequestBody JsonNode body) {
        return service.recall(body);
    }

    /** 读取知识库的历史召回记录。 */
    @GetMapping("/recalls")
    public Map<String, Object> recalls(
            @RequestParam long knowledgeId,
            @RequestParam(defaultValue = "1") int pageNo,
            @RequestParam(defaultValue = "20") int pageSize) {
        return service.recalls(knowledgeId, pageNo, pageSize);
    }

    /** 基于指定知识库检索结果生成问答。 */
    @PostMapping("/qa")
    public Map<String, Object> qa(@RequestBody JsonNode body) {
        return service.qa(body);
    }

    /** 读取知识库的索引任务状态。 */
    @GetMapping("/{id}/index-tasks")
    public List<Map<String, Object>> tasks(@PathVariable long id) {
        return service.tasks(id);
    }

    /** 重新提交失败的知识索引任务。 */
    @PostMapping("/{id}/index-tasks/{taskId}/replay")
    public void replay(@PathVariable long id, @PathVariable long taskId) {
        service.replay(id, taskId);
    }

    /** 读取当前向量存储实例信息。 */
    @GetMapping("/storage/instances")
    public List<Map<String, Object>> instances() {
        Map<String, Object> config = models.vectorConfig();
        if (!Boolean.TRUE.equals(config.get("configured"))) return Collections.emptyList();
        return List.of(
                Map.of(
                        "instanceId",
                        config.get("id"),
                        "instanceName",
                        config.get("name"),
                        "backendType",
                        "MILVUS"));
    }

    /** 分页查询已上传的知识文件资源。 */
    @GetMapping("/storage/resources")
    public Map<String, Object> resources(
            @RequestParam(defaultValue = "1") int pageNo,
            @RequestParam(defaultValue = "20") int pageSize) {
        return service.resources(pageNo, pageSize);
    }
}

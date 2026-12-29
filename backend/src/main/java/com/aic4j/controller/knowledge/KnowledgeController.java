package com.aic4j.controller.knowledge;

import com.aic4j.service.KnowledgeManagementService;
import com.aic4j.service.KnowledgeUploadPreviewService;
import com.aic4j.service.RetrievalModelService;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** 独立知识库管理接口。 */
@RestController
@RequestMapping("/api/knowledge")
public class KnowledgeController {
    private final KnowledgeManagementService service;
    private final RetrievalModelService models;
    private final KnowledgeUploadPreviewService previews;

    /**
     * 注入知识库管理、检索模型和文件预览服务，由各接口分别委托处理。
     * @param service 知识库文档、索引与召回管理服务。
     * @param models 向量、重排序模型和向量数据库调用服务。
     * @param previews 知识文件解析与上传预览服务。
     */
    public KnowledgeController(
            KnowledgeManagementService service,
            RetrievalModelService models,
            KnowledgeUploadPreviewService previews) {
        this.service = service;
        this.models = models;
        this.previews = previews;
    }

    /** 按条件分页查询知识库。
     * 接口映射：GET /api/knowledge。该入口将请求参数交给 service.list() 处理。
     *
     * @param keyword 知识库名称关键词；未提供时不按名称筛选
     * @param status 知识库状态筛选条件
     * @param pageNo 页码，未提供时为 1
     * @param pageSize 每页条数，未提供时为 20
     * @return 知识库列表、总数及分页信息
     */
    @GetMapping
    public Map<String, Object> list(
            @RequestParam(defaultValue = "") String keyword,
            @RequestParam(defaultValue = "") String status,
            @RequestParam(defaultValue = "1") int pageNo,
            @RequestParam(defaultValue = "20") int pageSize) {
        return service.list(keyword, status, pageNo, pageSize);
    }

    /** 创建知识库及其检索配置。
     * 接口映射：POST /api/knowledge。该入口将请求参数交给 service.save() 处理。
     *
     * @param body 知识库名称、描述和检索模型等配置
     * @return 新建知识库的配置视图
     */
    @PostMapping
    public Map<String, Object> create(@RequestBody JsonNode body) {
        return service.save(null, body);
    }

    /** 更新知识库及其检索配置。
     * 接口映射：PUT /api/knowledge/{id}。该入口将请求参数交给 service.save() 处理。
     *
     * @param id 待更新的知识库标识
     * @param body 更新后的知识库配置
     * @return 更新后的知识库配置视图
     */
    @PutMapping("/{id}")
    public Map<String, Object> update(@PathVariable long id, @RequestBody JsonNode body) {
        return service.save(id, body);
    }

    /** 删除空知识库及其配置；仍有文档或智能体引用时服务会拒绝删除。
     * 接口映射：DELETE /api/knowledge/{id}。该入口将请求参数交给 service.delete() 处理。
     *
     * @param id 待删除的知识库标识
     */
    @DeleteMapping("/{id}")
    public void delete(@PathVariable long id) {
        service.delete(id);
    }

    /** 启用或停用知识库。
     * 接口映射：POST /api/knowledge/{id}/status。该入口将请求参数交给 service.status() 处理。
     *
     * @param id 待修改状态的知识库标识
     * @param body 包含目标 status 的请求
     * @return 更新后的知识库状态视图
     */
    @PostMapping("/{id}/status")
    public Map<String, Object> status(@PathVariable long id, @RequestBody JsonNode body) {
        return service.status(id, body.path("status").asText());
    }

    /** 分页查询知识库中的文档。
     * 接口映射：GET /api/knowledge/documents。该入口将请求参数交给 service.documents() 处理。
     *
     * @param knowledgeId 当前租户内的知识库标识
     * @param pageNo 页码，未提供时为 1
     * @param pageSize 每页条数，未提供时为 20
     * @return 知识文档列表及分页信息
     */
    @GetMapping("/documents")
    public Map<String, Object> documents(
            @RequestParam long knowledgeId,
            @RequestParam(defaultValue = "1") int pageNo,
            @RequestParam(defaultValue = "20") int pageSize) {
        return service.documents(knowledgeId, pageNo, pageSize);
    }

    /** 创建知识库文档。
     * 接口映射：POST /api/knowledge/documents。该入口将请求参数交给 service.saveDocument() 处理。
     *
     * @param body 文档所属知识库、名称和来源信息
     * @return 新建文档的基础信息视图
     */
    @PostMapping("/documents")
    public Map<String, Object> createDocument(@RequestBody JsonNode body) {
        return service.saveDocument(null, body);
    }

    /** 更新知识库文档元数据。
     * 接口映射：PUT /api/knowledge/documents/{id}。该入口将请求参数交给 service.saveDocument() 处理。
     *
     * @param id 待更新基础信息的文档标识
     * @param body 文档名称、来源、语言和标签等基础信息
     * @return 更新后的文档基础信息视图
     */
    @PutMapping("/documents/{id}")
    public Map<String, Object> updateDocument(@PathVariable long id, @RequestBody JsonNode body) {
        return service.saveDocument(id, body);
    }

    /** 使用已保存的原文预览新的分片，当前版本不受影响。
     * 接口映射：POST /api/knowledge/documents/{id}/rechunk/preview。该入口将请求参数交给 service.previewRechunk() 处理。
     *
     * @param id 待重新分片的文档标识
     * @param body 新的分片策略和可选样例起始位置
     * @return 分片总数、样例以及提交时使用的预览指纹
     */
    @PostMapping("/documents/{id}/rechunk/preview")
    public Map<String, Object> previewRechunk(@PathVariable long id, @RequestBody JsonNode body) {
        return service.previewRechunk(id, body);
    }

    /** 对已保存的解析原文创建可调整的短期预览。
     * 接口映射：POST /api/knowledge/documents/{id}/rechunk/session。该入口将请求参数交给 previews.rechunk() 处理。
     *
     * @param id 待重新分片的文档标识
     * @param body 新的分片选项
     * @return 可调整的分片预览首页和预览标识
     */
    @PostMapping("/documents/{id}/rechunk/session")
    public Map<String, Object> rechunkSession(@PathVariable long id, @RequestBody JsonNode body) {
        return previews.rechunk(id, body);
    }

    /** 将已确认的分片保存为新草稿版本。
     * 接口映射：POST /api/knowledge/documents/{id}/rechunk。该入口将请求参数交给 service.createRechunkVersion() 处理。
     *
     * @param id 待创建分片草稿版本的文档标识
     * @param body 分片选项和预览返回的 previewHash
     * @return 文档、创建的草稿版本及分片数量
     */
    @PostMapping("/documents/{id}/rechunk")
    public Map<String, Object> rechunk(@PathVariable long id, @RequestBody JsonNode body) {
        return service.createRechunkVersion(id, body);
    }

    /** 删除文档及其版本、分片和索引。
     * 接口映射：DELETE /api/knowledge/documents/{id}。该入口将请求参数交给 service.deleteDocument() 处理。
     *
     * @param id 待删除的文档标识
     */
    @DeleteMapping("/documents/{id}")
    public void deleteDocument(@PathVariable long id) {
        service.deleteDocument(id);
    }

    /** 读取文档上传和预览限制。
     * 接口映射：GET /api/knowledge/upload-policy。
     *
     * @return 是否支持异步预览以及单文件大小上限
     */
    @GetMapping("/upload-policy")
    public Map<String, Object> policy() {
        return Map.of(
                "asyncPreview", true, "maxFileBytes", 32 * 1024 * 1024, "maxFileLabel", "32MB");
    }

    /** 解析上传文件并生成可审阅的预览内容。
     * 接口映射：POST /api/knowledge/documents/upload/preview。该入口将请求参数交给 service.preview() 处理。
     *
     * @param file 上传的知识文件
     * @param params 知识库、文档、解析和分片等请求参数
     * @return 分片总数和最多 50 条分片样例，不保留文件缓存
     */
    @PostMapping("/documents/upload/preview")
    public Map<String, Object> preview(
            @RequestPart("file") MultipartFile file, @RequestParam Map<String, String> params) {
        return service.preview(file, params);
    }

    /** 读取已暂存文件并生成预览内容。
     * 接口映射：POST /api/knowledge/documents/upload/preview/resource。该入口将请求参数交给 previews.resource() 处理。
     *
     * @param body 已有 resourceId 与解析、分片选项
     * @return 已有资源的解析预览首页及预览标识
     */
    @PostMapping("/documents/upload/preview/resource")
    public Map<String, Object> previewResource(@RequestBody JsonNode body) {
        return previews.resource(body);
    }

    /** 为暂存文档启动解析任务。
     * 接口映射：POST /api/knowledge/documents/upload/parse。该入口将请求参数交给 previews.submit() 处理。
     *
     * @param file 上传的知识文件
     * @param params 知识库、文档、解析和分片等请求参数
     * @return 供轮询使用的解析任务标识 jobId
     */
    @PostMapping("/documents/upload/parse")
    public Map<String, Object> parse(
            @RequestPart("file") MultipartFile file, @RequestParam Map<String, String> params) {
        return previews.submit(file, params);
    }

    /** 读取暂存文档的解析结果。
     * 接口映射：POST /api/knowledge/documents/upload/parse/{token}。该入口将请求参数交给 previews.poll() 处理。
     *
     * @param token 当前租户的预览任务标识
     * @return 解析中的状态或完成后的预览首页
     */
    @PostMapping("/documents/upload/parse/{token}")
    public Map<String, Object> parsed(@PathVariable String token) {
        return previews.poll(token);
    }

    /** 分页查看已解析的完整条目，避免大文档只可检查前 50 个分片。
     * 接口映射：GET /api/knowledge/preview/{token}/units。该入口将请求参数交给 previews.page() 处理。
     *
     * @param token 当前租户的预览任务标识
     * @param start 预览条目或分片的起始序号，从 1 开始
     * @return 条目总数、指定起始位置的条目与分片样例
     */
    @GetMapping("/preview/{token}/units")
    public Map<String, Object> previewUnits(@PathVariable String token, @RequestParam(defaultValue = "1") int start) {
        return previews.page(token, start);
    }

    /** 分页查看全部检索分片，供上传和重新分片时只读预览。
     * 接口映射：GET /api/knowledge/preview/{token}/chunks。该入口将请求参数交给 previews.chunks() 处理。
     *
     * @param token 当前租户的预览任务标识
     * @param start 预览条目或分片的起始序号，从 1 开始
     * @return 分片总数、起始位置及本页分片
     */
    @GetMapping("/preview/{token}/chunks")
    public Map<String, Object> previewChunks(@PathVariable String token, @RequestParam(defaultValue = "1") int start) {
        return previews.chunks(token, start);
    }

    /** 分页查看一个完整条目实际生成的检索子片段。
     * 接口映射：GET /api/knowledge/preview/{token}/fragments。该入口将请求参数交给 previews.fragments() 处理。
     *
     * @param token 当前租户的预览任务标识
     * @param unitKey 待查看的预览条目内部标识
     * @param start 预览条目或分片的起始序号，从 1 开始
     * @return 指定条目的子片段总数、起始位置及本页内容
     */
    @GetMapping("/preview/{token}/fragments")
    public Map<String, Object> previewFragments(@PathVariable String token, @RequestParam String unitKey,
            @RequestParam(defaultValue = "1") int start) {
        return previews.fragments(token, unitKey, start);
    }

    /** 预览原始 PDF，便于按物理页码核对识别与分片。
     * 接口映射：GET /api/knowledge/preview/{token}/source。
     *
     * @param token 当前租户的预览任务标识
     * @return 以浏览器内联方式展示的 PDF 字节及响应头
     */
    @GetMapping("/preview/{token}/source")
    public ResponseEntity<byte[]> previewSource(@PathVariable String token) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header("Content-Disposition", "inline").header("Cache-Control", "private, no-store")
                .header("X-Content-Type-Options", "nosniff").body(previews.source(token));
    }

    /** 修改、确认、合并或拆分当前预览中的完整条目。
     * 接口映射：POST /api/knowledge/preview/{token}/adjust。该入口将请求参数交给 previews.adjust() 处理。
     *
     * @param token 当前租户的预览任务标识
     * @param body 条目调整动作及目标内容
     * @return 人工调整后的条目预览页面
     */
    @PostMapping("/preview/{token}/adjust")
    public Map<String, Object> adjustPreview(@PathVariable String token, @RequestBody JsonNode body) {
        return previews.adjust(token, body);
    }

    /** 使用同一次解析的原文重新应用策略，不重复调用 OCR。
     * 接口映射：POST /api/knowledge/preview/{token}/resegment。该入口将请求参数交给 previews.resegment() 处理。
     *
     * @param token 当前租户的预览任务标识
     * @param body 新的分片策略和清理选项
     * @return 重新分片后的预览首页
     */
    @PostMapping("/preview/{token}/resegment")
    public Map<String, Object> resegmentPreview(@PathVariable String token, @RequestBody JsonNode body) {
        return previews.resegment(token, body);
    }

    /** 确认预览结果并正式写入知识库。
     * 接口映射：POST /api/knowledge/documents/upload/commit。该入口将请求参数交给 previews.commit() 处理。
     *
     * @param body 包含 previewToken 的确认请求
     * @return 已确认的文档、草稿版本和分片数量
     */
    @PostMapping("/documents/upload/commit")
    public Map<String, Object> commit(@RequestBody JsonNode body) {
        return previews.commit(body.path("previewToken").asText(""));
    }

    /** 取消并清理尚未提交的文档预览。
     * 接口映射：DELETE /api/knowledge/preview/{token}。该入口将请求参数交给 previews.cancel() 处理。
     *
     * @param token 当前租户的预览任务标识
     */
    @DeleteMapping("/preview/{token}")
    public void cancelPreview(@PathVariable String token) {
        previews.cancel(token);
    }

    /** 上传文件并创建知识库文档版本。
     * 接口映射：POST /api/knowledge/documents/upload。该入口将请求参数交给 service.upload() 处理。
     *
     * @param file 可选的新上传文件；未提供时使用 params 中的资源标识
     * @param params 知识库、文档、解析和分片等请求参数
     * @return 直接解析并保存后的文档、草稿版本和分片数量
     */
    @PostMapping("/documents/upload")
    public Map<String, Object> upload(
            @RequestPart(value = "file", required = false) MultipartFile file,
            @RequestParam Map<String, String> params) {
        return service.upload(file, params);
    }

    /** 分页查询文档的历史版本。
     * 接口映射：GET /api/knowledge/documents/{id}/versions。该入口将请求参数交给 service.versions() 处理。
     *
     * @param id 所属文档标识
     * @param pageNo 页码，未提供时为 1
     * @param pageSize 每页条数，未提供时为 20
     * @return 文档版本视图列表及分页信息
     */
    @GetMapping("/documents/{id}/versions")
    public Map<String, Object> versions(
            @PathVariable long id,
            @RequestParam(defaultValue = "1") int pageNo,
            @RequestParam(defaultValue = "20") int pageSize) {
        return service.versions(id, pageNo, pageSize);
    }

    /** 发布指定文档版本并安排索引；新索引未完成时服务可能暂时保留旧的生效版本。
     * 接口映射：POST /api/knowledge/versions/{id}/publish。该入口将请求参数交给 service.versionAction() 处理。
     *
     * @param id 待发布的文档版本标识
     * @param body 包含必填操作原因 reason 的请求
     * @return 发布后的知识版本视图
     */
    @PostMapping("/versions/{id}/publish")
    public Map<String, Object> publish(@PathVariable long id, @RequestBody JsonNode body) {
        return service.versionAction(id, "PUBLISHED", body);
    }

    /** 下线文档的当前发布版本；服务会校验版本状态并处理可用的旧版本。
     * 接口映射：POST /api/knowledge/versions/{id}/offline。该入口将请求参数交给 service.versionAction() 处理。
     *
     * @param id 待下线的文档版本标识
     * @param body 包含必填操作原因 reason 的请求
     * @return 下线后的知识版本视图
     */
    @PostMapping("/versions/{id}/offline")
    public Map<String, Object> offline(@PathVariable long id, @RequestBody JsonNode body) {
        return service.versionAction(id, "OFFLINE", body);
    }

    /** 分页查看指定文档版本的文本分片。
     * 接口映射：GET /api/knowledge/versions/{id}/chunks。该入口将请求参数交给 service.chunks() 处理。
     *
     * @param id 要查看分片的文档版本标识
     * @param pageNo 页码，未提供时为 1
     * @param pageSize 每页条数，未提供时为 20
     * @return 指定版本的分片列表及分页信息
     */
    @GetMapping("/versions/{id}/chunks")
    public Map<String, Object> chunks(
            @PathVariable long id,
            @RequestParam(defaultValue = "1") int pageNo,
            @RequestParam(defaultValue = "20") int pageSize) {
        return service.chunks(id, pageNo, pageSize);
    }

    /** 查看同租户内已保存的完整条目及来源页。
     * 接口映射：GET /api/knowledge/units/{id}。该入口将请求参数交给 service.unit() 处理。
     *
     * @param id 完整知识条目标识
     * @return 完整条目正文、所属文档版本和来源页码
     */
    @GetMapping("/units/{id}")
    public Map<String, Object> unit(@PathVariable long id) {
        return service.unit(id);
    }

    /** 按关键词检索知识库文本分片。
     * 接口映射：GET /api/knowledge/chunks/search。该入口将请求参数交给 service.searchChunks() 处理。
     *
     * @param knowledgeId 当前租户内的知识库标识
     * @param keyword 分片正文中要匹配的关键词
     * @param pageNo 页码，未提供时为 1
     * @param pageSize 每页条数，未提供时为 20
     * @return 按文本关键词匹配的分片列表及分页信息
     */
    @GetMapping("/chunks/search")
    public Map<String, Object> search(
            @RequestParam long knowledgeId,
            @RequestParam String keyword,
            @RequestParam(defaultValue = "1") int pageNo,
            @RequestParam(defaultValue = "20") int pageSize) {
        return service.searchChunks(knowledgeId, keyword, pageNo, pageSize);
    }

    /** 执行向量召回、重排序或文本降级召回。
     * 接口映射：POST /api/knowledge/recall。该入口将请求参数交给 service.recall() 处理。
     *
     * @param body 知识库、检索问题、候选数量及召回选项
     * @return 召回结果、证据、状态及可能的降级原因
     */
    @PostMapping("/recall")
    public Map<String, Object> recall(@RequestBody JsonNode body) {
        return service.recall(body);
    }

    /** 读取知识库的历史召回记录。
     * 接口映射：GET /api/knowledge/recalls。该入口将请求参数交给 service.recalls() 处理。
     *
     * @param knowledgeId 当前租户内的知识库标识
     * @param pageNo 页码，未提供时为 1
     * @param pageSize 每页条数，未提供时为 20
     * @return 知识库的召回审计记录及分页信息
     */
    @GetMapping("/recalls")
    public Map<String, Object> recalls(
            @RequestParam long knowledgeId,
            @RequestParam(defaultValue = "1") int pageNo,
            @RequestParam(defaultValue = "20") int pageSize) {
        return service.recalls(knowledgeId, pageNo, pageSize);
    }

    /** 基于指定知识库检索结果生成问答。
     * 接口映射：POST /api/knowledge/qa。该入口将请求参数交给 service.qa() 处理。
     *
     * @param body 知识库、问题以及可选召回数量
     * @return 基于召回证据生成的回答、命中内容和耗时
     */
    @PostMapping("/qa")
    public Map<String, Object> qa(@RequestBody JsonNode body) {
        return service.qa(body);
    }

    /** 读取知识库的索引任务状态。
     * 接口映射：GET /api/knowledge/{id}/index-tasks。该入口将请求参数交给 service.tasks() 处理。
     *
     * @param id 所属知识库标识
     * @return 最近的知识索引任务状态列表
     */
    @GetMapping("/{id}/index-tasks")
    public List<Map<String, Object>> tasks(@PathVariable long id) {
        return service.tasks(id);
    }

    /** 重新提交失败的知识索引任务。
     * 接口映射：POST /api/knowledge/{id}/index-tasks/{taskId}/replay。该入口将请求参数交给 service.replay() 处理。
     *
     * @param id 所属知识库标识
     * @param taskId 索引任务标识
     */
    @PostMapping("/{id}/index-tasks/{taskId}/replay")
    public void replay(@PathVariable long id, @PathVariable long taskId) {
        service.replay(id, taskId);
    }

    /** 读取当前向量存储实例信息。
     * 接口映射：GET /api/knowledge/storage/instances。
     *
     * @return 已配置的 Milvus 实例视图；没有配置时为空列表
     */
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

    /** 分页查询已上传的知识文件资源。
     * 接口映射：GET /api/knowledge/storage/resources。该入口将请求参数交给 service.resources() 处理。
     *
     * @param pageNo 页码，未提供时为 1
     * @param pageSize 每页条数，未提供时为 20
     * @return 已有文件资源的元数据列表及分页信息
     */
    @GetMapping("/storage/resources")
    public Map<String, Object> resources(
            @RequestParam(defaultValue = "1") int pageNo,
            @RequestParam(defaultValue = "20") int pageSize) {
        return service.resources(pageNo, pageSize);
    }
}

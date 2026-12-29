package com.aic4j.controller.knowledge;

import com.aic4j.service.RagImportService;
import java.util.Map;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** 知识文档自动导入任务接口。 */
@RestController
@RequestMapping("/api/knowledge/rag/imports")
public class RagImportController {
    private final RagImportService imports;

    /**
     * 注入持久化导入服务。
     *
     * @param imports 自动导入任务服务
     */
    public RagImportController(RagImportService imports) {
        this.imports = imports;
    }

    /**
     * 将文档交给服务端自动解析、保存和建立草稿索引。
     *
     * @param knowledgeId 目标知识库标识
     * @param documentId 已有文档标识；不传表示创建新文档
     * @param requestKey 客户端生成的请求幂等标识
     * @param resourceId 当前租户已有的文件资源，与新文件二选一
     * @param file 待导入的原始文件
     * @return 导入任务摘要
     */
    @PostMapping
    public Map<String, Object> create(@RequestParam long knowledgeId,
            @RequestParam(required = false) Long documentId,
            @RequestParam String requestKey, @RequestParam(required = false) Long resourceId,
            @RequestParam(required = false) MultipartFile file) {
        if ((file == null) == (resourceId == null)) throw new IllegalArgumentException("请仅选择一个文件来源");
        if (resourceId != null) return imports.fromResource(knowledgeId, documentId, requestKey, resourceId);
        return imports.create(knowledgeId, documentId, requestKey, file);
    }

    /**
     * 从当前租户的历史原件重建新版本，恢复不会自动发布。
     *
     * @param versionId 已下线的历史版本标识
     * @param requestKey 操作幂等键
     * @return 新建的恢复任务
     */
    @PostMapping("/restore/{versionId}")
    public Map<String, Object> restore(@PathVariable long versionId, @RequestParam String requestKey) {
        return imports.restore(versionId, requestKey);
    }

    /**
     * 查询知识库最近的导入任务，便于关闭页面后继续查看进度。
     *
     * @param knowledgeId 当前租户的知识库标识
     * @param documentId 可选的目标文档标识
     * @return 最近的任务状态列表
     */
    @GetMapping
    public List<Map<String, Object>> list(@RequestParam long knowledgeId,
            @RequestParam(required = false) Long documentId) {
        return imports.list(knowledgeId, documentId);
    }

    /**
     * 读取当前租户的导入任务状态。
     *
     * @param jobId 任务标识
     * @return 阶段、状态及错误摘要
     */
    @GetMapping("/{jobId}")
    public Map<String, Object> status(@PathVariable long jobId) {
        return imports.status(jobId);
    }

    /**
     * 重试当前租户的失败任务，不覆盖已发布文档。
     *
     * @param jobId 失败的导入任务标识
     * @return 重新入队后的任务状态
     */
    @PostMapping("/{jobId}/retry")
    public Map<String, Object> retry(@PathVariable long jobId) {
        return imports.retry(jobId);
    }
}

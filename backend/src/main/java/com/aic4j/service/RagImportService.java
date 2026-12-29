package com.aic4j.service;

import java.util.Map;
import org.springframework.web.multipart.MultipartFile;

/** 为知识库创建和管理服务端自动处理的文件导入任务。 */
public interface RagImportService {
    /**
     * 复用已保存的租户资源，沿用与本地文件一致的自动路由。
     *
     * @param knowledgeId 知识库标识
     * @param documentId 原文档标识，新增时为空
     * @param requestKey 本次操作的幂等键
     * @param resourceId 当前租户已上传的原始文件标识
     * @return 导入任务摘要
     */
    Map<String, Object> fromResource(long knowledgeId, Long documentId, String requestKey, long resourceId);

    /**
     * 从已下线的自动导入版本恢复原文件，重建为待发布的新草稿。
     *
     * @param versionId 历史版本标识
     * @param requestKey 客户端操作标识
     * @return 重建任务摘要
     */
    Map<String, Object> restore(long versionId, String requestKey);

    /**
     * 保存原始文件并创建当前租户的异步导入任务。
     *
     * @param knowledgeId 目标知识库标识
     * @param requestKey 客户端生成的幂等标识
     * @param file 待导入的原始文件
     * @return 任务标识、阶段和状态
     */
    Map<String, Object> create(long knowledgeId, String requestKey, MultipartFile file);

    /**
     * 创建已有文档的新版本导入任务，保留提交时的当前版本快照。
     *
     * @param knowledgeId 目标知识库标识
     * @param documentId 已有文档标识；NULL 表示创建新文档
     * @param requestKey 客户端生成的幂等标识
     * @param file 待自动解析的文件
     * @return 任务状态摘要
     */
    Map<String, Object> create(long knowledgeId, Long documentId, String requestKey, MultipartFile file);

    /**
     * 查询当前租户指定知识库最近的导入任务。
     *
     * @param knowledgeId 当前租户的知识库标识
     * @return 按任务时间倒序排列的状态摘要
     */
    java.util.List<Map<String, Object>> list(long knowledgeId);

    /**
     * 查询当前租户知识库或指定文档最近的导入任务。
     *
     * @param knowledgeId 所属知识库标识
     * @param documentId 已有文档标识；NULL 表示整个知识库
     * @return 最近的任务状态摘要
     */
    java.util.List<Map<String, Object>> list(long knowledgeId, Long documentId);

    /**
     * 查询当前租户的导入任务状态。
     *
     * @param jobId 任务标识
     * @return 不含文件正文和密钥的任务状态
     */
    Map<String, Object> status(long jobId);

    /**
     * 重新入队当前租户中失败的导入任务；已创建草稿时只重试其失败索引。
     *
     * @param jobId 当前租户的失败任务标识
     * @return 重试后的任务摘要
     */
    Map<String, Object> retry(long jobId);

    /**
     * 在当前租户上下文中推进待解析及待索引的任务。
     * 任务领取和提交使用数据库条件检查，避免多实例重复写入。
     */
    void processTasks();
}

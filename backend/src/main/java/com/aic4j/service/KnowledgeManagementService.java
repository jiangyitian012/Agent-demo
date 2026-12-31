package com.aic4j.service;

import com.aic4j.entity.Document;
import com.aic4j.model.KnowledgePreparedUpload;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.springframework.web.multipart.MultipartFile;

/**
 * 知识库服务接口：管理文档、分片草稿和版本，并提供知识召回与问答能力。
 * 上传预览对象在用户确认前保存解析结果，已发布版本可被索引并参与后续检索。
 */
public interface KnowledgeManagementService {
    /**
     * 按名称关键词和状态分页查询当前可见知识库。
     *
     * @param keyword 知识库名称的关键词筛选条件
     * @param status 知识库状态筛选值
     * @param page 页码
     * @param size 每页记录数
     * @return 包含知识库列表和分页信息的结果
     */
    Map<String, Object> list(String keyword, String status, int page, int size);

    /**
     * 创建知识库或更新现有知识库的基础信息与检索配置。
     *
     * @param id 待更新的知识库标识；创建时为 null
     * @param body 当前操作的 JSON 请求数据
     * @return 保存后的知识库视图
     */
    Map<String, Object> save(Long id, JsonNode body);

    /**
     * 删除空知识库；存在文档或被智能体使用时，由实现拒绝删除。
     *
     * @param id 知识库标识
     */
    void delete(long id);

    /**
     * 更改知识库的启用状态。
     *
     * @param id 知识库标识
     * @param status 需要设置的知识库状态
     * @return 更新后的知识库状态
     */
    Map<String, Object> status(long id, String status);

    /**
     * 分页查询指定知识库中的文档。
     *
     * @param id 知识库标识
     * @param page 页码
     * @param size 每页记录数
     * @return 文档列表及分页信息
     */
    Map<String, Object> documents(long id, int page, int size);

    /**
     * 创建或更新知识文档的名称、来源、语言和标签等基础信息。
     *
     * @param id 待更新的文档标识；创建时为 null
     * @param body 当前操作的 JSON 请求数据
     * @return 保存后的文档信息
     */
    Map<String, Object> saveDocument(Long id, JsonNode body);

    /**
     * 将通用目录提交的纯文本放入正常的知识版本流程，原有接口仍返回文档对象。
     * @param id 新建时为 null，更新时为当前租户下的文档编号
     * @param input 文档名称、知识库及原文
     * @return 写入草稿后的文档
     */
    Document saveTextDraft(Long id, Document input);

    /**
     * 对已有文档按新配置重新分片并生成预览，不直接发布版本。
     *
     * @param documentId 知识文档标识
     * @param body 当前操作的 JSON 请求数据
     * @return 分片数量及预览样例
     */
    Map<String, Object> previewRechunk(long documentId, JsonNode body);

    /**
     * 使用新的分片配置为已有文档创建版本。
     *
     * @param documentId 知识文档标识
     * @param body 当前操作的 JSON 请求数据
     * @return 文档、版本及分片数量信息
     */
    Map<String, Object> createRechunkVersion(long documentId, JsonNode body);

    /**
     * 删除指定知识文档，由实现处理相关版本、分片与索引。
     *
     * @param id 文档标识
     */
    void deleteDocument(long id);

    /**
     * 解析上传文件并预览分片结果，不直接提交文档。
     *
     * @param file 上传的文件
     * @param params 目标知识库、解析方式和分片参数
     * @return 文件解析及分片预览信息
     */
    Map<String, Object> preview(MultipartFile file, Map<String, String> params);

    /**
     * 接收文件并按提供的解析与分片配置创建知识文档。
     *
     * @param file 上传的文件
     * @param params 目标知识库、解析方式和分片参数
     * @return 创建的文档、版本和任务信息
     */
    Map<String, Object> upload(MultipartFile file, Map<String, String> params);

    /**
     * 使用已有文件资源生成知识文档解析和分片预览。
     *
     * @param body 当前操作的 JSON 请求数据
     * @return 资源解析与分片预览信息
     */
    Map<String, Object> previewResource(JsonNode body);

    /**
     * 校验目标知识库，解析上传文件并保存分片草稿，供预览和后续提交复用。
     *
     * @param bytes 上传文件的原始字节
     * @param filename 原始文件名
     * @param mimeType 文件媒体类型
     * @param newResource 确认时是否创建新的文件资源
     * @param params 目标知识库、解析方式和分片参数
     * @return 包含文件、参数、解析正文和分片草稿的待确认对象
     */
    KnowledgePreparedUpload prepareUpload(
            byte[] bytes,
            String filename,
            String mimeType,
            boolean newResource,
            Map<String, String> params);

    /**
     * 查看待确认上传对象的分片和知识条目预览。
     *
     * @param prepared 已解析并生成草稿的待确认对象
     * @return 分片样例、条目样例、复核数量和策略建议
     */
    Map<String, Object> previewPrepared(KnowledgePreparedUpload prepared);

    /**
     * 查看待确认上传对象的分片和知识条目预览。
     *
     * @param prepared 已解析并生成草稿的待确认对象
     * @param unitStart 条目预览的起始序号
     * @return 分片样例、条目样例、复核数量和策略建议
     */
    Map<String, Object> previewPrepared(KnowledgePreparedUpload prepared, int unitStart);

    /**
     * 分页查看待确认对象中实际用于检索的分片。
     *
     * @param prepared 已解析并生成草稿的待确认对象
     * @param start 请求的起始序号
     * @return 分片总数、起始位置和本页分片
     */
    Map<String, Object> previewChunks(KnowledgePreparedUpload prepared, int start);

    /**
     * 分页查看指定知识条目下的检索子片段。
     *
     * @param prepared 已解析并生成草稿的待确认对象
     * @param unitKey 预览条目的内部标识
     * @param start 请求的起始序号
     * @return 该条目的片段总数、起始位置和本页内容
     */
    Map<String, Object> previewFragments(KnowledgePreparedUpload prepared, String unitKey, int start);

    /**
     * 根据人工调整更新待确认对象的知识条目和分片。
     *
     * @param prepared 已解析并生成草稿的待确认对象
     * @param body 当前操作的 JSON 请求数据
     * @return 保留原文件与解析正文、使用调整后分片的新待确认对象
     */
    KnowledgePreparedUpload adjustPrepared(KnowledgePreparedUpload prepared, JsonNode body);

    /**
     * 修改分片选项后，使用原解析正文重新生成预览。
     *
     * @param prepared 已解析并生成草稿的待确认对象
     * @param body 当前操作的 JSON 请求数据
     * @return 使用新分片配置的待确认对象
     */
    KnowledgePreparedUpload resegmentPrepared(KnowledgePreparedUpload prepared, JsonNode body);

    /**
     * 使用已保存的文档正文创建重新分片预览，无需重新上传原文件。
     *
     * @param documentId 知识文档标识
     * @param body 当前操作的 JSON 请求数据
     * @return 包含原文指纹与新分片的待确认对象
     */
    KnowledgePreparedUpload prepareRechunk(long documentId, JsonNode body);

    /**
     * 确认已有文档的重新分片预览，并在校验原文未变化后创建草稿版本。
     *
     * @param prepared 已解析并生成草稿的待确认对象
     * @return 文档、草稿版本及分片数量
     */
    Map<String, Object> commitRechunkPrepared(KnowledgePreparedUpload prepared);

    /**
     * 确认待上传对象并提交知识文档与分片草稿。
     *
     * @param prepared 已解析并生成草稿的待确认对象
     * @return 提交后的资源、文档、版本或任务信息
     */
    Map<String, Object> commitPrepared(KnowledgePreparedUpload prepared);

    /**
     * 分页查询知识文档的版本。
     *
     * @param documentId 知识文档标识
     * @param page 页码
     * @param size 每页记录数
     * @return 文档版本列表及分页信息
     */
    Map<String, Object> versions(long documentId, int page, int size);

    /**
     * 对指定知识版本执行发布、下线等由实现支持的状态操作。
     *
     * @param versionId 知识文档版本标识
     * @param action 版本操作名称
     * @param body 当前操作的 JSON 请求数据
     * @return 操作后的版本信息
     */
    Map<String, Object> versionAction(long versionId, String action, JsonNode body);

    /**
     * 分页查看指定知识版本中的分片。
     *
     * @param versionId 知识文档版本标识
     * @param page 页码
     * @param size 每页记录数
     * @return 分片列表及分页信息
     */
    Map<String, Object> chunks(long versionId, int page, int size);

    /**
     * 查看知识条目的完整内容及来源页码。
     *
     * @param id 知识条目标识
     * @return 知识条目的正文、所属文档、版本与来源信息
     */
    Map<String, Object> unit(long id);

    /**
     * 在指定知识库的分片中按关键词搜索并分页。
     *
     * @param knowledgeId 知识库标识
     * @param keyword 分片内容的关键词筛选条件
     * @param page 页码
     * @param size 每页记录数
     * @return 匹配的分片及分页信息
     */
    Map<String, Object> searchChunks(long knowledgeId, String keyword, int page, int size);

    /**
     * 执行真实知识召回：可结合向量、文本融合与重排序，并记录召回审计。
     *
     * @param body 当前操作的 JSON 请求数据
     * @return 召回状态、降级原因、耗时和命中证据
     */
    Map<String, Object> recall(JsonNode body);

    /**
     * 复用真实知识召回并返回阶段明细，调试调用不写普通召回审计。
     *
     * @param body 当前操作的 JSON 请求数据
     * @return 普通召回结果及向量、文本、重排序等调试明细
     */
    Map<String, Object> recallForDebug(JsonNode body);

    /**
     * 在当前调用方可读的已发布版本中，找出同一用户记忆明确提及的资料。
     *
     * @param knowledgeId 已经绑定的知识库
     * @param memories 此次按用户实体召回的原文，不能由外部直接提交
     * @param permittedVersions 第三方版本授权，控制台无额外限制时为 null
     * @param tags 兼容接口对本库施加的文档标签范围
     * @return 唯一匹配版本或无法唯一定位的原因，不返回未授权资料名
     */
    Map<String, Object> resolveMentionedDocument(long knowledgeId, List<String> memories,
            java.util.Set<Long> permittedVersions, List<List<String>> tags);

    /**
     * 分页查询知识库的历史召回记录。
     *
     * @param knowledgeId 知识库标识
     * @param page 页码
     * @param size 每页记录数
     * @return 召回审计列表及分页信息
     */
    Map<String, Object> recalls(long knowledgeId, int page, int size);

    /**
     * 根据知识库检索结果执行知识问答。
     *
     * @param body 当前操作的 JSON 请求数据
     * @return 回答及关联的知识召回信息
     */
    Map<String, Object> qa(JsonNode body);

    /**
     * 查询知识库中的索引或处理任务。
     *
     * @param knowledgeId 知识库标识
     * @return 任务状态列表
     */
    List<Map<String, Object>> tasks(long knowledgeId);

    /**
     * 重新提交指定知识库中可重试的处理任务。
     *
     * @param knowledgeId 知识库标识
     * @param taskId 知识处理任务标识
     */
    void replay(long knowledgeId, long taskId);

    /**
     * 分页查询已保存的知识文件资源。
     *
     * @param page 页码
     * @param size 每页记录数
     * @return 文件资源列表及分页信息
     */
    Map<String, Object> resources(int page, int size);

    /** 仅处理当前租户待建立的知识索引，发布切换由任务的版本校验决定。 */
    void processIndexTasks();
}

package com.aic4j.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.springframework.web.multipart.MultipartFile;

/** 技能、版本、资源、挂载和用例管理。 */
public interface SkillService {
    /**
     * 查询当前租户最近更新的技能，最多返回 500 条。
     *
     * @return 技能基础信息视图列表
     */
    List<Map<String, Object>> list();
    /**
     * 创建技能基础信息；编码须符合格式并在当前租户内唯一。
     *
     * @param body 当前操作的 JSON 配置或审核请求
     * @return 新建的技能视图
     */
    Map<String, Object> create(JsonNode body);
    /**
     * 修改技能名称、描述、分类及启用状态；此操作不修改技能编码。
     *
     * @param id 待更新的技能标识
     * @param body 当前操作的 JSON 配置或审核请求
     * @return 更新后的技能视图
     */
    Map<String, Object> update(long id, JsonNode body);
    /**
     * 停用技能；已存在的版本与运行记录保留。
     *
     * @param id 要停用的技能标识
     */
    void disable(long id);
    /**
     * 校验技能后查询其所有版本，按记录标识倒序排列。
     *
     * @param id 所属技能标识
     * @return 该技能的版本视图列表
     */
    List<Map<String, Object>> versions(long id);
    /**
     * 创建 DRAFT 草稿版本，可选择复制同一技能已有版本的资源文件。
     *
     * @param id 所属技能标识
     * @param body 当前操作的 JSON 配置或审核请求
     * @return 新建的草稿版本视图
     */
    Map<String, Object> createVersion(long id, JsonNode body);
    /**
     * 修改草稿版本的 Markdown、触发示例、工具和资源策略等配置。
     *
     * @param id 所属技能标识
     * @param versionId 技能版本标识
     * @param body 当前操作的 JSON 配置或审核请求
     * @return 更新后的版本视图
     */
    Map<String, Object> updateVersion(long id, long versionId, JsonNode body);
    /**
     * 校验技能正文与输入输出 Schema，将草稿提交审核并记录提交操作。
     *
     * @param id 所属技能标识
     * @param versionId 技能版本标识
     * @return 状态为 PENDING 的版本视图
     */
    Map<String, Object> submit(long id, long versionId);
    /**
     * 审核并发布 PENDING 版本；要求技能启用且正文、Schema 校验通过。
     *
     * @param id 所属技能标识
     * @param versionId 技能版本标识
     * @return 状态为 PUBLISHED 的版本视图
     */
    Map<String, Object> publish(long id, long versionId);
    /**
     * 填写驳回原因，将待审核版本退回 DRAFT 并保留审核记录。
     *
     * @param id 所属技能标识
     * @param versionId 技能版本标识
     * @param body 包含必填驳回原因 note 的审核请求
     * @return 退回草稿后的版本视图
     */
    Map<String, Object> reject(long id, long versionId, JsonNode body);
    /**
     * 查询技能版本的审核记录，按记录标识正序排列。
     *
     * @param id 所属技能标识
     * @param versionId 技能版本标识
     * @return 包含操作人、动作、说明和时间的审核记录
     */
    List<Map<String, Object>> reviews(long id, long versionId);
    /**
     * 扫描正文和部分资源中的可疑固定关键词，结果仅供人工审核参考。
     *
     * @param id 所属技能标识
     * @param versionId 技能版本标识
     * @return 包含扫描提示 findings 和用途说明的映射
     */
    Map<String, Object> scan(long id, long versionId);
    /**
     * 将已发布版本状态改为 OFFLINE；版本内容仍然保留。
     *
     * @param id 所属技能标识
     * @param versionId 技能版本标识
     * @return 下线后的版本视图
     */
    Map<String, Object> offline(long id, long versionId);
    /**
     * 查询版本附带的资源路径与大小，不返回文件内容。
     *
     * @param id 所属技能标识
     * @param versionId 技能版本标识
     * @return 资源标识、路径和大小列表
     */
    List<Map<String, Object>> assets(long id, long versionId);
    /**
     * 向草稿版本添加资源，校验相对路径、大小和版本内总量。
     *
     * @param id 所属技能标识
     * @param versionId 技能版本标识
     * @param path 资源在 references、assets 或 scripts 下的相对路径
     * @param file 非空且不超过 2 MB 的资源文件
     */
    void uploadAsset(long id, long versionId, String path, MultipartFile file);
    /**
     * 删除属于指定草稿版本的资源文件。
     *
     * @param id 所属技能标识
     * @param versionId 技能版本标识
     * @param assetId 资源文件标识
     */
    void deleteAsset(long id, long versionId, long assetId);
    /**
     * 导入 Markdown 或 ZIP 技能包，解析 SKILL.md 并创建技能及 1.0.0 草稿。
     *
     * @param file 待导入的 .md 或 .zip 文件
     * @return 新建的技能与草稿版本视图
     */
    Map<String, Object> importPackage(MultipartFile file);
    /**
     * 将指定版本的 SKILL.md 和资源文件打包导出。
     *
     * @param id 所属技能标识
     * @param versionId 技能版本标识
     * @return 可再次导入的 ZIP 文件字节
     */
    byte[] exportPackage(long id, long versionId);
    /**
     * 查询指定智能体的技能挂载，按优先级及标识升序返回。
     *
     * @param agentId 智能体标识
     * @return 包含版本、触发方式和状态的挂载视图列表
     */
    List<Map<String, Object>> bindings(long agentId);
    /**
     * 创建或修改技能挂载，只接受已启用技能的已发布版本，并检查所需工具。
     *
     * @param agentId 智能体标识
     * @param bindingId 技能挂载标识；创建时可为 null
     * @param body 当前操作的 JSON 配置或审核请求
     * @return 保存后的技能挂载视图
     */
    Map<String, Object> saveBinding(long agentId, Long bindingId, JsonNode body);
    /**
     * 删除属于指定智能体的技能挂载。
     *
     * @param agentId 智能体标识
     * @param bindingId 要删除的技能挂载标识
     */
    void deleteBinding(long agentId, long bindingId);
    /**
     * 查询指定技能的调试用例，按标识倒序返回。
     *
     * @param skillId 所属技能标识
     * @return 调试用例视图列表
     */
    List<Map<String, Object>> cases(long skillId);
    /**
     * 为技能创建或修改调试用例，保存输入与期望文本。
     *
     * @param skillId 所属技能标识
     * @param caseId 调试用例标识；创建时可为 null
     * @param body 当前操作的 JSON 配置或审核请求
     * @return 保存后的调试用例视图
     */
    Map<String, Object> saveCase(long skillId, Long caseId, JsonNode body);
    /**
     * 删除属于指定技能的调试用例。
     *
     * @param skillId 所属技能标识
     * @param caseId 要删除的调试用例标识
     */
    void deleteCase(long skillId, long caseId);
    /**
     * 查询当前租户的技能运行记录，可按技能筛选，最多返回最近 200 条。
     *
     * @param skillId 技能标识；按技能筛选的可选条件可为 null
     * @return 运行状态、触发来源及详情列表
     */
    List<Map<String, Object>> runs(Long skillId);
    /**
     * 查询第三方接入凭据所属智能体的技能挂载及该凭据的授权状态。
     *
     * @param accessKeyId 第三方接入凭据标识
     * @return 每项附带 granted 标识的技能挂载列表
     */
    List<Map<String, Object>> accessSkills(long accessKeyId);
    /**
     * 替换接入凭据的技能授权范围；请求技能必须已挂载到凭据所属智能体。
     *
     * @param accessKeyId 第三方接入凭据标识
     * @param body 包含待授权 skillIds 数组的请求
     */
    void setAccessSkills(long accessKeyId, JsonNode body);
}

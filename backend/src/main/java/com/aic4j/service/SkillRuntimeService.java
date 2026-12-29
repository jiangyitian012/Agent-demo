package com.aic4j.service;

import java.util.List;
import java.util.Map;

/** 只在当前租户和智能体授权范围内发现、加载和执行技能。 */
public interface SkillRuntimeService {
    /**
     * 选择调用方显式指定的已授权技能和版本，创建技能运行记录；未指定技能时返回空结果。
     *
     * @param agentId 所属智能体标识
     * @param accessKeyId 第三方凭据标识；0 为管理端，负数表示入口未授权技能
     * @param subjectId 当前实体标识，用于运行记录主体摘要
     * @param message 本轮用户消息
     * @param requestedCode 显式指定的技能编码，可为空
     * @param requestedVersion 可选技能版本号
     * @param provider 当前模型服务商
     * @param model 当前模型名称
     * @return 技能运行标识、版本及资源策略等信息
     */
    Map<String, Object> select(long agentId, long accessKeyId, String subjectId, String message, String requestedCode, String requestedVersion,
            String provider, String model);
    /**
     * 提供当前调用方有权自动使用的技能目录，供语义规划使用。
     *
     * @param agentId 所属智能体标识
     * @param accessKeyId 第三方凭据标识；0 为管理端，负数表示入口未授权技能
     * @return 技能编码、名称、描述和触发示例列表
     */
    List<Map<String, String>> planningDirectory(long agentId, long accessKeyId);
    /**
     * 按规划器给出的编码选择已授权的自动技能并创建运行记录。
     *
     * @param agentId 所属智能体标识
     * @param accessKeyId 第三方凭据标识；0 为管理端，负数表示入口未授权技能
     * @param subjectId 当前实体标识，用于运行记录主体摘要
     * @param message 本轮用户消息
     * @param code 规划器选择的技能编码
     * @param provider 当前模型服务商
     * @param model 当前模型名称
     * @return 技能运行标识、版本及资源策略等信息
     */
    Map<String, Object> selectPlanned(long agentId, long accessKeyId, String subjectId, String message, String code,
            String provider, String model);
    /**
     * 执行或读取资源前重新检查技能、已发布版本、智能体挂载和调用方授权。
     *
     * @param runId 技能运行记录标识
     * @param agentId 所属智能体标识
     */
    void authorize(long runId, long agentId);
    /**
     * 结束仍在运行的技能记录，记录成功或失败状态及有限长度的说明。
     *
     * @param runId 技能运行记录标识
     * @param success 是否执行成功
     * @param detail 可选的运行结果或错误说明
     */
    void finish(long runId, boolean success, String detail);
    /**
     * 检查运行授权后追加资源、工具或脚本执行步骤，最多记录 30 项。
     *
     * @param runId 技能运行记录标识
     * @param agentId 所属智能体标识
     * @param type 步骤类型
     * @param name 步骤名称
     * @param status 步骤状态
     */
    void recordStep(long runId, long agentId, String type, String name, String status);
    /**
     * 检查运行授权后读取该版本的 SKILL.md 正文。
     *
     * @param runId 技能运行记录标识
     * @param agentId 所属智能体标识
     * @return 技能 Markdown 指令
     */
    String instructions(long runId, long agentId);
    /**
     * 检查运行授权和资源路径后读取不超过 32000 字节的 UTF-8 文本资源。
     *
     * @param runId 技能运行记录标识
     * @param agentId 所属智能体标识
     * @param path 技能包内相对路径
     * @return 技能包内的资源文本
     */
    String readResource(long runId, long agentId, String path);
    /**
     * 检查脚本授权后读取 scripts 目录下的 Python 文本。
     *
     * @param runId 技能运行记录标识
     * @param agentId 所属智能体标识
     * @param path 技能包内相对路径
     * @return 技能包内的 Python 脚本文本
     */
    String script(long runId, long agentId, String path);
    /**
     * 检查运行授权并读取技能版本是否启用脚本能力。
     *
     * @param runId 技能运行记录标识
     * @param agentId 所属智能体标识
     * @return 启用时为 true
     */
    boolean scriptsEnabled(long runId, long agentId);
    /**
     * 根据技能版本的输入 Schema 校验输入对象和大小。
     *
     * @param runId 技能运行记录标识
     * @param agentId 所属智能体标识
     * @param input 技能输入对象，null 按空对象处理
     */
    void validateInput(long runId, long agentId, Object input);
    /**
     * 当输出 Schema 非空对象时校验模型输出 JSON。
     *
     * @param runId 技能运行记录标识
     * @param agentId 所属智能体标识
     * @param output 待校验的模型输出文本
     */
    void validateOutput(long runId, long agentId, String output);
    /**
     * 读取运行版本的输出 Schema，读取前重新检查授权。
     *
     * @param runId 技能运行记录标识
     * @param agentId 所属智能体标识
     * @return 输出 Schema JSON 文本
     */
    String outputSchema(long runId, long agentId);
    /**
     * 读取运行版本允许的工具标识，读取前重新检查授权。
     *
     * @param runId 技能运行记录标识
     * @param agentId 所属智能体标识
     * @return 技能配置的工具标识列表
     */
    List<String> allowedTools(long runId, long agentId);
}

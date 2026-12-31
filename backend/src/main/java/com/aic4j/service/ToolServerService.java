package com.aic4j.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;

/**
 * 租户工具中心管理入口。
 * 修改已有服务需要客户端提交上次看到的修订号，密钥为只写字段。
 */
public interface ToolServerService {
    /** 返回当前租户可审阅的服务、目录、验证和挂载状态。 */
    List<Map<String, Object>> list();

    /** 创建或修改服务。更换服务地址不得携带原有凭据。 */
    Map<String, Object> save(Long id, JsonNode input);

    /** 仅对 MCP 发起握手和工具发现，禁止用任意业务参数试运行。 */
    Map<String, Object> discover(long id, long revision);

    /** 用审核者明确选择的工具名替换服务启用集合。 */
    Map<String, Object> select(long id, long revision, List<String> names);

    /** 删除未被挂载的服务。 */
    void delete(long id, long revision);

    /** 将已启用工具以租户内的智能体别名挂载，不复制凭据。 */
    Map<String, Object> bind(long agentId, long serverId, long revision, String name, String toolId);

    /** 获取指定接入凭据可授予的挂载、已选范围和版本摘要。 */
    Map<String, Object> grants(long accessKeyId);

    /** 使用已审阅的授权快照提交完整替换，空集即撤销全部工具。 */
    Map<String, Object> grant(long accessKeyId, String version, List<Long> pluginIds);
}

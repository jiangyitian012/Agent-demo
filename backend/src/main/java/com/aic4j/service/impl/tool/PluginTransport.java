package com.aic4j.service.impl.tool;

import com.aic4j.entity.AgentPlugin;
import com.aic4j.security.SecretCipher;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 工具发现与调用共用 MCP 生命周期，握手后才允许列出或使用工具。
 * <p>
 * 发现只读目录，执行必须由图内确认节点传入已审核的挂载快照和动作编号。
 * 本类不接受模型提供的服务器地址、密钥或调用方法。
 */
final class PluginTransport {
    private final SafeRemoteClient remote;
    private final SecretCipher cipher;
    private final ObjectMapper json;

    /** 所有协议统一使用平台安全客户端和现有凭据加密服务。 */
    PluginTransport(SafeRemoteClient remote, SecretCipher cipher, ObjectMapper json) {
        this.remote = remote;
        this.cipher = cipher;
        this.json = json;
    }

    /**
     * 读取分页工具列表，拒绝重复游标、重复名称和异常数量，禁止保存不完整的目录。
     * @param plugin 由工具中心构建的服务配置
     * @return 待校验、待用户启用的远端工具
     */
    ArrayNode discover(AgentPlugin plugin) throws Exception {
        if (!plugin.protocol.startsWith("MCP_")) throw new IllegalArgumentException("仅 MCP 支持自动发现");
        try (ToolConnection connection = new ToolConnection(remote, json, plugin, token(plugin))) {
            connection.start(null);
            JsonNode hello = initialize(connection, plugin.protocol);
            if (!hello.at("/capabilities/tools").isObject()) throw new IllegalStateException("服务没有声明工具能力");
            ArrayNode tools = json.createArrayNode();
            Set<String> cursors = new HashSet<String>();
            Set<String> names = new HashSet<String>();
            String cursor = "";
            int total = 0;
            for (long page = 0; page < 20; page++) {
                JsonNode result = rpc(connection, 2L + page, "tools/list",
                        cursor.isEmpty() ? Map.of() : Map.of("cursor", cursor), null);
                if (!result.path("tools").isArray()) throw new IllegalStateException("工具清单格式无效");
                for (JsonNode item : result.path("tools")) {
                    total += item.toString().length();
                    if (total > 512000 || tools.size() >= 128) throw new IllegalStateException("工具清单过大，请拆分服务");
                    if (!names.add(item.path("name").asText())) throw new IllegalStateException("工具名称重复");
                    tools.add(item);
                }
                if (result.hasNonNull("nextCursor") && !result.path("nextCursor").isTextual())
                    throw new IllegalStateException("工具分页标识无效");
                cursor = result.path("nextCursor").asText("");
                if (cursor.isEmpty()) return tools;
                if (cursor.length() > 4096 || !cursors.add(cursor)) throw new IllegalStateException("工具分页标识无效或重复");
            }
            throw new IllegalStateException("工具分页过多，请拆分服务");
        }
    }

    /**
     * 根据已确认的协议执行一个明确的动作。普通旧接口沿用原有调用约定。
     * @param plugin 已在执行前重新校验的挂载信息
     * @param arguments 符合 Schema 的最终参数
     * @param operationId 幂等标识，不允许模型覆盖
     * @return 工具回包，作为不可信数据交给后续节点
     */
    String invoke(AgentPlugin plugin, ObjectNode arguments, String operationId) throws Exception {
        if ("LOCAL".equals(plugin.protocol)) {
            if (!"current_time".equals(plugin.remoteName)) throw new IllegalArgumentException("未知内置工具");
            ZoneId zone = ZoneId.of(arguments.path("zone").asText("Asia/Shanghai"));
            return json.writeValueAsString(Map.of("time", ZonedDateTime.now(zone).toString(), "zone", zone.getId()));
        }
        String token = token(plugin);
        if ("HTTP_JSON".equals(plugin.protocol) && plugin.serverId == null) {
            String payload = json.writeValueAsString(arguments);
            if (operationId == null) return remote.postPlugin(plugin.endpointUrl, payload, token, null, null, null).body();
            return remote.postPlugin(plugin.endpointUrl, payload, token, null, null, null, operationId).body();
        }
        if (!List.of("MCP_HTTP", "MCP_SSE", "MCP_WS", "HTTP_JSON").contains(plugin.protocol))
            throw new IllegalArgumentException("工具挂载未通过服务校验");
        try (ToolConnection connection = new ToolConnection(remote, json, plugin, token)) {
            connection.start(operationId);
            if ("HTTP_JSON".equals(plugin.protocol)) {
                String response = connection.exchange(json.writeValueAsString(arguments), null, operationId);
                if (response.isBlank() || json.readTree(response) == null) throw new IllegalStateException("工具没有返回 JSON");
                return response;
            }
            initialize(connection, plugin.protocol);
            JsonNode result = rpc(connection, 2, "tools/call",
                    Map.of("name", plugin.remoteName, "arguments", arguments), operationId);
            if (result.path("isError").asBoolean(false)) throw new IllegalStateException("MCP 工具返回错误");
            if (!result.path("content").isArray() && !result.hasNonNull("structuredContent"))
                throw new IllegalStateException("MCP 工具缺少执行结果");
            return json.writeValueAsString(result);
        }
    }

    /** 只有实际连接时才解密，不将明文存入实体、日志、检查点或接口响应。 */
    private String token(AgentPlugin plugin) {
        return plugin.authCipher == null || plugin.authCipher.isBlank() ? "" : cipher.decrypt(plugin.authCipher);
    }

    /** 先协商协议版本再发送 initialized 通知，兼容使用传统 SSE 的服务。 */
    private JsonNode initialize(ToolConnection connection, String protocol) throws Exception {
        String requested = "MCP_SSE".equals(protocol) ? "2024-11-05" : "2025-11-25";
        JsonNode result = rpc(connection, 1, "initialize", Map.of("protocolVersion", requested,
                "capabilities", Map.of(), "clientInfo", Map.of("name", "ai-center-langgraph4j", "version", "1.0")), null);
        String version = result.path("protocolVersion").asText("");
        if (!List.of("2025-03-26", "2025-06-18", "2025-11-25").contains(version)
                && !("2024-11-05".equals(version) && !"MCP_HTTP".equals(protocol)))
            throw new IllegalStateException("MCP 版本不受支持");
        connection.negotiate(version);
        connection.exchange(json.writeValueAsString(Map.of("jsonrpc", "2.0", "method", "notifications/initialized")), null, null);
        return result;
    }

    /** 严格核对返回的版本、请求编号、结果类型和错误标记，错误正文不得直接回显。 */
    private JsonNode rpc(ToolConnection connection, long id, String method, Map<String, ?> params,
            String operation) throws Exception {
        String payload = json.writeValueAsString(Map.of("jsonrpc", "2.0", "id", id, "method", method, "params", params));
        JsonNode response = json.readTree(connection.exchange(payload, id, operation));
        if (response == null || !"2.0".equals(response.path("jsonrpc").asText())
                || !response.path("id").isIntegralNumber() || !response.path("id").canConvertToLong()
                || response.path("id").longValue() != id || response.hasNonNull("error") || !response.path("result").isObject())
            throw new IllegalStateException("MCP 响应格式、编号或状态无效");
        return response.path("result");
    }
}

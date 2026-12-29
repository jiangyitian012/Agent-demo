package com.aic4j.service.impl;

import com.aic4j.entity.AgentPlugin;
import com.aic4j.security.SecretCipher;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.Map;

/**
 * 统一处理 HTTP JSON 与 MCP 的协议差异。调用方先校验工具权限和动作，
 * 本类只在实际发送时解密凭据，初始化会话不携带业务动作的幂等键。
 */
final class PluginTransport {
    private final SafeRemoteClient remote;
    private final SecretCipher cipher;
    private final ObjectMapper json;

    /**
     * @param remote 带有主机与网络地址校验的外部请求客户端
     * @param cipher 仅发送时解密工具凭据的服务
     * @param json 用于序列化插件参数及校验 MCP 响应
     */
    PluginTransport(SafeRemoteClient remote, SecretCipher cipher, ObjectMapper json) {
        this.remote = remote;
        this.cipher = cipher;
        this.json = json;
    }

    /**
     * 按工具协议发送 HTTP JSON 请求，或完成 MCP 初始化、会话协商及 tools/call 调用。
     *
     * @param plugin 当前智能体的工具配置
     * @param arguments 经 Schema 校验的工具参数对象
     * @param operationId 经用户确认后的幂等键，旧版内部工具调用为空
     * @return 远程工具返回的正文或 MCP 结果 JSON
     * @throws Exception 远程调用或 JSON 解析失败时抛出
     */
    String invoke(AgentPlugin plugin, ObjectNode arguments, String operationId) throws Exception {
        String token = plugin.authCipher == null || plugin.authCipher.isBlank() ? "" : cipher.decrypt(plugin.authCipher);
        if ("HTTP_JSON".equals(plugin.protocol))
            return send(plugin, arguments, token, null, null, null, operationId).body();
        // MCP 使用初始化、initialized 通知、tools/call 的顺序，并沿用服务端返回的会话标识。
        Map<String, Object> initialize = Map.of("jsonrpc", "2.0", "id", 1, "method", "initialize", "params",
                Map.of("protocolVersion", "2025-03-26", "capabilities", Map.of(),
                        "clientInfo", Map.of("name", "ai-center-langgraph4j", "version", "1.0")));
        SafeRemoteClient.PluginResponse hello = remote.postPlugin(plugin.endpointUrl,
                json.writeValueAsString(initialize), token, null, null, 1L);
        JsonNode initResult = rpcResult(hello.body(), 1);
        String version = initResult.path("protocolVersion").asText("");
        if (!List.of("2025-03-26", "2025-06-18", "2025-11-25").contains(version))
            throw new IllegalStateException("MCP 版本不受支持");
        String session = hello.sessionId();
        if (session != null && (session.length() > 200 || session.contains("\r") || session.contains("\n")))
            throw new IllegalStateException("MCP 会话标识无效");
        Map<String, Object> initialized = Map.of("jsonrpc", "2.0", "method", "notifications/initialized");
        remote.postPlugin(plugin.endpointUrl, json.writeValueAsString(initialized), token, session, version, null);
        Map<String, Object> call = Map.of("jsonrpc", "2.0", "id", 2, "method", "tools/call",
                "params", Map.of("name", plugin.remoteName, "arguments", arguments));
        SafeRemoteClient.PluginResponse reply = send(plugin, call, token, session, version, 2L, operationId);
        JsonNode result = rpcResult(reply.body(), 2);
        if (result.path("isError").asBoolean(false)) throw new IllegalStateException("MCP 工具返回错误");
        return json.writeValueAsString(result);
    }

    /**
     * 校验 MCP JSON-RPC 版本、响应标识、错误字段和结果对象。
     *
     * @param body MCP 服务返回的 JSON 文本
     * @param expectedId 预期 JSON-RPC 响应标识
     * @return 响应中的 result 对象
     * @throws Exception 远程调用或 JSON 解析失败时抛出
     */
    private JsonNode rpcResult(String body, long expectedId) throws Exception {
        JsonNode result = json.readTree(body);
        if (!"2.0".equals(result.path("jsonrpc").asText()) || result.path("id").asLong(-1) != expectedId
                || result.hasNonNull("error") || !result.path("result").isObject())
            throw new IllegalStateException("MCP 工具响应格式或状态无效");
        return result.path("result");
    }

    /**
     * 只在执行 HTTP 动作或 MCP 的 tools/call 时发送幂等键。
     *
     * @param plugin 刚复核过的工具配置
     * @param body 动作参数或完整的 MCP 消息
     * @param token 已解密的插件凭据
     * @param session 服务端协商的可选会话 ID
     * @param version 当前 MCP 版本
     * @param id MCP 消息编号
     * @param operationId 服务端生成的动作标识
     * @return 工具的响应正文和会话 ID
     * @throws Exception 序列化或通信失败
     */
    private SafeRemoteClient.PluginResponse send(AgentPlugin plugin, Object body, String token, String session,
            String version, Long id, String operationId) throws Exception {
        String encoded = json.writeValueAsString(body);
        if (operationId == null) return remote.postPlugin(plugin.endpointUrl, encoded, token, session, version, id);
        return remote.postPlugin(plugin.endpointUrl, encoded, token, session, version, id, operationId);
    }
}

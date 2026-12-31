package com.aic4j.service.impl.tool;

import com.aic4j.entity.ToolServer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * 工具中心及历史独立工具共用的参数合同。
 * <p>
 * 远端服务提供的说明和 Schema 视为未受信任的数据。仅保存必要字段，
 * 发现新工具或定义变化时必须由租户重新审核启用。
 */
final class ToolDefinitions {
    private static final SchemaRegistry SCHEMAS = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);
    /** 工具定义校验无会话状态，所有入口共用同一套大小、深度和引用限制。 */
    private ToolDefinitions() {}

    /** 工具只接收 JSON 对象。无参数的 MCP 工具允许省略 properties。 */
    static ObjectNode schema(JsonNode input) {
        ObjectNode data = checked(input);
        try { SCHEMAS.getSchema(data).initializeValidators(); }
        catch (RuntimeException error) { throw new IllegalArgumentException("工具的输入 Schema 无效"); }
        return data;
    }

    /**
     * 历史独立挂载和新目录执行前走同一套约束，避免只在保存配置时检查新数据。
     * @param input 数据库中读取的工具定义
     * @param args 模型建议参数和服务端参数合并后的最终值
     * @return 仅当定义可安全解析、参数同时符合约束时允许发起调用
     */
    static boolean accepts(JsonNode input, JsonNode args) {
        try {
            return SCHEMAS.getSchema(checked(input)).validate(args).isEmpty();
        } catch (RuntimeException error) {
            return false;
        }
    }

    /** 仅接受对象入参，补齐空 properties，保留原始定义供调用方比较版本。 */
    private static ObjectNode checked(JsonNode input) {
        if (input == null || !input.isObject() || !"object".equals(input.path("type").asText())
                || input.has("properties") && !input.path("properties").isObject())
            throw new IllegalArgumentException("输入 Schema 必须为 object，properties 必须是对象");
        if (input.toString().length() > 20000) throw new IllegalArgumentException("输入 Schema 超过 20000 字符");
        checkReferences(input, input, 0, 4096);
        ObjectNode data = input.deepCopy();
        if (!data.has("properties")) data.putObject("properties");
        return data;
    }

    /**
     * 限制工具自带的 JSON Schema。只支持内置方言和本地定义，不允许解析器访问远端资源。
     * <p>
     * 一并遍历本地引用目标，递归引用受深度限制，大量重复引用受总节点数限制。
     * 用剩余预算作为返回值，确保兄弟字段和引用分支共用同一个上限。
     *
     * @param root 工具输入 Schema 根节点
     * @param node 当前访问节点
     * @param depth 从根到当前字段的深度，最多 16 层
     * @param budget 本次检查剩余的节点数，初始为 4096
     * @return 当前分支检查完毕后的剩余预算
     */
    private static int checkReferences(JsonNode root, JsonNode node, int depth, int budget) {
        if (depth > 16 || budget < 1) throw new IllegalArgumentException("Schema 嵌套或引用展开超过限制");
        budget--;
        if (node.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                String key = field.getKey();
                JsonNode value = field.getValue();
                if ("$schema".equals(key) && !List.of("https://json-schema.org/draft/2020-12/schema",
                        "https://json-schema.org/draft/2019-09/schema", "http://json-schema.org/draft-07/schema#",
                        "http://json-schema.org/draft-06/schema#", "http://json-schema.org/draft-04/schema#")
                        .contains(value.asText("")))
                    throw new IllegalArgumentException("工具输入只允许内置 Schema 方言");
                if ("$dynamicRef".equals(key) || "$recursiveRef".equals(key))
                    throw new IllegalArgumentException("工具输入不支持动态或递归引用");
                if ("$ref".equals(key)) {
                    String pointer = value.asText("");
                    if (!(pointer.startsWith("#/$defs/") || pointer.startsWith("#/definitions/"))
                            || pointer.contains("%"))
                        throw new IllegalArgumentException("Schema 仅支持本地定义引用");
                    JsonNode target = root.at(pointer.substring(1));
                    if (!target.isObject()) throw new IllegalArgumentException("引用的 Schema 定义无效");
                    budget = checkReferences(root, target, depth + 1, budget);
                }
                if (("$id".equals(key) || "id".equals(key) && value.isTextual())
                        && !value.asText("").startsWith("#"))
                    throw new IllegalArgumentException("Schema 不允许声明外部标识");
                budget = checkReferences(root, value, depth + 1, budget);
            }
        } else if (node.isArray()) {
            for (JsonNode item : node) budget = checkReferences(root, item, depth + 1, budget);
        }
        return budget;
    }

    /** 从发现结果中保留名称、描述和输入定义，更新后必须使用当前审核通过的签名。 */
    static ObjectNode definition(JsonNode raw, ArrayNode previous) {
        String name = raw.path("name").asText("");
        if (!raw.path("name").isTextual() || !name.matches("[A-Za-z0-9_.-]{1,120}"))
            throw new IllegalArgumentException("工具名称仅支持最多 120 位字母、数字、点、下划线与连字符");
        String description = raw.path("description").asText("").trim();
        if (description.isBlank()) description = name;
        if (description.length() > 1000) throw new IllegalArgumentException("工具说明不能超过 1000 个字符");
        ObjectNode item = JsonNodeFactory.instance.objectNode();
        item.put("name", name);
        item.put("description", description);
        item.set("inputSchema", schema(raw.path("inputSchema")));
        item.put("enabled", false);
        if (previous != null) {
            for (JsonNode old : previous) {
                if (name.equals(old.path("name").asText()) && description.equals(old.path("description").asText())
                        && old.path("inputSchema").equals(item.path("inputSchema"))) {
                    item.put("enabled", old.path("enabled").asBoolean(false));
                    break;
                }
            }
        }
        return item;
    }

    /** 内置时间工具无网络访问或文件读取能力，只接受时区名称。 */
    static ObjectNode clock() {
        ObjectNode raw = JsonNodeFactory.instance.objectNode();
        raw.put("name", "current_time");
        raw.put("description", "查询指定时区的当前日期与时间，默认使用上海时区");
        ObjectNode input = raw.putObject("inputSchema").put("type", "object").put("additionalProperties", false);
        input.putObject("properties").putObject("zone").put("type", "string").put("maxLength", 64)
                .put("description", "IANA 时区，如 Asia/Shanghai 或 UTC");
        return definition(raw, null);
    }

    /** 摘要绑定服务、认证目标和函数定义。改地址或更换密钥需要重新审核挂载。 */
    static String signature(ToolServer server, JsonNode item) {
        String envelope = JsonNodeFactory.instance.arrayNode().add(server.id).add(server.protocol)
                .add(server.endpointUrl).add(server.authType).add(server.authHeader).add(server.authCipher)
                .add(item.path("name")).add(item.path("description")).add(item.path("inputSchema")).toString();
        return ToolOperationLedger.digest(envelope);
    }

    /** 服务器开关、凭据完整性与校验状态同时满足才能挂载。 */
    static boolean ready(ToolServer server) {
        return server != null && Boolean.TRUE.equals(server.enabled)
                && ("NONE".equals(server.authType) || server.authCipher != null && !server.authCipher.isBlank())
                && List.of("PASSED", "MANUAL").contains(server.verifyStatus);
    }
}

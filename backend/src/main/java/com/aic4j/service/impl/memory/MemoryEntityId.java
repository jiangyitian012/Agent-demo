package com.aic4j.service.impl.memory;

import java.util.Map;

/**
 * 长期记忆实体标识的基础校验工具。
 * 保留用户提供的原文，包括大小写和空格；拒绝空值、超长值及不完整的 UTF-16 代理对。
 */
public final class MemoryEntityId {
    /** 兼容调用仅允许由服务端构建按库绑定，普通自定义字段禁止使用此命名空间。 */
    public static final String LIBRARY_PREFIX = "aic4jLibrary_";

    /**
     * 工具类只提供静态校验方法，不需要创建实例。
     */
    private MemoryEntityId() {}

    /**
     * 检查实体标识能否按原样可靠存储和区分，不执行去空格或大小写转换。
     * 长度按 Java 字符串的 UTF-16 代码单元计算，最多 120；代理对必须完整。
     *
     * @param value 调用方提供的长期记忆实体标识
     * @return 校验通过后的原始标识
     * @throws IllegalArgumentException 标识为空白、超长或包含不完整代理对时抛出
     */
    public static String require(String value) {
        if (value == null || value.isBlank() || value.length() > 120)
            throw new IllegalArgumentException("实体 ID 不能为空且不能超过 120 字符");
        // 高位代理后必须紧跟低位代理；跳过成对的低位字符，单独出现的低位代理视为无效。
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            if (Character.isHighSurrogate(current)) {
                if (index + 1 >= value.length() || !Character.isLowSurrogate(value.charAt(index + 1)))
                    throw new IllegalArgumentException("实体 ID 包含无效字符");
                index++;
            } else if (Character.isLowSurrogate(current)) {
                throw new IllegalArgumentException("实体 ID 包含无效字符");
            }
        }
        return value;
    }

    /**
     * 解析一个记忆库在本轮使用的实体。检查点、召回和抽取必须使用同一优先级。
     * <p>
     * 指定库绑定时，空值代表本轮跳过该库。仅默认用户字段允许回退到内部主体，
     * 自定义字段缺失时不能读取其他实体的记忆。
     *
     * @param libraryId 挂载或旧版默认库的标识
     * @param field 挂载的实体字段，未配置时使用 external_user_id
     * @param userKey 当前会话内部主体
     * @param entities 本轮通过校验的实体键值
     * @return 实体原文，缺少指定字段或显式跳过该库时返回 null
     */
    public static String resolve(String libraryId, String field, String userKey, Map<String, String> entities) {
        String specific = LIBRARY_PREFIX + libraryId;
        if (entities.containsKey(specific)) {
            String value = entities.get(specific);
            return value == null || value.isBlank() ? null : value;
        }
        if (field == null || field.isEmpty() || "external_user_id".equals(field)) {
            return entities.getOrDefault("external_user_id", userKey);
        }
        if ("userId".equals(field)) {
            return entities.getOrDefault("userId", userKey);
        }
        return entities.get(field);
    }
}

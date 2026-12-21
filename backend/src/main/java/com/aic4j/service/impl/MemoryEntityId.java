package com.aic4j.service.impl;

/** 实体标识按原文精确区分，拒绝无法无损编码的字符。 */
final class MemoryEntityId {
    private MemoryEntityId() {}

    static String require(String value) {
        if (value == null || value.isBlank() || value.length() > 120)
            throw new IllegalArgumentException("实体 ID 不能为空且不能超过 120 字符");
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
}

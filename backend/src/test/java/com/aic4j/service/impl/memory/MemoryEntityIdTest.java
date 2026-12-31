package com.aic4j.service.impl.memory;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** 实体 ID 必须保留原文且可无损编码。 */
class MemoryEntityIdTest {
    /**
     * 验证记忆实体标识保留大小写、空格和合法 Unicode 字符。
     */
    @Test
    void preservesCaseWhitespaceAndUnicode() {
        assertEquals("User ", MemoryEntityId.require("User "));
        assertNotEquals(MemoryEntityId.require("User"), MemoryEntityId.require("user"));
        assertNotEquals(MemoryEntityId.require("é"), MemoryEntityId.require("e\u0301"));
        assertEquals("用户😀", MemoryEntityId.require("用户😀"));
    }

    /**
     * 验证实体标识拒绝不完整代理对和空白值。
     */
    @Test
    void rejectsUnpairedSurrogatesAndBlankValues() {
        assertThrows(IllegalArgumentException.class, new Executable()
        {
            /**
             * 执行当前操作并返回处理结果。
             */
            public void execute() { MemoryEntityId.require("\uD800"); }
        });
        assertThrows(IllegalArgumentException.class, new Executable()
        {
            /**
             * 执行当前操作并返回处理结果。
             */
            public void execute() { MemoryEntityId.require("\uDC00"); }
        });
        assertThrows(IllegalArgumentException.class, new Executable()
        {
            /**
             * 执行当前操作并返回处理结果。
             */
            public void execute() { MemoryEntityId.require(" "); }
        });
    }
}

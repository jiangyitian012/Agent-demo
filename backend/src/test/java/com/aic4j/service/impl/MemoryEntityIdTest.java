package com.aic4j.service.impl;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** 实体 ID 必须保留原文且可无损编码。 */
class MemoryEntityIdTest {
    @Test
    void preservesCaseWhitespaceAndUnicode() {
        assertEquals("User ", MemoryEntityId.require("User "));
        assertNotEquals(MemoryEntityId.require("User"), MemoryEntityId.require("user"));
        assertNotEquals(MemoryEntityId.require("é"), MemoryEntityId.require("e\u0301"));
        assertEquals("用户😀", MemoryEntityId.require("用户😀"));
    }

    @Test
    void rejectsUnpairedSurrogatesAndBlankValues() {
        assertThrows(IllegalArgumentException.class, new Executable() {
            public void execute() { MemoryEntityId.require("\uD800"); }
        });
        assertThrows(IllegalArgumentException.class, new Executable() {
            public void execute() { MemoryEntityId.require("\uDC00"); }
        });
        assertThrows(IllegalArgumentException.class, new Executable() {
            public void execute() { MemoryEntityId.require(" "); }
        });
    }
}

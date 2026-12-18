package com.aic4j.service;

/** 智能体未获指定记忆库或规则的访问权限。 */
public class MemoryAccessDeniedException extends RuntimeException {
    public MemoryAccessDeniedException(String message) {
        super(message);
    }
}

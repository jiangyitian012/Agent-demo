package com.aic4j.service;

/** 智能体未获指定记忆库或规则的访问权限。 */
public class MemoryAccessDeniedException extends RuntimeException {
    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param message 当前用户输入。
     */
    public MemoryAccessDeniedException(String message) {
        super(message);
    }
}

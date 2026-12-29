package com.aic4j.service;

/** 同一个幂等键不能对应不同内容。 */
public class MemoryConflictException extends RuntimeException {
    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param message 当前用户输入。
     */
    public MemoryConflictException(String message) {
        super(message);
    }
}

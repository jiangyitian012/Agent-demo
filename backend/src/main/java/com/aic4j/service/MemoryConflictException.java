package com.aic4j.service;

/** 同一个幂等键不能对应不同内容。 */
public class MemoryConflictException extends RuntimeException {
    public MemoryConflictException(String message) {
        super(message);
    }
}

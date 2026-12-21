package com.aic4j.service;

/** 已认证账号缺少当前操作权限。 */
public class ConsoleAccessDeniedException extends RuntimeException {
    public ConsoleAccessDeniedException(String message) { super(message); }
}

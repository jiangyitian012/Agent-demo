package com.aic4j.service;

/** 已认证账号缺少当前操作权限。 */
public class ConsoleAccessDeniedException extends RuntimeException {
    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param message 当前用户输入。
     */
    public ConsoleAccessDeniedException(String message) { super(message); }
}

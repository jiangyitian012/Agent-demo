package com.aic4j.security;

/** 认证主体与当前工作区分开保存，平台切换租户不会冒充租户用户。 */
public record ConsoleIdentity(long userId, long subjectTenantId, long workspaceTenantId,
        String username, String role, boolean mustChangePassword, String sessionHash, String csrfToken) {}

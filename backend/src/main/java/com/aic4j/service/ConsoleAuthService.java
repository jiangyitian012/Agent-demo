package com.aic4j.service;

import com.aic4j.security.ConsoleIdentity;
import java.util.Map;

/** 管理端登录、会话和密码管理。 */
public interface ConsoleAuthService {
    record LoginResult(String token, ConsoleIdentity identity) {}
    LoginResult login(String tenantCode, String username, String password);
    LoginResult login(String tenantCode, String username, String password, String loginType);
    ConsoleIdentity authenticate(String token);
    Map<String, Object> view(ConsoleIdentity identity);
    void logout(ConsoleIdentity identity);
    void changePassword(ConsoleIdentity identity, String oldPassword, String newPassword);
    void selectWorkspace(ConsoleIdentity identity, long tenantId);
}

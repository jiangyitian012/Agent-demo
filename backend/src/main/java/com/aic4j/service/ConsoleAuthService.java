package com.aic4j.service;

import com.aic4j.security.ConsoleIdentity;
import java.util.Map;

/** 管理端登录、会话和密码管理。 */
public interface ConsoleAuthService {
    /**
     * 管理端登录成功时返回的会话令牌和身份。
     *
     * @param token 本次生成的会话令牌明文，仅交给登录响应写入 Cookie
     * @param identity 已认证的管理端身份
     */
    record LoginResult(String token, ConsoleIdentity identity) {}
    /**
     * 验证租户和账号密码并创建会话，不额外限定登录身份类型。
     *
     * @param tenantCode 租户编码；空值表示平台账号
     * @param username 登录账号
     * @param password 用户输入的密码
     * @return 登录成功时返回会话令牌与身份；认证失败时返回 null
     */
    LoginResult login(String tenantCode, String username, String password);
    /**
     * 验证租户、账号密码与所选登录类型，成功后创建有效期为 8 小时的管理端会话。
     * 连续 5 次密码错误会锁定账号 10 分钟；账号或租户不可用时不创建会话。
     *
     * @param tenantCode 租户编码；空值表示平台账号
     * @param username 登录账号
     * @param password 用户输入的密码
     * @param loginType 可选的登录身份类型，用于核对平台、租户管理员或成员入口
     * @return 登录成功时返回会话令牌与身份；条件不满足时返回 null
     */
    LoginResult login(String tenantCode, String username, String password, String loginType);
    /**
     * 根据会话令牌恢复管理端身份，并实时校验会话有效期、账号状态、凭据版本和租户状态。
     *
     * @param token 客户端提供的原始会话令牌
     * @return 通过校验的身份；令牌无效、已过期或账号不可用时返回 null
     */
    ConsoleIdentity authenticate(String token);
    /**
     * 组装当前账号、身份范围、工作区、首次改密状态、CSRF 值和实时有效权限。
     *
     * @param identity 已认证的管理端身份
     * @return 管理端会话视图，不包含会话令牌明文或密码摘要
     */
    Map<String, Object> view(ConsoleIdentity identity);
    /**
     * 删除当前身份对应的服务端登录会话。
     *
     * @param identity 包含当前会话摘要的已认证身份
     */
    void logout(ConsoleIdentity identity);
    /**
     * 锁定账号并校验旧密码，新密码通过长度要求且不能与旧密码相同。
     * 修改后清除首次改密标记、更新凭据版本并删除该账号所有旧会话。
     *
     * @param identity 当前已认证的管理端身份
     * @param oldPassword 当前密码
     * @param newPassword 符合密码策略的新密码
     */
    void changePassword(ConsoleIdentity identity, String oldPassword, String newPassword);
    /**
     * 更新会话工作区；只能选择当前身份所属的权限范围，不能切换到其他租户或平台。
     *
     * @param identity 当前已认证的管理端身份
     * @param tenantId 目标工作区租户标识
     */
    void selectWorkspace(ConsoleIdentity identity, long tenantId);
}

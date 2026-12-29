package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 平台或租户管理账号；密码只存自适应哈希。 */
@TableName("aic4j_admin_user")
public class AdminUser {
    /** 管理账号主键 ID；自动递增。 */
    @TableId(type = IdType.AUTO) public Long id;
    /** 账号所属范围 ID；0=平台账号，其他值=对应租户 ID；默认 0。 */
    public Long tenantId;
    /** 管理端登录账号。 */
    public String username;
    /** 管理账号密码的不可逆哈希。 */
    public String passwordHash;
    /** 账号类型：PLATFORM_ADMIN=平台管理员，PLATFORM_MEMBER=平台成员，TENANT_ADMIN=租户管理员，TENANT_MEMBER=租户成员。 */
    public String roleName;
    /** 启用状态：1=启用，0=停用；默认 1。 */
    public Boolean enabled;
    /** 首次登录是否必须改密：1=必须修改，0=无需强制修改；默认 1。 */
    public Boolean mustChangePassword;
    /** 账号凭据版本，修改密码或状态后递增以使旧会话失效；默认 1。 */
    public Integer credentialVersion;
    /** 连续登录失败次数，达到阈值会触发暂时锁定；默认 0。 */
    public Integer failedAttempts;
    /** 账号锁定截止时间；NULL=当前没有锁定截止时间。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS) public LocalDateTime lockedUntil;
    /** 创建时间。 */
    public LocalDateTime createdAt;
}

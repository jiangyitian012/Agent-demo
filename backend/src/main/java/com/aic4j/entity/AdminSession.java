package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 管理端会话，以令牌哈希作为主键。 */
@TableName("aic4j_admin_session")
public class AdminSession {
    /** 管理会话令牌的哈希摘要。 */
    @TableId(type = IdType.INPUT) public String id;
    /** 关联的管理账号 ID。 */
    public Long userId;
    /** 账号凭据版本，修改密码或状态后递增以使旧会话失效。 */
    public Integer credentialVersion;
    /** 会话所属工作区租户 ID；0=平台工作区。 */
    public Long workspaceTenantId;
    /** 当前会话的跨站请求伪造防护令牌。 */
    public String csrfToken;
    /** 过期时间。 */
    public LocalDateTime expiresAt;
    /** 创建时间。 */
    public LocalDateTime createdAt;
}

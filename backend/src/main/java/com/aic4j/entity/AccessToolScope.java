package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 第三方工具授权白名单，按租户、接入凭据和工具挂载逐项授权。 */
@TableName("aic4j_access_tool_scope")
public class AccessToolScope {
    /** 第三方工具授权记录主键 ID；自动递增。 */
    @TableId(type = IdType.AUTO)
    public Long id;

    /** 授权所属租户 ID，由服务端授权上下文提供。 */
    public Long tenantId;

    /** 具体的第三方接入凭据 ID，独立于实体共享范围。 */
    public Long accessKeyId;

    /** 获准使用的智能体工具挂载 ID，移除挂载后授权失效。 */
    public Long pluginId;

    /** 第三方获得该工具授权的时间。 */
    public LocalDateTime createdAt;
}

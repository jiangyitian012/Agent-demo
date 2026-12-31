package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 智能体与工具中心的挂载关系，凭据只保存在服务端配置中。 */
@TableName("aic4j_tool_binding")
public class ToolBinding {
    /** 对应智能体工具挂载 ID，即 aic4j_agent_plugin.id。 */
    @TableId(type = IdType.INPUT)
    public Long id;

    /** 挂载所属租户 ID，由服务端授权上下文提供。 */
    public Long tenantId;

    /** 当前租户的工具服务 ID。 */
    public Long serverId;

    /** 挂载时的协议、地址、工具名称、说明和输入约束摘要，发生变化须重新挂载。 */
    public String signature;
}

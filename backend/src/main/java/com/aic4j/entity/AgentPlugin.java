package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 智能体挂载的自定义工具，敏感令牌只保存密文。 */
@TableName("aic4j_agent_plugin")
public class AgentPlugin {
    @TableId(type = IdType.AUTO) public Long id;
    public Long agentId;
    public String toolId;
    public String name;
    public String description;
    public String protocol;
    public String endpointUrl;
    public String remoteName;
    public String schemaJson;
    @TableField(updateStrategy = FieldStrategy.ALWAYS) public String authCipher;
    public Boolean enabled;
    public LocalDateTime createdAt;
    public LocalDateTime updatedAt;
}

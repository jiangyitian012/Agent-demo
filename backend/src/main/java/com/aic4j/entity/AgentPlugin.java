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
    /** 智能体工具配置主键 ID；自动递增。 */
    @TableId(type = IdType.AUTO) public Long id;
    /** 挂载工具的智能体 ID。 */
    public Long agentId;
    /** 第三方请求使用的工具 ID。 */
    public String toolId;
    /** 工具名称。 */
    public String name;
    /** 供模型判断使用时机的工具说明。 */
    public String description;
    /** 工具协议：HTTP_JSON=JSON 接口，MCP_HTTP=可流式 HTTP MCP。 */
    public String protocol;
    /** 管理员配置的工具服务地址。 */
    public String endpointUrl;
    /** MCP 服务中的工具名称；HTTP_JSON 时为空。 */
    public String remoteName;
    /** 工具输入 JSON Schema。 */
    public String schemaJson;
    /** 工具 Bearer 凭据密文；NULL=无凭据。 */
    @com.fasterxml.jackson.annotation.JsonIgnore
    @TableField(updateStrategy = FieldStrategy.ALWAYS) public String authCipher;
    /** 是否启用：1=启用，0=停用；默认 1。 */
    public Boolean enabled;
    /** 创建时间。 */
    public LocalDateTime createdAt;
    /** 最后更新时间。 */
    public LocalDateTime updatedAt;
    /** 工具中心服务编号，只在完成挂载校验后短暂填充。 */
    @TableField(exist = false) public Long serverId;
    /** 对应服务修订号，确认前必须与动作指纹一致。 */
    @TableField(exist = false) public Long serverRevision;
    /** 指定密钥请求头，空值表示使用标准持有者凭据。 */
    @TableField(exist = false) public String authHeader;
}

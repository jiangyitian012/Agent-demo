package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.fasterxml.jackson.annotation.JsonIgnore;
import java.time.LocalDateTime;

/** 租户工具中心，集中管理 MCP 服务、HTTP 接口、内置工具和已审核的工具目录。 */
@TableName("aic4j_tool_server")
public class ToolServer {
    /** 工具服务主键 ID；自动递增。 */
    @TableId(type = IdType.AUTO)
    public Long id;

    /** 所属租户 ID，由服务端授权上下文提供。 */
    public Long tenantId;

    /** 租户内唯一的工具服务名称。 */
    public String name;

    /** 工具服务说明；空字符串表示未填写。 */
    public String description;

    /** 连接协议：MCP_HTTP=可流式 HTTP，MCP_SSE=传统服务器推送事件，MCP_WS=双向 WebSocket，HTTP_JSON=普通 JSON 接口，LOCAL=平台内置工具。 */
    public String protocol;

    /** 服务端固定的调用地址，不含密钥；内置工具使用空字符串。 */
    public String endpointUrl;

    /** 认证方式：NONE=无凭据，BEARER=持有者令牌，API_KEY=指定请求头携带密钥。 */
    public String authType;

    /** API_KEY 认证使用的请求头名称，其他方式为空字符串。 */
    public String authHeader;

    /** 加密保存的服务凭据，NULL=未配置。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    @JsonIgnore
    public String authCipher;

    /** 工具目录，含远端名称、说明、输入参数约束和开关；空数组表示未发现工具。 */
    public String toolsJson;

    /** 服务开关：1=启用，0=停用；默认 1；实际调用还需通过校验并开启具体工具。 */
    public Boolean enabled;

    /** 校验状态：UNTESTED=尚未测试，PASSED=已验证，FAILED=验证失败，MANUAL=手工登记的接口。 */
    public String verifyStatus;

    /** 上一次连通性检测时间；NULL=从未测试。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public LocalDateTime verifiedAt;

    /** 并发修改版本号，默认 1 表示首次保存；更新时递增，拒绝过期写入。 */
    public Long revision;

    /** 创建时间，精确到毫秒。 */
    public LocalDateTime createdAt;

    /** 最后修改时间，精确到毫秒。 */
    public LocalDateTime updatedAt;
}

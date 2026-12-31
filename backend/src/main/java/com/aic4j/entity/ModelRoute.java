package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 对话模型接入策略表，保存调用引擎、地址与超时策略。 */
@TableName("aic4j_model_route")
public class ModelRoute {
    /** 对话模型配置 ID，与 ai_model_config.id 一一对应。 */
    @TableId(type = IdType.INPUT)
    public Long id;

    /** 所属租户 ID，由服务端授权上下文提供。 */
    public Long tenantId;

    /** 调用引擎：DIRECT=直接调用厂商协议，SPRING_AI=通过 Spring AI 客户端调用。 */
    public String engine;

    /** 模型服务根地址，包含版本路径，不包含凭据和查询参数。 */
    public String baseUrl;

    /** 路由开关：1=启用，0=停用；默认 1，缺密钥时仍不可调用。 */
    public Boolean enabled;

    /** 函数调用能力：1=允许模型规划工具，0=仅使用文本规划；默认 1。 */
    public Boolean toolsEnabled;

    /** 单次模型请求时限，单位秒，默认 90 秒，范围 5 至 180。 */
    public Integer timeoutSeconds;

    /** 最近一次修改时间，精确到毫秒。 */
    public LocalDateTime updatedAt;
}

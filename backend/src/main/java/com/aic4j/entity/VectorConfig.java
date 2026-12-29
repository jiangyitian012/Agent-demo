package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 检索能力的独立配置。 */
@TableName("aic4j_vector_config")
public class VectorConfig {
    /** 当前租户的向量数据库配置 ID。 */
    @TableId(type = IdType.INPUT)
    public Long id;

    /** 向量数据库配置名称。 */
    public String name;
    /** 服务连接地址。 */
    public String baseUrl;
    /** 加密保存的向量数据库访问凭据。 */
    public String tokenCiphertext;
    /** 创建时间。 */
    public LocalDateTime createdAt;
    /** 最后更新时间。 */
    public LocalDateTime updatedAt;
}

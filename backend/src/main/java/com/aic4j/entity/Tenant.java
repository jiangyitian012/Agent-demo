package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 独立租户，停用不删除历史数据。 */
@TableName("aic4j_tenant")
public class Tenant {
    @TableId(type = IdType.AUTO) public Long id;
    public String code;
    public String name;
    public Boolean enabled;
    public LocalDateTime createdAt;
}

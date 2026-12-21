package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 租户独立维护的技能基础信息。 */
@TableName("aic4j_skill")
public class Skill {
    @TableId(type = IdType.AUTO) public Long id;
    public String code;
    public String name;
    public String description;
    public String category;
    public Boolean enabled;
    public LocalDateTime createdAt;
    public LocalDateTime updatedAt;
}

package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 租户独立维护的技能基础信息。 */
@TableName("aic4j_skill")
public class Skill {
    /** 技能主键 ID，自动递增。 */
    @TableId(type = IdType.AUTO) public Long id;
    /** 技能唯一编码，使用小写字母、数字和连字符。 */
    public String code;
    /** 技能显示名称。 */
    public String name;
    /** 技能用途及适用场景描述。 */
    public String description;
    /** 技能分类；空字符串表示未分类。 */
    public String category;
    /** 技能是否启用：1=启用，0=停用；默认 1。 */
    public Boolean enabled;
    /** 创建时间。 */
    public LocalDateTime createdAt;
    /** 最近修改时间。 */
    public LocalDateTime updatedAt;
}

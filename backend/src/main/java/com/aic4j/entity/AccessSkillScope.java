package com.aic4j.entity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
/** 第三方凭据只能使用显式授权的技能。 */
@TableName("aic4j_access_skill_scope")
public class AccessSkillScope {
    @TableId(type = IdType.AUTO) public Long id;
    public Long accessKeyId;
    public Long skillId;
    public LocalDateTime createdAt;
}

package com.aic4j.entity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
/** 技能版本审核操作记录。 */
@TableName("aic4j_skill_review")
public class SkillReview {
    @TableId(type = IdType.AUTO) public Long id;
    public Long skillId;
    public Long versionId;
    public Long operatorId;
    public String action;
    public String note;
    public LocalDateTime createdAt;
}

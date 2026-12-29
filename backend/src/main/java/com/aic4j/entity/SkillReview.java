package com.aic4j.entity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
/** 技能版本审核操作记录。 */
@TableName("aic4j_skill_review")
public class SkillReview {
    /** 技能审核记录主键 ID，自动递增。 */
    @TableId(type = IdType.AUTO) public Long id;
    /** 所属技能 ID。 */
    public Long skillId;
    /** 审核的技能版本 ID。 */
    public Long versionId;
    /** 审核操作人 ID；0=系统测试。 */
    public Long operatorId;
    /** 审核动作：SUBMIT=提交审核，APPROVE=审核通过，REJECT=驳回。 */
    public String action;
    /** 审核说明；空字符串表示未填写。 */
    public String note;
    /** 审核操作时间。 */
    public LocalDateTime createdAt;
}

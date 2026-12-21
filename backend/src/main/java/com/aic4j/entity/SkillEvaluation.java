package com.aic4j.entity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
/** 技能测试评估结果，未统计到的 Token 保持为空。 */
@TableName("aic4j_skill_evaluation")
public class SkillEvaluation {
    @TableId(type = IdType.AUTO) public Long id;
    public Long skillId;
    public Long versionId;
    public Long caseId;
    public Long agentId;
    public String status;
    public Long elapsedMs;
    public Long inputTokens;
    public Long outputTokens;
    public LocalDateTime createdAt;
    public LocalDateTime completedAt;
}

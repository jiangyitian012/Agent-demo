package com.aic4j.entity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
/** 技能测试评估结果，未统计到的 Token 保持为空。 */
@TableName("aic4j_skill_evaluation")
public class SkillEvaluation {
    /** 技能评估记录主键 ID，自动递增。 */
    @TableId(type = IdType.AUTO) public Long id;
    /** 被评估技能 ID。 */
    public Long skillId;
    /** 本次使用的技能版本 ID。 */
    public Long versionId;
    /** 测试用例 ID。 */
    public Long caseId;
    /** 运行测试的智能体 ID。 */
    public Long agentId;
    /** 评估状态：RUNNING=运行中，PASS=通过，FAIL=未通过，MANUAL=待人工评估，ERROR=执行出错。 */
    public String status;
    /** 执行耗时，单位毫秒；NULL=尚未结束。 */
    public Long elapsedMs;
    /** 模型输入 Token 数；NULL=模型未提供或尚未统计。 */
    public Long inputTokens;
    /** 模型输出 Token 数；NULL=模型未提供或尚未统计。 */
    public Long outputTokens;
    /** 评估开始时间。 */
    public LocalDateTime createdAt;
    /** 评估结束时间；NULL=尚未结束。 */
    public LocalDateTime completedAt;
}

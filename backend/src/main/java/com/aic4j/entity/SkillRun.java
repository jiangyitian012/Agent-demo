package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 技能运行审计，不保存明文用户身份或模型密钥。 */
@TableName("aic4j_skill_run")
public class SkillRun {
    /** 技能运行记录主键 ID，自动递增。 */
    @TableId(type = IdType.AUTO) public Long id;
    /** 执行技能的智能体 ID。 */
    public Long agentId;
    /** 执行的技能 ID。 */
    public Long skillId;
    /** 本次固定执行的技能版本 ID。 */
    public Long versionId;
    /** 第三方接入凭据 ID；NULL=管理端调用。 */
    public Long accessKeyId;
    /** 用户实体标识摘要，不保存明文用户标识。 */
    public String subjectHash;
    /** 触发来源：EXPLICIT=显式指定，RULE=规则匹配，MODEL=模型选择。 */
    public String triggerSource;
    /** 运行状态：RUNNING=执行中，SUCCESS=成功，FAILED=失败；默认 RUNNING。 */
    public String status;
    /** 脱敏的技能选择和步骤信息，JSON 格式。 */
    public String detailJson;
    /** 运行开始时间。 */
    public LocalDateTime createdAt;
    /** 运行结束时间；NULL=尚未结束。 */
    public LocalDateTime completedAt;
}

package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 技能运行审计，不保存明文用户身份或模型密钥。 */
@TableName("aic4j_skill_run")
public class SkillRun {
    @TableId(type = IdType.AUTO) public Long id;
    public Long agentId;
    public Long skillId;
    public Long versionId;
    public Long accessKeyId;
    public String subjectHash;
    public String triggerSource;
    public String status;
    public String detailJson;
    public LocalDateTime createdAt;
    public LocalDateTime completedAt;
}

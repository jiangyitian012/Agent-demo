package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 已发布版本的内容不可修改，智能体按版本固定挂载。 */
@TableName("aic4j_skill_version")
public class SkillVersion {
    @TableId(type = IdType.AUTO) public Long id;
    public Long skillId;
    public String versionNo;
    public String status;
    public String markdown;
    public String triggersJson;
    public String toolIdsJson;
    public Boolean scriptsEnabled;
    public String knowledgeMode;
    public String memoryMode;
    public String inputSchemaJson;
    public String outputSchemaJson;
    public LocalDateTime createdAt;
    public LocalDateTime publishedAt;
}

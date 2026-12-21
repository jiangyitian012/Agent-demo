package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 技能调试和回归评估用例。 */
@TableName("aic4j_skill_test_case")
public class SkillTestCase {
    @TableId(type = IdType.AUTO) public Long id;
    public Long skillId;
    public String name;
    public String inputText;
    public String expectedText;
    public LocalDateTime createdAt;
    public LocalDateTime updatedAt;
}

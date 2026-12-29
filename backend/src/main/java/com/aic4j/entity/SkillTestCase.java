package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 技能调试和回归评估用例。 */
@TableName("aic4j_skill_test_case")
public class SkillTestCase {
    /** 技能测试用例主键 ID，自动递增。 */
    @TableId(type = IdType.AUTO) public Long id;
    /** 所属技能 ID。 */
    public Long skillId;
    /** 测试用例名称。 */
    public String name;
    /** 测试输入内容。 */
    public String inputText;
    /** 人工配置的预期结果或检查说明。 */
    public String expectedText;
    /** 测试用例创建时间。 */
    public LocalDateTime createdAt;
    /** 测试用例最近修改时间。 */
    public LocalDateTime updatedAt;
}

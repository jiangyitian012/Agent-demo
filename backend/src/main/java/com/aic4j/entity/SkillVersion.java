package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 已发布版本的内容不可修改，智能体按版本固定挂载。 */
@TableName("aic4j_skill_version")
public class SkillVersion {
    /** 技能版本主键 ID，自动递增。 */
    @TableId(type = IdType.AUTO) public Long id;
    /** 所属技能 ID。 */
    public Long skillId;
    /** 版本号，例如 1.0.0。 */
    public String versionNo;
    /** 版本状态：DRAFT=草稿，PENDING=待审核，PUBLISHED=已发布，OFFLINE=已下线；默认 DRAFT。 */
    public String status;
    /** 技能说明正文，采用 SKILL.md 格式。 */
    public String markdown;
    /** 技能触发示例词的 JSON 数组；规划器将其作为示例参考，实际自动选择还受挂载模式与授权约束。 */
    public String triggersJson;
    /** 允许技能调用的智能体工具编码 JSON 数组；空数组表示不使用工具。 */
    public String toolIdsJson;
    /** 是否允许隔离执行技能脚本：1=允许，0=不允许；默认 0。 */
    public Boolean scriptsEnabled;
    /** 知识策略：INHERIT=继承图流程，REQUIRE=必须检索，OFF=不检索；默认 INHERIT。 */
    public String knowledgeMode;
    /** 记忆策略：INHERIT=继承图流程，REQUIRE=必须检索，OFF=不检索；默认 INHERIT。 */
    public String memoryMode;
    /** 输入参数 JSON Schema；空对象表示未配置。 */
    public String inputSchemaJson;
    /** 输出参数 JSON Schema；空对象表示未配置。 */
    public String outputSchemaJson;
    /** 版本创建时间。 */
    public LocalDateTime createdAt;
    /** 发布时间；NULL=尚未发布。 */
    public LocalDateTime publishedAt;
}

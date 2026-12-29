package com.aic4j.entity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
/** 第三方凭据只能使用显式授权的技能。 */
@TableName("aic4j_access_skill_scope")
public class AccessSkillScope {
    /** 凭据技能授权主键 ID，自动递增。 */
    @TableId(type = IdType.AUTO) public Long id;
    /** 授权的第三方接入凭据 ID。 */
    public Long accessKeyId;
    /** 允许该凭据使用的技能 ID。 */
    public Long skillId;
    /** 授权创建时间。 */
    public LocalDateTime createdAt;
}

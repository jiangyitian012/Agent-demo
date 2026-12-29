package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 技能版本附带的参考资料和模板，文件只作为数据保存。 */
@TableName("aic4j_skill_asset")
public class SkillAsset {
    /** 技能资源主键 ID，自动递增。 */
    @TableId(type = IdType.AUTO) public Long id;
    /** 所属技能版本 ID。 */
    public Long versionId;
    /** 技能包内相对路径，仅允许 references、assets 或 scripts 目录。 */
    public String filePath;
    /** 技能资源文件内容。 */
    public byte[] fileContent;
    /** 文件大小，单位为字节。 */
    public Long fileSize;
}

package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 技能版本附带的参考资料和模板，文件只作为数据保存。 */
@TableName("aic4j_skill_asset")
public class SkillAsset {
    @TableId(type = IdType.AUTO) public Long id;
    public Long versionId;
    public String filePath;
    public byte[] fileContent;
    public Long fileSize;
}

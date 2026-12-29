package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * 长期记忆条目表，按记忆库和用户标识保存记忆内容。
 * 对应数据库表 ai_memory_entry，由 MyBatis-Plus 负责对象与字段映射。
 */
@TableName("ai_memory_entry")
public class MemoryEntry {
    /** 记忆条目主键 ID；自动递增。 */
    @TableId(type = IdType.AUTO)
    public Long id;

    /** 关联的记忆库 ID。 */
    public Long libraryId;
    /** 记忆所属实体标识，第三方调用时为隔离后的内部用户标识。 */
    public String userKey;
    /** 长期记忆的文本内容。 */
    public String content;
}

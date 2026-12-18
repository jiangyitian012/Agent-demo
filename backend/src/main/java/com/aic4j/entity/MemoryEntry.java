package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 独立 AI 中台的数据模型。 */
@TableName("ai_memory_entry")
public class MemoryEntry {
    @TableId(type = IdType.AUTO)
    public Long id;

    public Long libraryId;
    public String userKey;
    public String content;
}

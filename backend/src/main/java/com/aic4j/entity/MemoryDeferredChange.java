package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 目标不唯一时暂存的记忆变更。 */
@TableName("aic4j_memory_deferred")
public class MemoryDeferredChange {
    /** 关联的待处理记忆条目 ID。 */
    @TableId(type = IdType.INPUT)
    public Long id;

    /** 待关联操作：UPDATE=更新，CANCEL=取消，COMPLETE=完成，DEFER=暂缓关联。 */
    public String operation;
    /** 待关联变更中模型识别出的目标描述；NULL=未设置。 */
    public String targetText;
}

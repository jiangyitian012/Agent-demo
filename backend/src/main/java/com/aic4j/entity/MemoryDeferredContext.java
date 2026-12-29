package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 待关联事件的临时上下文，密文超过保留期后清理。 */
@TableName("aic4j_memory_deferred_context")
public class MemoryDeferredContext {
    /** 关联的待处理记忆条目 ID。 */
    @TableId(type = IdType.INPUT)
    public Long id;

    /** 加密保存的待关联事件上下文。 */
    public String payloadCipher;
    /** 过期时间。 */
    public LocalDateTime expiresAt;
}

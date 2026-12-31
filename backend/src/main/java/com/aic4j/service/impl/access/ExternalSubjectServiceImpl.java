package com.aic4j.service.impl.access;

import com.aic4j.service.impl.memory.MemoryEntityId;

import com.aic4j.entity.ExternalSubject;
import com.aic4j.mapper.ExternalSubjectMapper;
import com.aic4j.service.ExternalSubjectService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

/** 每个接入方拥有独立的实体命名空间；原始 ID 供管理端查阅。 */
@Service
public class ExternalSubjectServiceImpl implements ExternalSubjectService {
    private final ExternalSubjectMapper subjects;

    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param subjects 第三方实体隔离映射表对应的数据访问接口。
     */
    public ExternalSubjectServiceImpl(ExternalSubjectMapper subjects) { this.subjects = subjects; }

    /**
     * 处理限定范围相关数据，并返回处理结果。
     * @param accessKeyId 第三方接入密钥标识。
     * @param externalId 外部标识文本值。
     * @return 返回处理后的限定范围文本或标识。
     */
    public String scoped(long accessKeyId, String externalId) {
        String internalId = preview(accessKeyId, externalId);
        // 保留实体 ID 原文，避免将带空格的不同实体合并。
        String value = MemoryEntityId.require(externalId);
        if (subjects.selectById(internalId) == null) {
            ExternalSubject item = new ExternalSubject();
            item.id = internalId; item.accessKeyId = accessKeyId; item.externalId = value;
            item.createdAt = LocalDateTime.now();
            try { subjects.insert(item); }
            catch (DuplicateKeyException concurrent) { /* 相同实体并发首次访问时使用已有映射。 */ }
        }
        return internalId;
    }

    /** 预览不得创建映射或修改已有记忆。
     * @param accessKeyId 第三方接入密钥标识。
     * @param externalId 外部标识文本值。
     * @return 返回处理后的外部主体服务Impl操作文本或标识。
     */
    public String preview(long accessKeyId, String externalId) {
        if (accessKeyId <= 0) throw new IllegalArgumentException("接入方标识无效");
        String value = MemoryEntityId.require(externalId);
        return internalId(accessKeyId, value);
    }

    /**
     * 处理内部标识相关数据，并返回处理结果。
     * @param accessKeyId 第三方接入密钥标识。
     * @param value 映射值。
     * @return 返回处理后的内部标识文本或标识。
     */
    private String internalId(long accessKeyId, String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(
                    ("aic4j-subject-v1\n" + accessKeyId + "\n" + value).getBytes(StandardCharsets.UTF_8));
            return "ext_" + HexFormat.of().formatHex(digest);
        } catch (Exception error) { throw new IllegalStateException("无法生成实体隔离标识", error); }
    }
}

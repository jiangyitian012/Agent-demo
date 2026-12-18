package com.aic4j.service.impl;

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

    public ExternalSubjectServiceImpl(ExternalSubjectMapper subjects) { this.subjects = subjects; }

    public String scoped(long accessKeyId, String externalId) {
        if (accessKeyId <= 0 || externalId == null || externalId.isBlank() || externalId.trim().length() > 120)
            throw new IllegalArgumentException("实体 ID 不能为空且不能超过 120 字符");
        String value = externalId.trim();
        String internalId = internalId(accessKeyId, value);
        if (subjects.selectById(internalId) == null) {
            ExternalSubject item = new ExternalSubject();
            item.id = internalId; item.accessKeyId = accessKeyId; item.externalId = value;
            item.createdAt = LocalDateTime.now();
            try { subjects.insert(item); }
            catch (DuplicateKeyException concurrent) { /* 相同实体并发首次访问时使用已有映射。 */ }
        }
        return internalId;
    }

    private String internalId(long accessKeyId, String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(
                    ("aic4j-subject-v1\n" + accessKeyId + "\n" + value).getBytes(StandardCharsets.UTF_8));
            return "ext_" + HexFormat.of().formatHex(digest);
        } catch (Exception error) { throw new IllegalStateException("无法生成实体隔离标识", error); }
    }
}

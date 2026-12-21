package com.aic4j.mapper;

import com.aic4j.entity.MemoryEntry;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 只查询尚未绑定接入方命名空间的原始记忆。 */
public interface LegacyMemoryMapper extends BaseMapper<MemoryEntry> {
    @Select("SELECT e.* FROM ai_memory_entry e LEFT JOIN aic4j_external_subject s ON s.id=e.user_key "
            + "WHERE s.id IS NULL ORDER BY e.id LIMIT #{offset},#{size}")
    List<MemoryEntry> selectLegacy(@Param("offset") long offset, @Param("size") int size);

    @Select("SELECT COUNT(*) FROM ai_memory_entry e LEFT JOIN aic4j_external_subject s ON s.id=e.user_key WHERE s.id IS NULL")
    long countLegacy();
}

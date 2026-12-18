package com.aic4j.mapper;

import com.aic4j.entity.MemoryEntry;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Param;

/** 使用 MyBatis-Plus 的基础数据访问接口。 */
public interface MemoryEntryMapper extends BaseMapper<MemoryEntry> {
    /** 分页统计某记忆库中的实体长期记忆条目数。 */
    List<Map<String, Object>> selectSubjectCounts(
            @Param("libraryId") long libraryId,
            @Param("userId") String userId,
            @Param("offset") long offset,
            @Param("size") int size);

    /** 统计符合筛选条件的实体数量，用于分页总数。 */
    long countDistinctSubjects(@Param("libraryId") long libraryId, @Param("userId") String userId);
}

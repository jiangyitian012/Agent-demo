package com.aic4j.mapper;

import com.aic4j.entity.MemoryEntry;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Param;

/**
 * 使用 MyBatis-Plus 的基础数据访问接口。
 * 长期记忆条目表，按记忆库和用户标识保存记忆内容；对应实体 MemoryEntry、数据表 ai_memory_entry。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
public interface MemoryEntryMapper extends BaseMapper<MemoryEntry> {
    /**
     * 在数据库中按实体标识分组统计记忆条目，并关联第三方展示标识和接入名称。
     * 使用二进制比较和排序，避免默认排序规则将大小写不同的实体合并。
     *
     * @param libraryId 记忆库标识
     * @param userId 可选的实体或第三方展示标识筛选词
     * @param offset 分页起始偏移，从 0 开始
     * @param size 本页最多返回的实体数量
     * @return 每个实体的内部标识、展示标识、来源名称和条目数
     */
    List<Map<String, Object>> selectSubjectCounts(
            @Param("libraryId") long libraryId,
            @Param("userId") String userId,
            @Param("offset") long offset,
            @Param("size") int size);

    /**
     * 统计记忆库内满足筛选条件的不同实体数量，与实体列表使用一致的二进制比较规则。
     *
     * @param libraryId 记忆库标识
     * @param userId 可选的内部实体或第三方展示标识筛选词
     * @return 匹配的不同实体总数
     */
    long countDistinctSubjects(@Param("libraryId") long libraryId, @Param("userId") String userId);
}

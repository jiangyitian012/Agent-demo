package com.aic4j.mapper;

import com.aic4j.entity.MemoryEntry;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 只查询尚未绑定接入方命名空间的原始记忆。
 * 长期记忆条目表，按记忆库和用户标识保存记忆内容；对应实体 MemoryEntry、数据表 ai_memory_entry。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
public interface LegacyMemoryMapper extends BaseMapper<MemoryEntry> {
    /**
     * 分页读取尚未与第三方实体命名空间关联的历史记忆，按条目标识升序排列。
     *
     * @param offset 起始记录偏移，从 0 开始
     * @param size 最多返回的条目数
     * @return 不存在对应外部主体记录的原始记忆条目
     */
    @Select("SELECT e.* FROM ai_memory_entry e LEFT JOIN aic4j_external_subject s ON s.id=e.user_key "
            + "WHERE s.id IS NULL ORDER BY e.id LIMIT #{offset},#{size}")
    List<MemoryEntry> selectLegacy(@Param("offset") long offset, @Param("size") int size);

    /**
     * 统计尚未关联第三方实体命名空间的历史记忆条目数。
     *
     * @return 与外部主体表没有匹配记录的记忆条目数量
     */
    @Select("SELECT COUNT(*) FROM ai_memory_entry e LEFT JOIN aic4j_external_subject s ON s.id=e.user_key WHERE s.id IS NULL")
    long countLegacy();
}

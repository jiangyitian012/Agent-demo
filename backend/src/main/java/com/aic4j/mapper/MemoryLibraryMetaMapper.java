package com.aic4j.mapper;

import com.aic4j.entity.MemoryLibraryMeta;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 记忆库扩展信息的数据访问。
 * 记忆库元数据表，保存记忆库的创建和更新时间；对应实体 MemoryLibraryMeta、数据表 aic4j_memory_library_meta。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface MemoryLibraryMetaMapper extends BaseMapper<MemoryLibraryMeta> {}

package com.aic4j.mapper;

import com.aic4j.entity.KnowledgeRecall;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 知识库数据访问。 */
@Mapper
public interface KnowledgeRecallMapper extends BaseMapper<KnowledgeRecall> {
    /** 按时间倒序查询指定知识库的召回记录。 */
    List<KnowledgeRecall> selectRecentByKnowledgeId(@Param("knowledgeId") long knowledgeId);
}

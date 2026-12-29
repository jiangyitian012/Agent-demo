package com.aic4j.mapper;

import com.aic4j.entity.KnowledgeRecall;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 知识库数据访问。
 * 知识召回记录表，记录查询、命中数、耗时和降级原因；对应实体 KnowledgeRecall、数据表 aic4j_kb_recall。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface KnowledgeRecallMapper extends BaseMapper<KnowledgeRecall> {
    /**
     * 按记录标识倒序读取指定知识库的召回审计记录。
     *
     * @param knowledgeId 知识库标识
     * @return 从新到旧排列的召回记录列表
     */
    List<KnowledgeRecall> selectRecentByKnowledgeId(@Param("knowledgeId") long knowledgeId);
}

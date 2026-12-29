package com.aic4j.service;

import com.aic4j.model.RagStructuredTable;
import java.io.InputStream;
import java.util.List;
import java.util.Map;

/** 管理知识文档版本内的结构化表格，并提供受控的精确查询。 */
public interface RagTableService {
    /**
     * 执行当前租户发布快照的受限查询，条件取交集，分组与总数覆盖全部匹配行。
     *
     * @param tableId 表格标识
     * @param body 经过白名单校验的字段、条件、分组和运算
     * @return 查询结果、扫描范围及来源
     */
    Map<String, Object> query(long tableId, com.fasterxml.jackson.databind.JsonNode body);

    /**
     * 为草稿版本解析并保存 Excel 工作表，整个过程成功后才提交。
     *
     * @param versionId 目标知识文档的草稿版本标识
     * @param input 已完成大小和类型校验的 Excel 文件输入流
     * @return 导入的工作表数量
     */
    int importSpreadsheet(long versionId, InputStream input);

    /**
     * 将文档解析器识别出的行列快照保存到草稿版本。
     *
     * <p>结构不可靠的表格仍可用于来源追踪，但不能执行精确统计。
     *
     * @param versionId 当前租户内的草稿版本标识
     * @param parsedTables 带来源行列和可靠性的表格快照
     * @return 成功保存的表格数量
     */
    int importStructured(long versionId, List<RagStructuredTable> parsedTables);

    /**
     * 查询指定知识版本内的结构化表格和列，结果不包含单元格原文。
     *
     * @param versionId 当前租户可访问的知识版本标识
     * @return 表格及字段的来源和质量摘要
     */
    List<Map<String, Object>> listTables(long versionId);

    /**
     * 在已发布版本的完整表格内按原值精确匹配并统计行数。
     *
     * @param tableId 已发布表格标识
     * @param columnId 所属表格的列标识
     * @param value 与单元格原值按二进制精确比较的文本
     * @return 统计行数、版本、表格来源和范围完整性
     */
    Map<String, Object> countExact(long tableId, long columnId, String value);

    /**
     * 按单字段原值精确筛选当前已发布快照，并按原始行号分页读取匹配行。
     *
     * @param tableId 已发布表格标识
     * @param columnId 筛选字段标识
     * @param value 与原始值按二进制精确比较的文本
     * @param page 页号，从一开始
     * @param pageSize 每页行数，最大 50
     * @return 总行数、来源信息和本页行列原文
     */
    Map<String, Object> rowsExact(long tableId, long columnId, String value, int page, int pageSize);

    /**
     * 对已发布快照中可靠的数值字段进行全表统计。
     *
     * @param tableId 目标表格标识
     * @param columnId 数值字段标识
     * @param operation 操作：SUM=求和，MIN=最小值，MAX=最大值，AVG=平均值
     * @return 十进制结果、参与行数和空值处理说明
     */
    Map<String, Object> aggregateNumeric(long tableId, long columnId, String operation);

    /** 仅接受服务端加载的行列范围，在数据读取前应用，禁止接收客户端构造的授权对象。 */
    Map<String, Object> restricted(com.aic4j.entity.RagWindow window, com.fasterxml.jackson.databind.JsonNode body);
}

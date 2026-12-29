package com.aic4j.controller.knowledge;

import com.aic4j.service.RagTableService;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 管理后台的结构化表格查看和受控统计接口。 */
@RestController
@RequestMapping("/api/knowledge/rag/tables")
public class RagTableController {
    private final RagTableService tables;

    /**
     * 注入结构化表格服务，控制器不直接访问数据库或执行查询表达式。
     *
     * @param tables 当前租户的表格查询服务
     */
    public RagTableController(RagTableService tables) {
        this.tables = tables;
    }

    /**
     * 查看当前租户指定知识版本的工作表与字段，不返回单元格原值。
     *
     * @param versionId 知识文档版本标识
     * @return 表格来源与字段质量摘要
     */
    @GetMapping
    public List<Map<String, Object>> list(@RequestParam long versionId) {
        return tables.listTables(versionId);
    }

    /**
     * 根据一个字段原值执行精确等值统计，只允许查询当前已发布版本。
     *
     * @param tableId 当前租户的表格标识
     * @param body 包含 columnId 和 value 的查询请求
     * @return 匹配行数及来源范围
     */
    @PostMapping("/{tableId}/count")
    public Map<String, Object> count(@PathVariable long tableId, @RequestBody JsonNode body) {
        if (!body.path("columnId").isIntegralNumber() || !body.path("columnId").canConvertToLong()
                || !body.has("value") || !body.path("value").isTextual()) {
            throw new IllegalArgumentException("字段标识和文本查询值不能为空");
        }
        return tables.countExact(tableId, body.path("columnId").asLong(), body.path("value").textValue());
    }

    /**
     * 按一个字段原值精确筛选并分页读取授权快照中的行。
     *
     * @param tableId 当前租户的表格标识
     * @param body 包含 columnId、value、page 和 pageSize 的请求
     * @return 本页匹配行及全量匹配数
     */
    @PostMapping("/{tableId}/rows")
    public Map<String, Object> rows(@PathVariable long tableId, @RequestBody JsonNode body) {
        if (!body.path("columnId").isIntegralNumber() || !body.path("columnId").canConvertToLong()
                || !body.has("value") || !body.path("value").isTextual()
                || !body.path("page").isIntegralNumber() || !body.path("page").canConvertToInt()
                || !body.path("pageSize").isIntegralNumber() || !body.path("pageSize").canConvertToInt())
            throw new IllegalArgumentException("字段、查询值和分页参数无效");
        return tables.rowsExact(tableId, body.path("columnId").asLong(), body.path("value").textValue(),
                body.path("page").asInt(), body.path("pageSize").asInt());
    }

    /**
     * 对授权的数值字段执行固定白名单内的全表统计。
     *
     * @param tableId 已发布表格标识
     * @param body 包含 columnId 和 operation 的查询请求
     * @return 十进制统计值与范围说明
     */
    @PostMapping("/{tableId}/aggregate")
    public Map<String, Object> aggregate(@PathVariable long tableId, @RequestBody JsonNode body) {
        if (!body.path("columnId").isIntegralNumber() || !body.path("columnId").canConvertToLong()
                || !body.path("operation").isTextual())
            throw new IllegalArgumentException("字段标识或统计操作无效");
        return tables.aggregateNumeric(tableId, body.path("columnId").asLong(), body.path("operation").textValue());
    }

    /**
     * 查询已发布快照的明细、分组或统计，禁止执行任意表达式。
     *
     * @param tableId 目标表格标识
     * @param body 白名单筛选条件与统计单位
     * @return 包含扫描行数、版本及条件的统计结果
     */
    @PostMapping("/{tableId}/query")
    public Map<String, Object> query(@PathVariable long tableId, @RequestBody JsonNode body) {
        return tables.query(tableId, body);
    }
}

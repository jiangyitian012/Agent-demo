package com.aic4j.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;

/** 管理智能体、提示词、知识与记忆资源。 */
public interface CatalogService {
    /**
     * 查询当前组件管理的数据列表。
     * @param type 业务类型或筛选类型。
     * @param parentId parent标识数值。
     * @return 返回符合当前查询条件的记录列表。
     */
    List<?> list(String type, Long parentId);

    /**
     * 创建或保存目录服务操作，并返回操作结果。
     * @param type 业务类型或筛选类型。
     * @param id 记录标识。
     * @param input 当前请求输入。
     * @return 返回本次处理得到的目录服务操作对象或结果。
     */
    Object save(String type, Long id, JsonNode input);

    /**
     * 删除或清理目录服务操作。
     * @param type 业务类型或筛选类型。
     * @param id 记录标识。
     */
    void delete(String type, Long id);
}

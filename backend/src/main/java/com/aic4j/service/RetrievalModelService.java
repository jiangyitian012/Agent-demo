package com.aic4j.service;

import com.aic4j.entity.RetrievalModel;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;

/** 检索模型、向量存储配置及实际调用。 */
public interface RetrievalModelService {
    /**
     * 查询当前租户的检索模型，按标识倒序返回，结果不包含密钥。
     *
     * @return 向量化和重排序模型的配置视图列表
     */
    List<Map<String, Object>> list();

    /**
     * 创建或更新向量化、重排序模型，校验服务商适配器、地址及向量维度。
     * 模型已被知识库或记忆库引用时，禁止直接修改模型、服务商、类型、地址或维度。
     *
     * @param id 更新时的模型配置标识；null 表示创建
     * @param body 名称、类型、服务商、模型、地址、维度及可选新密钥
     * @return 不包含密钥的检索模型配置视图
     */
    Map<String, Object> save(Long id, JsonNode body);

    /**
     * 删除未被知识库或记忆库引用的检索模型配置。
     *
     * @param id 待删除的检索模型配置标识
     */
    void delete(long id);

    /**
     * 执行一次真实模型连通测试：向量模型生成测试向量，重排序模型对两段文本排序。
     *
     * @param id 待测试的检索模型配置标识
     * @return 连通状态及返回维度或排序结果数量的提示
     */
    Map<String, Object> test(long id);

    /**
     * 读取检索模型配置，并按需检查模型类型。
     *
     * @param id 检索模型配置标识
     * @param type 要求的 EMBEDDING 或 RERANK 类型；null 表示不限制
     * @return 校验通过的检索模型实体
     */
    RetrievalModel require(long id, String type);

    /**
     * 检查向量模型及服务地址，解密密钥并委托对应适配器向量化文本。
     *
     * @param id EMBEDDING 模型配置标识
     * @param texts 待向量化文本列表
     * @param query 是否将文本作为检索问题而非待索引文档
     * @return 与输入文本对应的浮点向量列表
     */
    List<List<Double>> embed(long id, List<String> texts, boolean query);

    /**
     * 检查重排序模型及服务地址，解密密钥并委托对应适配器排序候选文本。
     *
     * @param id RERANK 模型配置标识
     * @param query 用户检索问题
     * @param documents 待排序的候选文本
     * @param topN 最多保留的结果数
     * @return 适配器返回的候选索引和相关性分数等信息
     */
    List<Map<String, Object>> rerank(long id, String query, List<String> documents, int topN);

    /**
     * 读取当前租户的向量数据库连接信息；未配置时返回默认展示地址及 configured=false。
     *
     * @return 不包含凭据的配置视图
     */
    Map<String, Object> vectorConfig();

    /**
     * 创建或更新当前租户的 Milvus 连接配置，校验允许的主机并加密保存新凭据。
     * 更新时未提供凭据则保留原值。
     *
     * @param body 包含名称、baseUrl 和可选 token 的请求
     * @return 不包含凭据的向量数据库配置视图
     */
    Map<String, Object> saveVectorConfig(JsonNode body);

    /**
     * 请求 Milvus 集合列表，验证当前租户的向量数据库连接。
     *
     * @return 成功状态及提示信息
     */
    Map<String, Object> testVectorConfig();

    /**
     * 使用当前租户的配置向 Milvus 发送 JSON 请求，并校验 HTTP 状态与业务错误码。
     * 仅允许预定接口前缀和平台允许的服务主机；线程中断时恢复中断标记。
     *
     * @param path 以 /v2/vectordb/ 开头的接口路径
     * @param body 可序列化为 JSON 的请求体
     * @return Milvus 响应中的 data 节点
     */
    JsonNode vectorRequest(String path, Object body);
}

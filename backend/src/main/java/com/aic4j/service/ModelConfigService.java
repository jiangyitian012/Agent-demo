package com.aic4j.service;

import java.util.List;
import java.util.Map;

/** 管理模型配置并测试真实连接。 */
public interface ModelConfigService {
    /**
     * 新建或改绑智能体前校验模型，并在同一事务中锁住配置，防止被同时移除。
     * @param provider 目录中的规范服务商编码
     * @param model 厂商模型或部署名称，须与已登记的标识完全一致
     */
    void requireReady(String provider, String model);

    /**
     * 接口请求输入对象。
     */
    record Input(String name, String provider, String model, String apiKey, String baseUrl, String engine,
                 Boolean enabled, Boolean toolsEnabled, Integer timeoutSeconds, Boolean clearKey) {
        /** 兼容旧控制台只提交四个字段的调用。 */
        public Input(String name, String provider, String model, String apiKey) {
            this(name, provider, model, apiKey, null, null, null, null, null, null);
        }
    }

    /**
     * 查询当前组件管理的数据列表。
     * @return 返回符合当前查询条件的记录列表。
     */
    List<Map<String, Object>> list();

    /**
     * 创建或保存模型配置服务操作，并返回操作结果。
     * @param id 记录标识。
     * @param input 当前请求输入。
     * @return 返回本次操作生成的结果字段映射。
     */
    Map<String, Object> save(Long id, Input input);

    /**
     * 删除或清理模型配置服务操作。
     * @param id 记录标识。
     */
    void delete(Long id);

    /**
     * 运行当前对象的验证逻辑并返回结果。
     * @param id 记录标识。
     * @return 返回本次操作生成的结果字段映射。
     */
    Map<String, Object> test(Long id);
}

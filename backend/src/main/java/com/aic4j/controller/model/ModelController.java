package com.aic4j.controller.model;

import com.aic4j.service.ModelService;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 查看模型服务的配置状态，接口不返回密钥。 */
@RestController
@RequestMapping("/api/models")
public class ModelController {
    private final ModelService service;

    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param service 统一调用对话模型的服务。
     */
    public ModelController(ModelService service) {
        this.service = service;
    }

    /** 读取当前已接入的模型服务商及配置状态。
     * 接口映射：GET /api/models/providers。该入口将请求参数交给 service.providers() 处理。
     *
     * @return 返回符合当前查询条件的记录列表。
     */
    @GetMapping("/providers")
    public List<Map<String, Object>> providers() {
        return service.providers();
    }
}

package com.aic4j.model;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 模型厂商目录，供控制台、智能体保存和运行时共同使用。
 * <p>
 * 目录只提供协议、地址和建议的模型名。密钥与启停状态始终归属租户，
 * 样例模型不能代替实际部署名，无权访问的厂商不会被当成可用模型。
 */
public final class ProviderCatalog {
    /** 服务商编码、展示名、默认基础地址、参考模型、是否必须配置凭据。 */
    public record Provider(String code, String name, String baseUrl, String example, boolean keyRequired) {
        /** 网关使用独立的能力调用契约，其他厂商走兼容接口。 */
        public boolean gateway() { return "EXTERNAL_GATEWAY".equals(code); }

        /** 原来三种适配器继续默认直连，新增兼容厂商使用 Spring AI。 */
        public String defaultEngine() {
            return gateway() || List.of("BAILIAN", "GLM", "DEEPSEEK").contains(code) ? "DIRECT" : "SPRING_AI";
        }

        /** 对话地址只拼接一次，支持智谱版本前缀、星火 X1 和旧版 Pollinations。 */
        public String chatEndpoint(String base, String model) {
            if (gateway()) return base.endsWith("/ai/capabilities/invoke") ? base : base + "/ai/capabilities/invoke";
            if (base.endsWith("/chat/completions") || ("POLLINATIONS".equals(code) && base.endsWith("/openai"))) return base;
            if ("GLM".equals(code) && base.endsWith("/api/paas")) base += "/v4";
            if ("XINGHUO".equals(code) && "x1".equalsIgnoreCase(model) && base.equals(baseUrl))
                base = base.substring(0, base.length() - 2) + "v2";
            return base + "/chat/completions";
        }

        /**
         * 检索能力按已实现的协议显式登记。空值表示该服务商没有对应适配器，
         * 自建服务的空地址则由管理员填写，不能根据对话模型名称推测检索地址。
         */
        public String retrievalBase(String type) {
            if ("BAILIAN".equals(code)) return "https://dashscope.aliyuncs.com/api/v1";
            if ("EMBEDDING".equals(type) && List.of("OPENAI", "GLM", "NEW_API", "OLLAMA",
                    "EXTERNAL_GATEWAY", "SILICONFLOW", "MISTRAL", "TOGETHER", "FIREWORKS",
                    "GOOGLE_GEMINI", "VOLCENGINE_ARK", "QIANFAN", "OPENROUTER").contains(code))
                return baseUrl;
            if ("RERANK".equals(type)) {
                if ("COHERE".equals(code)) return "https://api.cohere.com/v2";
                if (List.of("SILICONFLOW", "NEW_API").contains(code)) return baseUrl;
            }
            return null;
        }
    }

    private static final Map<String, Provider> ITEMS = new LinkedHashMap<String, Provider>();
    static {
        add("DEEPSEEK", "DeepSeek", "https://api.deepseek.com", "deepseek-flash");
        add("GLM", "智谱 GLM", "https://open.bigmodel.cn/api/paas/v4", "glm-4-flash");
        add("BAILIAN", "阿里云百炼", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-plus");
        add("OPENAI", "OpenAI", "https://api.openai.com/v1", "gpt-4o-mini");
        add("NEW_API", "New-API", "", "");
        add("EXTERNAL_GATEWAY", "外部 AI 网关", "", "");
        add("OLLAMA", "Ollama", "http://127.0.0.1:11434/v1", "qwen3:8b");
        add("OPENROUTER", "OpenRouter", "https://openrouter.ai/api/v1", "openai/gpt-4o-mini");
        add("GOOGLE_GEMINI", "Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-2.5-flash");
        add("POLLINATIONS", "Pollinations", "https://gen.pollinations.ai/v1", "openai");
        add("MOONSHOT", "月之暗面 Kimi", "https://api.moonshot.cn/v1", "moonshot-v1-8k");
        add("SILICONFLOW", "硅基流动", "https://api.siliconflow.cn/v1", "Qwen/Qwen2.5-7B-Instruct");
        add("VOLCENGINE_ARK", "火山方舟", "https://ark.cn-beijing.volces.com/api/v3", "");
        add("HUNYUAN", "腾讯混元", "https://api.hunyuan.cloud.tencent.com/v1", "hunyuan-turbos-latest");
        add("QIANFAN", "百度千帆", "https://qianfan.baidubce.com/v2", "");
        add("MINIMAX", "MiniMax", "https://api.minimax.cn/v1", "");
        add("XINGHUO", "讯飞星火", "https://spark-api-open.xf-yun.com/v1", "generalv3.5");
        add("ANTHROPIC", "Anthropic Claude", "https://api.anthropic.com/v1", "");
        add("XAI", "xAI", "https://api.x.ai/v1", "");
        add("GROQ", "Groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile");
        add("MISTRAL", "Mistral AI", "https://api.mistral.ai/v1", "mistral-small-latest");
        add("TOGETHER", "Together AI", "https://api.together.ai/v1", "");
        add("PERPLEXITY", "Perplexity", "https://api.perplexity.ai", "sonar");
        add("COHERE", "Cohere", "https://api.cohere.com/compatibility/v1", "command-a-03-2025");
        add("FIREWORKS", "Fireworks AI", "https://api.fireworks.ai/inference/v1", "");
    }

    /** 目录只允许通过公开查询方法访问，避免每个请求重复创建厂商清单。 */
    private ProviderCatalog() {}

    /** 仅本地 Ollama 允许不填写凭据。其他上游的生成请求均要求配置服务端密钥。 */
    private static void add(String code, String name, String baseUrl, String example) {
        ITEMS.put(code, new Provider(code, name, baseUrl, example, !"OLLAMA".equals(code)));
    }

    /** 返回固定顺序的厂商配置，供前端按目录展示。 */
    public static List<Provider> all() { return List.copyOf(ITEMS.values()); }

    /** 兼容导入配置中的小写和连字符，智谱统一保留旧库中的 GLM 编码。 */
    public static Provider require(String code) {
        String key = code == null ? "" : code.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        if ("ZHIPU".equals(key)) key = "GLM";
        Provider provider = ITEMS.get(key);
        if (provider == null) throw new IllegalArgumentException("未注册的模型服务商");
        return provider;
    }
}

/** 预设只提供固定地址或配置示例，不包含厂商凭据，不会自动联网或启用工具。 */
export const toolProtocols = {
  MCP_HTTP: 'MCP · Streamable HTTP',
  MCP_SSE: 'MCP · 传统 SSE',
  MCP_WS: 'MCP · WebSocket 扩展',
  HTTP_JSON: 'HTTP · JSON 接口',
  LOCAL: '平台内置'
}

const prompt = { type: 'string', minLength: 1, maxLength: 1500, description: '用户确认的画面描述' }

/** 媒体类接口固定主要计费参数，禁止模型提交回调地址和额外请求字段。 */
function media(video) {
  const properties = {
    model: { type: 'string', enum: [video ? 'MiniMax-Hailuo-2.3' : 'image-01'] },
    prompt
  }
  if (video) {
    properties.duration = { type: 'integer', enum: [6] }
    properties.resolution = { type: 'string', enum: ['1080P'] }
  } else {
    properties.response_format = { type: 'string', enum: ['url'] }
    properties.n = { type: 'integer', enum: [1] }
  }
  return { type: 'object', properties, required: Object.keys(properties), additionalProperties: false }
}

export const presets = [
  { name: '自定义 MCP 服务', protocol: 'MCP_HTTP', description: '', endpointUrl: '', authType: 'NONE' },
  { name: '百炼 · 联网搜索', protocol: 'MCP_HTTP', description: '请先在百炼开通联网搜索服务，核对工作空间的外部调用地址。',
    endpointUrl: 'https://dashscope.aliyuncs.com/api/v1/mcps/WebSearch/mcp', authType: 'BEARER' },
  { name: 'GitHub · 远程 MCP', provider: 'GitHub', protocol: 'MCP_HTTP', description: '使用最小权限的个人访问令牌，仅勾选智能体实际需要的工具。',
    endpointUrl: 'https://api.githubcopilot.com/mcp/', authType: 'BEARER' },
  { name: 'Context7 · 技术文档', protocol: 'MCP_HTTP', description: '检索技术框架和依赖库的使用文档。',
    endpointUrl: 'https://mcp.context7.com/mcp', authType: 'BEARER' },
  { name: 'Google Maps · 地图服务', provider: 'Google Maps', protocol: 'MCP_HTTP',
    description: '请先开通 Google Maps 对应服务，并在凭据限制中只开放所需 API。',
    endpointUrl: 'https://mapstools.googleapis.com/mcp', authType: 'API_KEY', authHeader: 'X-Goog-Api-Key' },
  { name: 'Notion · 工作区', provider: 'Notion', protocol: 'MCP_HTTP',
    description: '使用已授权的 Notion MCP 令牌。若工作区只能使用交互式 OAuth，请接入企业授权网关。',
    endpointUrl: 'https://mcp.notion.com/mcp', authType: 'BEARER' },
  { name: 'Cloudflare · 云服务', provider: 'Cloudflare', protocol: 'MCP_HTTP',
    description: '请使用只读且限定账号和资源范围的 API Token。不要在生产环境开放通用代码执行工具。',
    endpointUrl: 'https://mcp.cloudflare.com/mcp', authType: 'BEARER' },
  { name: '高德地图 · 百炼托管', provider: 'Amap', protocol: 'MCP_SSE', description: '复制百炼工作空间内已开通的高德地图地址。地址以 /sse 结尾时选传统 SSE，以 /mcp 结尾时选 Streamable HTTP。', endpointUrl: '', authType: 'BEARER' },
  { name: '地图与位置服务', protocol: 'MCP_HTTP', description: '填写已开通的地图 MCP 地址。只支持请求头认证，密钥不能拼在 URL 中。', endpointUrl: '', authType: 'BEARER' },
  { name: 'PDF 文档处理', protocol: 'MCP_HTTP', description: '填写自有或授权使用的文档 MCP 地址。授权前请核对文件的可见范围。', endpointUrl: '', authType: 'BEARER' },
  { name: '企业协作服务', protocol: 'MCP_HTTP', description: '填入飞书、钉钉等服务的 MCP 端点或已审批的企业网关。', endpointUrl: '', authType: 'BEARER' },
  { name: '自定义 HTTP 接口', protocol: 'HTTP_JSON', description: '按固定地址提交 JSON 对象。', endpointUrl: '', authType: 'NONE' },
  { name: 'MiniMax · 图片生成', protocol: 'HTTP_JSON', description: '根据描述生成单张图片并返回链接。确认后可能产生费用。',
    endpointUrl: 'https://api.minimax.cn/v1/image_generation', authType: 'BEARER', action: 'image_generation', schema: media(false) },
  { name: 'MiniMax · 视频任务', protocol: 'HTTP_JSON', description: '提交 6 秒视频生成任务，返回任务编号。确认后可能产生费用。',
    endpointUrl: 'https://api.minimax.cn/v1/video_generation', authType: 'BEARER', action: 'video_generation', schema: media(true) },
  { name: '当前时间', protocol: 'LOCAL', description: '读取指定时区的当前时间，适合离线验证工具挂载。', endpointUrl: '', authType: 'NONE' }
]

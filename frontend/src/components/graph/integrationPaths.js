/**
 * 第二组对照沿用原来左右两列的图示。左列是接入改造前的路径，右列说明本次增加的步骤。
 * 历史版本已有的检查点、身份校验和 JSON Schema 校验仍适用。示例无网络请求。
 */
const verified = ['SafetyCertificateOutlined', '身份与资源检查', '限定租户、智能体和当前用户的访问范围']
const graph = ['BranchesOutlined', '图流程按需执行', '理解、状态、策略、执行与生成共用一份会话状态']
const confirm = ['PauseCircleOutlined', '等待本人确认', '保存动作和参数，在明确同意前不执行']
const ready = ['CheckCircleOutlined', '开始对话', '只有启用、具备凭据且能满足本轮能力要求的模型可执行']
const agent = '共同入口　校验身份 → 读取智能体配置 → 恢复当前会话'
const consoleEntry = '管理入口　租户成员登录 → 校验菜单与接口权限 → 在本租户配置'

export const integrationPaths = {
  engines: {
    check: { kind: '真实联调', result: 'DeepSeek 和百炼各经直连、Spring AI 完成对话。另用本地服务逐一核对 24 个兼容入口和专用网关。' },
    name: '对话模型与执行引擎', question: '换成 Spring AI 之后，知识、记忆和工具确认还走原来的图吗？',
    entry: agent, captions: ['按厂商直连', '按配置选引擎'],
    old: [verified, graph,
      ['CloudSyncOutlined', '调用既有适配器', 'DeepSeek、GLM 或百炼'],
      ['EditOutlined', '把模型结果交回当前节点', '由图决定下一步']
    ],
    now: [verified,
      ['NodeIndexOutlined', '固定本轮模型配置', '记录引擎、能力及配置版本，后续调用复核'],
      ['ForkOutlined', '选择一种模型调用方式', '直连适配器，或由 Spring AI 封装兼容协议'],
      ['BranchesOutlined', '同一张图继续执行', '函数调用是候选动作，权限与执行仍由图控制']
    ],
    note: '换引擎只改变请求如何发给模型。没有额外复制会话，也不会把一次提问同时发给两家厂商。',
    scope: 'Spring AI 负责兼容对话模型的调用。专用能力网关使用直连方式。'
  },
  credentials: {
    check: { kind: '界面与接口', result: '缺少密钥时可保存草稿，补充后密钥不回显。修改服务地址时不能沿用原目标的密钥。' },
    name: '先保存配置，后补密钥', question: '供应商还没有发密钥，可以先建好模型吗？',
    entry: consoleEntry, captions: ['保存时必须有密钥', '配置与启用分开'],
    old: [
      ['EditOutlined', '填写服务商和模型名', '新模型需要同时提供密钥'],
      ['PauseCircleOutlined', '留空无法保存', '取得密钥后才能继续']
    ],
    now: [
      ['EditOutlined', '选择服务商和协议入口', '校验主机、端口、引擎和请求时限'],
      ['PauseCircleOutlined', '保留待补充配置', '缺少必需密钥时不能作为可用模型选择'],
      ['CloudSyncOutlined', '补充密钥并测试连通性', '测试会产生一次实际请求，注意厂商计费'],
      ready
    ],
    note: '能保存配置只说明格式合规。上线前还应分别验证所需的函数调用、图片和流式能力。',
    scope: '本例使用要求密钥的云模型。改为另一个服务地址时需重新提供目标服务的凭据。'
  },
  discovery: {
    check: { kind: '本地协议', result: '回环 MCP 服务返回两个工具。发现只读取目录，审核时只启用一个，批准前工具执行次数为零。' },
    name: 'MCP 发现与复用', question: '两个智能体都需要一项查询工具，要分别手写参数定义吗？',
    entry: consoleEntry, captions: ['逐个配置插件', '共用租户目录'],
    old: [
      ['ToolOutlined', '进入第一个智能体', '手填 HTTP JSON 或 MCP HTTP 服务地址与远端名称'],
      ['FileTextOutlined', '填写输入结构', '按对端要求维护参数 Schema 和调用凭据'],
      ['EditOutlined', '在第二个智能体重复配置', '对端变化后分别核对']
    ],
    now: [
      ['CloudSyncOutlined', '登记 MCP 服务', '按实际协议建立连接，初始化并分页读取工具'],
      ['FileSearchOutlined', '审核工具定义', '核对名称、描述和输入结构，只选需要的工具'],
      ['ForkOutlined', '分别挂载给两个智能体', '各自选择标识，保留已审核的定义快照'],
      ['SafetyCertificateOutlined', '每次调用复查', '发现定义变化时停止使用旧挂载，重新核对']
    ],
    note: '发现目录、审核启用、挂载和调用是不同步骤。连接成功不会自动开放全部操作。',
    scope: '无发现接口的 HTTP JSON 服务可从模板起步，仍需按真实接口补全配置和审核权限。'
  },
  grants: {
    check: { kind: '隔离回归', result: '两个接入凭据使用同一外部用户和会话。未经授权的一方查询不到对方的待办，也无法代为确认。' },
    name: '第三方工具授权', question: '同一个智能体给两家接入方使用，怎样只允许甲调用查询工具？',
    entry: '第三方入口　验证凭据或其用户令牌 → 解析所属租户、智能体与实体范围',
    captions: ['智能体级筛选', '逐凭据筛选'],
    old: [verified,
      ['ToolOutlined', '查看智能体的启用插件', '缺少按接入凭据单独配置的工具清单'],
      ['BranchesOutlined', '按计划和技能约束筛选', '对具体动作保留确认要求']
    ],
    now: [
      ['SafetyCertificateOutlined', '核对租户权限上限', '凭据须启用且属于当前智能体'],
      ['FileSearchOutlined', '取授权交集', '有效挂载 ∩ 当前凭据授权 ∩ 本轮计划与技能约束'],
      ['ForkOutlined', '甲可见，乙不可见', '用户令牌继承签发凭据的范围，不能自行扩大权限'],
      confirm
    ],
    note: '新接入凭据默认没有工具授权。要先挂载，再到“第三方接入”按凭据选择允许的工具。',
    scope: '管理端调试另行校验成员权限。工具授权不会自动授予知识、长期记忆或技能权限。'
  },
  resume: {
    check: { kind: '真实模型与重启', result: '重启后继续 DeepSeek 的时间查询。本地 MCP 待办同时确认 4 次，1 次完成、3 次返回 409，实际调用 1 次。撤权后仅可取消。' },
    name: '确认、重启与撤权', question: '服务重启了，之前待确认的动作还能继续吗？',
    entry: agent, captions: ['已有动作确认', '复核当前授权与配置'],
    old: [confirm,
      ['HistoryOutlined', '按原身份恢复待办', '读取持久化动作与检查点'],
      ['SafetyCertificateOutlined', '核对动作和插件', '一致时继续处理，避免重复执行']
    ],
    now: [confirm,
      ['HistoryOutlined', '恢复原请求', '必须匹配原身份、会话、检查点和确认令牌'],
      ['SafetyCertificateOutlined', '核验最新范围', '核对凭据授权、模型版本、服务、工具定义与挂载'],
      ['ForkOutlined', '允许继续或终止旧动作', '有效时领取并执行，撤权或配置失效时拒绝旧确认'],
      ['CheckCircleOutlined', '完成后保存结果', '重复批准返回冲突，重放原请求可取回已知结果']
    ],
    note: '检查点保存运行进度。管理员撤权后，旧确认无法继续使用先前权限。',
    scope: '下游操作若已发出且结果未知，先查询动作记录和下游状态，避免盲目重复写入。'
  },
  retrieval: {
    check: { kind: '真实检索', result: '百炼返回 1024 维向量，Milvus 完成索引和召回。重排序优先选出匹配内容，维度错误与越界序号另用本地样本检验。' },
    name: '向量召回与重排序', question: '知识库切换向量服务后，怎样避免把不兼容的结果交给大模型？',
    entry: agent, captions: ['百炼检索模型', '按能力匹配服务'],
    old: [
      ['BookOutlined', '校验知识库范围', '按现有库配置查找可用文档'],
      ['CloudSyncOutlined', '使用百炼向量与重排序模型', '结合文本结果筛选证据'],
      ['AuditOutlined', '生成与校对', '按命中内容组织回答']
    ],
    now: [
      ['BookOutlined', '校验知识库与检索配置', '服务商、模型、维度和索引要匹配'],
      ['NodeIndexOutlined', '按协议获取向量', '核对条目数、位置、维度和每个数值'],
      ['FileSearchOutlined', '按策略筛选证据', '示例先取 20 条候选，重排序保留 5 条'],
      ['AuditOutlined', '交给图生成并校对', '缺少可信依据时提示缺口，避免引用无关片段']
    ],
    note: '不同嵌入模型即使维度相同，也应重新索引。先验证新索引，再切换服务。',
    scope: '20 和 5 是示例参数。最终结果还受权限、分片、阈值、召回模式和上下文预算影响。'
  },
  traffic: {
    check: { kind: '隔离回归', result: '用测试额度验证凭据和租户分别计数，并验证同一凭据签发的用户令牌共享额度。此项未测生产吞吐量。' },
    name: '第三方限流与并发', question: '一个接入方突然大量请求，会挤占其他租户的模型连接吗？',
    entry: '第三方入口　校验接入方身份 → 找到原始凭据与所属租户',
    captions: ['按请求处理', '分层控制容量'],
    old: [
      ['SafetyCertificateOutlined', '校验访问范围', '处理符合要求的请求'],
      ['CloudSyncOutlined', '向下游发起调用', '等待服务返回或达到请求超时']
    ],
    now: [
      ['DatabaseOutlined', 'Redis 按两层计数', '原始凭据与租户分别计数，用户令牌共享原凭据额度'],
      ['PauseCircleOutlined', '额度耗尽时提前返回', 'HTTP 429 与 Retry-After 指示等待秒数'],
      ['BranchesOutlined', '发出请求前检查并发', '限制单实例全局和每租户正在进行的调用'],
      ['CheckCircleOutlined', '完成或异常均释放', '并发名额与分钟请求额度分别计算']
    ],
    note: '限流可减轻突发流量的影响。还需根据实际成本设置厂商配额与费用告警。',
    scope: '默认凭据 120 次、租户 600 次，每个窗口 60 秒。并发默认单实例 48、每租户 12，可由运维调整。'
  },
  failure: {
    check: { kind: '故障模拟', result: '在本地构造超时和服务错误。连续故障触发保护，探测成功后恢复。其他租户和新配置单独计数。' },
    name: '模型故障与恢复', question: '模型持续超时，平台如何停止无效调用，又如何恢复？',
    entry: '调用入口　根据租户、对话模型及其配置版本查找本实例的健康状态',
    captions: ['单次报错', '短暂停用与探测'],
    old: [
      ['CloudSyncOutlined', '请求厂商服务', '超时或服务异常时当前调用失败'],
      ['HistoryOutlined', '下一次请求再次等待', '管理员通过连接测试排查']
    ],
    now: [
      ['AuditOutlined', '记录本实例结果', '统计耗时与失败，区分服务不可用和配置错误'],
      ['PauseCircleOutlined', '连续故障后短暂停用', '达到阈值后快速拒绝普通调用，减少积压'],
      ['CloudSyncOutlined', '冷却后放行一次探测', '管理员也可主动测试模型连接'],
      ['ForkOutlined', '按探测结果处理', '成功恢复，仍不可用则继续保护']
    ],
    note: '不会自动把用户内容转发到另一家模型。可在“模型配置”查看本实例的调用情况。',
    scope: '默认连续 5 次可计入的故障触发保护，冷却 30 秒。进程重启后重新统计，不代替集中监控。'
  },
  knowledgeQa: {
    check: { kind: '接口回归', result: '合成资料命中后由指定兼容模型回答。切换引擎后继续提交旧表单返回冲突，跨租户指定模型也被拒绝。' },
    name: 'RAG 问答调试选模', question: '我在 RAG 问答调试中提交的问题和资料，会发给哪个模型？',
    entry: '管理入口　打开知识库详情 → 进入 RAG 问答调试',
    captions: ['自动选择', '提交前明确选择'],
    old: [
      ['FileSearchOutlined', '先检索资料', '按问题召回片段并整理上下文'],
      ['BranchesOutlined', '查找智能体配置', '由平台决定沿用的对话模型'],
      ['EditOutlined', '发送问题和命中资料', '用户难以预先确认资料发往何处']
    ],
    now: [
      ['SafetyCertificateOutlined', '核对两项权限', '当前成员须有知识召回和模型查看权限'],
      ['NodeIndexOutlined', '指定目标并核对版本', '选择可用模型，配置失效时先刷新，不提前召回'],
      ['FileSearchOutlined', '限定当前库检索', '仅在命中资料后才进入回答生成'],
      ['EditOutlined', '生成前再次核验', '模型配置变更会中止调用，结果展示命中资料']
    ],
    note: '模型清单不包含密钥。RAG 问答调试中的选择只对当前问答生效，不改智能体的模型配置。',
    scope: '选择本地演示模型可验证交互。向量化与重排仍使用知识库自己的检索配置。'
  },
  personal: {
    check: { kind: '真实模型与规则', result: '结合合成菜谱和偏好进行真实规划，核对了知识命中与记忆读取。另用规则用例检查中英文个人信息不得混入知识检索词。' },
    name: '偏好与知识联合检索', question: '我喜欢清淡的口味，帮我从资料里选一道合适的菜。',
    entry: agent, captions: ['整条拦截', '分开处理偏好与主题'],
    old: [
      ['FileSearchOutlined', '规划器给出候选词', '候选里可能混有个人信息和资料主题'],
      ['SafetyCertificateOutlined', '隐私检查不通过', '整条候选被拒绝，知识检索可能没有发生'],
      ['PauseCircleOutlined', '资料不足', '缺少候选时需要用户补充信息']
    ],
    now: [
      ['BranchesOutlined', '拆分检索目的', '将个人偏好与独立的知识主题分开规划'],
      ['SafetyCertificateOutlined', '检查知识检索词', '只尝试从独立候选词移除已识别的偏好，再次检查敏感字段'],
      ['DatabaseOutlined', '分别获取证据', '长期记忆按实体隔离，资料按知识版本和权限获取'],
      ['AuditOutlined', '结合证据回答', '无法安全分开时停下来澄清，不将个人自述当作检索词']
    ],
    note: '知识检索可使用“菜谱目录”一类独立主题。偏好用于判断资料是否合适，不能替代资料本身。',
    scope: '这是对检索词的保护。模型仍需处理用户本轮输入，因此应先确认对话服务允许处理该类数据。'
  },
  assembly: {
    check: { kind: '联合回归', result: '使用 Spring AI 和本地协议服务。模型收到了已发布的海拔、本人茶饮偏好、技能指令和目录编号 419。草稿与另一凭据的同名用户记忆均未进入生成上下文。' },
    name: '技能、知识、记忆与 MCP 联合执行', question: '查茶园海拔，结合我喜欢喝的茶，用目录工具核对编号。',
    entry: '第三方用户令牌 → 智能体 → 指定技能及版本 → 提交唯一请求号', captions: ['重复编码打断规划', '按原指令执行'],
    old: [
      ['SolutionOutlined', '显式选择技能', '该技能只允许调用方指定，不在自动匹配目录中'],
      ['BranchesOutlined', '模型复述技能编码', '按自动目录校验时，原本有效的联合检索计划失效'],
      ['PauseCircleOutlined', '停下来要求澄清', '缺少独立知识检索词，工具也没有执行']
    ],
    now: [
      ['SafetyCertificateOutlined', '复核用户指定的技能', '相同编码只处理一次，不能用另一个技能替换'],
      ['ForkOutlined', '分别查茶园资料和记忆', '知识只用已发布的版本，偏好只读当前实体的记录'],
      ['PauseCircleOutlined', '核对目录前等待本人确认', '校验技能工具清单、挂载、凭据授权与参数'],
      ['ToolOutlined', '执行目录查询', '将被批准的查询发给 MCP 服务，拿到目录编号'],
      ['AuditOutlined', '合并依据并校对', '回答结合资料、偏好和编号，对外仅附允许公开的引用字段']
    ],
    note: '选择技能不会自动批准其中的工具。缺少技能必需的资料时，先补问，再决定是否继续。',
    scope: '本例的海拔和口味是合成测试数据。切换本图不会在租户中创建资料、消耗模型额度或执行外部操作。'
  },
  memoryWrites: {
    check: { kind: '并发回归', result: '真实 MySQL 和 Redis 验证同一实体互斥、不同租户或实体独立、提交和回滚后可再次写入。' },
    name: '长期记忆并发与历史迁移', question: '我在两个会话修改了同一条偏好，后台还在迁移旧记录，会互相覆盖吗？',
    entry: '管理端编辑、模型抽取、开放接口写入或平台迁移 → 解析目标记忆库和实体', captions: ['进程内协调', '共用实体锁'],
    old: [
      ['NodeIndexOutlined', '本机锁定实体', '同一进程内的任务可以依次执行'],
      ['ForkOutlined', '另一实例也读到原值', '不同进程可能各自认为可以继续写入'],
      ['HistoryOutlined', '提交顺序存在冲突风险', '后写入的历史内容可能基于过期状态']
    ],
    now: [
      ['SafetyCertificateOutlined', '限定实体范围', '租户、记忆库、精确实体标识共同确定锁的范围'],
      ['DatabaseOutlined', '事务内获取 Redisson 锁', '未能在 2 秒内取得锁则提示冲突，其他实体可继续'],
      ['HistoryOutlined', '重读并校验', '按最新状态核对修改目标与历史指纹，冲突不覆盖'],
      ['CheckCircleOutlined', '事务完成后释放', '提交前复核持有者，提交或回滚后释放']
    ],
    note: '发生冲突时先刷新最新内容。不同实体不会因姓名相同而合并，历史迁移仍需管理员逐条确认。',
    scope: '部署多个实例时需共享同一主库和 Redis 逻辑库。并发测试没有模拟主从故障切换或网络分区。'
  },
  textDraft: {
    check: { kind: '版本回归', result: '经旧版目录接口创建和修改文本，文档保持草稿，当前生效版本为空，查询没有命中。另测发布后可检索、下线与跨租户隔离。' },
    name: '旧版目录与知识草稿发布', question: '调用旧版接口保存了一篇新文档，为什么智能体还查不到？',
    entry: consoleEntry, captions: ['历史兼容判断', '先建草稿再发布'],
    old: [
      ['EditOutlined', '直接写入非空正文', '文档缺少元数据和对应的版本记录'],
      ['HistoryOutlined', '补建历史版本', '首次读取时，新文本也可能被误当成历史资料'],
      ['BookOutlined', '未经过手动发布', '不该进入检索的内容可能变为可见']
    ],
    now: [
      ['FileTextOutlined', '先建文档元数据', '新文档明确标为草稿，旧资料沿用兼容读取方式'],
      ['BranchesOutlined', '保存正文并切分', '文档、分片和草稿在同一个事务中创建'],
      ['AuditOutlined', '核对版本后发布', '确认正文、标签和分片，选择要生效的版本'],
      ['FileSearchOutlined', '按权限召回', '只在当前生效版本和允许的资料范围内检索']
    ],
    note: '草稿保存成功和知识可用是两个状态。到知识库查看版本与索引任务即可定位。',
    scope: '新规则约束新增与修改入口，不批量调整既有文档的发布状态。'
  }
}

# 文字模型多服务接入方案

首版已在工作区实现 OpenAI Chat Completions 与 Anthropic Messages，已通过前后端构建和离线测试，真实模型待验收。每个服务商维护多个模型，默认 GM 和世界草案 Judge 分别绑定。生图继续独立配置。

[准备测试数据与核对结果](./model-connections-data.md) · [打开设置页交互草图](./model-connections-preview.html)

草图演示添加服务、获取候选、选择模型、模拟检测和用途分配。草图无网络请求，使用内存中的示例模型。正式页面在同一草稿内保留多个服务的编辑，逐个模型配置参数，最后一次性保存目录和用途。离开页面提示未保存修改，冲突时拒绝过期版本。检测与获取目录直接使用当前表单，保存不会另调模型。

## 正式实现位置

| 模块 | 职责 |
|---|---|
| [文字设置页](../frontend/src/components/TextModelForm.vue) 和 [接口](../src/main/java/com/gameneko/aigame/api/NarrativeSettingsController.java) | 预设、候选列表、模型参数、检测及用途选择，GET 和 PUT 响应均省略密钥 |
| [设置服务](../src/main/java/com/gameneko/aigame/application/NarrativeRuntimeSettingsService.java) | 同服务、同地址、同协议才能沿用密钥。替换旧格式前备份，保存时校验引用与版本 |
| [操作快照](../src/main/java/com/gameneko/aigame/api/ModelSettingsFilter.java) 和 [路由](../src/main/java/com/gameneko/aigame/narrative/RuntimeNarrativeProvider.java) | 入口读取配置，流式线程显式继承。普通 JSON 调用与 GM 共用，只有 world_draft_judge 可独立分配 |
| [单次通信](../src/main/java/com/gameneko/aigame/narrative/ModelTransport.java) 和 [公共协议层](../src/main/java/com/gameneko/aigame/narrative/StructuredNarrativeProvider.java) | 协议分支负责 HTTP 报文。公共层保留结果校验、纠错及各调用原有的尝试次数 |

## 同类产品如何处理

以下结论来自四个仓库固定提交的静态阅读。源码链接定位到本次核对的版本。未运行竞品，未比较可用率、成本或文笔。SillyTavern、RisuAI、Chub AI 只作为界面参考，不计入跑团架构比较。

| 同一个问题 | DiceFrame | Chronicler | AetherTable | Covel |
|---|---|---|---|---|
| 配置何时生效 | 维护服务商目录，各用途引用服务商和模型 | 从环境构造会话客户端 | 每条 WebSocket 消息带设置，选取 GM | 运行时读取配置，按用途解析模型 |
| 同一服务能否分工 | 主模型、两级备用、独立检定等 | 同一客户端可选主模型和快速模型 | 所查链路的叙事和摘要共用一个 GM | 文本用途可覆盖默认值，另有决策入口 |
| 谁处理协议差异 | 自有 Python 客户端，含 Chat、Responses 和 Anthropic 分支 | Rust 客户端分别实现 Anthropic 和 OpenAI 兼容转换 | Gemini SDK 与 OpenAI SDK 封装成同一文本接口 | Vercel AI SDK 适配器加项目自己的模型选择和参数处理 |
| 游戏依赖什么输出 | 文本、JSON 和工具调用走不同路径 | 归一化工具调用，回填执行结果再生成 | 叙事文本内掷骰标记，角色生成另解析 JSON | 流式文本、工具事件、独立决策接口 |
| 失败后做什么 | 非流式可依次尝试备用，截断另计预算 | 查到的请求错误向上抛出，多轮工具对话另算 | GM 层捕获异常再试一次，摘要失败保留旧值 | 关闭 SDK 重试，插件按错误和是否已输出决定重发 |
| 最适合借鉴 | 设置与引用关系 | 统一响应边界、真实协议检查 | 本地预设与少量必填项 | 凭据绑定、用途继承和重试边界 |

### 三个容易混淆的行为

1. **默认继承和故障切换。** 没给 Judge 指定模型时用 GM，是预先确定的配置。指定了本地 Judge 但服务离线，若自动切回云端就改变了数据去向。建议后者提示失败，保留上次通过的草案和玩家输入。
2. **重试和继续游戏。** 工具执行后带结果继续生成、同一请求超时重试、行动结算后补写叙事，三者能重做的步骤不同。我们的边界是引擎是否提交。没有收到正文也可能已经结算。
3. **列表、连通和游戏可用性。** 列表拉取失败仍可以手填。一次短 JSON 通过，只证明这个模型在该组参数下完成了该样例。完整的提案、描写、验收仍需各自的真实入口验证。

### DiceFrame 源码复核

固定在 [25b7231](https://github.com/diceframe/diceframe/tree/25b72315726d25ddbdd116ebbbcbad282cda9977)。以下前端观察限定于 frontend-v3。

- [服务商与用途](https://github.com/diceframe/diceframe/blob/25b72315726d25ddbdd116ebbbcbad282cda9977/src/ai_providers.py#L19-L145)按服务商 ID 找凭据，一个服务商维护多个模型。主模型、两级备用、独立检定等各自指定服务商和模型。其检定与世界草案验收职责不同，借鉴引用方式，游戏规则仍由本项目引擎结算。
- [服务商面板](https://github.com/diceframe/diceframe/blob/25b72315726d25ddbdd116ebbbcbad282cda9977/frontend-v3/src/pages/settings/ProvidersPane.vue#L158-L204)拉取列表后合并已有项并去重，测试时指定目标模型。[用途面板](https://github.com/diceframe/diceframe/blob/25b72315726d25ddbdd116ebbbcbad282cda9977/frontend-v3/src/pages/settings/ModelsPane.vue#L26-L60)独立管理分配。采用这两步，首个服务只选一个模型即可游玩。
- [预设定义](https://github.com/diceframe/diceframe/blob/25b72315726d25ddbdd116ebbbcbad282cda9977/frontend-v3/src/utils/providerPresets.ts)区分云端与本地，Gemini 预设使用 OpenAI 兼容地址。不同页面使用的预设子集有差异。[运行时](https://github.com/diceframe/diceframe/blob/25b72315726d25ddbdd116ebbbcbad282cda9977/src/llm/client.py#L482-L520)另有 Responses 分支，不能根据下拉框数量判断原生协议覆盖。
- [参数协商](https://github.com/diceframe/diceframe/blob/25b72315726d25ddbdd116ebbbcbad282cda9977/src/llm/openai_transport.py#L72-L126)在明确报错时处理输出上限字段和参数限制。本项目先在检测结果里给出可确认的修改建议，保持单次调用约定。区分同一地址调整参数和[切换备用服务](https://github.com/diceframe/diceframe/blob/25b72315726d25ddbdd116ebbbcbad282cda9977/src/llm/client.py#L300-L325)，后者涉及资料去向和计费，暂不自动执行。

### Chronicler · 跟踪一次主持人调用

- [环境配置](https://github.com/SamuelSchlesinger/chronicler/blob/f16375b3787d33a10bed3ef893d8145fcc3702ec/claude/src/config.rs#L117-L196)按显式选择或已有凭据构造客户端。[会话入口](https://github.com/SamuelSchlesinger/chronicler/blob/f16375b3787d33a10bed3ef893d8145fcc3702ec/chronicler-core/src/session.rs#L426-L463)用 fast_model 生成开局地点。启动时的选择顺序不能据此理解为运行时故障转移。
- [DM 循环](https://github.com/SamuelSchlesinger/chronicler/blob/f16375b3787d33a10bed3ef893d8145fcc3702ec/chronicler-core/src/dm/agent.rs#L202-L321)构造含工具的请求，[客户端](https://github.com/SamuelSchlesinger/chronicler/blob/f16375b3787d33a10bed3ef893d8145fcc3702ec/claude/src/client.rs#L90-L113)分派协议。[OpenAI 转换](https://github.com/SamuelSchlesinger/chronicler/blob/f16375b3787d33a10bed3ef893d8145fcc3702ec/claude/src/openai.rs#L119-L152)仅在官方地址判断成立时显式写 max_completion_tokens。兼容地址能接通，并不能证明输出预算按相同方式传递。
- [自带联通检查](https://github.com/SamuelSchlesinger/chronicler/blob/f16375b3787d33a10bed3ef893d8145fcc3702ec/claude/examples/provider_smoke.rs#L54-L128)验证工具名、回填和后续流式响应。我们借鉴按业务契约验证的做法。保留 ActionIntent，避免让模型对同一回合反复调用结算工具。

### AetherTable · 跟踪一次玩家消息

- [WebSocket 入口](https://github.com/IPedrax/AetherTable/blob/b119aceeb174810228a6883704ba23a3793010d4/server.py#L101-L143)每条消息读取设置，GM 生成回复并参与溢出历史摘要。[两个适配器](https://github.com/IPedrax/AetherTable/blob/b119aceeb174810228a6883704ba23a3793010d4/aethertable/providers.py#L60-L128)将历史分别转为 Gemini 的 model/parts 和 OpenAI 的 messages。本地预设用占位密钥满足 SDK 入参。
- [GM 失败分支](https://github.com/IPedrax/AetherTable/blob/b119aceeb174810228a6883704ba23a3793010d4/aethertable/game_master.py#L47-L86)在生成失败后返回含异常的字符串，入口随后将返回值追加为 assistant 历史。这条路径可能把故障文字带入后续剧情。这里的再试一次仅指 GM 层，未核算 SDK 内部请求次数。
- 我们保留本地预设的便利性。后端持有密钥，普通游玩请求无需提交密钥。把传输失败、协议失败和引擎回执分开，诊断文字不得作为 GM 正文进入历史。

### Covel · 跟踪一次按用途生成

- [配置与凭据解析](https://github.com/ackness/covel/blob/9a5d1b51cc46fbb230a65ddab513c89e2e168777/cli/model-shared.ts#L408-L452)对未覆盖的文本用途选默认模型。复用文件密钥需匹配目标 URL 和协议类型，环境变量凭据另有优先级。[模型发现](https://github.com/ackness/covel/blob/9a5d1b51cc46fbb230a65ddab513c89e2e168777/cli/models.ts#L452-L520)限定响应大小、页数和条目数。我们应在服务端限制目录请求，并保证列表变化不自动改绑。
- [协议构造与检测](https://github.com/ackness/covel/blob/9a5d1b51cc46fbb230a65ddab513c89e2e168777/plugins/models/index.ts#L147-L222)区分原生、兼容与决策接口。普通文本检测要求短回复，决策检测走布尔问题。我们将检测样例换成带字段类型检查的 JSON，并使用与正式调用相同的参数编码。
- [流式生成](https://github.com/ackness/covel/blob/9a5d1b51cc46fbb230a65ddab513c89e2e168777/plugins/models/index.ts#L245-L346)设置 maxRetries 为零，由插件处理重试。尚无输出的临时失败可等待 1 秒、4 秒再试，自动推理参数遇到部分 400 会移除后再试。收到正文、推理或工具事件后停止该类重发。[对应测试源码](https://github.com/ackness/covel/blob/9a5d1b51cc46fbb230a65ddab513c89e2e168777/tests/models.test.ts#L217-L295)还检查取消、异常脱敏和流中断。我们只采用单层重试和区分失败阶段的原则，不能依赖有无文本判断是否已执行行动。

## 在本项目中落地

[回合服务](../src/main/java/com/gameneko/aigame/application/NarrativeApplicationService.java#L349-L410)的普通文本回合共享最多 10 次尝试。提案在第 3 次通过且需要补写，描写从第 4 次开始，最多剩 7 次。可直接发布时无需补写。若每个适配器又自行尝试 3 次，10 个尝试位置理论上可变成 30 个 HTTP 请求。这是假设叠加后的风险，当前 [提示构造](../src/main/java/com/gameneko/aigame/narrative/GameplayPromptBuilder.java#L38-L50)已使用单次模式。

| 位置 | 建议改动 | 保持的约束 |
|---|---|---|
| 设置接口与文件 | 扩展现有设置，服务商持有地址和凭据，模型持有协议选项，用途只保存引用 | 不增加数据库、代理进程或存档字段。服务商名称可改可重名 |
| [SSE 入口](../src/main/java/com/gameneko/aigame/api/NarrationStreamController.java#L78-L118)和同步业务入口 | 首次执行者在操作开始时获取不可变配置，异步显式传递。同一世界草案提交同时固定 GM 与 Judge 绑定 | 重连附着原任务或重放结果，不解析新配置重新执行。缺配置不得阻断已确认回执的读取 |
| RuntimeNarrativeProvider | 从本次操作的配置按用途解析目标。世界验收显式选 Judge，其余默认 GM。日志阶段单独保留 | 不按提示内容、模型名称或整个 ModelJsonProvider 端口推断用途 |
| 现有 StructuredNarrativeProvider | 提取单次 HTTP 编解码和上游错误映射，现有解析、意图纠错和重试保留一份 | 适配器无业务重试，不解析游戏动作，不读取存档，不访问具体引擎 |
| 诊断与用量 | 记录实际输出预算字段和值、停止原因和各次用量。无法表达配置的限制时明确报错 | 不默默丢弃预算，不把缺失用量算成零，不把推理块拼进 JSON |

优先继续使用 RestClient。两套协议的可变部分集中在鉴权、消息、输出参数、正文块和用量解析。现有项目已经拥有日志、纠错与预算，首版为这些差异引入完整代理或工具调用框架会增加重复控制点。代价是需要自行维护两套报文样本和错误映射。若多个新协议都需要流式事件拼接或复杂工具往返，再按实际维护成本复评 SDK。

可选部署方案是让高级用户把 [LiteLLM Proxy](https://docs.litellm.ai/docs/proxy/user_keys) 填作自定义兼容地址。强制内置网关会增加服务部署、密钥管理以及双层重试排查成本，首版不引入。

## 玩家操作和配置规则

1. 新增连接时选择服务，自动填写协议、基础地址及鉴权方式，允许手填模型 ID。地址不含最终动作路径。一个服务商连接可选多个模型，共用一份凭据。按需拉取候选列表，合并去重，保留手填和已选项。列表接口不可用时允许手填，列表成功也不代表模型能生成合规 JSON。正式页按模型配置首轮输出上限。
2. 检测当前选中的模型只发送一次固定短请求，例如要求返回一个含布尔字段 ready 的对象。明确显示目的地址和可能计费，不携带世界或存档，不自动重试。区分鉴权、路径或模型错误、限流、超时、截断、拒答、空白、JSON 解析和字段错误。未获上游明确证据时提示无法确定原因。成功只代表样例通过，改参数后清除结果。保存不自动发请求。
3. 首个登记模型自动选作默认 GM。其他连接保存后不自动切换。Judge 默认跟随 GM，仍独立验收。仅覆盖 world_draft_judge，切到其他服务前展示将发送的资料范围。暂不拆分行动提案与描写，避免玩家为每个阶段配置模型。
4. 服务商使用后端生成的稳定 ID，用途按 providerId 和上游 modelId 联合引用。允许重名，选择器显示名称、模型和短标识。被引用的模型或服务商须先改绑再删除。关闭文字模型时保留配置并明确阻止相关调用。保存当前生效连接的修改也会影响新请求。
5. 设置沿用原文件和接口位置，内容改为 enabled、providers（含 models）、defaultBinding、judgeBinding，Judge 留空表示跟随。保存时整体验证引用与字段并原子写入。按仓库约定不加旧格式兼容，原单套配置需重新填写，首次确认保存时备份旧文件，禁止静默覆盖或回落到默认云服务。
6. 读写响应仅含 keyConfigured。密钥只允许显式设置、同连接留空沿用或清除（云端需替换密钥或删除服务）。改变目的地址或协议后禁止沿用旧密钥，检测接口执行同样规则。禁用跨站重定向。仅本机部署允许显式回环免密，指运行后端的机器。共享部署需限制配置权限和可访问目标，禁止任意内网探测。服务端文件依旧含密钥，需要限制读取权限。

## 首版实施顺序

### 第一步　多连接和兼容协议

- 保留 NarrativeProvider、ModelJsonProvider 与现有 RestClient。从现有类抽出一次上游调用的接口。输入包含已选连接、系统消息、用户消息和本次输出预算。返回原始正文、停止原因、拒答、用量和受控诊断。适配器只发一次请求，公共层统一管理业务解析、纠错、预算和日志。保留 completeJsonOnce 及单次回合调用的尝试边界。
- 首批提供 OpenAI Chat、DeepSeek、OpenRouter、硅基流动、本机 Ollama 和 LM Studio、自定义兼容。预设声明输出上限字段、JSON 请求方式和鉴权。对不支持 json_object 的模型可显式选择仅提示约束，仍严格校验结果。禁止遇到 400 就静默删参数重发。[DeepSeek JSON 模式](https://api-docs.deepseek.com/zh-cn/guides/json_mode/)还需处理空白输出。[Ollama 兼容端点](https://docs.ollama.com/api/openai-chat-completions)允许本地免密。
- 在一次玩家操作开始时解析用途并固定配置快照，跨提案、纠错、结算后描写和同次世界修订复用，异步任务显式传递。重连复用回合标识与已确认结果。进程重启后若原连接已失效，先交付系统回执，如后续提供手动重描入口，须由玩家明确选择后才使用当前配置。存档不保存密钥。限流或故障不自动跨服务转发资料。
- 同步调整 ModelHttpErrorDiagnostics、DiagnosticLog 中固定的 json_object 假设。单次尝试关联阶段、连接 ID、协议、模型、实际格式和用量，缺失用量标未知。记录实际提示及模型正文含截断，不记录认证头、密钥或上游错误原文。核对 evals 下 manual-live-evaluation.py、off01-live-player-entry.py、off02-live-player-entry.py 的配置读写。

### 第二步　验证第二种原生协议

接入 [Claude Messages](https://platform.claude.com/docs/en/api/messages/create)，独立处理认证、版本头、顶层 system、文本内容块、stop_reason 和用量。仅拼接正文文本块，拒答、超长及意外工具调用不可进入结算。已有完整且兼容的 Schema 时可用 [output_config.format](https://platform.claude.com/docs/en/build-with-claude/structured-outputs)，其余阶段先沿用 JSON 提示和现有校验，避免手写第二套字段约束。若某阶段无法稳定通过，标出具体限制。

后续按真实需求增加 Gemini 原生或 OpenAI Responses。只有出现兼容层无法满足的具体需求时才增加适配器，每增加一种协议都要维护错误映射、用量统计和完整回归样本。

## 验收门槛

| 层次 | 通过条件 |
|---|---|
| 模拟上游 HTTP | 两种协议分别覆盖请求路径、鉴权、输出字段、正常正文、截断、拒答、空白、限流及错误脱敏。单次模式不会因适配器叠加重试。 |
| 配置和业务编排 | 同服务双模型共用凭据、跨服务同名模型选对服务、拉取失败可手填、刷新列表不清空绑定，换地址不带旧密钥。世界生成与 Judge 分配正确，咨询和角色提案仍走默认。回合中切换只影响下一次操作。模拟结算后描写失败和重连，状态只提交一次。 |
| 真实 GM，另行授权 | 通过实际玩家入口，对两种协议用相同初态和自然语言分别抽查咨询及有明确状态变化的行动，另查一次世界生成与独立验收。分别记录协议、权威状态、意图及正文。按供应商价格预估全部调用与重试，总额不超过 10 元，预算不足列明未覆盖项。 |

[离线验证结果与待准备数据](./model-connections-data.md)。尚未对真实供应商和游戏叙事效果作出验收结论。

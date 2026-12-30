# 文字模型接入测试准备

[设计与实现](./model-connections-design.md) · [离线交互草图](./model-connections-preview.html)

## 本版离线验证结果

| 项目 | 结果 |
|---|---|
| 前端 npm run build | Vue 类型检查与 Vite 生产构建通过 |
| 前端 node --test tests/*.test.mjs | 5 项通过，覆盖日志导出和叙事播放，不包含设置页浏览器操作 |
| 后端 Maven package | Spring Boot JAR 打包成功。307 项中通过 306 项、跳过 1 项，失败和错误均为 0 |
| 多模型专项 | ModelConnectionsTests 的 3 项全部通过，包含在后端总数中 |
| 评测入口 | 三个修改过的 Python 脚本语法检查通过，未实际启动评测 |

后端构建使用独立的文字和生图配置路径，并在测试进程中移除真实方舟生图的启用变量。唯一跳过的用例是 generatesSceneUsingRealSeedream。没有调用真实模型，费用为 0 元。以下数据供后续真实验收使用。

## 先准备两套服务

只在本机正式设置页填写 API Key。不要把密钥、配置文件、备份或包含凭据的截图发到聊天或提交到仓库。正式设置仅适用于可信的单用户环境。旧版单连接不会自动导入，首次确认替换时会在原目录留下含密钥的 .bak 文件。

| 准备项 | A · 默认 GM | B · 世界草案 Judge |
|---|---|---|
| 协议 | OpenAI Chat Completions | Anthropic Messages 原生 |
| 基础地址示例 | https://api.deepseek.com 或自己的兼容地址 | https://api.anthropic.com/v1 或自己的原生兼容地址 |
| 最终请求 | POST /chat/completions | POST /messages |
| 密钥 | 该地址的 Bearer 密钥 | 支持 x-api-key 和 anthropic-version 的密钥 |
| 模型 | 一个实际可用的模型 ID，最好有第二个供同服务切换 | 一个可使用 Messages 的模型 ID |
| 建议首轮输出上限 | 4096，世界生成若截断再评估加大 | 4096 |
| 参数 | 按服务填写 max_tokens 或 max_completion_tokens，支持时启用 JSON 模式 | max_tokens，使用 JSON 提示约束 |
| 费用依据 | 当前模型的输入、输出、缓存价格与计费单位 | 同左，含推理计费规则（如适用） |

同一中转站可以提供两种协议，但只有 Chat 接口能调用 Claude 模型，无法覆盖 Messages。若只有一种协议，先验证该协议和同服务双模型切换，原生协议另列为未覆盖。

可选准备本机 Ollama（`http://127.0.0.1:11434/v1`）或 LM Studio（`http://127.0.0.1:1234/v1`），预先加载一个模型即可。回环地址指后端所在机器。地址末尾不带 /models、/chat/completions 或 /messages，不填含查询参数的链接。

## 准备一份可重复的游戏初态

选现有 AP 存档的副本，角色在非战斗状态，背包中有一种至少两份、能在当前状态直接使用且使用一次消耗一份的物品。记录名称、实例标识、数量、角色相关数值、存档修订号。若没有合适存档，可用能合法消费一次的其他动作替代，并注明实际前置条件。两协议对照应恢复相同初态。

无需新建世界书。世界构建可直接输入「想玩一个海岛邮差的故事。各岛靠潮汐船通信，我希望既能经营自己的邮局，也能决定是否卷入岛上的纷争。」若 GM 追问，按真实问题作答。

## 手动核对顺序

1. 离线配置。为两个服务设同名，按短 ID 区分。保存、刷新，检查 GET 和 PUT **响应**均无 apiKey，留空保存后仍显示已配置。修改地址或协议后不得沿用密钥。删除已绑定模型需先改绑。两个窗口先后保存，旧窗口应提示版本冲突。
2. 目录。分别获取候选。只读取首页，最多 500 项、响应体最多 2 MiB。列表缺失或接口不支持时手填，刷新不得清空已选项。目录请求不调用文本生成。
3. 检测。每个选中模型点一次，使用当前表单和输出预算，可能计费。预期返回含布尔字段 ready=true 的 JSON。若失败，记录错误类别和请求 ID，不要反复重试。通过代表样例可解析。
4. 用途分配。A 作为 GM，B 作为 Judge。提交上述世界描述，在日志中按请求 ID 核对 world_draft_judge 使用 B，聚焦和生成使用 A。Judge 正常退回属于业务结果。若 B 离线，不能把资料自动转给 A。
5. 玩家入口。先问「我包里的〈实际物品名〉还有几份？只是确认数量，先别用。」对照权威数量、时间和回复。再输入「现在用掉一份〈实际物品名〉。」检查同一实例只扣一份、回执与正文一致。切换 B 为默认 GM，按预算决定是否用同一初态复核。
6. 失败边界。优先用模拟上游覆盖 401、429、截断、拒答、错误 JSON 和结算后描写失败。只允许提案或描写按既有预算重试，结算后应保留一次扣减，耗尽描写尝试时返回系统回执。使用同一回合标识重连，不得新增一次结算。

## 自动化用例与费用

[ModelConnectionsTests](../src/test/java/com/gameneko/aigame/narrative/ModelConnectionsTests.java) 使用本机 HTTP 桩，无需付费服务。覆盖同名引用、密钥隔离、预算字段、发现去重、协议切换、快照、旧文件备份、虚拟线程传递、截断和拒答。原有 [NarrationOutputReliabilityTests](../src/test/java/com/gameneko/aigame/narrative/NarrationOutputReliabilityTests.java) 及 [AIgameApplicationTests](../src/test/java/com/gameneko/aigame/AIgameApplicationTests.java) 继续负责协议异常和业务回执回归。这些测试只对模拟上游及本地规则作出结论。

付费验收前必须根据价格、输入规模、最大输出、请求次数、在途请求和重试预估总费用。检测和真实回合合并计入同次评测的 10 元上限。设置页没有自动扣费保护。无法可靠估算时仅做离线检查。实际验收时将失败和复验汇总在同一报告，分别记录协议、状态、意图与正文。

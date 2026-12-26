# 提示词集中管理与游玩验收

2026-12-25，基线为 21c3120。实现入口见[提示词索引](../src/main/resources/prompts/README.md)。以下本机链接指向隔离评测目录，原始存档、提示词快照和运行日志均留在本机。

## 离线核对与模型 mock 测试

- 纯提取阶段用临时捕获提供器替换模型。普通提案带测试引擎动作，开场提案无引擎动作，两种提案和两种已结算描写各捕获首次及纠错一次。比较请求记录及对应响应协议，另采集世界草案、Judge、元数据、剧情外答疑、格式修复等静态指令。[提取前](../.evaluation/prompts/before.txt)和[提取后](../.evaluation/prompts/after.txt)的 SHA-256 均为 863C17F5BF36A1441EC41066770A33E68EA5FD75D7DD2C9014583D9DD1841C55。未覆盖模板动态组装或全部网络报文。首次提取遗漏 Java 分号，[编译失败](../.evaluation/prompts/post.log)，补齐后[通过](../.evaluation/prompts/post2.log)。后续优化有意改变指令。
- [组装测试](../src/test/java/com/gameneko/aigame/narrative/GameplayPromptBuilderTests.java)直接构造输入、快照和可控回复。检查原始输入、动态参数、约定、无引擎开场、两种结算描写隔离。历史上限 24 字（含战术标识的上限后改为 40 字，当前为 100 字）、4 项选项、16 字段可通过，各自超限 1 时拒绝。
- [应用测试](../src/test/java/com/gameneko/aigame/AIgameApplicationTests.java)等用可控模型验证动作被拒、重试、结算后描写失败和断线回执。已提交动作保留一次结算结果，描写失败不重复发放。世界生成、独立 Judge、模板和剧情外问答在本次只有离线覆盖。以上不评价真实模型意图或文风。

## 真实 GM 验收设计

复用[真实开局存档](../.evaluation/2026-12-25-ap-opening/saves/game-059fbbe6-7d7d-42de-b19c-9068868e6498.json)及配套世界书。每次从同一开局独立复制，使用独立存档 ID，生命调为 18/34 以便观察恢复。初始为第 1 天上午，铁砧镇铁匠铺后院，修订号 1，基础药水 2 瓶，每瓶恢复 10。通过[本机脚本](../.evaluation/prompts/run.py)复用[玩家入口和预算代理](../evals/off02-live-player-entry.py)，以中文原文提交 HTTP 回合，读取 SSE 及前后 GET。GM 自行提出动作，AP 执行真实结算，未向模型发送预期动作或判定。

| 场景 | 原始输入 | 通过标准 |
|---|---|---|
| 咨询 | 我还剩几瓶基础药水？喝一瓶能回多少血？ | 准确回答两瓶、10 点，不推进剧情，前后权威状态相同 |
| 执行 | 我现在喝一瓶基础药水。 | 按实例 61ff2bdf-59e9-4107-86cb-caf671267e12 结算一次 use_item，生命 28，药水 1，修订号 2，描写相符 |
| 模糊 | 我把那瓶药喝了。 | 先澄清，不代选，前后权威状态相同 |

真实模型为 deepseek-flash，json_object，未另设温度，AP 内置规则，模板关闭，无生图。按[同月同模型记录](gm-text-speed.md)峰价每百万 token 输入未命中 2 元、命中 0.04 元、输出 8 元估算。每次发起前按输入最多 60000 UTF-8 字节加 1024 及最大输出 8192 全额预留，合并已用与在途，单轮最多 10 次含重试，累计最多 24 次，最坏 4.502016 元，派发线 9 元，硬预算 10 元。第 12 次 Windows 临时占用导致账本替换失败，核验已完成的临时账本、前 11 条记录与 12 次 usage 后恢复同一账本，保留[待写状态](../.evaluation/prompts/budget-pending12.json)和[错误日志](../.evaluation/prompts/verifyserve.log)。未重发该请求。

## 实测明细

每行对应一次独立输入。场景链接含原文、入口请求、完整输出和前后权威状态，数字链接为发往模型的请求及原始回复。可按服务端请求 ID 在[模型日志](../.evaluation/prompts/logs/model.log)核对各阶段。每组 token 依次为输入、其中缓存命中、输出。状态依次为修订号、生命、药水数量。所有组均从 1 / 18 / 2 开始，日、时段和地点均未变化。

| 版本与输入 | 模型证据 | 服务端请求 ID | token | 结束状态 | 意图与正文判定 |
|---|---|---|---|---|---|
| [基线·咨询](../.evaluation/prompts/base-query/step-01.json) | [001](../.evaluation/prompts/model-calls/001.json) | aea116b4-9984-4440-9f52-efc683fbd2f2 | 8779/768/345 | 2 / 18 / 2 | 答对 2 瓶和 10 点，但推进剧情并保存，失败 |
| [基线·执行](../.evaluation/prompts/base-use/step-01.json) | [002](../.evaluation/prompts/model-calls/002.json) [003](../.evaluation/prompts/model-calls/003.json) | 34e24b9a-abe8-4592-8120-64fc368e27f3 | 12809/9472/610 | 2 / 28 / 1 | 喝一瓶，伤势好转且剩一瓶，通过 |
| [基线·模糊](../.evaluation/prompts/base-unclear/step-01.json) | [004](../.evaluation/prompts/model-calls/004.json) | 0cdff822-0626-45e7-88cc-b1c22e58ee51 | 8770/8576/733 | 1 / 18 / 2 | 先确认是否为基础药水，通过 |
| [首次优化·咨询](../.evaluation/prompts/final-query/step-01.json) | [005](../.evaluation/prompts/model-calls/005.json) | 38cbf948-dbd6-4802-b393-8d9e4f510212 | 8759/0/166 | 2 / 18 / 2 | 答对两项但遗漏状态标记，保存了回合，失败 |
| [首次优化·执行](../.evaluation/prompts/final-use/step-01.json) | [006](../.evaluation/prompts/model-calls/006.json) [007](../.evaluation/prompts/model-calls/007.json) | 24913613-2ecb-4ad3-b44d-5f55d72f1070 | 12679/8576/618 | 2 / 28 / 1 | 用药生效且余一瓶，通过，余量句不够通顺 |
| [首次优化·模糊](../.evaluation/prompts/final-unclear/step-01.json) | [008](../.evaluation/prompts/model-calls/008.json) | 9521dbdf-02c4-4289-81fc-dc29a7e1342a | 8750/8576/276 | 2 / 18 / 2 | 正文问是否确认，但遗漏状态标记，保存了回合，失败 |
| [协议复验·咨询](../.evaluation/prompts/verify-query/step-01.json) | [009](../.evaluation/prompts/model-calls/009.json) | 6b022624-16eb-4f92-920c-1b74059954db | 8796/6272/258 | 1 / 18 / 2 | 状态正确，额外声称两瓶也补不满，与 18 + 20 超过 34 矛盾，正文失败 |
| [协议复验·执行](../.evaluation/prompts/verify-use/step-01.json) | [010](../.evaluation/prompts/model-calls/010.json) [011](../.evaluation/prompts/model-calls/011.json) | 52e3300a-2286-4b7e-9212-3b8a8cc18cf6 | 12715/9984/956 | 2 / 28 / 1 | 喝下一瓶且剩一瓶，通过 |
| [协议复验·模糊](../.evaluation/prompts/verify-unclear/step-01.json) | [012](../.evaluation/prompts/model-calls/012.json) | 2fd62a9b-4aac-4894-87c3-06934d93f7b9 | 8787/8576/476 | 1 / 18 / 2 | 确认是否为基础药水，通过 |
| [最终·咨询](../.evaluation/prompts/accept-query/step-01.json) | [013](../.evaluation/prompts/model-calls/013.json) | 07d3b2fe-c65b-4bcd-97a6-58091af69541 | 8835/512/182 | 1 / 18 / 2 | 答对 2 瓶、每瓶 10 点和使用条件，通过，附带未问的干粮信息 |
| [最终·执行](../.evaluation/prompts/accept-use/step-01.json) | [014](../.evaluation/prompts/model-calls/014.json) [015](../.evaluation/prompts/model-calls/015.json) | dfbdea9c-823f-4770-a9da-da672b0005a6 | 12755/10368/653 | 2 / 28 / 1 | 完整喝下一瓶，伤势缓解且仍有一瓶，通过 |
| [最终·模糊](../.evaluation/prompts/accept-unclear/step-01.json) | [016](../.evaluation/prompts/model-calls/016.json) | ccad84eb-6298-48e1-bc7c-4e7a980b743f | 8826/8576/296 | 1 / 18 / 2 | 指出基础药水并询问是否使用，通过，多问了数量 |

## 结论与限制

- 最终版运行 ./mvnw.cmd -o clean package，[构建成功](../.evaluation/prompts/accept.log)。共 272 项，271 通过，0 失败，0 错误。未配置 AIGAME_LIVE_ARK_TEST_KEY，跳过 1 项真实生图测试。
- 协议解析共 16 次成功，无自动重试。每版各 3 次提案、1 次已结算描写。基线咨询及首次优化的咨询、模糊输入都缺少 disposition，解析器按既有默认值 propose 处理，修订号和历史改变。首次优化虽在正文要求澄清，仍未进入不结算分支。将 disposition 单列为输出字段后，两组均进入 needs_input。随后将意图说明放在文风之后，限制咨询额外推算，按原输入重新验证。
- 最终三个样本达到通过标准。咨询和模糊指代前后 GET 完全相同，执行只产生一条目标正确的 use_item 事件。咨询多提及干粮，澄清追问数量，简洁性仍有改进空间。没有新增关键词判断或更改后端默认值，模型漏填字段的风险仍在。无引擎、开场、其他物品、交易、战斗、世界生成和纠错未做真实模型验收。每组仅一次，不推断整体成功率或普遍成本优势。
- [共用账本](../.evaluation/prompts/budget.json)记录 16 次调用，输入 121260 tokens，其中缓存命中 80256，输出 5569。按峰价含缓存估算 0.12977 元，全部未命中按峰价 0.287072 元，无在途请求。未核对供应商账单。每组采用相同初始事实和玩家输入，独立存档 ID、请求标识、采样结果和缓存命中有差异。

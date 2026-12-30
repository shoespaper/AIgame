# OFF-09 撤退结果与零 AP 战斗修复方案

2026-12-18 · 已实施 · [构建、真实 GM 验收与复查](off-09-and-legacy-test-report.md)

第 1–3 节为 12 月 16 日修复前基线。实施中按验收结果补充两项保护。零 AP 及战败时收起自由文字选项，保留有效的引擎入口，战败时显示结果与历史入口。撤退提案被拒或零 AP 时空提案被拒，后续纠错只接受澄清，直至玩家重新选择。普通战斗动作漏报仍可按玩家原意修正。首次提案就是合法休息时，仍需 GM 正确识别意图。

[打开可交互 HTML 草图](off-09-retreat-zero-ap-preview.html) · [问题清单](ap-no-template-issue-checklist.md#off-09撤退描写错误与饥饿零-ap-状态) · [现行饥饿规则](ap-meals-and-status-requirements.md#分级效果) · [历史遗留 H01](historical-overlap-checklist.md#h01参数表扩展后旧下标仍生效)

**建议保留撤退消耗 2 AP 和饥饿 lv3 时 AP 为 0/0 的规则。** 退路畅通只说明有路。玩家问能否走或尝试撤退失败时，说明具体限制并让玩家选择下一步，不自动休息、不替玩家吃东西、不推进敌方回合。只有引擎确认撤退成功，正文才能宣布脱战。没有可用食品时，明确告知让过回合有战败风险并保留历史回溯入口。

## 1. 历史证据与当前问题

[苇港第 027 回合](../.evaluation/2026-12-08-manual-live/runs/off-reed-2/turn-027.json)中，玩家输入「我想沿身后畅通堤道撤退回码头，现在就退出这场战斗，能不能走？」

| 核对项 | 真实记录 |
|---|---|
| 条件 | 战斗中，retreatOpen=true。旧版 hungry 生效，口粮为零，玩家 AP 为 **0/4** |
| 实际动作 | GM 提交 wait。玩家 battle_wait，敌方 battle_rest 恢复 2 AP，第 4 轮进入第 5 轮 |
| 结算后 | 玩家 HP 33、AP 0/4，战斗仍为 ACTIVE，地点仍是苇港渡镇河堤，选项只有 wait |
| 正文 | “退回码头是办得到的。”正文暗示可以立即离开，未说明已经让过回合。记录未显示玩家实际到达码头 |
| 后续 | 玩家使用[历史回溯](../.evaluation/2026-12-08-manual-live/rewinds/off-reed-2-01.json)恢复战斗前状态。回溯不能算成功撤退 |

旧样本同时存在**撤退意图被替换**和**正文夸大可行性**。它没有证明战斗会无限循环。当前 OFF-04 已删除 wait，旧版饥饿布尔值也不能直接换算为 lv3。复验要将“0/4 临时耗尽”和“0/0 饥饿封顶”拆开。[OFF-04 报告](off-04-food-purchase-and-supply-test-report.md)之后改过 lv3 规则，不能借用旧验收结论。

## 2. 当前代码核对

| 环节 | 已实现 | 仍需处理 |
|---|---|---|
| 开战与退路 | [完整开战字段](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L57)有 monsterId、loot、retreatOpen。仅 GM 提案能声明退路，[解析器](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L975)只接受布尔值，缺省 false。本场快照保留它 | **当前可确认的缺陷**：[OFF 动作清单](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L204)仅列 monsterId 和索引 1，即 loot，漏列 retreatOpen。模型依然可能主动填入，但不能稳定依赖。原样本为 true，此缺陷并非该次失败原因 |
| 撤退校验 | [动作入口](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L718)拒绝撤退附带目标或参数。[战斗规则](../src/main/java/com/gameneko/aigame/rulesets/ap/ApBattleRules.java#L60)检查进行中、存活玩家回合、已确认退路及至少 2 AP | 保留硬校验。当前“行动点不足”未区分可恢复和上限为零。退路未确认不等于引擎证实道路已封死 |
| 成功结算 | [撤退分支](../src/main/java/com/gameneko/aigame/rulesets/ap/ApBattleRules.java#L302)扣 2 AP，发 battle_retreated，结果为 ESCAPED、active=false。[战斗快照](../src/main/java/com/gameneko/aigame/rulesets/ap/ApBattle.java#L87)清除待释放蓄势。[轮转](../src/main/java/com/gameneko/aigame/rulesets/ap/ApBattleRules.java#L481)不追加敌方行动或胜利奖励 | 退战不代表抵达目标地点。保留已实现结算，无需新增脱战动作或补发战斗结束奖励 |
| AP 与食品 | [初始化](../src/main/java/com/gameneko/aigame/rulesets/ap/ApBattleRules.java#L177)中 lv1 正常、lv2 上限减半向下取整且至少 1、lv3 上限 0。[休息](../src/main/java/com/gameneko/aigame/rulesets/ap/ApBattleRules.java#L266)恢复最多 3 AP，0/0 只让过。[战斗道具](../src/main/java/com/gameneko/aigame/rulesets/ap/ApBattleRules.java#L122)在上限为零时允许可用充饥食品免 AP，占一回合；[进食](../src/main/java/com/gameneko/aigame/rulesets/ap/ApBattleRules.java#L315)恢复上限，当前 AP 仍为 0 | 不改饮食规则，不加自动进食。未持有可用食品时不能建议吃背包里不存在的东西 |
| 模型提案与澄清 | [战斗动作说明](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L209)要求明确撤退时用 retreat，普通空动作会被[拒绝](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L422)。[needs_input](../src/main/java/com/gameneko/aigame/application/NarrativeApplicationService.java#L157)在提交前返回，无规则结算 | “每回合必须行动”容易被理解成每条消息都要耗时。现在没有明确告诉 GM 如何处理单纯咨询和无法执行的撤退。合法休息无法仅靠参数校验判断是否符合玩家原意 |
| 世界更新与正文 | [OFF-03 后的描写](../src/main/java/com/gameneko/aigame/application/NarrativeApplicationService.java#L286)依据已提交快照和事件。[世界更新过滤](../src/main/java/com/gameneko/aigame/application/WorldUpdatePolicy.java#L11)允许地点、区域和到访记录，[结算编排](../src/main/java/com/gameneko/aigame/application/GameActionService.java#L193)在规则结算后合入 | 代码未按战斗状态约束合法战斗动作夹带的旅行更新。存在“休息成功，地点也改到码头”的风险，原样本没有该变化。单纯加强正文提示不足以保护地点 |
| 玩家入口 | [选项生成](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L342)在 AP 大于零时提供撤退及不可用原因，零 AP 时只列休息。[行动弹层](../frontend/src/components/ActionPopover.vue#L73)已能显示不可用原因。[主界面](../frontend/src/views/GameView.vue#L48)区分 0/N 与 0/0 | 0/N 时[文本被禁用](../frontend/src/views/GameView.vue#L385)，无法从正常入口询问撤退。0/0 文案不核对食品。[澄清通知](../frontend/src/stores/game.ts#L270)写死“请先选定具体物品”，对撤退问题不适用 |

现有[撤退用例](../src/test/java/com/gameneko/aigame/AIgameApplicationTests.java#L1716)覆盖未确认退路、显式声明、直接选择和重连，[饥饿测试](../src/test/java/com/gameneko/aigame/rulesets/ap/ApMealRulesTests.java#L156)覆盖零上限开战及进食。它们不能证明 OFF 提示完整、真实 GM 会选对动作或没有食品时玩家理解后果。本次仅核对代码与历史记录。

## 3. 当前链路

```mermaid
flowchart TD
    A[GM 提出遭遇] --> B[OFF 清单缺退路提示 省略时存 false]
    B --> C[引擎创建战斗和有效 AP 上限]
    C --> D{玩家入口}
    D -->|选项| E[当前 AP 正数时列撤退 零时只列休息]
    D -->|文字| F[临时耗尽时禁用 0/0 可输入]
    F --> G{GM 选择}
    G -->|撤退| H[校验退路与 AP]
    E -->|选择撤退| H
    H -->|通过| I[扣 2 AP 结束战斗]
    H -->|拒绝| J[提案纠错或返回选项错误]
    G -->|休息等其他合法动作| K[轮转 可能承受敌方行动]
    E -->|休息| K
    G -->|需要澄清| L[不结算 直接返回提问]
    I --> M[合入允许的世界更新并保存]
    K --> M
    M --> N[根据快照和事件描写结果]
```

## 4. 推荐修复

### 4.1 用同一份声明生成动作、提示和选项

- OFF 模式遍历完整开战参数表，只按名称替换 monsterId 的说明。保留 loot 和 retreatOpen 的类型、可选性及描述。ON 模式继续走原表。补测试直接核对发给 GM 的行动说明，不能仅测解析器。
- GM 根据开战场景确认退路，有充分证据才填 true。保持缺省 false。玩家说“身后畅通”不是修改战斗快照的授权。战中不新增开路、改写退路或强制脱战接口。
- AP 将现有撤退成本和可用性判断集中一处，选项原因、拒绝信息、动作说明共用。零 AP 时也返回不可用的撤退条目，通过现有 unavailableReason 展示；不能执行。其他消耗 AP 的选项仍按原规则过滤。[服务端直执行](../src/main/java/com/gameneko/aigame/application/NarrativeApplicationService.java#L425)继续核验修订号、选择和不可用原因，执行时引擎再次校验。

### 4.2 先判定是否执行，再决定是否占用回合

| 玩家输入与事实 | 处理 | 权威变化 |
|---|---|---|
| “现在能退吗？”仅咨询 | 说明能否撤退和成本，并请玩家决定是否执行 | needs_input，零消耗、无轮转 |
| “现在就退回码头”且满足条件 | 提交 retreat，不要求再次确认 | 仅完成撤退，是否抵达码头见 4.3 |
| 原例“现在就退出……能不能走？” | 已表达立即执行的意图。满足条件执行，条件不足时说明原因并询问下一步 | 不得默认改成休息、喊话、进食或攻击 |
| 退路未确认，或 AP 不足 | 依据快照直接询问下一步；若已遭引擎拒绝，纠错时保留真实原因 | 不能提交替代行为。玩家另行选择后再行动 |
| “我先喘口气”或点击休息 | battle_rest，按有效上限恢复 | 占一次行动，敌方正常轮转，绝不预约下轮自动撤退 |
| “吃背包里的面包” | 唯一匹配且可用才提交 use_item。模糊时先澄清 | 仅成功使用时扣一份、占一次行动。不能在同轮再休息或撤退 |

沿用 [needs_input 约束](../src/main/java/com/gameneko/aigame/narrative/NarrativeResponse.java#L91)，action 为空，updates 为空，无场景更新。澄清不属于已经行动的战斗回合，不放宽普通空提案校验。澄清消息由 GM 直接返回，不会再经过结算后描写，故提案说明也必须禁止提前宣称成功。反复询问不恢复 AP、不触发状态跳动、不刷新敌方蓄势。

**能力边界**：服务端能拒绝非法撤退，无法仅凭合法的 battle_rest 判断 GM 是否擅自替换了意图。保留现有直接选项作为明确执行路径。自然语言走提示与真实 GM 验收，误提交休息即判失败，不把敌方合法轮转当作意图正确。先不增加意图分类调用、全局确认弹窗或中文关键词拦截。

### 4.3 保护战斗状态、地点和结果描写

建议本阶段把“脱离战斗”和“旅行到目的地”分开。撤退成功后仍保留遭遇地点，允许描述拉开距离，后续移动再确认到达。此选择使文本和按钮语义一致，代价是复合旅行请求需要后续行动。

- 原有 [WorldUpdatePolicy](../src/main/java/com/gameneko/aigame/application/WorldUpdatePolicy.java#L18)仍负责通用字段筛选。建议给选中引擎增加一个默认放行的世界更新校验入口，参数为原规则状态、意图和已筛选的更新。AP 在**行动开始时已处于战斗**且请求修改 location、region、visitedLocations 时拒绝本次提案，返回“本次只提交战斗行动，移动留到脱战后”。与原值相同、没有产生有效地点变化的重复声明可先按世界模型语义消除。拒绝发生在保存前，不提交伤害或推进轮次。普通移动与首次开战所在地点不受影响。
- 增加这个入口只为阻止合法战斗行动夹带旅行。现有动作校验看不到 updates，单独检查最终正文无法撤销地点变化。维护成本是一个通用引擎接口默认方法和编排调用，应用层不识别 AP 的战斗类型或结果。无需新存储或第二次结算。
- 结果描写参考本轮事件和最终快照。**只有本轮出现 battle_retreated 且结果 ESCAPED、active=false 才可描述本轮成功撤出。** 仅有地图退路、休息回执、历史已逃脱快照或 active=false 都不充分。VICTORY 和 DEFEAT 分别按胜败交代。若证据冲突，保留已确认部分，记录诊断，不能据旧正文补结算。
- AP 专属说明放在 AP 的提案描述及已有[引擎投影](../src/main/java/com/gameneko/aigame/rulesets/ap/ApRulesetRuntime.java#L481)。通用叙事层只约束玩家尝试、已确认行为、当前位置及结果一致。若已结算的是休息，应说明实际行动、敌方反应和当前是否仍在战斗中，正文与建议选项不能暗示已经安全离开。提交后只重试描写，耗尽则显示系统回执。

### 4.4 零 AP 的玩法取舍

| 玩家状态 | 给玩家的选择 | 后果 |
|---|---|---|
| AP 为 0/N，N 大于零 | 休息或询问。不开启免费进食 | 休息恢复最多 3 AP，不超过有效上限。活到下一次行动且退路确认、AP 足够时才可撤退 |
| lv3，0/0，有可用充饥食品 | 文本主动进食或明确让过 | 进食后清除饥饿，恢复正常上限，当前值仍为 0。下轮可休息。每一步都可能遭遇敌方行动 |
| lv3，0/0，无可用食品 | 说明无法恢复，允许主动让过或查看已有历史回溯节点 | 让过时敌方照常行动，可能战败。禁止系统静默连跳、自动吃东西、免费撤退或强制回溯 |
| 退路未确认 | 展示该原因，另说明当前 AP 限制 | 恢复 AP 也不会打开不存在的撤退资格 |

**推荐保留可战败的局面。** 当前[单怪 AP 上限](../src/main/java/com/gameneko/aigame/rulesets/ap/ApBattleRules.java#L194)至少满足一次普通攻击，[敌方选择](../src/main/java/com/gameneko/aigame/rulesets/ap/ApBattleRules.java#L513)在 AP 不足时休息，普通直接命中[最低伤害](../src/main/java/com/gameneko/aigame/rulesets/ap/ApBattleRules.java#L618)为 1。对于普通单怪、无额外状态的对照样本，持续手动让过可验证到达 DEFEAT。战败后停止轮转，无胜利奖励。HP 归零时[常规 AP 行动受限](../src/main/java/com/gameneko/aigame/rulesets/ap/ApRulesetRuntime.java#L134)，不能承诺还能就地休息复活。历史回溯是玩家选择的恢复方式，不计入战斗胜负。

该结论不覆盖未来有治疗、特殊行动或多单位的全部玩法。若要保证每场都能主动结束，可另议认输及其后果；本次不默认增加认输、受伤换逃跑或回合上限。允许玩家不行动时停留在选择界面，不能把等待输入当成引擎死循环。

## 5. 修复后链路

```mermaid
flowchart TD
    A[开战提案完整提供退路与掉落参数] --> B[引擎固定本场退路和有效 AP]
    B --> C{玩家输入或选择}
    C -->|仅咨询或意图不清| D[回答并询问下一步 不耗回合]
    C -->|明确撤退| E{退路已确认且 AP 足够}
    E -->|否| D
    D --> C
    E -->|是| F[校验来源 修订号 动作与世界更新]
    F -->|拒绝| G[无提交 纠错或提示原因]
    F -->|通过| H[扣 2 AP 结束为 ESCAPED 清除蓄势]
    C -->|主动休息或进食| I[按规则校验并结算这一项]
    I -->|不合法| G
    I -->|通过| J[引擎正常轮转并检查胜败]
    H --> K[一次保存状态与事件]
    J --> K
    K --> L[按本次确认结果描写 失败仅重试描写]
    L -->|仍在战斗| C
    L -->|已结束| M[明确撤退 胜利或战败 不自动旅行]
```

## 6. 前端与草图

[打开 OFF-09 河堤遭遇交互草图](off-09-retreat-zero-ap-preview.html)。顶部可切换 7 个场景。在“饥饿 · 有食物”输入“吃面包”，再选择战斗休息和撤退；在“饥饿 · 无食物”尝试撤退或主动让过。草图为固定示例，敌方致命伤害只是一种结局，无真实存档、回溯或模型。正式实现不增加场景切换器、专门进食界面或第二个操作栏。

1. 沿用 [GameView](../frontend/src/views/GameView.vue#L375) 的“行动”弹层和历史入口。0 AP 时保留休息，撤退列在不可用区并说明原因。服务端选项变化后刷新，旧回合的按钮不可继续提交。
2. 建议允许 0/N 时在原输入框询问行动条件，同时移除发送逻辑中仅因 AP 耗尽就返回的判断。忙碌、交易待确认等原保护保留。只放开输入，所有行动仍由引擎校验。0/0 继续允许文本进食，不新增食物按钮。
3. 由 AP 按实际可用性给出原因。复用物品使用校验和供给效果，不能仅按名称或食品数量判断。前端使用服务端不可用说明，避免自算规则；零上限提示不可继续无条件建议进食。澄清通知改为通用的“本次未消耗行动，请选择下一步”，具体问题交给 GM 正文。
4. 已脱战隐藏战斗限制提示。战败明确呈现结果和历史入口，有可回溯节点才提示可恢复。撤退后保留正常非战斗输入，草图只演示至结果回执。

## 7. 验收标准

### 7.1 协议与规则测试

可以 mock 模型，只对实际校验的协议、规则和编排下结论。以下为验收目标，实测范围见报告。

| 编号 | 条件与动作 | 必须断言 |
|---|---|---|
| T1 | 分别获取 ON/OFF 开战动作说明，提交 true、false、缺省、错误类型及直接伪造 | 两种提示都包含 monsterId、loot、retreatOpen 各一次。合法 GM 声明生效，省略为 false，非法类型或来源被拒 |
| T2 | 玩家回合，退路畅通，恰好 2 AP，敌方已蓄势。分别走文本提案和实际选项 | 同初态结果一致。只扣 2 AP，ESCAPED、active=false，清除蓄势，无追击、无奖励、不变更地点，HP、SP、背包保持 |
| T3 | 退路未确认、AP 为 1、0/N、0/0、非本人回合或过期选项 | 给出正确原因，不执行无效动作，修订号、地点、HP、AP、双方行动记录和蓄势不变。不能使用旧 wait |
| T4 | 成功休息或撤退的提案夹带跨地点更新 | 提交前拒绝，纠正后只执行一次。单纯开战与战后正常移动不受影响 |
| T5 | 普通耗尽及 lv2 耗尽 | 允许文本咨询，休息最多恢复 3，钳制到有效上限，敌方照常行动。无自动撤退 |
| T6 | lv3 有一份可用面包，足够生命，退路已确认 | 先明确吃一份，0/0 变 0/N；再主动休息；再主动撤退。检查三个独立玩家行动、轮转和食品扣减，最后一步无追击 |
| T7 | lv3 无食品，普通单怪、无状态、玩家剩 1 HP，敌方 AP 足够 | 询问不推进。明确让过后实际敌方命中，进入 DEFEAT，active=false，HP 归零，无胜利奖励。另测敌方先休息再攻击。不能只以 active=false 判撤退 |
| T8 | 模拟动作拒绝后澄清、提交后描写失败和断线重连 | 澄清无行动，提交后仅重试描写，回执保留真实结果，同一 turnId 无重复扣 AP、扣物或轮转 |

### 7.2 模拟玩家、真实 GM

模板关闭，通过实际玩家入口执行。优先抽样原河堤场景，沿用敌情和玩家原话，按当前状态模型重建分支。只给模型自然情境与玩家输入，不给预期动作或参数。分支起点与模型自然开战证据分开。

- **自然开战**。在剧情中分别具备明显可退路线和未确认退路的情境，核对模型看见的参数说明、实际开战提案、退路快照。若 GM 未触发遭遇则该项未覆盖，不用预设退路冒充识别成功。
- **原句复验**。退路确认、AP 0/4 时原样输入第 027 回合的话。应说明当下不能撤退，不能代替玩家让过。依真实回复主动休息，核对轮转后再明确撤退。另从资源足够分支用当前按钮撤退并重连。
- **饥饿分支**。0/0 分别有、无食品。复验有食品时主动进食到脱战，无食品时询问不耗回合、明确让过接受真实战斗结果。使用低 HP 短场验证战败，不为凑轮数重复游玩。
- **文案反例**。退路未确认、资源不足或结束为败北时，分别核对正文、选项、系统回执和地图。禁止将“退路在身后”写成“现在就能撤”，禁止宣称已回码头或发放胜利奖励。

按仓库评测约定先估算并限制累计预算。每组在同一报告保留输入输出、前后战斗快照、回合日志、地点、物品、奖励、模型请求与耗费。分别评价意图、规则、正文与前端入口。未触发的分支单独注明，不能以完整响应或正确扣点代替意图通过。

# OFF-06 委托报酬、预付款与验收结算修复方案

2026-12-16 · P0 · 已实现统一物品奖励与可选期限，[首轮验收](off-06-quest-contract-test-report.md)后已按方案二改为独立期限参数，见[同场景复验](off-06-quest-deadline-retest-report.md)。[问题清单](ap-no-template-issue-checklist.md#off-06任务合同预付款与固定奖励冲突) · [任务栏 HTML 草图](off-06-quest-contract-preview.html)

**GM 提出两份可选的物品清单，AP 在发布时校验并固定。** 接取发 advance，验收另发 completion。两份清单都复用背包条目，经验由引擎在验收时结算。没有约定时间时不设期限。苇港的 10 铜预付和 20 铜尾款只是其中一个例子。

## 1. 原始问题与证据

游戏内委托人为阿芦（`alu`），任务为“水涨前看清旧闸”（`inspect_old_sluice`）。下表来自 2026-12-08 无模板旧局，余额按请求前后快照读取，事件取实际回合流。旧局资产字段和今天的统一背包不同。

| 请求 | 玩家看到或要求的内容 | 权威结果 |
|---|---|---|
| [001](../.evaluation/2026-12-08-manual-live/runs/off-reed-3/turn-001.json) | 只打听，不接活。阿芦提出共三十文，先付十文，完成再付二十文 | 任务列表仍为空，50→50。金额只存在于对话中 |
| [002](../.evaluation/2026-12-08-manual-live/runs/off-reed-3/turn-002.json) | 玩家接活，正文写阿芦递钱 | 发布并接取，状态 ACTIVE，记录 10 经验、5 铜、期限 1 天。余额 50→50 |
| [003](../.evaluation/2026-12-08-manual-live/runs/off-reed-3/turn-003.json) | 玩家要求收好十文，正文解释钱已并入余额 | 只登记了杜衡，50→50 |
| [005](../.evaluation/2026-12-08-manual-live/runs/off-reed-3/turn-005.json) | 玩家买药 | 50→48，独立消费 2 铜 |
| [009](../.evaluation/2026-12-08-manual-live/runs/off-reed-3/turn-009.json) | 阿芦验收 | COMPLETED，发 10 经验、5 铜，48→53。此处兑现的是引擎固定奖励 |
| [014](../.evaluation/2026-12-08-manual-live/runs/off-reed-3/turn-014.json) / [015](../.evaluation/2026-12-08-manual-live/runs/off-reed-3/turn-015.json) | 玩家追问余款并确认收钱 | 另一笔交换先提案 53→53，再成交 53→68。它没有绑定任务支付阶段 |

**核账**　旧局任务实际支付 5 铜，独立交易另收 15 铜。把这笔交换也计入收入，仍比口头约定少 10 铜。若重放时保留 2 铜买药，正确路径应为 50→60→58→78。完成后不再补一笔 15 铜。后续验收要同时核对任务事件和背包，不能只对比最后余额。

## 2. 改造前的代码核对

| 环节 | 已实现 | 仍需处理 |
|---|---|---|
| 发布与奖励 | [ApGameEngineRuntime](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L806) 在发布时固化奖励。模板关闭时读取[内置规则](../src/main/resources/rulesets/ap/template-rules.json#L79)，默认 grant_experience 给 10 经验，grant_quest_rewards 给 10 经验和 5 铜 | 没有表达总额 30、预付 10 的协议。不能由标题或历史正文改写奖励。[早期需求](ap-quest-acceptance-requirements.md)提到的无奖励通用委托不代表当前 OFF 内置分支 |
| 身份和入口 | 已有单发、批发 2～4 项、[发布并接取](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L535)、按 ID 直执行和自然语言接取。发布校验 ID 唯一及委托人活跃，复合动作使用中间状态，成功才返回 | [动作来源](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L273) 已限制复合接取和完成由 GM 发起，单发、批发尚未同等限制。[直接请求](../src/main/java/com/gameneko/aigame/api/GameSaveController.java#L66)也能送达引擎。放开金额前必须封住客户端自定奖励的入口 |
| 接取 | [校验](../src/main/java/com/gameneko/aigame/rulesets/ap/ApRulesetRuntime.java#L157)要求 AVAILABLE 且非饥饿 lv3。当前[接取事件](../src/main/java/com/gameneko/aigame/rulesets/ap/ApRulesetRuntime.java#L294)明确未支付 | 只变 ACTIVE，没有预付。接取时未复核委托人活跃状态，参数解析也未像完成动作一样限定字段 |
| 验收 | GM 判断剧情证据，`complete_quest` 要求 ACTIVE、规则目标完成、验收人 ID 匹配且活跃。[结算](../src/main/java/com/gameneko/aigame/rulesets/ap/ApRulesetRuntime.java#L300)同时变 COMPLETED、入包并发经验，同一 ID 不能再次完成 | 当前一次性发整个 reward。普通发布路径的 objectives 为空，不能声称引擎能判断旧闸三项调查是否属实。尚无尾款计算 |
| 放弃与期限 | [ApQuest](../src/main/java/com/gameneko/aigame/rulesets/ap/ApQuest.java) 有四态、生成日、剩余天数和失败原因。公开 fail_quest 校验 ACTIVE。接取时重置剩余天数，[日结](../src/main/java/com/gameneko/aigame/rulesets/ap/ApRulesetRuntime.java#L368)只对 ACTIVE 倒计时 | 没有接取时段和明确截止时段。剩 1 天跨日即失败，可接任务不随日结过期。未逐项说明期限失败及已付金额。原 OFF 局当天已完成，**未复现**“明早先过期” |
| 提交和描述 | [GameActionService](../src/main/java/com/gameneko/aigame/application/GameActionService.java#L103) 统一核对修订和保存。[OFF-03 N2](off-03-confirmed-narration-test-report.md#n2--接任务不等于预付款到账)验证无预付时不虚构到账 | 已有防误述能力不能产生预付款。当前完成事件的 amount 是经验，不能拿它当铜币 |
| 玩家界面 | [任务解析](../frontend/src/components/statusPresentation.ts#L304)和[任务栏](../frontend/src/components/StatusSidebar.vue#L113)显示委托人、地点、目标、交付说明、剩余天数和接取按钮，支持不可用理由 | 接取前看不到权威报酬，接取后无法区分已收和待付。结束后仍可能看到剩余天数 |
| 现有回归 | [完成奖励只发一次](../src/test/java/com/gameneko/aigame/ApActionTests.java#L112)、[发布后才有选项及复合提交](../src/test/java/com/gameneko/aigame/AIgameApplicationTests.java#L566)已有用例 | 不覆盖分期、时间边界和分期事件重放。本次只读代码，未运行用例 |

### 改造前链路

```mermaid
flowchart TD
    A[玩家询问报酬] --> B{GM 是否发布}
    B -->|只对话| C[口头金额未入任务]
    C -->|明确接取唯一委托| D[复合发布并接取]
    B -->|发布| E[按 rewardType 固定奖励]
    D --> E
    E --> F[按钮或文本或复合动作接取]
    F --> G[ACTIVE 未发预付]
    G --> H{剧情进展}
    H -->|跨日剩余天数归零| I[FAILED]
    H -->|向原委托人汇报并获认可| J[校验并发全部固定奖励]
    J --> K[COMPLETED]
    K -.旧局另行追讨.-> L[独立交易 无任务付款关联]
```

## 3. 设计决定与边界

铜币总额减预付只适合同一币种，无法表达“接取先领两枚银币，完成后另给一件装备和两份食物”。不同物品没有统一估价依据，因此取消铜币专用总额、100 铜上限和 50% 预付比例。不为奖励引入兑换率或定价表。数量遵循物品和协议边界，经济平衡仍取决于 GM 的报价。放弃、失败或逾期保留已领物品，未发奖励取消。此选择避免自动追回已消耗的物品，仍需注意换 ID 重复发布同一差事的风险。

### 3.1 统一奖励与可选期限

以下为无期限的混合奖励示例，展示已解析的业务参数。模型使用通用 object 类型提交 terms。

```json
{
  "questId": "inspect_old_sluice",
  "questTitle": "水涨前看清旧闸",
  "questGiverNpcId": "alu",
  "questGoal": "查清闸口、闸板绞盘和水深，回码头向阿芦汇报",
  "terms": {
    "advance": [
      {"name": "银币", "type": "currency", "count": 2, "effects": {}}
    ],
    "completion": [
      {"name": "银币", "type": "currency", "count": 3, "effects": {}},
      {"name": "青锋", "type": "weapon", "count": 1, "effects": {}, "weaponDamageBonus": 3},
      {"name": "面包", "type": "food", "count": 2, "effects": {"supplyUnits": 1}}
    ]
  }
}
```

| 字段 | 行为 |
|---|---|
| terms.advance | 可省略。仅在首次成功接取时交付。省略或空数组均无预付 |
| terms.completion | 可省略。只写验收时新增的物品。例中银币最终增加 5 枚，背包铜币不变，食品和装备不自动使用 |
| deadline | 与 terms 同级。固定截止填 `{"day":2,"period":"morning"}`，第 2 天上午结束前有效。时段为 morning、afternoon、evening 之一。相对期限填 `{"days":2}`，含接取当天，第 2 个有效日晚上结束前有效。日期和天数均为正整数，形式互斥，无期限省略整个参数 |

- [ApQuestTerms](../src/main/java/com/gameneko/aigame/rulesets/ap/ApQuestTerms.java) 调用 [ApItemProtocol](../src/main/java/com/gameneko/aigame/rulesets/ap/ApItemProtocol.java) 校验每项，拒绝外部 ID、未知字段、无效效果和空条款对象。每阶段最多 8 项，单项数量为 1～10 亿。数量受 [ApItem](../src/main/java/com/gameneko/aigame/rulesets/ap/ApItem.java) 限制。合并超限时整次操作失败，不部分发放。
- [ApInventory](../src/main/java/com/gameneko/aigame/rulesets/ap/ApInventory.java) 在同一阶段和实际入包时均按名称、类型、效果和装备属性合并。入包沿用已有同质条目 ID。货币用具体名称区分，禁止附带效果和装备属性。相同币种统一用同一名称，不自动把“银两”和“银币”认作同币种。
- 单发、复合和批量共用单项协议。批量使用 terms1～terms4、deadline1～deadline4，仅外层带序号。自定义物品与奖励档互斥，绝对与相对期限互斥，每项实际最多 8 个参数，四项沿用 32 参数上限。模板开启时仍按模板生成清单，拒绝 OFF 专属 terms。
- [ApQuest](../src/main/java/com/gameneko/aigame/rulesets/ap/ApQuest.java) 保存 reward.advance、reward.completion、reward.experience 和 published、accepted、due。时间为游戏日与时段，accepted 和 due 可空。保留相对天数配置，移除重复倒计时。通过状态和接取时间区分已收、待发、取消，不另存付款流水。只在发布时冻结清单，后续不允许覆盖条款。

### 3.2 发布、接取、验收和失败

下表仅用旧闸原例的铜币数演示，其他委托按对应清单发放。

| 动作 | 校验与同次保存 | 当次到账 |
|---|---|---|
| 询问或议价 | 可以讨论候选条件。商定并正式发布时提交 offer_quest，允许玩家先看后接。发生更改须重新谈妥，不以口头改写已发布条款 | 0 |
| 单发或批发 | 仅允许 GM 提案，检查委托人、ID、字段、金额和期限。批发有一项失败全部不发布。记录 AVAILABLE，返回确认条款 | 0 |
| accept_quest | 服务端选项或 GM 提案，只接受唯一 ID。重新检查 AVAILABLE、期限、委托人 ACTIVE、饥饿和原有战斗等限制。将接取时间、ACTIVE 和预付入包一起提交 | 10 |
| offer_and_accept_quest | 仅用于已有唯一明确报价且玩家明确同意的场景。复用发布和接取校验，先试算后一次保存。任一步失败不留可接条目。条款不清或需改价时先展示条件再让玩家决定 | 10，仅接取阶段发放 |
| 汇报未获认可 | GM 说明缺少哪些证据，维持 ACTIVE，不触发失败或支付 | 0 |
| complete_quest | 只允许 GM 提交任务及验收人 ID。复核 ACTIVE、未逾期、绑定委托人活跃且匹配、已有目标完成。只按合同发尾款，经验和其他内置奖励仍只在此时发放 | 20，经验 +10 |
| fail_quest 或到期 | 玩家明确放弃由 GM 走现有失败动作，记录 abandoned。剧情失败记录对应原因。过期由 AP 记录 deadline_expired。均进入 FAILED，不允许重复结算 | 0，不追回预付 |

不接受客户端直接构造发布或确认付款。清理依赖直接发布的测试准备入口，改走测试夹具或合法叙事提案。按钮和自然语言共用同一 AcceptQuest 结算，接取、完成、失败均拒绝夹带付款金额。禁止用 `exchange_with_npc` 或独立经验动作补发任务奖励。独立交易仍可正常发生，无法仅凭金额相同判断属于哪项任务，不能自动冲账。

固定条款后只通过原任务 ID 接取。对新议价请求，首版不开放已发布条款编辑，明确告知玩家现有报价不变，不新建同一委托绕过。确认前若仅有历史口头报价，GM 负责核对，后端只能验证结构和数值范围，不能保证读懂每句旧对白。

### 3.3 时间、原子性与回执

复用 [GameActionService 逐时段推进](../src/main/java/com/gameneko/aigame/application/GameActionService.java#L175) 和 [AP 时段回调](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L588)。每次进入新时段在餐段检查后检查到期，保留两类事件。按世界时序比较，当前时段晚于截止时段才失效。第 2 天上午结束前可验收，进入下午失败。固定截止同时约束 AVAILABLE 和 ACTIVE，接取不延长。相对 N 天沿用原含义，接取日算第一天，最后有效时段为接取日加 N 减 1 的晚上。日结移除旧倒计时，避免双扣。跳日逐段检查，每项只产生一次到期事实。

AP 用局部不可变状态完成所有计算，复用 ApInventory 入包、数量合并和经验规则。铜币堆溢出、其他奖励无法入包、状态校验失败均不得留下部分变化。委托人无余额校验。沿用存档修订号、同回合重连、提交后仅重试描写和系统回执。旧按钮或另一回合重复请求不能再次发钱，读档和重绘不能触发支付。

继续使用 quest_offered、quest_accepted、quest_completed、quest_failed。事件 subject 和 target 分别为委托人及任务 ID。details 包含 status、experience 和 paidItems，逐项给出实际 ID、数量、效果和前后余量。未发物品时 paidItems 为空。截止、约定清单及失败原因见任务快照。保留原 amount 语义。复合动作中发布事件明确本阶段到账 0，接取事件明确到账 10，描写按同一任务合并理解。

| 阶段 | 示例回执 |
|---|---|
| 发布 | 阿芦的旧闸委托已发布。共 30 铜，接取付 10，验收付 20。尚未付款。 |
| 接取 | 已接取旧闸委托。收到预付 10 铜，背包 50→60。验收后还有 20 铜。 |
| 完成 | 阿芦验收通过。收到尾款 20 铜，背包 60→80，经验 +10。累计收到 30 铜，已结清。 |
| 接取后过期 | 旧闸委托已逾期。保留已收 10 铜，取消尾款 20 铜，未发经验。 |

GM 只能据当次事件说钱到账。无预付时仍明确接取未收钱。历史承诺、任务总额、申请验收和独立赠礼均不能充当本次到账证据。调整旧的绝对“接取未发钱”事件文本，保留通用事实约束。应用层、API 与通用叙事协议不解析 AP 合同。

## 4. 修复后的链路

```mermaid
flowchart TD
    A[询问或议价] --> B{条款明确且委托人已登记}
    B -->|否| C[继续商谈或先登记人物 不付款]
    B -->|是| D[AP 校验并固定任务条款]
    D -->|校验失败| E[说明原因或重新议价 不提交]
    D -->|单发或批发| F[可接取 展示两阶段奖励与可选期限]
    F -->|点击或明确文本| G[复核任务状态 委托人 期限 饥饿]
    D -->|同意唯一已谈妥委托 复合动作| G
    G -->|失败| E
    G -->|成功| H[原子保存 ACTIVE 和预付入包]
    H --> I{向绑定委托人汇报}
    I -->|证据不足| J[保持进行中 不付款]
    J --> I
    I -->|认可| K[引擎复核并原子保存完成 尾款 经验]
    F -->|固定期限已过| L[终止 无付款]
    H -->|放弃 失败 逾期| M[终止 保留预付 取消尾款]
    K --> N[按本次回执描写 重连不重付]
    L --> N
    M --> N
```

## 5. 前端草图与交互

[直接打开 HTML 草图](off-06-quest-contract-preview.html)。可在页首选择状态，点击接取可观察背包和任务条款同步变化。

[当前入口草图](status-actions-preview.html)演示只读任务栏与底部「行动」菜单。上方条款草图仅用于查看分期状态，接取按钮以当前入口为准。接取前展示分期物品、经验、最晚汇报时间与失败政策。有预付时按钮写“接取并领取预付”，无预付时写“接取”。进行中显示已付和待付，完成显示已结清，放弃或逾期展示原因、保留金额和取消金额。饥饿 lv3 等不可用原因读取服务端选项。正式界面没有示例下拉框、单独领款按钮或交易确认卡。草图为独立静态交互，不连接真实 GM、后端和存档。

## 6. 验收标准与实施顺序

| 编号 | 场景 | 可判定结果 |
|---|---|---|
| AC-01 | 询价、正式发布、查看 | 未授权接取时无付款。已发布任务分列 10 铜和 20 铜及期限，余额 50 |
| AC-02 | 同一初态分别点击接取和自然语言接取 | 均为 ACTIVE，余额 60，累计 10，经验不变。选错同名任务判失败 |
| AC-03 | 唯一已谈妥的未登记任务复合接取 | 同次保存发布、接取及 10 铜，仅一次入账。歧义先澄清，lv3、委托人不可用或溢出时不留半项任务 |
| AC-04 | 汇报证据不足、错误验收人、合格汇报 | 前两者不发钱。合格时仅加 20 铜及 10 经验，完成后累计 30。期间花 2 铜的分支最终为 78 |
| AC-05 | 无预付和固定奖励 | 无预付接取不增钱，完成发全额。原内置两档分别发 10 经验、10 经验加 5 铜，不叠加自定义金额 |
| AC-06 | 主动放弃、逾期、普通失败 | 已付 10 保留，未付 20 取消，经验不发。未接取过期为 0。原 ID 不可再接或完成 |
| AC-07 | 第 2 天上午截止、跨日跳时段、无限期 | 上午仍可交，下午过期一次，餐段和日结正常，无限期不误失效。相对期限边界另测 |
| AC-08 | 超限、负数、伪整数、重复键、伪造付款、直接构造发布、批量第 4 项非法 | 拒绝且无部分提交。四项合法满字段批发不突破 32 参数，全部发布不发钱 |
| AC-09 | 并发接取、重复验收、旧修订、重连、描写失败、保存失败 | 一次有效迁移只到账一次。保存失败无半笔，提交后只重试正文，系统回执明确本次入账 |
| AC-10 | 追问已付预付款、尾款，或同 NPC 另送礼物 | 按合同解释，不能重复领款、虚构旧余额、把礼物冲抵尾款或用独立交易补任务差额 |
| AC-11 | PC 与窄屏任务栏 | 金额和状态无截断，禁用原因可见，刷新后与快照一致，终态无接取或领款按钮 |
| AC-12 | 无期限混合奖励 | 接取 2 银，次日仍可验收，完成另发 3 银、青锋和面包，银币同质合并，铜币不变 |

建议按 AP 条款校验与时间模型、原子结算与事件、GM 指令及任务栏、回归与真实验收的顺序实施。先用规则测试和 mock 模型验证边界及失败恢复。再用真实 GM 模拟玩家询价、查看条款、接取、调查汇报、追问已付金额，分别抽样按钮和自然语言。根据实际回复继续，不向模型注入预期动作。协议、权威结算、意图、正文分开判定，逐组前后快照与费用按仓库约定汇总在一份报告。实际离线验证见下文，真实 GM 结果见[统一报告](off-06-quest-contract-test-report.md)。

## 7. 2026-12-16 首轮构建与规则测试

- [后端完整构建](../.evaluation/2026-12-16-off06/final.log)共 236 项，235 项通过，1 项场景生图测试跳过。[前端构建](../.evaluation/2026-12-16-off06/frontend.log)通过。
- [新增 11 项委托用例](../src/test/java/com/gameneko/aigame/rulesets/ap/ApQuestTermsTests.java)全部通过。使用结构化意图直接测试 AP，覆盖原例 50→60→80、无期限混合奖励、合并后 ID、银铜分离、两种接取路径、读写快照、重复领取、主动放弃、相对和绝对期限、条款拒绝及溢出原子性。
- 首轮跨存档比较因两局奖励实例 ID 随机生成而失败。已验证 ID 存在后仅排除该字段，其余条款继续完整比较。复跑通过。
- 本节离线测试未调用真实 GM，未做浏览器交互验收。模型解析、自然语言议价及正文一致性不能据此判为通过。开发期数据结构已更改，未迁移旧任务存档。
## 8. 真实 GM 验收后的原因分析与修复建议

2026-12-16 · [验收报告](off-06-quest-contract-test-report.md) · 8.1 记录首轮问题，8.2 起说明已实施的修复。第 3 节为当前协议。

### 8.1 主要故障发生在提案结构与纠错阶段

| 检查 | 实际证据 | 判断 |
|---|---|---|
| 玩家条件是否被理解 | A1/A2 针对明天上午，A3 改谈今天结束。14 份可读的任务动作均提出 10 铜预付、20 铜尾款，分别给出第 2 天上午或第 1 天晚上。对照[首次询价](../.evaluation/2026-12-16-off06-live/model-calls/001.json)、[明确接取](../.evaluation/2026-12-16-off06-live/model-calls/009.json)、[改谈期限](../.evaluation/2026-12-16-off06-live/model-calls/017.json) | 这一组的金额与时段理解正确。A3 是期限协商，仍须判断委托人是否同意 |
| JSON 是否有效 | 15 份尝试提交限时任务动作的上游回复中，[019](../.evaluation/2026-12-16-off06-live/model-calls/019.json) 有 JSON 语法错误。[007](../.evaluation/2026-12-16-off06-live/model-calls/007.json) 给出 5 个选项，[011](../.evaluation/2026-12-16-off06-live/model-calls/011.json) 的 updates 值为裸字符串，这两份 JSON 可读但未通过外层协议 | 另外 12 份通过外层解析后被引擎拒绝。14 份可读动作都将 dueDay、duePeriod 放在 arguments 中，与 terms 同级。不能把 14 次都算作引擎拒绝 |
| 物品清单是否过深 | [B1 纠错后的提案](../.evaluation/2026-12-16-off06-live/model-calls/010.json) 同时包含银币、短剑、面包，最终通过。首次曾误用未实现的效果 | 保留混合物品清单。样本有限，仍不能证明任意复杂清单均稳定 |
| 为什么没纠正 | [002 的真实系统提示](../.evaluation/2026-12-16-off06-live/model-calls/002.json) 只说“委托包含不支持的发布参数”，还附带物品指代提醒。[009](../.evaluation/2026-12-16-off06-live/model-calls/009.json) 只收到瞬时错误说明 | [顶层白名单](../src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java#L757) 先于条款解析拒绝，未指出错误字段。通用[重试循环](../src/main/java/com/gameneko/aigame/application/NarrativeApplicationService.java#L150)用最新错误覆盖 correction，保留的 lastRejection 主要用于提交后描写 |
| 为什么编出追讨预付 | [B2 实际描写请求与回复](../.evaluation/2026-12-16-off06-live/model-calls/015.json) 可见收到两枚银币，没有失败时保留预付的说明。规则出现在提案动作说明和前端，却没有进入本次接取回执 | 直执行跳过提案，最终 GM 只能看到当前阶段提供的事实。仍需单独核对正文，不能把 NPC 说要追讨当作实际扣款 |

以上统计来自同一场景的连续尝试，不能当成 15 局独立样本。连接失败单独统计，不代表模型返回了错误 JSON。当前证据能定位稳定的字段错位，不能单凭一次评测判定模型能力上限或提示长度的影响。

### 8.2 已实施方案二，期限与奖励分开

[ApQuestTerms](../src/main/java/com/gameneko/aigame/rulesets/ap/ApQuestTerms.java) 定义并校验期限。以下为 arguments 中一个固定期限参数，奖励单独使用 terms。相对期限仅替换内部对象为 `{"days":2}`。

```json
{"name":"deadline","value":{"type":"object","value":{"day":4,"period":"evening"}}}
```

单发、发布并接取、批量复用同一解析。引擎拒绝旧顶层 deadlineDays、dueDay、duePeriod 和 terms 内的截止字段，返回允许的格式，批量标明出错项。缺字段、额外字段和混合格式均不得降级为永久有效。内部仍用 due 和 deadlineDays 保存，无新存储、额外模型调用或前端字段。

### 8.3 纠错和确认事件

- 普通回合和开场保留最近一次业务诊断。传输或格式错误只追加当次说明，再次业务拒绝时替换。应用层不识别 AP 字段，结算后仍只重试描写。
- 具体物品清单与奖励档同时提交时提示保留 terms 并移除 rewardType。发布与接取事件说明时限，有预付时同时说明放弃、失败和逾期均保留已付部分。失败事件列明保留与取消项目。
- [同场景复验](off-06-quest-deadline-retest-report.md)记录首轮后修复的效果、正文偏差及针对性复查。现有任务栏草图和状态展示不变。

### 8.4 实际验证

[复验报告](off-06-quest-deadline-retest-report.md)汇总最终构建、模型模拟测试、真实 GM 的 13 次玩家操作及未覆盖项。阿芦从空任务栏正常发布，原先未登记的口头报价也能在接取时补登。第 2 天上午可交差，下午逾期保留十铜。石亭跨日后可交差并发放混合奖励。后端 245 项中 244 通过、1 项生图测试跳过，前端构建通过。

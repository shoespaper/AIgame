# AP 模板开关测试报告

执行日期为 2026 年 12 月 8 日。两种模式分别通过后端 HTTP 模拟玩家操作，各覆盖 **32/32 种公开 AP 动作**。真实 GM 另做了双模式冒烟验证。测试进程使用独立端口、内容目录、存档和模板登记文件。

本次全量测试预先指定了模型应返回的动作和参数，结果用于验证后端接受意图后的结算及保存。真实模型的三项冒烟输入包含显式的登记要求和规则提示。两部分均不足以比较模板对自然语言意图识别的帮助，也没有验证真实 GM 对全部 AP 动作的自主选择能力。

## 测试结果

| 场景 | 模板开启 | 模板关闭 |
| --- | --- | --- |
| 流式回合联调，外部 GM 使用本地协议桩 | 32/32，40 轮中 39 轮成功结算，1 轮按预期拒绝 | 32/32，40 轮中 39 轮成功结算，1 轮按预期拒绝 |
| 直接 HTTP 检查 | 2 项通过 | 2 项通过 |
| AP 和纯叙事开局 | 2 个 AP 新局、1 个纯叙事新局通过 | 2 个 AP 新局、1 个纯叙事新局通过 |
| 反向开关重启并加载原存档 | 原模板局继续使用 `template_id` | 原内置规则局继续使用 `abilityEffect` |
| 真实 DeepSeek Flash 冒烟验证 | 3/3 | 3/3 |

Maven `verify` 共 160 项，159 项通过，0 失败，0 错误。生图服务的真实联调用例因缺少 `AIGAME_LIVE_ARK_TEST_KEY` 跳过。两条链路的全量动作覆盖来自协议桩。真实模型回归范围是 NPC 登记、创建技能和拾取物品。测试客户端使用前端所用的 HTTP 接口及服务端返回的选项 ID。

## 开关和规则入口

`config/application.properties` 导入日志、持久化、模型路径和模板四个模块。当前通过编辑 `config/templates.properties` 中的 `aigame.templates.enabled=false` 并重启切换新局模式。上述测试执行时采用环境变量覆盖，现有测试脚本已改为生成独立的 `launch.properties` 配置文件。开启模式的测试新局生成了模板绑定。关闭模式的新局在没有登记文件的情况下完成了开局，模型收到的 `templateMaterials` 为空。

| 意图 | 模板开启的入参 | 模板关闭的入参 |
| --- | --- | --- |
| NPC 登记 | `npcType=merchant` | `npcType=药师` |
| 创作自愈法术 | `template_id=spell_self_heal` | `abilityEffect=self_heal` |
| 拾取疗伤道具 | `itemCategory=herbal_draught` | `itemCategory=restore_hp` |
| 发布有偿委托 | `questTemplateId=lost_caravan` | `rewardType=grant_quest_rewards` |
| 蓄势型遭遇 | `monsterId=greyback_wolf` | `monsterId=charging_attack` |
| 发放补给 | `eventId=caravan_arrival` | `eventId=grant_rations` |

## 公开动作覆盖矩阵

每项通过均收到服务端 `committed` 回执和确认事件，重载后校对修订号、AP 状态和回合 ID。下表列出各动作首次成功时的修订号变化和确认事件，完整前后状态保存在逐轮证据中。

| AP 动作 | 模板开启 | 模板关闭 |
| --- | --- | --- |
| `accept_quest` | 13 → 14 · `quest_accepted` | 13 → 14 · `quest_accepted` |
| `acquire_item` | 6 → 7 · `item_acquired` | 6 → 7 · `item_acquired` |
| `advance_day` | 1 → 2 · `period_ration`、`advance_day`、`supply_event`、`DEADLINE` | 1 → 2 · 同事件 |
| `advance_time` | 11 → 12 · `period_ration` | 11 → 12 · `period_ration` |
| `attack` | 32 → 33 · `battle_action`、`battle_settled` | 32 → 33 · 同事件 |
| `battle_rest` | 22 → 23 · `battle_rest` | 22 → 23 · `battle_rest` |
| `cancel_npc_exchange` | 3 → 4 · `npc_exchange_cancelled` | 3 → 4 · `npc_exchange_cancelled` |
| `cast_spell` | 25 → 26 · `battle_action` | 25 → 26 · `battle_action` |
| `complete_quest` | 14 → 15 · `quest_completed` | 14 → 15 · `quest_completed` |
| `confirm_npc_exchange` | 5 → 6 · `npc_exchange` | 5 → 6 · `npc_exchange` |
| `create_skill` | 19 → 20 · `learn_ability` | 19 → 20 · `learn_ability` |
| `defend` | 21 → 22 · `battle_action` | 21 → 22 · `battle_action` |
| `equip_item` | 7 → 8 · `equip_item` | 7 → 8 · `equip_item` |
| `exchange_with_npc` | 2 → 3 · `npc_exchange_proposed` | 2 → 3 · `npc_exchange_proposed` |
| `fail_quest` | 16 → 17 · `quest_failed` | 16 → 17 · `quest_failed` |
| `grant_experience` | 9 → 10 · `experience` | 9 → 10 · `experience` |
| `inspect_enemy` | 23 → 24 · `battle_inspected`、`battle_action` | 23 → 24 · 同事件 |
| `learn_ability` | 18 → 19 · `learn_ability` | 18 → 19 · `learn_ability` |
| `narrative_battle_action` | 29 → 30 · `battle_action` | 29 → 30 · `battle_action` |
| `offer_and_accept_quest` | 15 → 16 · `quest_offered`、`quest_accepted` | 15 → 16 · 同事件 |
| `offer_quest` | 12 → 13 · `quest_offered` | 12 → 13 · `quest_offered` |
| `offer_quests` | 17 → 18 · `quest_offered` | 17 → 18 · `quest_offered` |
| `register_npc` | 0 → 1 · `npc_registered` | 0 → 1 · `npc_registered` |
| `rest` | 8 → 9 · `rest` | 8 → 9 · `rest` |
| `retreat` | 30 → 31 · `battle_retreated` | 30 → 31 · `battle_retreated` |
| `start_battle` | 20 → 21 · `battle_started` | 20 → 21 · `battle_started` |
| `supply_event` | 10 → 11 · `supply_event` | 10 → 11 · `supply_event` |
| `talk_npc` | 1 → 2 · `npc_interaction` | 1 → 2 · `npc_interaction` |
| `use_item` | 28 → 29 · `battle_action`、`battle_rest` | 28 → 29 · 同事件 |
| `use_potion` | 27 → 28 · `battle_action` | 27 → 28 · `battle_action` |
| `use_skill` | 24 → 25 · `battle_action`、`battle_rest` | 24 → 25 · 同事件 |
| `wait` | 6 → 7 · `battle_wait`、`battle_action` | 6 → 7 · 同事件 |

## 权威状态和失败场景

- **NPC 与物品。** 登记后存档记录阿岑的稳定 ID、12 枚铜币及 3 件草药。交谈使用同一 NPC ID。拾取、装备、战斗中使用草药和使用药水均完成结算。
- **交易确认。** 提案和取消均保留资产。通过后端发出的确认选项成交后，玩家付出 2 枚铜币，NPC 铜币从 12 增至 14，库存从 3 件减至 2 件。普通动作接口直接确认收到 `PENDING_CONFIRMATION`，修订号和资产保持原值。既有 JUnit 回归覆盖库存变化导致确认过期。
- **重连和重复提交。** 交易收到 `committed` 后主动断开，用原回合 ID 重连并重复提交。回合历史、修订号、铜币和库存对应同一份已提交结果。任务完成及战斗胜利也分别重复提交，奖励各结算一次。
- **结算成功后描写失败。** 对 NPC 登记注入无效描写。两条链路均返回系统回执，登记和初始库存只保存一次。
- **过期修订。** 每种模式各提交一次旧修订号，收到 `REVISION_MISMATCH`，后端保留原修订及 AP 状态。
- **日期和轮转。** 定时补给到期后在日结产生 `supply_event`。行动点耗尽并处于饥饿状态时覆盖等待。战斗覆盖撤退和胜利，轮转由 AP 处理。
- **内部动作。** 通过两种规则来源的参数化测试验证任务进度、NPC 生平、NPC 状态、NPC 日结、重击、闪避、专注及敌方自动蓄势和释放。
- **反向开关重启。** 将独立存档用相反的设置重新启动，然后各创建一项「转身架挡」。两个存档继续使用原来的参数协议，学会的技能都绑定 AP 格挡规则。

## 真实 GM 回归

下表按请求 ID 对照了模型回复日志和权威回执。

| 开关 | 模型实际提交的动作 | 模型使用的参数 | 确认事件 |
| --- | --- | --- | --- |
| 开启 | `create_skill` | `template_id=skill_guard` | `learn_ability` |
| 关闭 | `create_skill` | `abilityEffect=defend` | `learn_ability` |
| 开启 | `register_npc` | `npcId=acen`、`npcType=merchant` | `npc_registered` |
| 关闭 | `register_npc` | `npcId=acen`、`npcType=herbalist` | `npc_registered` |
| 开启 | `acquire_item` | `itemCategory=herbal_draught`、`itemTier=common` | `item_acquired` |
| 关闭 | `acquire_item` | `itemCategory=restore_hp`、`itemTier=common` | `item_acquired` |

## 复现和证据

以下命令仅记录当时环境。[旧脚本已归档](../evals/archive/ap-template-modes-2026-12-08.py.txt)，使用旧协议，不适用于现版。

```powershell
.\mvnw.cmd '-Dmaven.repo.local=.m2/repository' verify
python evals/ap-template-modes.py --out target/ap-template-modes/scripted-next
python evals/ap-template-modes.py --out target/ap-template-modes/live-next --live-settings data/narrative-settings.json
```

- [开启模式逐轮参数、事件和存档变化](../.evaluation/2026-12-08-ap-template-modes/scripted-on-rounds.json)
- [关闭模式逐轮参数、事件和存档变化](../.evaluation/2026-12-08-ap-template-modes/scripted-off-rounds.json)
- [真实 GM 实际结构化意图](../.evaluation/2026-12-08-ap-template-modes/live-observed-intents.json)
- [原模板局重启证据](../.evaluation/2026-12-08-ap-template-modes/restart-from-on.json)与[原内置规则局重启证据](../.evaluation/2026-12-08-ap-template-modes/restart-from-off.json)

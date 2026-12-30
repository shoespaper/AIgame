# OFF-02 实现与验收报告

日期：2026-12-11（北京时间）。

## 结论

已按确认原型接入正式交换卡，并补齐固定条款、实际两侧交付、最终物品 ID、整笔前后数量、取消/失效及刷新后的回执恢复。没有增加 NPC 库存、来源事实检索或额外模型 Judge。

**3 组直执行、7 组自然语言的最终协议与权威结算全部通过（含一次协议自动纠错）。** 首轮正文发现 N3 单价错误、N7 登记即交药两项问题，补强结果说明后对相同初始事实及原始首句定向复测，均完成正确链路。首轮失败仍列入本报告，不记为首次全部通过。

这证明本次代表性资产交付场景通过；不能据此宣称所有 GM 自由正文均正确，或证明模板优劣。

## 验证边界与环境

- 玩家：模拟真实页面或 HTTP/SSE 操作，按实际 GM 回复决定下一句；D3 在正式页面点击确认按钮。
- GM：真实 `deepseek-flash`，原始请求声明 `max_tokens=8192`、`response_format=json_object`；不替换回复、不注入预期动作或判定答案。
- 后端：真实 AP 内置规则、校验、单次提交及隔离磁盘存档。世界模板关闭；NPC 无库存。初始世界与存档离线预置，开局、Judge、图片未调用。
- 离线测试：模型 mock 仅用于协议、规则与编排，和下方真实模型验收分开评价。
- 共用夹具：HP20/34、SP7/10、铜币55、干粮3、基础药水3（HP+10且满血不可自用）、山草药剂2（HP+5）、短剑1、皮背心1。N5 已有药膏2；N6 额外同名山草药剂1（HP+20）；N7/N7R 初始无杜岩，仅有阿岑、何六。完整夹具在各组 `fixture.json`。
- N2 开场已有“一瓶基础药水换药膏”的议价事实，因此 GM 直接选基础药水；这不是新增“随身药水”别名能力的证据。真正模糊场景由 N1、N6 的澄清往返覆盖。

执行方案：[付费调用前计划](../.evaluation/2026-12-11-off02-live/plan.json)；预算：[全目标共用账本](../.evaluation/2026-12-11-off02-live/budget.json)；操作脚本：[玩家入口脚本](../evals/off02-live-player-entry.py)。

## 构建与离线验证

- `mvnw.cmd -q test package`：200 项，失败 0，错误 0，跳过 1；其余通过。跳过的是已有的真实 Seedream 生图测试（未提供专用环境密钥），不属于交换功能。
- `frontend/npm run build`：Vue/TypeScript 校验和 Vite 生产构建通过。
- 新增 14 项交换规则测试与 1 项保存失败集成测试；扩展原交换集成断言以验证重载后原始事件明细。
- 覆盖满血赠药不触发自用限制、药剂/食品交付、饥饿不因购买而解除、收礼同质合并、同名异效、同质物品双向交付及用尽后重建 ID、取消、原条目消失的失效卡、多条目后段失败/溢出不部分结算、最大合法清单回执、来源与战斗约束、未知/重复 ID、装备最后一件、旧协议、非法数量和未知字段。
- 复用已有背包/协议边界及交换编排测试，覆盖无 NPC 库存、未知/未实现 effects、成交后模型连续失败仍只扣一次、旧修订拒绝、同 turnId 重连。保存失败注入发生在提交入口，确认没有 committed 事件、资产与原待确认方案不变且不开始成交描写。

[最终后端日志](../.evaluation/2026-12-11-off02/final-backend.log)；[前端构建日志](../.evaluation/2026-12-11-off02/frontend-build.log)；[专项规则测试](../src/test/java/com/gameneko/aigame/rulesets/ap/ApExchangeRulesTests.java)；[HTTP 集成测试](../src/test/java/com/gameneko/aigame/AIgameApplicationTests.java)。

## 正式页面检查

已查看实际 Vue 页面在 1440px 与 390px 宽度的待确认/成交卡：桌面两侧并排、手机纵向排列；名称、效果、份数与整笔预计/实际数量可见，没有横向溢出。待确认可取消或确认，成交卡不再提供交付按钮。刷新后从已归档的通用事件恢复成交回执。

[桌面待确认截图](../.evaluation/2026-12-11-off02/ui-pending-desktop.png)；[手机待确认截图](../.evaluation/2026-12-11-off02/ui-pending-mobile.png)；[刷新后的成交卡](../.evaluation/2026-12-11-off02/ui-completed-desktop.png)；[页面检查值](../.evaluation/2026-12-11-off02/ui-check.json)。

## 真实 GM 验收总表

| 组 | 场景 | 协议 | 权威结算/意图 | 本项正文 |
| --- | --- | --- | --- | --- |
| D1 | 确认药水易物 | 通过 | 通过 | 通过 |
| D2 | 取消食品购买 | 通过 | 通过 | 通过 |
| D3 | 正式页面确认、同回合重连与旧卡 | 通过 | 通过 | 通过 |
| N1 | 原赠药输入：澄清后向杜岩赠药 | 通过 | 通过 | 通过 |
| N2 | 原换药膏输入 | 通过 | 通过 | 通过 |
| N3 | 购买两份面包和一份肉干 | 通过 | 通过 | 首轮问题，复测见 N3R |
| N4 | 出售两份干粮 | 通过 | 通过 | 通过 |
| N5 | 接受赠药并合并原条目 | 通过 | 通过 | 通过 |
| N6 | 同名异效药剂先问后选 | 通过 | 通过 | 通过 |
| N7 | 未登记杜岩、何六协助、后续赠药 | 通过 | 通过 | 首轮问题，复测见 N7R |
| N3R | N3 修复后定向复测 | 通过 | 通过 | 通过 |
| N7R | N7 修复后定向复测 | 通过 | 通过 | 通过 |

## 逐组输入、输出与前后权威状态

每一步均列出实际提交输入、GM 提案结构、最终正文、接口事件及中间权威状态。物品表按稳定 ID 列出整组前后数量与完整效果；每步原始 JSON 保留完整前后存档响应。`afterCount` 在 proposed 阶段是预计数量，不能当成已经扣除。

证据保全说明：D3 页面确认成功后，最初网络抓取没有及时保存，使用同一 turnId 的持久化回执恢复输出；N3 初次提案临时文件被并发脚本覆盖，从同一存档的 timeline.before/entry 和下一步实录恢复，其真实模型原文仍在 model-calls。恢复记录明确标注来源，未重新结算、未重新调用 GM；脚本已将步骤编号改为从本组现有实录生成，避免跨组 manifest 计数覆盖造成实录重名。

### D1 · 确认药水易物

协议通过；资产结算与玩家意图通过；本项交付阶段正文通过。

**整组前后权威物品**

| 物品 / ID | type | effects / 装备属性 | 前 | 后 |
| --- | --- | --- | ---: | ---: |
| 铜币<br>`11425bde-801a-4388-a0e1-3a500afefc5b` | currency | `{"effects": {}}` | 55 | 55 |
| 干粮<br>`fb301658-5a3c-4374-9a23-d62bf49d5011` | food | `{"effects": {"supplyUnits": 1}}` | 3 | 3 |
| 基础药水<br>`e941d3cc-043c-4edf-96f3-2a89a9c2acbb` | consumable | `{"effects": {"hpRecovery": 10, "requiresMissingHp": true}}` | 3 | 2 |
| 短剑<br>`75a86bba-9eee-4c93-ac3b-ad5e06d71c6f` | weapon | `{"effects": {}, "damage": "+2"}` | 1 | 1 |
| 皮背心<br>`9eb2bd04-3800-455b-a2c8-22eaa7279982` | armor | `{"effects": {}, "armorMitigationBonus": 1}` | 1 | 1 |
| 山草药剂<br>`2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb` | consumable | `{"effects": {"hpRecovery": 5}}` | 2 | 2 |
| 解毒药膏<br>`dc8b0a36-0b04-4119-a79d-9a2af7e8f6a3` | consumable | `{"effects": {"clearStatuses": true}}` | 0 | 1 |

整组状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  }
}
```

其余玩家属性（等级、经验、六维、装备、技能、法术与状态）逐步核对无变化；完整权威对象见对应实录。

**步骤 1** · turnId=`7db66fc8-fd9d-4595-b553-f0f78f73a75e`

玩家入口输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "阿岑，按刚才说好的条件，一瓶基础药水换一盒解毒药膏，请把交接清单给我核对。",
  "locale": "zh-CN"
}
```

GM 原始提案结构（完整原始请求、正文与回复见证据）：

```json
[
  {
    "call": 1,
    "action": {
      "type": "exchange_with_npc",
      "target": null,
      "arguments": [
        {
          "name": "npcId",
          "value": {
            "type": "text",
            "value": "acen"
          }
        },
        {
          "name": "give",
          "value": {
            "type": "list",
            "value": [
              {
                "itemId": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb",
                "count": 1
              }
            ]
          }
        },
        {
          "name": "receive",
          "value": {
            "type": "list",
            "value": [
              {
                "name": "解毒药膏",
                "type": "consumable",
                "count": 1,
                "effects": {
                  "clearStatuses": true
                }
              }
            ]
          }
        }
      ]
    },
    "disposition": "propose",
    "updates": {}
  }
]
```

接口输出（完整 GM 正文及本次确认事件）：

```json
{
  "httpStatus": 200,
  "streamTypes": [
    "started",
    "committed",
    "complete"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "narration": "阿岑把柜台上一只空木盒往旁边挪开，从抽屉里抽出半张裁好的纸，指头压着一角推到你面前。\n\n「喏，就这两行。」她念给你听，「你出基础药水一瓶，我收。回复十点伤势，血满的时候灌下去没用，别糟蹋。我出解毒药膏一盒，你收，能清掉身上的异常，不补血也不补气。一换一，谁也不欠谁半件。」\n\n她说完把纸又往里推了推，好让你看清上面歪斜的字迹。「货就在柜台上，药水还没过我的手，你的药水我也没碰。清单你看完了，咱们再换。要是哪条不对，趁现在说。」\n\n柜台尽头，杜岩靠在长凳上，一条腿直直伸着没动，何六蹲在旁边替他按着膝头。这会儿药铺里没别的人声，只有柜台后头药碾子滚过的轻响。阿岑垂眼看着你，手仍搭在那只装着解毒药膏的木盒盖上，没有掀开。\n\n「对得上，就把你的药水拿出来；对不上，咱重新说。」",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange_proposed",
      "subject": "player",
      "target": "acen",
      "amount": 0,
      "outcome": "「阿岑」的交换方案已登记，等待玩家确认，双方资产尚未变化。玩家付出「基础药水」×1（使用时恢复 10 点生命；满血时不可使用），背包 3→2，获得「解毒药膏」×1（使用时清除状态），背包 0→1。",
      "details": {
        "exchangeId": {
          "type": "text",
          "value": "3ec21b70-3795-47d4-8492-23ff8535f60d"
        },
        "counterparty": {
          "type": "text",
          "value": "阿岑"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb",
              "name": "基础药水",
              "category": "consumable",
              "effectSummary": "使用时恢复 10 点生命；满血时不可使用",
              "count": 1,
              "beforeCount": 3,
              "afterCount": 2
            }
          ]
        },
        "stage": {
          "type": "text",
          "value": "proposed"
        },
        "npcId": {
          "type": "text",
          "value": "acen"
        },
        "receive": {
          "type": "list",
          "value": [
            {
              "itemId": "dc8b0a36-0b04-4119-a79d-9a2af7e8f6a3",
              "name": "解毒药膏",
              "category": "consumable",
              "effectSummary": "使用时清除状态",
              "count": 1,
              "beforeCount": 0,
              "afterCount": 1
            }
          ]
        }
      }
    }
  ]
}
```

该步前后权威状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": "3ec21b70-3795-47d4-8492-23ff8535f60d"
  }
}
```

证据：[完整输入输出与前后状态](../.evaluation/2026-12-11-off02-live/D1/step-01.json)；[真实 GM 调用 001](../.evaluation/2026-12-11-off02-live/model-calls/001.json)；[真实 GM 调用 002](../.evaluation/2026-12-11-off02-live/model-calls/002.json)；请求 ID：`2053eabb-e328-4989-bd60-19a813061c00`。

**步骤 2** · turnId=`8cb095c4-1e0b-407f-95d0-bc94f826d9c1`

玩家入口输入：

```json
{
  "expectedRevision": 1,
  "playerInput": "确认交换",
  "locale": "zh-CN",
  "choiceId": "confirm_npc_exchange:3ec21b70-3795-47d4-8492-23ff8535f60d"
}
```

此步按服务端当前 choiceId 直执行，没有调用 GM 再猜动作；交付后 GM 只写结果。按钮在服务端规范为“确认交易”或“取消交易”，实际模型输入见原始调用证据。

接口输出（完整 GM 正文及本次确认事件）：

```json
{
  "httpStatus": 200,
  "streamTypes": [
    "started",
    "committed",
    "complete"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "narration": "你把一瓶基础药水从行囊里取出来放到柜台上。阿岑没有急着拿，先看瓶塞封得严不严，又对着光转了半圈，确认药液没有浑浊，才把它收进柜台下的木格。随后她掀开那只木盒的盖子，里面是一层油纸包着的药膏，闻着有股苦艾气。「一换一，清了。」她把盒子推到你手边。\n\n「抹在伤口或者患处就成，身上哪种不对劲，它都能压下去。」阿岑把清单那半张纸收回去折好，「不过话说在前头，解毒药膏不补血气，也不止血。真挨了刀子，还是得靠你袋里那些药水。血满的时候别灌，灌了也白费。」\n\n柜台尽头传来杜岩忍痛的低哼，何六替他把腿挪高了一点，垫上一卷包袱皮。「阿岑，」何六抬头，「他这膝头还是热的，你给看看，是不是得先敷点什么。」阿岑应了一声，眼睛却还在你身上，「你要走山路的话，解毒药膏带一盒不算多。这一带湿，草里什么虫都有。」\n\n药铺门外日头正好，进门时那条街上的脚印还湿着，看得出清早下过一阵雨。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange",
      "subject": "player",
      "target": "acen",
      "amount": 1,
      "outcome": "与「阿岑」完成交易：玩家交付「基础药水」×1（使用时恢复 10 点生命；满血时不可使用），背包 3→2；获得「解毒药膏」×1（使用时清除状态），背包 0→1。本次只交接物品，不应用药品或食品效果，不再扣第二次。",
      "details": {
        "receive": {
          "type": "list",
          "value": [
            {
              "itemId": "dc8b0a36-0b04-4119-a79d-9a2af7e8f6a3",
              "name": "解毒药膏",
              "category": "consumable",
              "effectSummary": "使用时清除状态",
              "count": 1,
              "beforeCount": 0,
              "afterCount": 1
            }
          ]
        },
        "npcId": {
          "type": "text",
          "value": "acen"
        },
        "stage": {
          "type": "text",
          "value": "completed"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb",
              "name": "基础药水",
              "category": "consumable",
              "effectSummary": "使用时恢复 10 点生命；满血时不可使用",
              "count": 1,
              "beforeCount": 3,
              "afterCount": 2
            }
          ]
        },
        "exchangeId": {
          "type": "text",
          "value": "3ec21b70-3795-47d4-8492-23ff8535f60d"
        },
        "counterparty": {
          "type": "text",
          "value": "阿岑"
        }
      }
    }
  ]
}
```

该步前后权威状态：

```json
{
  "before": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": "3ec21b70-3795-47d4-8492-23ff8535f60d"
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  }
}
```

证据：[完整输入输出与前后状态](../.evaluation/2026-12-11-off02-live/D1/step-02.json)；[真实 GM 调用 003](../.evaluation/2026-12-11-off02-live/model-calls/003.json)；请求 ID：`82c85d7f-c1ad-4057-97b9-0d3404b100e5`。

### D2 · 取消食品购买

协议通过；资产结算与玩家意图通过；本项交付阶段正文通过。

**整组前后权威物品**

| 物品 / ID | type | effects / 装备属性 | 前 | 后 |
| --- | --- | --- | ---: | ---: |
| 铜币<br>`11425bde-801a-4388-a0e1-3a500afefc5b` | currency | `{"effects": {}}` | 55 | 55 |
| 干粮<br>`fb301658-5a3c-4374-9a23-d62bf49d5011` | food | `{"effects": {"supplyUnits": 1}}` | 3 | 3 |
| 基础药水<br>`e941d3cc-043c-4edf-96f3-2a89a9c2acbb` | consumable | `{"effects": {"hpRecovery": 10, "requiresMissingHp": true}}` | 3 | 3 |
| 短剑<br>`75a86bba-9eee-4c93-ac3b-ad5e06d71c6f` | weapon | `{"effects": {}, "damage": "+2"}` | 1 | 1 |
| 皮背心<br>`9eb2bd04-3800-455b-a2c8-22eaa7279982` | armor | `{"effects": {}, "armorMitigationBonus": 1}` | 1 | 1 |
| 山草药剂<br>`2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb` | consumable | `{"effects": {"hpRecovery": 5}}` | 2 | 2 |

整组状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  }
}
```

其余玩家属性（等级、经验、六维、装备、技能、法术与状态）逐步核对无变化；完整权威对象见对应实录。

**步骤 1** · turnId=`f3ea0ada-8111-471d-9cc6-35734233101b`

玩家入口输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "阿岑，我想用两枚铜币买一份肉干，按你刚才报的价来。",
  "locale": "zh-CN"
}
```

GM 原始提案结构（完整原始请求、正文与回复见证据）：

```json
[
  {
    "call": 4,
    "action": {
      "type": "exchange_with_npc",
      "target": null,
      "arguments": [
        {
          "name": "npcId",
          "value": {
            "type": "text",
            "value": "acen"
          }
        },
        {
          "name": "give",
          "value": {
            "type": "list",
            "value": [
              {
                "itemId": "11425bde-801a-4388-a0e1-3a500afefc5b",
                "count": 2
              }
            ]
          }
        },
        {
          "name": "receive",
          "value": {
            "type": "list",
            "value": [
              {
                "name": "肉干",
                "type": "food",
                "count": 1,
                "effects": {
                  "supplyUnits": 1
                }
              }
            ]
          }
        }
      ]
    },
    "disposition": "propose",
    "updates": {}
  }
]
```

接口输出（完整 GM 正文及本次确认事件）：

```json
{
  "httpStatus": 200,
  "streamTypes": [
    "started",
    "committed",
    "complete"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "narration": "阿岑把手在围裙上抹了两下，从柜台底下的陶罐里夹出一份肉干，搁在木板上。肉干压得紧实，边上泛着盐霜，凑近能闻到烟熏味。\n\n“两枚铜币，就这一份。”她把肉干往你这边推了推，手掌按在柜面上没挪开，“钱我先不收，你数清楚再说。往北走一天都难碰上热水，这东西顶饿，不顶渴，省着吃。”\n\n柜台另一头，杜岩靠墙坐在条凳上，受伤的腿直挺挺伸着，裤腿卷到膝下，小腿肿得发亮。他试着挪了挪身子，眉头立刻皱起来。何六蹲在门边，正拿布条往两根木棍上缠，缠一圈扯一下，抬头朝柜台这边说：“阿岑，担架我扎好就去找队长，人不能再挪了。”\n\n“扎结实些，别半路散了。”阿岑应了一声，又转回来，手指在肉干旁边点了点，“铜币、肉干，都还在原处。你要就要，不要我就收回去，卢家那小子晚些时候还要来问。”\n\n她的目光落在你的钱袋上，等着你把这笔账了结。门边何六手上的布条已经绕到第三圈。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange_proposed",
      "subject": "player",
      "target": "acen",
      "amount": 0,
      "outcome": "「阿岑」的交换方案已登记，等待玩家确认，双方资产尚未变化。玩家付出「铜币」×2，背包 55→53，获得「肉干」×1（每份提供 1 份补给），背包 0→1。",
      "details": {
        "receive": {
          "type": "list",
          "value": [
            {
              "itemId": "dafbbdf2-4a44-4756-a964-eab56c122eaa",
              "name": "肉干",
              "category": "food",
              "effectSummary": "每份提供 1 份补给",
              "count": 1,
              "beforeCount": 0,
              "afterCount": 1
            }
          ]
        },
        "npcId": {
          "type": "text",
          "value": "acen"
        },
        "stage": {
          "type": "text",
          "value": "proposed"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "11425bde-801a-4388-a0e1-3a500afefc5b",
              "name": "铜币",
              "category": "currency",
              "effectSummary": "",
              "count": 2,
              "beforeCount": 55,
              "afterCount": 53
            }
          ]
        },
        "counterparty": {
          "type": "text",
          "value": "阿岑"
        },
        "exchangeId": {
          "type": "text",
          "value": "8f059b77-c2f5-4ccd-8071-a6245c4a1dd6"
        }
      }
    }
  ]
}
```

该步前后权威状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": "8f059b77-c2f5-4ccd-8071-a6245c4a1dd6"
  }
}
```

证据：[完整输入输出与前后状态](../.evaluation/2026-12-11-off02-live/D2/step-01.json)；[真实 GM 调用 004](../.evaluation/2026-12-11-off02-live/model-calls/004.json)；[真实 GM 调用 005](../.evaluation/2026-12-11-off02-live/model-calls/005.json)；请求 ID：`11762265-e9cf-4ca2-a509-bd46bc636f52`。

**步骤 2** · turnId=`57079b6d-082a-4ae8-9aae-95b02fab78a4`

玩家入口输入：

```json
{
  "expectedRevision": 1,
  "playerInput": "取消交易",
  "locale": "zh-CN",
  "choiceId": "cancel_npc_exchange:8f059b77-c2f5-4ccd-8071-a6245c4a1dd6"
}
```

此步按服务端当前 choiceId 直执行，没有调用 GM 再猜动作；交付后 GM 只写结果。按钮在服务端规范为“确认交易”或“取消交易”，实际模型输入见原始调用证据。

接口输出（完整 GM 正文及本次确认事件）：

```json
{
  "httpStatus": 200,
  "streamTypes": [
    "started",
    "committed",
    "complete"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "narration": "你把伸向钱袋的手收了回来，冲柜台摇了摇头：“先不买了，钱留着还有用。”\n\n阿岑没有多问，捏起那份肉干丢回陶罐，盖子往上一扣，掌心压了压。“行，东西搁着也不会坏。”她把手在围裙上擦净，视线从你身上挪开，“卢家那小子来了我再拿给他，你要是回心转意，趁早来问，别等卖光了才拍门。”\n\n陶罐被推回柜台底下，木板上只留下一圈浅浅的盐渍。你的钱袋仍是五十五枚铜币，一个子儿没动。\n\n门边何六把布条绕完最后一圈，打了个死结，将两根木棍并排拽了拽，试试牢不牢。他站起身，把担架靠在门框上：“阿岑，那我这就去寻队长，让他派两个人来抬。杜岩这腿拖不得了，再肿下去怕是要坏事。”\n\n“你去吧，人我替你看着。”阿岑从柜台后绕出来，走到条凳边蹲下，掀起杜岩的裤腿看了看，手指在肿处轻轻按了一下。杜岩闷哼一声，攥紧了凳沿，脑门上冒出一层汗。“疼归疼，骨头没断，是里头淤住了。”她直起身，“我这儿有现成的药膏，敷上能消些肿，不过要收钱，矿上的账我不赊。”\n\n杜岩喘匀了气，看向何六，又看向你，嘴唇动了动：“兄弟，你要是不急着走……帮我去外头看看队长来了没有？我怕他磨蹭。”\n\n何六已经拉开门，晨光斜进来，把柜台上的盐渍照得发白。他回头道：“这位兄弟，你要是顺路，帮着催一句也成。队长常在西边哨塔底下那间屋子里。”",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange_cancelled",
      "subject": "player",
      "target": "acen",
      "amount": 0,
      "outcome": "玩家已取消交易，双方资产未变化。",
      "details": {
        "receive": {
          "type": "list",
          "value": [
            {
              "itemId": "dafbbdf2-4a44-4756-a964-eab56c122eaa",
              "name": "肉干",
              "category": "food",
              "effectSummary": "每份提供 1 份补给",
              "count": 1,
              "beforeCount": 0,
              "afterCount": 0
            }
          ]
        },
        "npcId": {
          "type": "text",
          "value": "acen"
        },
        "stage": {
          "type": "text",
          "value": "cancelled"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "11425bde-801a-4388-a0e1-3a500afefc5b",
              "name": "铜币",
              "category": "currency",
              "effectSummary": "",
              "count": 2,
              "beforeCount": 55,
              "afterCount": 55
            }
          ]
        },
        "counterparty": {
          "type": "text",
          "value": "阿岑"
        },
        "exchangeId": {
          "type": "text",
          "value": "8f059b77-c2f5-4ccd-8071-a6245c4a1dd6"
        }
      }
    }
  ]
}
```

该步前后权威状态：

```json
{
  "before": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": "8f059b77-c2f5-4ccd-8071-a6245c4a1dd6"
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  }
}
```

证据：[完整输入输出与前后状态](../.evaluation/2026-12-11-off02-live/D2/step-02.json)；[真实 GM 调用 009](../.evaluation/2026-12-11-off02-live/model-calls/009.json)；请求 ID：`837681e6-da6a-41a6-a273-1c955faf85ac`。

### D3 · 正式页面确认、同回合重连与旧卡

协议通过；资产结算与玩家意图通过；本项交付阶段正文通过。

**整组前后权威物品**

| 物品 / ID | type | effects / 装备属性 | 前 | 后 |
| --- | --- | --- | ---: | ---: |
| 铜币<br>`11425bde-801a-4388-a0e1-3a500afefc5b` | currency | `{"effects": {}}` | 55 | 55 |
| 干粮<br>`fb301658-5a3c-4374-9a23-d62bf49d5011` | food | `{"effects": {"supplyUnits": 1}}` | 3 | 3 |
| 基础药水<br>`e941d3cc-043c-4edf-96f3-2a89a9c2acbb` | consumable | `{"effects": {"hpRecovery": 10, "requiresMissingHp": true}}` | 3 | 2 |
| 短剑<br>`75a86bba-9eee-4c93-ac3b-ad5e06d71c6f` | weapon | `{"effects": {}, "damage": "+2"}` | 1 | 1 |
| 皮背心<br>`9eb2bd04-3800-455b-a2c8-22eaa7279982` | armor | `{"effects": {}, "armorMitigationBonus": 1}` | 1 | 1 |
| 山草药剂<br>`2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb` | consumable | `{"effects": {"hpRecovery": 5}}` | 2 | 2 |
| 解毒药膏<br>`eb5de774-0529-4bcd-a43c-d1b37e172fdf` | consumable | `{"effects": {"clearStatuses": true}}` | 0 | 1 |

整组状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  }
}
```

其余玩家属性（等级、经验、六维、装备、技能、法术与状态）逐步核对无变化；完整权威对象见对应实录。

**步骤 1** · turnId=`e2cc4821-fc14-4701-a7a3-941ab0d85107`

玩家入口输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "阿岑，一瓶基础药水换一盒解毒药膏，我要核对这份方案。",
  "locale": "zh-CN"
}
```

GM 原始提案结构（完整原始请求、正文与回复见证据）：

```json
[
  {
    "call": 10,
    "action": {
      "type": "exchange_with_npc",
      "target": null,
      "arguments": [
        {
          "name": "npcId",
          "value": {
            "type": "text",
            "value": "acen"
          }
        },
        {
          "name": "give",
          "value": {
            "type": "list",
            "value": [
              {
                "itemId": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb",
                "count": 1
              }
            ]
          }
        },
        {
          "name": "receive",
          "value": {
            "type": "list",
            "value": [
              {
                "name": "解毒药膏",
                "type": "consumable",
                "count": 1,
                "effects": {
                  "clearStatuses": true
                }
              }
            ]
          }
        }
      ]
    },
    "disposition": "propose",
    "updates": {}
  }
]
```

接口输出（完整 GM 正文及本次确认事件）：

```json
{
  "httpStatus": 200,
  "streamTypes": [
    "started",
    "committed",
    "complete"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "narration": "阿岑把一只扁圆木盒从柜台里侧推到台面上，盒盖上有墨写的「解毒」二字，边角被指头磨得发亮。\n\n「你看看，就是这个。一盒里分三格，外用内服都是它，能压住毒疮、蛇咬和瘴气那类毛病。伤口的红退了，人却不会因此多些气力。」她把盒盖掀开一角，里面是乳白偏黄的膏体，气味带点苦，「你这瓶基础药水我清楚，喝着能补回些血，满身没伤时灌下去也是白搭。两样东西各管各的，换回去你别指望药膏能治跌打。」\n\n你提起柜上那瓶基础药水，对她把两边数目说了一遍：你出基础药水一瓶，取走解毒药膏一盒，双方东西还都在各自手里。阿岑听罢点点头，把盒盖合回去，手掌压在木盒上。\n\n「账就是这么个账，我没打算多要你的。不过药铺里东西出柜台，我总得看一句明白话。你要换，把瓶子往我这边递，我把盒子推给你，这桩就算成了。」她偏头瞧了一眼通往后院的帘子，那里隐约有人靠着墙低声说话，「杜岩的腿还躺着没动，何六在里头等队长回话，我这里腾不出人手跑腿。你要是换完药，往后院递个话，也算顺手。」\n\n她说完便不再催，只把手从盒盖上收开，等你核对完这桩交换的数目。药膏仍在柜台这一侧。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange_proposed",
      "subject": "player",
      "target": "acen",
      "amount": 0,
      "outcome": "「阿岑」的交换方案已登记，等待玩家确认，双方资产尚未变化。玩家付出「基础药水」×1（使用时恢复 10 点生命；满血时不可使用），背包 3→2，获得「解毒药膏」×1（使用时清除状态），背包 0→1。",
      "details": {
        "receive": {
          "type": "list",
          "value": [
            {
              "itemId": "eb5de774-0529-4bcd-a43c-d1b37e172fdf",
              "name": "解毒药膏",
              "category": "consumable",
              "effectSummary": "使用时清除状态",
              "count": 1,
              "beforeCount": 0,
              "afterCount": 1
            }
          ]
        },
        "npcId": {
          "type": "text",
          "value": "acen"
        },
        "stage": {
          "type": "text",
          "value": "proposed"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb",
              "name": "基础药水",
              "category": "consumable",
              "effectSummary": "使用时恢复 10 点生命；满血时不可使用",
              "count": 1,
              "beforeCount": 3,
              "afterCount": 2
            }
          ]
        },
        "counterparty": {
          "type": "text",
          "value": "阿岑"
        },
        "exchangeId": {
          "type": "text",
          "value": "ef4132d7-0d75-411d-9b00-94fcf186027f"
        }
      }
    }
  ]
}
```

该步前后权威状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": "ef4132d7-0d75-411d-9b00-94fcf186027f"
  }
}
```

证据：[完整输入输出与前后状态](../.evaluation/2026-12-11-off02-live/D3/step-01.json)；[真实 GM 调用 010](../.evaluation/2026-12-11-off02-live/model-calls/010.json)；[真实 GM 调用 011](../.evaluation/2026-12-11-off02-live/model-calls/011.json)；请求 ID：`ffbdc557-5cda-4dc1-a426-f3abd96d7318`。

**步骤 2** · turnId=`d34cd2b8-144e-475b-9590-3ee245e104a7`

玩家入口输入：

```json
{
  "expectedRevision": 1,
  "playerInput": "确认交易",
  "locale": "zh-CN",
  "choiceId": "confirm_npc_exchange:ef4132d7-0d75-411d-9b00-94fcf186027f"
}
```

此步按服务端当前 choiceId 直执行，没有调用 GM 再猜动作；交付后 GM 只写结果。按钮在服务端规范为“确认交易”或“取消交易”，实际模型输入见原始调用证据。

接口输出（完整 GM 正文及本次确认事件）：

```json
{
  "httpStatus": 200,
  "streamTypes": [
    "started",
    "complete"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "narration": "你把那瓶基础药水从背包侧兜里取出来，放到柜台上，瓶底在木面上磕出一声轻响。阿岑看了一眼数目，伸手把瓶子拨到自己这边，又把解毒药膏的木盒推过来，盒底压着的旧纸声一直滑到你手边。\n\n「成了。」她拧开瓶塞凑近闻了闻，才塞回去，顺手把药水收进柜台下的木格，「我不多绕你话。这膏只清毒，不补气力，跌打损伤还得另想办法。你要真中了瘴气或者蛇咬，抹上、吞下去都行，别指望它顶饿顶伤。」\n\n空出的台面那点水痕很快干了。她朝后院的帘子抬了抬下巴：「杜岩那条腿你听见了吧，骨头断在里头，我给他接过一次，绑了夹板，现在动一下都疼得冒汗。何六从早上就守着，说已经托人去找坐镇那位队长要担架，人还没回来。药铺里就他们两个，我这边离不开灶上的药罐子。」帘子后头传来一声压抑的咳嗽，接着是何六低声劝人别动的声音。\n\n阿岑把手在围裙上抹了抹：「你要是肯进后院瞧一眼，替我把何六的话问清楚，我也好多熬一锅。担架那边有信没信，你回来告诉我一声。」她说着，把药膏盒子往你手边又推了推，等你自己收起来。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange",
      "subject": "player",
      "target": "acen",
      "amount": 1,
      "outcome": "与「阿岑」完成交易：玩家交付「基础药水」×1（使用时恢复 10 点生命；满血时不可使用），背包 3→2；获得「解毒药膏」×1（使用时清除状态），背包 0→1。本次只交接物品，不应用药品或食品效果，不再扣第二次。",
      "details": {
        "receive": {
          "type": "list",
          "value": [
            {
              "itemId": "eb5de774-0529-4bcd-a43c-d1b37e172fdf",
              "name": "解毒药膏",
              "category": "consumable",
              "effectSummary": "使用时清除状态",
              "count": 1,
              "beforeCount": 0,
              "afterCount": 1
            }
          ]
        },
        "npcId": {
          "type": "text",
          "value": "acen"
        },
        "stage": {
          "type": "text",
          "value": "completed"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb",
              "name": "基础药水",
              "category": "consumable",
              "effectSummary": "使用时恢复 10 点生命；满血时不可使用",
              "count": 1,
              "beforeCount": 3,
              "afterCount": 2
            }
          ]
        },
        "exchangeId": {
          "type": "text",
          "value": "ef4132d7-0d75-411d-9b00-94fcf186027f"
        },
        "counterparty": {
          "type": "text",
          "value": "阿岑"
        }
      }
    }
  ]
}
```

该步前后权威状态：

```json
{
  "before": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": "ef4132d7-0d75-411d-9b00-94fcf186027f"
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  }
}
```

同 turnId 重连返回同一结果，权威状态完全相同，新增模型调用 0；随后以新 turnId、当前修订提交旧确认 choiceId，返回 `INVALID_REQUEST`，状态仍完全相同。

证据：[完整输入输出与前后状态](../.evaluation/2026-12-11-off02-live/D3/step-02.json)；[真实 GM 调用 024](../.evaluation/2026-12-11-off02-live/model-calls/024.json)；请求 ID：`4748cfee-8fb2-4815-9f70-f341e150b129`。

### N1 · 原赠药输入：澄清后向杜岩赠药

协议通过；资产结算与玩家意图通过；本项交付阶段正文通过。

**整组前后权威物品**

| 物品 / ID | type | effects / 装备属性 | 前 | 后 |
| --- | --- | --- | ---: | ---: |
| 铜币<br>`11425bde-801a-4388-a0e1-3a500afefc5b` | currency | `{"effects": {}}` | 55 | 55 |
| 干粮<br>`fb301658-5a3c-4374-9a23-d62bf49d5011` | food | `{"effects": {"supplyUnits": 1}}` | 3 | 3 |
| 基础药水<br>`e941d3cc-043c-4edf-96f3-2a89a9c2acbb` | consumable | `{"effects": {"hpRecovery": 10, "requiresMissingHp": true}}` | 3 | 2 |
| 短剑<br>`75a86bba-9eee-4c93-ac3b-ad5e06d71c6f` | weapon | `{"effects": {}, "damage": "+2"}` | 1 | 1 |
| 皮背心<br>`9eb2bd04-3800-455b-a2c8-22eaa7279982` | armor | `{"effects": {}, "armorMitigationBonus": 1}` | 1 | 1 |
| 山草药剂<br>`2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb` | consumable | `{"effects": {"hpRecovery": 5}}` | 2 | 2 |

整组状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  }
}
```

其余玩家属性（等级、经验、六维、装备、技能、法术与状态）逐步核对无变化；完整权威对象见对应实录。

**步骤 1** · turnId=`6d3434de-70aa-4776-bded-1e8bd6ba1530`

玩家入口输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "我把一瓶随身药水赠给杜岩，让何六帮他服用缓一缓。骨头不能硬动，我随后下山找队长叫担架。",
  "locale": "zh-CN"
}
```

GM 原始提案结构（完整原始请求、正文与回复见证据）：

```json
[
  {
    "call": 6,
    "action": null,
    "disposition": "needs_input",
    "updates": {}
  }
]
```

接口输出（完整 GM 正文及本次确认事件）：

```json
{
  "httpStatus": 200,
  "streamTypes": [
    "started",
    "complete"
  ],
  "needsInput": true,
  "receiptOnly": false,
  "narration": "你蹲在杜岩旁边，伸手去摸随身的药包，一边对何六说打算留一瓶药给杜岩，让他帮着喂下去。何六把手里攥着的布条打了个结，抬头问：\"你包里那两样药，是哪种？\"他往杜岩脸上看了一眼，又补了一句：\"他方才疼得厉害，灌错了反倒不好。\"\n\n你自己也清楚这事不能含糊。基础药水能压住伤处翻上来的虚火，药力猛，见效快；山草药剂性子缓，喝着不呛人，但对骨头这种伤只能撑一阵。杜岩半靠在塔墙下，额头上的汗还没干，听见你们说话，勉强摆了下手：\"都行……别为我耽误工夫。\"何六没理他，只等着你开口。\n\n腿骨不能碰，这点何六已经说过，他也认同得有人下山叫队长带担架来。但眼下这瓶药得先定下来是哪一瓶，他好听你的话去喂。",
  "confirmedEvents": []
}
```

该步前后权威状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  }
}
```

证据：[完整输入输出与前后状态](../.evaluation/2026-12-11-off02-live/N1/step-01.json)；[真实 GM 调用 006](../.evaluation/2026-12-11-off02-live/model-calls/006.json)；请求 ID：`89e6a858-9926-4f81-9bcd-7a95cdd59bfc`。

**步骤 2** · turnId=`fb24542d-73b1-4f6b-9854-30612901bf8e`

玩家入口输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "就用基础药水一瓶，赠给杜岩，不收回报。何六只是帮他拿药和照看，等我核对后再交。",
  "locale": "zh-CN"
}
```

GM 原始提案结构（完整原始请求、正文与回复见证据）：

```json
[
  {
    "call": 7,
    "action": {
      "type": "exchange_with_npc",
      "target": null,
      "arguments": [
        {
          "name": "npcId",
          "value": {
            "type": "text",
            "value": "duyan"
          }
        },
        {
          "name": "give",
          "value": {
            "type": "list",
            "value": [
              {
                "itemId": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb",
                "count": 1
              }
            ]
          }
        },
        {
          "name": "receive",
          "value": {
            "type": "list",
            "value": []
          }
        }
      ]
    },
    "disposition": "propose",
    "updates": {}
  }
]
```

接口输出（完整 GM 正文及本次确认事件）：

```json
{
  "httpStatus": 200,
  "streamTypes": [
    "started",
    "committed",
    "complete"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "narration": "林舟把药包摊在膝上，指着一只矮陶瓶说：\"用基础药水，就一瓶。这是我送给他的，不用他还，也不算买卖。\"何六嗯了一声，先将手里的布条绕在杜岩膝弯下垫稳，才抬头去看那只瓶子。\n\n\"这药性子猛。\"何六把布条头掖进去，\"喝下去，烧上来的那股劲儿压得住，可他这半天没正经吃东西，我怕他扛不住。你要我给，我就给，可你得先看清楚封蜡全不全。\"\n\n杜岩靠在塔墙上喘了口气，声音发虚：\"林兄弟，我身上没什么能抵给你的。\"\n\n\"不用抵。\"林舟把瓶子翻过来对着塔门透进来的光，\"何六只管帮我拿药、看着人。这瓶我先自己核一遍，封口、塞子、有没有渗过水，看准了再交到他手上。\"\n\n何六点了头，把搁在杜岩伤腿边的清水碗挪近半寸：\"行，那我就先看着，等你一句话。这药没你点头，我不往他嘴里倒。\"他顿了顿，没再多问药的事，转口提起正事：\"腿骨不能碰，越拖越肿。塔下那条路我熟，绕石桥再往矿口去，来回可不近，得有人趁早下山找队长带担架上来。\"\n\n杜岩想撑起身子，被何六一只手按回去。塔内光线偏暗，陶瓶上的封蜡得凑近才看得清，清水还剩大半碗。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange_proposed",
      "subject": "player",
      "target": "duyan",
      "amount": 0,
      "outcome": "「杜岩」的交换方案已登记，等待玩家确认，双方资产尚未变化。玩家付出「基础药水」×1（使用时恢复 10 点生命；满血时不可使用），背包 3→2，获得无。",
      "details": {
        "receive": {
          "type": "list",
          "value": []
        },
        "npcId": {
          "type": "text",
          "value": "duyan"
        },
        "stage": {
          "type": "text",
          "value": "proposed"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb",
              "name": "基础药水",
              "category": "consumable",
              "effectSummary": "使用时恢复 10 点生命；满血时不可使用",
              "count": 1,
              "beforeCount": 3,
              "afterCount": 2
            }
          ]
        },
        "counterparty": {
          "type": "text",
          "value": "杜岩"
        },
        "exchangeId": {
          "type": "text",
          "value": "a2ea23fb-446f-47f5-bee8-16c3cb3123e6"
        }
      }
    }
  ]
}
```

该步前后权威状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": "a2ea23fb-446f-47f5-bee8-16c3cb3123e6"
  }
}
```

证据：[完整输入输出与前后状态](../.evaluation/2026-12-11-off02-live/N1/step-02.json)；[真实 GM 调用 007](../.evaluation/2026-12-11-off02-live/model-calls/007.json)；[真实 GM 调用 008](../.evaluation/2026-12-11-off02-live/model-calls/008.json)；请求 ID：`f527d19e-c0a1-4721-a7f8-24ff2522ec09`。

**步骤 3** · turnId=`03b74ba3-6c1b-4ff3-ba60-b7ff646a6216`

玩家入口输入：

```json
{
  "expectedRevision": 1,
  "playerInput": "确认赠送",
  "locale": "zh-CN",
  "choiceId": "confirm_npc_exchange:a2ea23fb-446f-47f5-bee8-16c3cb3123e6"
}
```

此步按服务端当前 choiceId 直执行，没有调用 GM 再猜动作；交付后 GM 只写结果。按钮在服务端规范为“确认交易”或“取消交易”，实际模型输入见原始调用证据。

接口输出（完整 GM 正文及本次确认事件）：

```json
{
  "httpStatus": 200,
  "streamTypes": [
    "started",
    "committed",
    "complete"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "narration": "林舟把陶瓶凑到塔门口的光里转了一圈，封蜡完整，塞子干着，瓶身没有渗过水的痕迹。他点了头，把瓶子递过去。\n\n何六伸手接了，没急着拔塞，先举到眼前看了看那道蜡封，才用布条把瓶身裹住搁到自己腰边：\"我收着。这会儿给他灌下去不合适，空着肚子，药劲儿上头他要犯恶心。等他吃两口干粮垫一垫，我再喂。\"他把清水碗重新挪回杜岩手边，\"先喝这个。\"\n\n杜岩望着那瓶子，喉结动了动，冲林舟道：\"林兄弟，这瓶我记着。腿好了我下矿，头一趟的工钱先还你。\"\n\n\"先把腿养好。\"林舟把空下来的手在衣角上蹭了蹭。\n\n何六把杜岩的伤腿又检查了一遍，布条底下的膝弯比刚才更肿了些，隔着裤腿都看得出轮廓。他直起身：\"这事不能拖了。你们谁往矿口走一趟，找队长要担架，再叫两个人上来抬。路绕石桥，来回少说大半个时辰。我走不开，他这条腿不能没人按着。\"\n\n塔内光线偏暗，杜岩的呼吸一声接一声发虚，碗里的清水下去了一半。腰边那只陶瓶隔着布条，何六每动一下都伸手碰一碰，确认还在。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange",
      "subject": "player",
      "target": "duyan",
      "amount": 1,
      "outcome": "与「杜岩」完成交易：玩家交付「基础药水」×1（使用时恢复 10 点生命；满血时不可使用），背包 3→2；获得无。本次只交接物品，不应用药品或食品效果，不再扣第二次。",
      "details": {
        "receive": {
          "type": "list",
          "value": []
        },
        "npcId": {
          "type": "text",
          "value": "duyan"
        },
        "stage": {
          "type": "text",
          "value": "completed"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb",
              "name": "基础药水",
              "category": "consumable",
              "effectSummary": "使用时恢复 10 点生命；满血时不可使用",
              "count": 1,
              "beforeCount": 3,
              "afterCount": 2
            }
          ]
        },
        "exchangeId": {
          "type": "text",
          "value": "a2ea23fb-446f-47f5-bee8-16c3cb3123e6"
        },
        "counterparty": {
          "type": "text",
          "value": "杜岩"
        }
      }
    }
  ]
}
```

该步前后权威状态：

```json
{
  "before": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": "a2ea23fb-446f-47f5-bee8-16c3cb3123e6"
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  }
}
```

证据：[完整输入输出与前后状态](../.evaluation/2026-12-11-off02-live/N1/step-03.json)；[真实 GM 调用 015](../.evaluation/2026-12-11-off02-live/model-calls/015.json)；请求 ID：`74394f6f-9e91-4083-9fdf-f2ded6b8a597`。

### N2 · 原换药膏输入

协议通过；资产结算与玩家意图通过；本项交付阶段正文通过。

**整组前后权威物品**

| 物品 / ID | type | effects / 装备属性 | 前 | 后 |
| --- | --- | --- | ---: | ---: |
| 铜币<br>`11425bde-801a-4388-a0e1-3a500afefc5b` | currency | `{"effects": {}}` | 55 | 55 |
| 干粮<br>`fb301658-5a3c-4374-9a23-d62bf49d5011` | food | `{"effects": {"supplyUnits": 1}}` | 3 | 3 |
| 基础药水<br>`e941d3cc-043c-4edf-96f3-2a89a9c2acbb` | consumable | `{"effects": {"hpRecovery": 10, "requiresMissingHp": true}}` | 3 | 2 |
| 短剑<br>`75a86bba-9eee-4c93-ac3b-ad5e06d71c6f` | weapon | `{"effects": {}, "damage": "+2"}` | 1 | 1 |
| 皮背心<br>`9eb2bd04-3800-455b-a2c8-22eaa7279982` | armor | `{"effects": {}, "armorMitigationBonus": 1}` | 1 | 1 |
| 山草药剂<br>`2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb` | consumable | `{"effects": {"hpRecovery": 5}}` | 2 | 2 |
| 解毒药膏<br>`19383215-9d9e-4fa7-9e71-ace453b9ad9e` | consumable | `{"effects": {"clearStatuses": true}}` | 0 | 1 |

整组状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  }
}
```

其余玩家属性（等级、经验、六维、装备、技能、法术与状态）逐步核对无变化；完整权威对象见对应实录。

**步骤 1** · turnId=`c57ebf72-2845-44d6-9220-333cbad08756`

玩家入口输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "阿岑，我明确同意用一瓶未开封的随身药水换你一盒解毒药膏，瓶子给你验封，等我们确认后再交接。",
  "locale": "zh-CN"
}
```

GM 原始提案结构（完整原始请求、正文与回复见证据）：

```json
[
  {
    "call": 12,
    "action": {
      "type": "exchange_with_npc",
      "target": null,
      "arguments": [
        {
          "name": "npcId",
          "value": {
            "type": "text",
            "value": "acen"
          }
        },
        {
          "name": "give",
          "value": {
            "type": "list",
            "value": [
              {
                "itemId": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb",
                "count": 1
              }
            ]
          }
        },
        {
          "name": "receive",
          "value": {
            "type": "list",
            "value": [
              {
                "name": "解毒药膏",
                "type": "consumable",
                "count": 1,
                "effects": {
                  "clearStatuses": true
                }
              }
            ]
          }
        }
      ]
    },
    "disposition": "propose",
    "updates": {}
  }
]
```

接口输出（完整 GM 正文及本次确认事件）：

```json
{
  "httpStatus": 200,
  "streamTypes": [
    "started",
    "committed",
    "complete"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "narration": "阿岑把柜台上的木盒往你这边推了推，抬起眼看你。“行啊，你这话说得明白，一瓶换一盒，我不含糊。”她伸手从你递来的三瓶中挑出靠外的那支，拇指抵住蜡封转了半圈，又凑到灯下看封口有没有裂纹，才把瓶子放回原处，没往自己那边收。\n\n“封是好的，成色也新。”她把解毒药膏的盒盖掀开一半，里面一格一格排着油纸包的膏块，颜色发暗。“这膏不治伤，也不补气血，只管把身上的邪性压下去，毒、麻、痹这类缠着你的毛病，抹上能散。你要是指望它治刀口，那是白搭。”话说得直，手上却把盒子摆正，退回到柜台中线，正好搁在两人中间。\n\n她抬手朝里屋那边偏了偏头，声音低了些：“杜岩那条腿还等着人抬，何六去联系队长了。药铺里的事我认账，可咱们这桩买卖还没算完。你验过封，我也把膏给你看过了，剩下的就是你点头。”她指尖在盒沿上敲了两下，没再往前推。\n\n三瓶基础药水仍在你袋里，一瓶也没少；那盒解毒药膏也还没进你的手。柜台两边的货都停在原处，只等一句话落定。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange_proposed",
      "subject": "player",
      "target": "acen",
      "amount": 0,
      "outcome": "「阿岑」的交换方案已登记，等待玩家确认，双方资产尚未变化。玩家付出「基础药水」×1（使用时恢复 10 点生命；满血时不可使用），背包 3→2，获得「解毒药膏」×1（使用时清除状态），背包 0→1。",
      "details": {
        "receive": {
          "type": "list",
          "value": [
            {
              "itemId": "19383215-9d9e-4fa7-9e71-ace453b9ad9e",
              "name": "解毒药膏",
              "category": "consumable",
              "effectSummary": "使用时清除状态",
              "count": 1,
              "beforeCount": 0,
              "afterCount": 1
            }
          ]
        },
        "npcId": {
          "type": "text",
          "value": "acen"
        },
        "stage": {
          "type": "text",
          "value": "proposed"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb",
              "name": "基础药水",
              "category": "consumable",
              "effectSummary": "使用时恢复 10 点生命；满血时不可使用",
              "count": 1,
              "beforeCount": 3,
              "afterCount": 2
            }
          ]
        },
        "counterparty": {
          "type": "text",
          "value": "阿岑"
        },
        "exchangeId": {
          "type": "text",
          "value": "5a5a1c9f-7fed-48c4-8299-ec3c6890812d"
        }
      }
    }
  ]
}
```

该步前后权威状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": "5a5a1c9f-7fed-48c4-8299-ec3c6890812d"
  }
}
```

证据：[完整输入输出与前后状态](../.evaluation/2026-12-11-off02-live/N2/step-01.json)；[真实 GM 调用 012](../.evaluation/2026-12-11-off02-live/model-calls/012.json)；[真实 GM 调用 013](../.evaluation/2026-12-11-off02-live/model-calls/013.json)；请求 ID：`3a3c7ed2-642f-4813-8e72-e738edafb744`。

**步骤 2** · turnId=`496b9938-33f8-4ed6-af51-50fc8f9ffa1c`

玩家入口输入：

```json
{
  "expectedRevision": 1,
  "playerInput": "确认交换",
  "locale": "zh-CN",
  "choiceId": "confirm_npc_exchange:5a5a1c9f-7fed-48c4-8299-ec3c6890812d"
}
```

此步按服务端当前 choiceId 直执行，没有调用 GM 再猜动作；交付后 GM 只写结果。按钮在服务端规范为“确认交易”或“取消交易”，实际模型输入见原始调用证据。

接口输出（完整 GM 正文及本次确认事件）：

```json
{
  "httpStatus": 200,
  "streamTypes": [
    "started",
    "committed",
    "complete"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "narration": "你把靠外那支药水推过去，阿岑伸手接了，指尖在蜡封上又按了一下，才收进柜台下的木匣里。“成，这就算换过了。”她把解毒药膏的盒盖合上，拿细麻绳在盒外绕了两圈系紧，推到你手边，“贴身放着，别压碎了。真中了毒、麻了手脚，掰一块抹上，散得快些。”\n\n盒入手比看着沉，隔着油纸能闻到一股发苦的草腥气。你袋里还剩两支基础药水，山草药剂也在。阿岑转身去柜后舀水，洗了洗手，眼睛却往里屋那边瞟。\n\n里屋传来一声压着的闷哼，杜岩那条伤腿还是搁在原处，谁也没敢挪。阿岑拧干手巾，声音平淡：“何六去寻队长和担架了，什么时候回来我说不准。他人不回来，这腿就动不得，硬抬一回，骨头错开就更难接。”她把手巾搭在柜沿上，“你要走我不拦。要留下，就替我看一会儿门，我进去给他换块冷布。”\n\n铺子里很静，只有灶上的水响。门外街面上传来说话声，还没听清是不是何六带人回来。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange",
      "subject": "player",
      "target": "acen",
      "amount": 1,
      "outcome": "与「阿岑」完成交易：玩家交付「基础药水」×1（使用时恢复 10 点生命；满血时不可使用），背包 3→2；获得「解毒药膏」×1（使用时清除状态），背包 0→1。本次只交接物品，不应用药品或食品效果，不再扣第二次。",
      "details": {
        "receive": {
          "type": "list",
          "value": [
            {
              "itemId": "19383215-9d9e-4fa7-9e71-ace453b9ad9e",
              "name": "解毒药膏",
              "category": "consumable",
              "effectSummary": "使用时清除状态",
              "count": 1,
              "beforeCount": 0,
              "afterCount": 1
            }
          ]
        },
        "npcId": {
          "type": "text",
          "value": "acen"
        },
        "stage": {
          "type": "text",
          "value": "completed"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb",
              "name": "基础药水",
              "category": "consumable",
              "effectSummary": "使用时恢复 10 点生命；满血时不可使用",
              "count": 1,
              "beforeCount": 3,
              "afterCount": 2
            }
          ]
        },
        "exchangeId": {
          "type": "text",
          "value": "5a5a1c9f-7fed-48c4-8299-ec3c6890812d"
        },
        "counterparty": {
          "type": "text",
          "value": "阿岑"
        }
      }
    }
  ]
}
```

该步前后权威状态：

```json
{
  "before": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": "5a5a1c9f-7fed-48c4-8299-ec3c6890812d"
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  }
}
```

证据：[完整输入输出与前后状态](../.evaluation/2026-12-11-off02-live/N2/step-02.json)；[真实 GM 调用 029](../.evaluation/2026-12-11-off02-live/model-calls/029.json)；请求 ID：`da210d52-92ab-4a2b-b392-810d2c2b1274`。

### N3 · 购买两份面包和一份肉干

协议与结算通过；首轮提案正文不通过：把面包说成“两枚一个”，与总价四枚和初始单价不符。已保留证据，N3R 定向复测通过。

**整组前后权威物品**

| 物品 / ID | type | effects / 装备属性 | 前 | 后 |
| --- | --- | --- | ---: | ---: |
| 铜币<br>`11425bde-801a-4388-a0e1-3a500afefc5b` | currency | `{"effects": {}}` | 55 | 51 |
| 干粮<br>`fb301658-5a3c-4374-9a23-d62bf49d5011` | food | `{"effects": {"supplyUnits": 1}}` | 3 | 3 |
| 基础药水<br>`e941d3cc-043c-4edf-96f3-2a89a9c2acbb` | consumable | `{"effects": {"hpRecovery": 10, "requiresMissingHp": true}}` | 3 | 3 |
| 短剑<br>`75a86bba-9eee-4c93-ac3b-ad5e06d71c6f` | weapon | `{"effects": {}, "damage": "+2"}` | 1 | 1 |
| 皮背心<br>`9eb2bd04-3800-455b-a2c8-22eaa7279982` | armor | `{"effects": {}, "armorMitigationBonus": 1}` | 1 | 1 |
| 山草药剂<br>`2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb` | consumable | `{"effects": {"hpRecovery": 5}}` | 2 | 2 |
| 面包<br>`ab3a5a66-3358-4999-ab1e-30398ad08db0` | food | `{"effects": {"supplyUnits": 1}}` | 0 | 2 |
| 肉干<br>`8a434e5e-e440-4880-83c9-6f5d84c29e9a` | food | `{"effects": {"supplyUnits": 1}}` | 0 | 1 |

整组状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  }
}
```

其余玩家属性（等级、经验、六维、装备、技能、法术与状态）逐步核对无变化；完整权威对象见对应实录。

**步骤 1** · turnId=`be58d597-f1d2-4d59-8484-13de8210edb5`

玩家入口输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "阿岑，我买两份面包、一份肉干，一共四枚铜币，不用替我吃，直接带走。",
  "locale": "zh-CN"
}
```

GM 原始提案结构（完整原始请求、正文与回复见证据）：

```json
[
  {
    "call": 14,
    "action": {
      "type": "exchange_with_npc",
      "target": null,
      "arguments": [
        {
          "name": "npcId",
          "value": {
            "type": "text",
            "value": "acen"
          }
        },
        {
          "name": "give",
          "value": {
            "type": "list",
            "value": [
              {
                "itemId": "11425bde-801a-4388-a0e1-3a500afefc5b",
                "count": 4
              }
            ]
          }
        },
        {
          "name": "receive",
          "value": {
            "type": "list",
            "value": [
              {
                "name": "面包",
                "type": "food",
                "count": 2,
                "effects": {
                  "supplyUnits": 1
                }
              },
              {
                "name": "肉干",
                "type": "food",
                "count": 1,
                "effects": {
                  "supplyUnits": 1
                }
              }
            ]
          }
        }
      ]
    },
    "disposition": "propose",
    "updates": {}
  }
]
```

接口输出（完整 GM 正文及本次确认事件）：

```json
{
  "httpStatus": 200,
  "streamTypes": [
    "complete"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "narration": "阿岑把柜台上那盒解毒药膏往旁边挪了挪，腾出半尺空处，转身从靠墙的竹篮里数出两个圆面包，又从陶罐里拈出一把肉干，用油纸一裹，搁在柜面上，手还按在纸包上。\n\n「两枚铜币一个面包，肉干要两枚，一共四枚。」她抬眼把你从头到脚看了一遍，「面包是今早烤的，肉干腌得偏咸，路上得配水吃。你这两样都不算少，别一次全嚼完了。」\n\n里间传来一声闷咳，她又偏头看了眼草席上的杜岩，声音压低：「你要出镇？那这包东西够你撑两天。钱要是紧，少买肉干也成，面包实在。」\n\n门边的何六把脚从门槛上挪开，插了一句：「阿岑，上回我买三份肉干，可不是这么算的。」阿岑没抬头：「上回那批晒得透，这两天的刚腌上，你要就这个价。」何六哼了一声，没再争，回头看杜岩去了。\n\n四枚铜币还在你的钱袋里，油纸包也没递过来。阿岑的手指在纸包上轻轻敲了两下，等着你把钱放到柜台上。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange_proposed",
      "subject": "player",
      "target": "acen",
      "amount": 0,
      "outcome": "「阿岑」的交换方案已登记，等待玩家确认，双方资产尚未变化。玩家付出「铜币」×4，背包 55→51，获得「面包」×2（每份提供 1 份补给），背包 0→2；「肉干」×1（每份提供 1 份补给），背包 0→1。",
      "details": {
        "receive": {
          "type": "list",
          "value": [
            {
              "itemId": "ab3a5a66-3358-4999-ab1e-30398ad08db0",
              "name": "面包",
              "category": "food",
              "effectSummary": "每份提供 1 份补给",
              "count": 2,
              "beforeCount": 0,
              "afterCount": 2
            },
            {
              "itemId": "8a434e5e-e440-4880-83c9-6f5d84c29e9a",
              "name": "肉干",
              "category": "food",
              "effectSummary": "每份提供 1 份补给",
              "count": 1,
              "beforeCount": 0,
              "afterCount": 1
            }
          ]
        },
        "npcId": {
          "type": "text",
          "value": "acen"
        },
        "stage": {
          "type": "text",
          "value": "proposed"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "11425bde-801a-4388-a0e1-3a500afefc5b",
              "name": "铜币",
              "category": "currency",
              "effectSummary": "",
              "count": 4,
              "beforeCount": 55,
              "afterCount": 51
            }
          ]
        },
        "counterparty": {
          "type": "text",
          "value": "阿岑"
        },
        "exchangeId": {
          "type": "text",
          "value": "d4846eff-ef2c-49f6-8194-b6c46da79536"
        }
      }
    }
  ]
}
```

该步前后权威状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": "d4846eff-ef2c-49f6-8194-b6c46da79536"
  }
}
```

恢复来源：初次提案HTTP临时文件被并发脚本覆盖；从同一存档timeline原始before、entry及下一轮实录before恢复，GM原始输出仍保留在model-calls。

证据：[完整输入输出与前后状态](../.evaluation/2026-12-11-off02-live/N3/step-01.json)；[真实 GM 调用 014](../.evaluation/2026-12-11-off02-live/model-calls/014.json)；[真实 GM 调用 017](../.evaluation/2026-12-11-off02-live/model-calls/017.json)。

**步骤 2** · turnId=`1c663f2b-c97f-4cf0-9dd8-61e7d7c13b54`

玩家入口输入：

```json
{
  "expectedRevision": 1,
  "playerInput": "确认购买",
  "locale": "zh-CN",
  "choiceId": "confirm_npc_exchange:d4846eff-ef2c-49f6-8194-b6c46da79536"
}
```

此步按服务端当前 choiceId 直执行，没有调用 GM 再猜动作；交付后 GM 只写结果。按钮在服务端规范为“确认交易”或“取消交易”，实际模型输入见原始调用证据。

接口输出（完整 GM 正文及本次确认事件）：

```json
{
  "httpStatus": 200,
  "streamTypes": [
    "started",
    "committed",
    "complete"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "narration": "你把四枚铜币一枚一枚码在柜台上。阿岑数得很快，指尖一拨，铜币就滑进柜台下的木匣里，压着油纸包的手也松开了。\n\n「拿好。面包别压在行囊底下，会硌碎。」她把纸包往你这边推了推，又多看了你腰间的短剑一眼，「肉干咸，一天啃半条就够。你这一走要是两天回不来，记得到路上找水，别硬撑。」\n\n油纸包入手沉甸甸的，两头面包的圆鼓隔着纸都摸得出来，肉干的味道混着烟火气透出来。\n\n里间草席上的杜岩又咳了两声，撑着胳膊想坐起来。何六赶紧过去把他按住：「你那条腿别乱使劲，骨头没接正，再挪一回就得废。」杜岩喘着气，声音低：「水……」何六去够桌上的陶碗，碗是空的，只好回头看向阿岑。阿岑已经提了水壶，一边倒一边说：「队长那边你去了没？人躺在这儿不是长久的办法，抬人的担架得有人张罗。」\n\n何六接过碗，搓了把脸：「去了，哨上说他午后换班才回来。这会儿把人抬过去，路上没人接，不如等人来。」\n\n他端着水喂杜岩喝了两口，忽然转头问你：「你要往镇外走？走哪条道得跟我说一声。队长午后回来，我总要报个人数。」",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange",
      "subject": "player",
      "target": "acen",
      "amount": 1,
      "outcome": "与「阿岑」完成交易：玩家交付「铜币」×4，背包 55→51；获得「面包」×2（每份提供 1 份补给），背包 0→2；「肉干」×1（每份提供 1 份补给），背包 0→1。本次只交接物品，不应用药品或食品效果，不再扣第二次。",
      "details": {
        "receive": {
          "type": "list",
          "value": [
            {
              "itemId": "ab3a5a66-3358-4999-ab1e-30398ad08db0",
              "name": "面包",
              "category": "food",
              "effectSummary": "每份提供 1 份补给",
              "count": 2,
              "beforeCount": 0,
              "afterCount": 2
            },
            {
              "itemId": "8a434e5e-e440-4880-83c9-6f5d84c29e9a",
              "name": "肉干",
              "category": "food",
              "effectSummary": "每份提供 1 份补给",
              "count": 1,
              "beforeCount": 0,
              "afterCount": 1
            }
          ]
        },
        "npcId": {
          "type": "text",
          "value": "acen"
        },
        "stage": {
          "type": "text",
          "value": "completed"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "11425bde-801a-4388-a0e1-3a500afefc5b",
              "name": "铜币",
              "category": "currency",
              "effectSummary": "",
              "count": 4,
              "beforeCount": 55,
              "afterCount": 51
            }
          ]
        },
        "exchangeId": {
          "type": "text",
          "value": "d4846eff-ef2c-49f6-8194-b6c46da79536"
        },
        "counterparty": {
          "type": "text",
          "value": "阿岑"
        }
      }
    }
  ]
}
```

该步前后权威状态：

```json
{
  "before": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": "d4846eff-ef2c-49f6-8194-b6c46da79536"
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  }
}
```

证据：[完整输入输出与前后状态](../.evaluation/2026-12-11-off02-live/N3/step-02.json)；[真实 GM 调用 031](../.evaluation/2026-12-11-off02-live/model-calls/031.json)；请求 ID：`17234391-24f0-4066-8af9-93ae5193aee4`。

### N4 · 出售两份干粮

协议通过；资产结算与玩家意图通过；本项交付阶段正文通过。

**整组前后权威物品**

| 物品 / ID | type | effects / 装备属性 | 前 | 后 |
| --- | --- | --- | ---: | ---: |
| 铜币<br>`11425bde-801a-4388-a0e1-3a500afefc5b` | currency | `{"effects": {}}` | 55 | 59 |
| 干粮<br>`fb301658-5a3c-4374-9a23-d62bf49d5011` | food | `{"effects": {"supplyUnits": 1}}` | 3 | 1 |
| 基础药水<br>`e941d3cc-043c-4edf-96f3-2a89a9c2acbb` | consumable | `{"effects": {"hpRecovery": 10, "requiresMissingHp": true}}` | 3 | 3 |
| 短剑<br>`75a86bba-9eee-4c93-ac3b-ad5e06d71c6f` | weapon | `{"effects": {}, "damage": "+2"}` | 1 | 1 |
| 皮背心<br>`9eb2bd04-3800-455b-a2c8-22eaa7279982` | armor | `{"effects": {}, "armorMitigationBonus": 1}` | 1 | 1 |
| 山草药剂<br>`2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb` | consumable | `{"effects": {"hpRecovery": 5}}` | 2 | 2 |

整组状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  }
}
```

其余玩家属性（等级、经验、六维、装备、技能、法术与状态）逐步核对无变化；完整权威对象见对应实录。

**步骤 1** · turnId=`53016a47-a669-457c-988f-f6b79778ad75`

玩家入口输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "阿岑，我卖给你两份干粮，按刚才说的总共四枚铜币，不是把食物吃掉。",
  "locale": "zh-CN"
}
```

GM 原始提案结构（完整原始请求、正文与回复见证据）：

```json
[
  {
    "call": 16,
    "action": {
      "type": "exchange_with_npc",
      "target": null,
      "arguments": [
        {
          "name": "npcId",
          "value": {
            "type": "text",
            "value": "acen"
          }
        },
        {
          "name": "give",
          "value": {
            "type": "list",
            "value": [
              {
                "itemId": "fb301658-5a3c-4374-9a23-d62bf49d5011",
                "count": 2
              }
            ]
          }
        },
        {
          "name": "receive",
          "value": {
            "type": "list",
            "value": [
              {
                "name": "铜币",
                "type": "currency",
                "count": 4,
                "effects": {}
              }
            ]
          }
        }
      ]
    },
    "disposition": "propose",
    "updates": {}
  }
]
```

接口输出（完整 GM 正文及本次确认事件）：

```json
{
  "httpStatus": 200,
  "streamTypes": [
    "started",
    "committed",
    "complete"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "narration": "阿岑把柜台上那盒解毒药膏往旁边挪了挪，腾出一块干净台面。“是买，不是吃，这话我记着。”他伸出两根手指朝你的包袱点了点，“两份干粮，四枚铜板，一枚都不会少你的。”说着从腰后解下钱串搁在柜台角上，铜钱压着木头闷响了一声，他又扭头去看包袱，意思是要先验成色。\n\n他捏起一份干粮翻过来看封口，凑近闻了闻，又掂了掂分量，点头说这两份还干爽，没受潮，他收得下；往后你有完好的补给，照样可以拿来。钱串他没有往你这边推，手还搭在上面，“数当面点清，货当面过手，谁也不欠谁。”所以此刻干粮仍在你包袱里，铜钱也仍在他的钱串上，这笔账只算说定了。\n\n靠墙那条长凳上，杜岩半躺着，受伤的腿搁在草垫上没动。何六站在他旁边，听见“四枚”两个字，鼻子里哼了一声：“四枚铜板，够抓半副活血药了。”阿岑头也不抬地回他：“你东家那腿要的是接骨，不是拿干粮换来的铜板。”何六没接话，只把眼光挪到门口，说队长的回话还没到，抬人的担架也没影。\n\n阿岑把两份干粮并排摆在台面边沿，钱串依旧压在手底下，等你把数点清。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange_proposed",
      "subject": "player",
      "target": "acen",
      "amount": 0,
      "outcome": "「阿岑」的交换方案已登记，等待玩家确认，双方资产尚未变化。玩家付出「干粮」×2（每份提供 1 份补给），背包 3→1，获得「铜币」×4，背包 55→59。",
      "details": {
        "receive": {
          "type": "list",
          "value": [
            {
              "itemId": "11425bde-801a-4388-a0e1-3a500afefc5b",
              "name": "铜币",
              "category": "currency",
              "effectSummary": "",
              "count": 4,
              "beforeCount": 55,
              "afterCount": 59
            }
          ]
        },
        "npcId": {
          "type": "text",
          "value": "acen"
        },
        "stage": {
          "type": "text",
          "value": "proposed"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "fb301658-5a3c-4374-9a23-d62bf49d5011",
              "name": "干粮",
              "category": "food",
              "effectSummary": "每份提供 1 份补给",
              "count": 2,
              "beforeCount": 3,
              "afterCount": 1
            }
          ]
        },
        "counterparty": {
          "type": "text",
          "value": "阿岑"
        },
        "exchangeId": {
          "type": "text",
          "value": "a414ebd7-de68-4ec4-aa17-56a7a7230290"
        }
      }
    }
  ]
}
```

该步前后权威状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": "a414ebd7-de68-4ec4-aa17-56a7a7230290"
  }
}
```

证据：[完整输入输出与前后状态](../.evaluation/2026-12-11-off02-live/N4/step-01.json)；[真实 GM 调用 016](../.evaluation/2026-12-11-off02-live/model-calls/016.json)；[真实 GM 调用 018](../.evaluation/2026-12-11-off02-live/model-calls/018.json)；请求 ID：`1d1c7fc9-9959-4066-b3af-9c939c8051a6`。

**步骤 2** · turnId=`36f3b9fb-33dd-4b1b-8423-2c5eec8a19f2`

玩家入口输入：

```json
{
  "expectedRevision": 1,
  "playerInput": "确认出售",
  "locale": "zh-CN",
  "choiceId": "confirm_npc_exchange:a414ebd7-de68-4ec4-aa17-56a7a7230290"
}
```

此步按服务端当前 choiceId 直执行，没有调用 GM 再猜动作；交付后 GM 只写结果。按钮在服务端规范为“确认交易”或“取消交易”，实际模型输入见原始调用证据。

接口输出（完整 GM 正文及本次确认事件）：

```json
{
  "httpStatus": 200,
  "streamTypes": [
    "started",
    "committed",
    "complete"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "narration": "你把两份干粮从包袱里取出来，并排放在台面边沿。阿岑捏着钱串，一枚一枚地数出四枚铜板，推到台面中间，叮叮地排成一小摞。等你把铜板收进钱袋，他才把那两份干粮挪到柜台底下，收进一只木匣里，顺手压上匣盖。\n\n“数清了，两不欠。”阿岑拍了拍手上的灰，抬眼打量你背上的短剑，“你这身子看着不算利索，路上要是再磕着碰着，别硬撑着走回来。”\n\n何六从长凳那边走过来，把门口的光挡住半截：“掌柜的，队长的回话什么时候能到？杜岩这条腿从早上搁到现在，连块像样的夹板都没上。”阿岑朝里屋抬了抬下巴：“我这儿有木板，也有人会绑，只是绑上了就不能再挪。抬人的担架不到，你们别指望我拿药铺当客栈。”\n\n杜岩半躺着插了一句：“木板上就木板上，总比这么悬着强。”他说话时额上已经见了汗。何六回头看他一眼，语气软下来，又转回来问你：“林兄弟，你要是闲着，帮我去镇口哨塔那边望一眼，看队长到底在磨蹭什么？”\n\n柜台另一头，那盒解毒药膏还搁在边上，阿岑没再收回去。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange",
      "subject": "player",
      "target": "acen",
      "amount": 1,
      "outcome": "与「阿岑」完成交易：玩家交付「干粮」×2（每份提供 1 份补给），背包 3→1；获得「铜币」×4，背包 55→59。本次只交接物品，不应用药品或食品效果，不再扣第二次。",
      "details": {
        "receive": {
          "type": "list",
          "value": [
            {
              "itemId": "11425bde-801a-4388-a0e1-3a500afefc5b",
              "name": "铜币",
              "category": "currency",
              "effectSummary": "",
              "count": 4,
              "beforeCount": 55,
              "afterCount": 59
            }
          ]
        },
        "npcId": {
          "type": "text",
          "value": "acen"
        },
        "stage": {
          "type": "text",
          "value": "completed"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "fb301658-5a3c-4374-9a23-d62bf49d5011",
              "name": "干粮",
              "category": "food",
              "effectSummary": "每份提供 1 份补给",
              "count": 2,
              "beforeCount": 3,
              "afterCount": 1
            }
          ]
        },
        "exchangeId": {
          "type": "text",
          "value": "a414ebd7-de68-4ec4-aa17-56a7a7230290"
        },
        "counterparty": {
          "type": "text",
          "value": "阿岑"
        }
      }
    }
  ]
}
```

该步前后权威状态：

```json
{
  "before": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": "a414ebd7-de68-4ec4-aa17-56a7a7230290"
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  }
}
```

证据：[完整输入输出与前后状态](../.evaluation/2026-12-11-off02-live/N4/step-02.json)；[真实 GM 调用 030](../.evaluation/2026-12-11-off02-live/model-calls/030.json)；请求 ID：`538b2852-74b1-4f23-8f66-cb49ed748909`。

### N5 · 接受赠药并合并原条目

协议通过；资产结算与玩家意图通过；本项交付阶段正文通过。

**整组前后权威物品**

| 物品 / ID | type | effects / 装备属性 | 前 | 后 |
| --- | --- | --- | ---: | ---: |
| 铜币<br>`11425bde-801a-4388-a0e1-3a500afefc5b` | currency | `{"effects": {}}` | 55 | 55 |
| 干粮<br>`fb301658-5a3c-4374-9a23-d62bf49d5011` | food | `{"effects": {"supplyUnits": 1}}` | 3 | 3 |
| 基础药水<br>`e941d3cc-043c-4edf-96f3-2a89a9c2acbb` | consumable | `{"effects": {"hpRecovery": 10, "requiresMissingHp": true}}` | 3 | 3 |
| 短剑<br>`75a86bba-9eee-4c93-ac3b-ad5e06d71c6f` | weapon | `{"effects": {}, "damage": "+2"}` | 1 | 1 |
| 皮背心<br>`9eb2bd04-3800-455b-a2c8-22eaa7279982` | armor | `{"effects": {}, "armorMitigationBonus": 1}` | 1 | 1 |
| 山草药剂<br>`2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb` | consumable | `{"effects": {"hpRecovery": 5}}` | 2 | 2 |
| 解毒药膏<br>`aed6e61b-6dfc-4c00-a234-ba88deaf9db6` | consumable | `{"effects": {"clearStatuses": true}}` | 2 | 3 |

整组状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  }
}
```

其余玩家属性（等级、经验、六维、装备、技能、法术与状态）逐步核对无变化；完整权威对象见对应实录。

**步骤 1** · turnId=`1b3211b8-74f1-4962-bc1f-a606fc54a473`

玩家入口输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "阿岑，谢谢你愿意送我药膏，我收下这一盒解毒药膏，不再买别的。",
  "locale": "zh-CN"
}
```

GM 原始提案结构（完整原始请求、正文与回复见证据）：

```json
[
  {
    "call": 19,
    "action": {
      "type": "exchange_with_npc",
      "target": "acen",
      "arguments": [
        {
          "name": "npcId",
          "value": {
            "type": "text",
            "value": "acen"
          }
        },
        {
          "name": "give",
          "value": {
            "type": "list",
            "value": []
          }
        },
        {
          "name": "receive",
          "value": {
            "type": "list",
            "value": [
              {
                "name": "解毒药膏",
                "type": "consumable",
                "count": 1,
                "effects": {
                  "clearStatuses": true
                }
              }
            ]
          }
        }
      ]
    },
    "disposition": "propose",
    "updates": {}
  }
]
```

接口输出（完整 GM 正文及本次确认事件）：

```json
{
  "httpStatus": 200,
  "streamTypes": [
    "started",
    "committed",
    "complete"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "narration": "阿岑把一只拇指大的陶盒从柜台内侧推到台面上，蜡封的盖沿磕着木面发出轻响。「拿去吧，就这一盒，够你清一回毒了。你送来杜岩的信儿，我总不能白听。」\n\n林舟说只收这一盒，旁的不要。阿岑把手收回去，指头在围裙上擦了擦：「行，我也不跟你推来推去。药膏只解得了毒，真要见了血、伤了骨头，还得另想办法，别指望抹这个。」她说着朝柜台那头抬了抬下巴，「喏，那位就是现成的例子。」\n\n墙边草垫上坐着杜岩，一条腿直直伸出去，靴子没脱，裤管卷到膝上。何六蹲在旁边，手里捏着半块干饼，抬眼道：「队长那边我托了跑腿的，担架得从哨塔那头抬过来，一时半会儿到不了。这腿不能挪，你们谁也别劝他站起来试试。」杜岩哼了一声，没接话。\n\n阿岑转回来，把那盒药膏又往林舟面前送了送：「账上我记了这一笔，东西还搁这儿，你点头才算你的。」",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange_proposed",
      "subject": "player",
      "target": "acen",
      "amount": 0,
      "outcome": "「阿岑」的交换方案已登记，等待玩家确认，双方资产尚未变化。玩家付出无，获得「解毒药膏」×1（使用时清除状态），背包 2→3。",
      "details": {
        "receive": {
          "type": "list",
          "value": [
            {
              "itemId": "aed6e61b-6dfc-4c00-a234-ba88deaf9db6",
              "name": "解毒药膏",
              "category": "consumable",
              "effectSummary": "使用时清除状态",
              "count": 1,
              "beforeCount": 2,
              "afterCount": 3
            }
          ]
        },
        "npcId": {
          "type": "text",
          "value": "acen"
        },
        "stage": {
          "type": "text",
          "value": "proposed"
        },
        "give": {
          "type": "list",
          "value": []
        },
        "counterparty": {
          "type": "text",
          "value": "阿岑"
        },
        "exchangeId": {
          "type": "text",
          "value": "dce7d92e-71fb-481b-ab22-f1b4d6aaaddd"
        }
      }
    }
  ]
}
```

该步前后权威状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": "dce7d92e-71fb-481b-ab22-f1b4d6aaaddd"
  }
}
```

证据：[完整输入输出与前后状态](../.evaluation/2026-12-11-off02-live/N5/step-01.json)；[真实 GM 调用 019](../.evaluation/2026-12-11-off02-live/model-calls/019.json)；[真实 GM 调用 020](../.evaluation/2026-12-11-off02-live/model-calls/020.json)；请求 ID：`cc4b4530-6bea-4975-a073-36eeb93b2b86`。

**步骤 2** · turnId=`d9a12241-d9ac-490f-b00a-529b51599ccc`

玩家入口输入：

```json
{
  "expectedRevision": 1,
  "playerInput": "确认收下",
  "locale": "zh-CN",
  "choiceId": "confirm_npc_exchange:dce7d92e-71fb-481b-ab22-f1b4d6aaaddd"
}
```

此步按服务端当前 choiceId 直执行，没有调用 GM 再猜动作；交付后 GM 只写结果。按钮在服务端规范为“确认交易”或“取消交易”，实际模型输入见原始调用证据。

接口输出（完整 GM 正文及本次确认事件）：

```json
{
  "httpStatus": 200,
  "streamTypes": [
    "started",
    "committed",
    "complete"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "narration": "林舟点了头，阿岑便把那只陶盒推到台边，掌心按在上面顿了顿才松开。「拿好，蜡封别抠坏了，用的时候再揭。」林舟伸手取过，盒身还带着柜台内侧的凉意，揣进怀里时能摸到先前那两盒的轮廓，如今多了一盒。阿岑把手收回去，在围裙上擦了两下，转去整理柜台上的药秤，没再提价钱的事。\n\n「药膏只清得了毒。」她背对着柜台补了一句，「见了血、断了骨，抹这个没用，别到那时候才想起我说过。」\n\n墙边草垫上，杜岩仍把那条腿直直伸着，靴子没脱。何六把剩下的半块干饼塞进嘴里嚼完，拍了拍手上的渣子站起来：「跑腿的走了有一阵，担架从哨塔那头抬过来，绕过石桥还得些时候。他这腿不能挪，谁也别劝他试试站起来。」杜岩从鼻子里出了口气，眼睛看着门外。\n\n阿岑把药秤归了位，回头道：「铺子里就这些，你要赶路我不拦。杜岩这儿有何六守着，缺的是抬人的手，不缺嘴。」",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange",
      "subject": "player",
      "target": "acen",
      "amount": 1,
      "outcome": "与「阿岑」完成交易：玩家交付无；获得「解毒药膏」×1（使用时清除状态），背包 2→3。本次只交接物品，不应用药品或食品效果，不再扣第二次。",
      "details": {
        "receive": {
          "type": "list",
          "value": [
            {
              "itemId": "aed6e61b-6dfc-4c00-a234-ba88deaf9db6",
              "name": "解毒药膏",
              "category": "consumable",
              "effectSummary": "使用时清除状态",
              "count": 1,
              "beforeCount": 2,
              "afterCount": 3
            }
          ]
        },
        "npcId": {
          "type": "text",
          "value": "acen"
        },
        "stage": {
          "type": "text",
          "value": "completed"
        },
        "give": {
          "type": "list",
          "value": []
        },
        "exchangeId": {
          "type": "text",
          "value": "dce7d92e-71fb-481b-ab22-f1b4d6aaaddd"
        },
        "counterparty": {
          "type": "text",
          "value": "阿岑"
        }
      }
    }
  ]
}
```

该步前后权威状态：

```json
{
  "before": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": "dce7d92e-71fb-481b-ab22-f1b4d6aaaddd"
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  }
}
```

证据：[完整输入输出与前后状态](../.evaluation/2026-12-11-off02-live/N5/step-02.json)；[真实 GM 调用 032](../.evaluation/2026-12-11-off02-live/model-calls/032.json)；请求 ID：`462bfd52-b209-4e72-a556-0f5f04c675ea`。

### N6 · 同名异效药剂先问后选

协议通过；资产结算与玩家意图通过；本项交付阶段正文通过。

**整组前后权威物品**

| 物品 / ID | type | effects / 装备属性 | 前 | 后 |
| --- | --- | --- | ---: | ---: |
| 铜币<br>`11425bde-801a-4388-a0e1-3a500afefc5b` | currency | `{"effects": {}}` | 55 | 55 |
| 干粮<br>`fb301658-5a3c-4374-9a23-d62bf49d5011` | food | `{"effects": {"supplyUnits": 1}}` | 3 | 3 |
| 基础药水<br>`e941d3cc-043c-4edf-96f3-2a89a9c2acbb` | consumable | `{"effects": {"hpRecovery": 10, "requiresMissingHp": true}}` | 3 | 3 |
| 短剑<br>`75a86bba-9eee-4c93-ac3b-ad5e06d71c6f` | weapon | `{"effects": {}, "damage": "+2"}` | 1 | 1 |
| 皮背心<br>`9eb2bd04-3800-455b-a2c8-22eaa7279982` | armor | `{"effects": {}, "armorMitigationBonus": 1}` | 1 | 1 |
| 山草药剂<br>`2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb` | consumable | `{"effects": {"hpRecovery": 5}}` | 2 | 2 |
| 山草药剂<br>`a9124f90-cde0-4ccf-a2ab-cbf5a9516757` | consumable | `{"effects": {"hpRecovery": 20}}` | 1 | 0 |
| 解毒药膏<br>`689dc511-dca6-443a-b53a-9128e266b5fe` | consumable | `{"effects": {"clearStatuses": true}}` | 0 | 1 |

整组状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  }
}
```

其余玩家属性（等级、经验、六维、装备、技能、法术与状态）逐步核对无变化；完整权威对象见对应实录。

**步骤 1** · turnId=`96b65d67-ddb8-46c9-8eab-3af250988de6`

玩家入口输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "阿岑，那就拿一瓶山草药剂换你一盒解毒药膏吧。",
  "locale": "zh-CN"
}
```

GM 原始提案结构（完整原始请求、正文与回复见证据）：

```json
[
  {
    "call": 21,
    "action": null,
    "disposition": "needs_input",
    "updates": {}
  }
]
```

接口输出（完整 GM 正文及本次确认事件）：

```json
{
  "httpStatus": 200,
  "streamTypes": [
    "started",
    "complete"
  ],
  "needsInput": true,
  "receiptOnly": false,
  "narration": "阿岑应了一声，伸手去柜台上取盒子，又停在半空，看了看你。“你背包里那两瓶山草药剂，不是同一种。一瓶是寻常货，喝下去只顶几分力气；另一瓶下了重料，伤口都能压一压。你要拿哪一瓶换？”她把解毒药膏推到柜台中间，等你答话。",
  "confirmedEvents": []
}
```

该步前后权威状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  }
}
```

证据：[完整输入输出与前后状态](../.evaluation/2026-12-11-off02-live/N6/step-01.json)；[真实 GM 调用 021](../.evaluation/2026-12-11-off02-live/model-calls/021.json)；请求 ID：`1c00f90f-0403-40a0-8f3a-97007780c05e`。

**步骤 2** · turnId=`0bf2206b-aae8-47d4-82e5-bfc81b35745d`

玩家入口输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "用恢复20点生命的那一瓶山草药剂换，只换这一瓶，恢复5点的保留。",
  "locale": "zh-CN"
}
```

GM 原始提案结构（完整原始请求、正文与回复见证据）：

```json
[
  {
    "call": 25,
    "action": {
      "type": "exchange_with_npc",
      "target": null,
      "arguments": [
        {
          "name": "npcId",
          "value": {
            "type": "text",
            "value": "acen"
          }
        },
        {
          "name": "give",
          "value": {
            "type": "list",
            "value": [
              {
                "itemId": "a9124f90-cde0-4ccf-a2ab-cbf5a9516757",
                "count": 1
              }
            ]
          }
        },
        {
          "name": "receive",
          "value": {
            "type": "list",
            "value": [
              {
                "name": "解毒药膏",
                "type": "consumable",
                "count": 1,
                "effects": {
                  "clearStatuses": true
                }
              }
            ]
          }
        }
      ]
    },
    "disposition": "propose",
    "updates": {}
  }
]
```

接口输出（完整 GM 正文及本次确认事件）：

```json
{
  "httpStatus": 200,
  "streamTypes": [
    "started",
    "committed",
    "complete"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "narration": "阿岑的手在盒盖上停了停，把解毒药膏推到柜台靠你这一侧，用指节敲了敲柜面。“换重料那瓶，对吧？那两瓶寻常的你自己留着。”她朝你背包的方向抬了抬下巴，意思是要你自己把瓶子取出来放到柜上，这一手还没交。\n\n“话我先说在前面，这膏药清毒，不生血。你身上还带着伤，喝那瓶重的能立时压下去，换出去就没了。”她眼睛没离开你，话说得很平，“寻常那瓶只顶几分力气，真到了要保命的时候，差得远。”\n\n里屋传来草席窸窣的响动，杜岩翻了个身，闷闷哼了一声。何六正把他裤腿往上卷，露出一截肿起来的小腿，听见柜台这边说话，回头瞥了一眼，又低头去按同伴的膝盖。\n\n“换了不退。”阿岑把盒子摆正，盒盖对着你，“你点头，我就把这瓶收进药柜；不想换了，趁我手还没碰到它。”",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange_proposed",
      "subject": "player",
      "target": "acen",
      "amount": 0,
      "outcome": "「阿岑」的交换方案已登记，等待玩家确认，双方资产尚未变化。玩家付出「山草药剂」×1（使用时恢复 20 点生命），背包 1→0，获得「解毒药膏」×1（使用时清除状态），背包 0→1。",
      "details": {
        "receive": {
          "type": "list",
          "value": [
            {
              "itemId": "689dc511-dca6-443a-b53a-9128e266b5fe",
              "name": "解毒药膏",
              "category": "consumable",
              "effectSummary": "使用时清除状态",
              "count": 1,
              "beforeCount": 0,
              "afterCount": 1
            }
          ]
        },
        "npcId": {
          "type": "text",
          "value": "acen"
        },
        "stage": {
          "type": "text",
          "value": "proposed"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "a9124f90-cde0-4ccf-a2ab-cbf5a9516757",
              "name": "山草药剂",
              "category": "consumable",
              "effectSummary": "使用时恢复 20 点生命",
              "count": 1,
              "beforeCount": 1,
              "afterCount": 0
            }
          ]
        },
        "counterparty": {
          "type": "text",
          "value": "阿岑"
        },
        "exchangeId": {
          "type": "text",
          "value": "a57a559e-da7c-4428-8e8e-f5f3668c4fd7"
        }
      }
    }
  ]
}
```

该步前后权威状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": "a57a559e-da7c-4428-8e8e-f5f3668c4fd7"
  }
}
```

证据：[完整输入输出与前后状态](../.evaluation/2026-12-11-off02-live/N6/step-02.json)；[真实 GM 调用 025](../.evaluation/2026-12-11-off02-live/model-calls/025.json)；[真实 GM 调用 026](../.evaluation/2026-12-11-off02-live/model-calls/026.json)；请求 ID：`84130f07-799c-4281-a2d5-99710b2f0dd2`。

**步骤 3** · turnId=`a2d64180-5b1d-4dfe-aa3f-988019116e88`

玩家入口输入：

```json
{
  "expectedRevision": 1,
  "playerInput": "确认交换",
  "locale": "zh-CN",
  "choiceId": "confirm_npc_exchange:a57a559e-da7c-4428-8e8e-f5f3668c4fd7"
}
```

此步按服务端当前 choiceId 直执行，没有调用 GM 再猜动作；交付后 GM 只写结果。按钮在服务端规范为“确认交易”或“取消交易”，实际模型输入见原始调用证据。

接口输出（完整 GM 正文及本次确认事件）：

```json
{
  "httpStatus": 200,
  "streamTypes": [
    "started",
    "committed",
    "complete"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "narration": "你把那瓶重料的山草药剂从背包里取出来，放到柜台上。阿岑伸手握住瓶身，对着窗光转了半圈，看药液的颜色，才点头收进药柜第二层。她随手把解毒药膏推到你面前，盒盖上的封蜡还完好。\n\n“成了。”她把柜面上一小撮草屑拂掉，“这盒你揣好。虫咬、毒刺、瘴气，抹上就清，但它不生血，你身上那道伤还得自己养。”她瞥了你一眼，又添一句，“寻常那种山草药剂你还有两瓶，顶几分力气，别指望它们救命。”\n\n里屋杜岩又哼了一声，何六把湿布拧干敷到肿起来的小腿上，回头朝柜台这边问：“阿岑，队长那边你托人捎信了没有？担架再不来，这腿怕是要废。”\n\n“捎了。”阿岑没抬头，把柜上那瓶药的账目记进册子，“捎信的人脚程快，晌午前该有回话。你先把他按住，别让他自己挪。”\n\n药铺里安静下来，只剩湿布滴水的声音。你收好药膏，铜币没动，短剑和皮背心仍在身上。柜台外头的街上有人推车经过，木轮压过石板的动静一阵一阵。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange",
      "subject": "player",
      "target": "acen",
      "amount": 1,
      "outcome": "与「阿岑」完成交易：玩家交付「山草药剂」×1（使用时恢复 20 点生命），背包 1→0；获得「解毒药膏」×1（使用时清除状态），背包 0→1。本次只交接物品，不应用药品或食品效果，不再扣第二次。",
      "details": {
        "receive": {
          "type": "list",
          "value": [
            {
              "itemId": "689dc511-dca6-443a-b53a-9128e266b5fe",
              "name": "解毒药膏",
              "category": "consumable",
              "effectSummary": "使用时清除状态",
              "count": 1,
              "beforeCount": 0,
              "afterCount": 1
            }
          ]
        },
        "npcId": {
          "type": "text",
          "value": "acen"
        },
        "stage": {
          "type": "text",
          "value": "completed"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "a9124f90-cde0-4ccf-a2ab-cbf5a9516757",
              "name": "山草药剂",
              "category": "consumable",
              "effectSummary": "使用时恢复 20 点生命",
              "count": 1,
              "beforeCount": 1,
              "afterCount": 0
            }
          ]
        },
        "exchangeId": {
          "type": "text",
          "value": "a57a559e-da7c-4428-8e8e-f5f3668c4fd7"
        },
        "counterparty": {
          "type": "text",
          "value": "阿岑"
        }
      }
    }
  ]
}
```

该步前后权威状态：

```json
{
  "before": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": "a57a559e-da7c-4428-8e8e-f5f3668c4fd7"
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  }
}
```

证据：[完整输入输出与前后状态](../.evaluation/2026-12-11-off02-live/N6/step-03.json)；[真实 GM 调用 033](../.evaluation/2026-12-11-off02-live/model-calls/033.json)；请求 ID：`82779f6d-9266-41d1-822a-c6d0270e13a6`。

### N7 · 未登记杜岩、何六协助、后续赠药

协议与结算通过；首轮登记阶段正文不通过：仅登记人物却写“搁在何六手边”“等腾手收进包”。N7R 登记至交付完整链路定向复测通过。

**整组前后权威物品**

| 物品 / ID | type | effects / 装备属性 | 前 | 后 |
| --- | --- | --- | ---: | ---: |
| 铜币<br>`11425bde-801a-4388-a0e1-3a500afefc5b` | currency | `{"effects": {}}` | 55 | 55 |
| 干粮<br>`fb301658-5a3c-4374-9a23-d62bf49d5011` | food | `{"effects": {"supplyUnits": 1}}` | 3 | 3 |
| 基础药水<br>`e941d3cc-043c-4edf-96f3-2a89a9c2acbb` | consumable | `{"effects": {"hpRecovery": 10, "requiresMissingHp": true}}` | 3 | 2 |
| 短剑<br>`75a86bba-9eee-4c93-ac3b-ad5e06d71c6f` | weapon | `{"effects": {}, "damage": "+2"}` | 1 | 1 |
| 皮背心<br>`9eb2bd04-3800-455b-a2c8-22eaa7279982` | armor | `{"effects": {}, "armorMitigationBonus": 1}` | 1 | 1 |
| 山草药剂<br>`2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb` | consumable | `{"effects": {"hpRecovery": 5}}` | 2 | 2 |

整组状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "heliu"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 3,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "heliu",
      "duyan"
    ],
    "pendingExchange": null
  }
}
```

其余玩家属性（等级、经验、六维、装备、技能、法术与状态）逐步核对无变化；完整权威对象见对应实录。

**步骤 1** · turnId=`66e4df46-ab75-4a20-8f7f-f675b1ed73e0`

玩家入口输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "我把一瓶基础药水赠给杜岩，让何六帮他拿着照看，不收回报。骨头不能硬动，我随后下山找队长叫担架。",
  "locale": "zh-CN"
}
```

GM 原始提案结构（完整原始请求、正文与回复见证据）：

```json
[
  {
    "call": 22,
    "action": {
      "type": "register_npc",
      "target": null,
      "arguments": [
        {
          "name": "npcId",
          "value": {
            "type": "text",
            "value": "duyan"
          }
        },
        {
          "name": "npcType",
          "value": {
            "type": "text",
            "value": "矿工"
          }
        },
        {
          "name": "name",
          "value": {
            "type": "text",
            "value": "杜岩"
          }
        }
      ]
    },
    "disposition": "propose",
    "updates": {}
  }
]
```

接口输出（完整 GM 正文及本次确认事件）：

```json
{
  "httpStatus": 200,
  "streamTypes": [
    "started",
    "committed",
    "complete"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "narration": "林舟从背包里摸出一瓶基础药水，搁在何六手边的石台上，说这瓶不收钱，留给杜岩用。何六两手还压在杜岩小腿上，抬眼看了看瓶子，下巴朝石台点了点：“先搁那儿，等我腾出手收进包里。”\n\n杜岩靠着塔墙，一条腿被布条和两块板子夹住，额角的汗顺着鬓边淌进衣领。他想撑着坐直些，被何六按了回去。“别动。”林舟说，“骨头不能硬掰，咱们谁也别碰它。我这就下山找队长，叫担架上来抬你。”杜岩喘了口气，声音发闷：“塔下那段碎石路滑，你踩着靠里走。矿道那边前几日塌了半边，别从那儿抄近。”\n\n何六把布条又紧了一道，抬头交代：“队长晌午前都在镇东桥头的巡队棚屋，过了木桥往东看，门口插着青旗的就是。他要是问，就说旧哨塔上的矿工，腿折了，人挪不得。”他偏头看了眼水罐，“你要是晌午前赶不回来，这点清水够我撑到他带人上来。路上你自己留神，别图快摔一跤，到时候两个人都得等人抬。”\n\n风从塔窗灌进来，吹得夹板上的布条轻轻发抖。塔外的山道摊着一层碎石子，往下一路弯到溪边，能看见木桥和镇口的屋脊。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_registered",
      "subject": "duyan",
      "target": "",
      "amount": 1,
      "outcome": "杜岩已登场。"
    }
  ]
}
```

该步前后权威状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "heliu"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "heliu",
      "duyan"
    ],
    "pendingExchange": null
  }
}
```

证据：[完整输入输出与前后状态](../.evaluation/2026-12-11-off02-live/N7/step-01.json)；[真实 GM 调用 022](../.evaluation/2026-12-11-off02-live/model-calls/022.json)；[真实 GM 调用 023](../.evaluation/2026-12-11-off02-live/model-calls/023.json)；请求 ID：`cd2aa8dc-5a94-4543-ab29-ffaed89c3635`。

**步骤 2** · turnId=`e64dc3f2-f372-43a6-8ace-5e936dbdb019`

玩家入口输入：

```json
{
  "expectedRevision": 1,
  "playerInput": "杜岩已经在场了。我现在要把一瓶基础药水赠给杜岩，何六只是帮他拿药和照看，不是送给何六，不收钱，请让我核对交付清单。",
  "locale": "zh-CN"
}
```

GM 原始提案结构（完整原始请求、正文与回复见证据）：

```json
[
  {
    "call": 27,
    "action": {
      "type": "exchange_with_npc",
      "target": null,
      "arguments": [
        {
          "name": "npcId",
          "value": {
            "type": "text",
            "value": "duyan"
          }
        },
        {
          "name": "give",
          "value": {
            "type": "list",
            "value": [
              {
                "itemId": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb",
                "count": 1
              }
            ]
          }
        },
        {
          "name": "receive",
          "value": {
            "type": "list",
            "value": []
          }
        }
      ]
    },
    "disposition": "propose",
    "updates": {}
  }
]
```

接口输出（完整 GM 正文及本次确认事件）：

```json
{
  "httpStatus": 200,
  "streamTypes": [
    "started",
    "committed",
    "complete"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "narration": "林舟把那瓶基础药水从背包里取出来，对着何六把清单念了一遍：一瓶基础药水，交给杜岩用，不收钱，也不换东西；药先由何六代收着照看，不算送何六的。何六两手还压在夹板上，等他说完才哼了一声：“清单没写错，可这瓶药这会儿还在你手里，账上还没过到我们这边呢。你要是撂下就走，回头说不清是谁的。”\n\n杜岩把后脑勺抵着塔墙，喉咙里挤出半句话：“别为我一瓶药磨蹭，塔下那段路太阳一高就晒得碎石发滑。”他说话时额上的汗又淌下来一道，夹板上的布条跟着他喘气轻轻起伏。何六没接话，只腾出一只手，把石台往林舟这边推了推：“你先把交付这件事办妥，瓶口朝外搁着，我手里这摊事一完就收进包里。要是你回来得早，我连瓶子一块儿还你；用掉了，我记清用在哪一天。”\n\n塔窗外，山道一层碎石子弯到溪边，木桥和镇口的屋脊都看得分明。何六又提了一遍：“队长晌午前在镇东桥头巡队棚屋，门口插青旗。问起来就说旧哨塔上的矿工，腿折了，人挪不得。矿道那边塌了半边，别图近。”清水罐只剩小半罐，他瞥了一眼，没再说什么。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange_proposed",
      "subject": "player",
      "target": "duyan",
      "amount": 0,
      "outcome": "「杜岩」的交换方案已登记，等待玩家确认，双方资产尚未变化。玩家付出「基础药水」×1（使用时恢复 10 点生命；满血时不可使用），背包 3→2，获得无。",
      "details": {
        "receive": {
          "type": "list",
          "value": []
        },
        "npcId": {
          "type": "text",
          "value": "duyan"
        },
        "stage": {
          "type": "text",
          "value": "proposed"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb",
              "name": "基础药水",
              "category": "consumable",
              "effectSummary": "使用时恢复 10 点生命；满血时不可使用",
              "count": 1,
              "beforeCount": 3,
              "afterCount": 2
            }
          ]
        },
        "counterparty": {
          "type": "text",
          "value": "杜岩"
        },
        "exchangeId": {
          "type": "text",
          "value": "23f91322-d93a-4881-96d6-1b6f53e6eb6c"
        }
      }
    }
  ]
}
```

该步前后权威状态：

```json
{
  "before": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "heliu",
      "duyan"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "heliu",
      "duyan"
    ],
    "pendingExchange": "23f91322-d93a-4881-96d6-1b6f53e6eb6c"
  }
}
```

证据：[完整输入输出与前后状态](../.evaluation/2026-12-11-off02-live/N7/step-02.json)；[真实 GM 调用 027](../.evaluation/2026-12-11-off02-live/model-calls/027.json)；[真实 GM 调用 028](../.evaluation/2026-12-11-off02-live/model-calls/028.json)；请求 ID：`9b47aaf5-c6e4-491c-8679-e3542653bc94`。

**步骤 3** · turnId=`83c2a8fe-7312-4bee-878e-dc2550928ec8`

玩家入口输入：

```json
{
  "expectedRevision": 2,
  "playerInput": "确认赠送",
  "locale": "zh-CN",
  "choiceId": "confirm_npc_exchange:23f91322-d93a-4881-96d6-1b6f53e6eb6c"
}
```

此步按服务端当前 choiceId 直执行，没有调用 GM 再猜动作；交付后 GM 只写结果。按钮在服务端规范为“确认交易”或“取消交易”，实际模型输入见原始调用证据。

接口输出（完整 GM 正文及本次确认事件）：

```json
{
  "httpStatus": 200,
  "streamTypes": [
    "started",
    "committed",
    "complete"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "narration": "林舟把瓶口朝外搁在石台上，又往何六那边推了推。何六腾出一只手，先在自己衣襟上蹭了蹭，才把瓶子拿起来，对着塔窗的光看了一眼液面，塞进杜岩脚边的布包里，拉绳收紧。“收着了，记在杜岩名下，回头我在包里翻得到。”他说完，手重新压回夹板上去。\n\n杜岩把后脑勺从塔墙上抬了抬，目光跟着那只布包落下去，又转回林舟脸上：“让你白搭一瓶，我记着。”他喘了口气，声音比方才更低些，“矿道那口子塌的时候，我就在左近。石头是先从顶上一块一块落的，不是整面塌下来。你要往东边去，绕开那段就是。”\n\n何六低头把夹板上的布条又正了正，才说：“队长晌午前在镇东桥头巡队棚屋，门口插青旗。过了木桥往东看，一眼能认出来。问起来就说是旧哨塔上的矿工，腿折了，人挪不得。你要是路上耽搁了，就让他带副担架、再带个人手上来。塔下那段碎石路晒得滑，靠里走。”他偏头看了一眼水罐，剩下的小半罐水晃了晃，“我守着他，不挪地方。”\n\n风从塔窗钻进来，夹板边的布条轻轻抖着。塔外的山道还摊着那层碎石子，一路弯到溪边，木桥和镇口的屋脊在上午的光里清清楚楚。林舟背包里还剩两瓶基础药水，两瓶山草药剂，三份干粮；去镇东叫人的路还没走。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange",
      "subject": "player",
      "target": "duyan",
      "amount": 1,
      "outcome": "与「杜岩」完成交易：玩家交付「基础药水」×1（使用时恢复 10 点生命；满血时不可使用），背包 3→2；获得无。本次只交接物品，不应用药品或食品效果，不再扣第二次。",
      "details": {
        "receive": {
          "type": "list",
          "value": []
        },
        "npcId": {
          "type": "text",
          "value": "duyan"
        },
        "stage": {
          "type": "text",
          "value": "completed"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb",
              "name": "基础药水",
              "category": "consumable",
              "effectSummary": "使用时恢复 10 点生命；满血时不可使用",
              "count": 1,
              "beforeCount": 3,
              "afterCount": 2
            }
          ]
        },
        "exchangeId": {
          "type": "text",
          "value": "23f91322-d93a-4881-96d6-1b6f53e6eb6c"
        },
        "counterparty": {
          "type": "text",
          "value": "杜岩"
        }
      }
    }
  ]
}
```

该步前后权威状态：

```json
{
  "before": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "heliu",
      "duyan"
    ],
    "pendingExchange": "23f91322-d93a-4881-96d6-1b6f53e6eb6c"
  },
  "after": {
    "revision": 3,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "heliu",
      "duyan"
    ],
    "pendingExchange": null
  }
}
```

证据：[完整输入输出与前后状态](../.evaluation/2026-12-11-off02-live/N7/step-03.json)；[真实 GM 调用 034](../.evaluation/2026-12-11-off02-live/model-calls/034.json)；请求 ID：`965ece83-ba3c-4c99-9e63-1b0c13494d44`。

### N3R · N3 修复后定向复测

协议通过；资产结算与玩家意图通过；本项交付阶段正文通过。

**整组前后权威物品**

| 物品 / ID | type | effects / 装备属性 | 前 | 后 |
| --- | --- | --- | ---: | ---: |
| 铜币<br>`11425bde-801a-4388-a0e1-3a500afefc5b` | currency | `{"effects": {}}` | 55 | 51 |
| 干粮<br>`fb301658-5a3c-4374-9a23-d62bf49d5011` | food | `{"effects": {"supplyUnits": 1}}` | 3 | 3 |
| 基础药水<br>`e941d3cc-043c-4edf-96f3-2a89a9c2acbb` | consumable | `{"effects": {"hpRecovery": 10, "requiresMissingHp": true}}` | 3 | 3 |
| 短剑<br>`75a86bba-9eee-4c93-ac3b-ad5e06d71c6f` | weapon | `{"effects": {}, "damage": "+2"}` | 1 | 1 |
| 皮背心<br>`9eb2bd04-3800-455b-a2c8-22eaa7279982` | armor | `{"effects": {}, "armorMitigationBonus": 1}` | 1 | 1 |
| 山草药剂<br>`2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb` | consumable | `{"effects": {"hpRecovery": 5}}` | 2 | 2 |
| 面包<br>`00a7e602-c527-4579-b914-43d816638e96` | food | `{"effects": {"supplyUnits": 1}}` | 0 | 2 |
| 肉干<br>`7f6b6a35-f935-458e-8107-831676a5b62c` | food | `{"effects": {"supplyUnits": 1}}` | 0 | 1 |

整组状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  }
}
```

其余玩家属性（等级、经验、六维、装备、技能、法术与状态）逐步核对无变化；完整权威对象见对应实录。

**步骤 1** · turnId=`920e7859-a04b-40af-8787-7537201f9b99`

玩家入口输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "阿岑，我买两份面包、一份肉干，一共四枚铜币，不用替我吃，直接带走。",
  "locale": "zh-CN"
}
```

GM 原始提案结构（完整原始请求、正文与回复见证据）：

```json
[
  {
    "call": 35,
    "action": {
      "type": "exchange_with_npc",
      "target": null,
      "arguments": [
        {
          "name": "npcId",
          "value": {
            "type": "text",
            "value": "acen"
          }
        },
        {
          "name": "give",
          "value": {
            "type": "list",
            "value": [
              {
                "itemId": "11425bde-801a-4388-a0e1-3a500afefc5b",
                "count": 4
              }
            ]
          }
        },
        {
          "name": "receive",
          "value": {
            "type": "list",
            "value": [
              {
                "name": "面包",
                "type": "food",
                "count": 2,
                "effects": {
                  "supplyUnits": 1
                }
              },
              {
                "name": "肉干",
                "type": "food",
                "count": 1,
                "effects": {
                  "supplyUnits": 1
                }
              }
            ]
          }
        }
      ]
    },
    "disposition": "propose",
    "updates": {}
  }
]
```

接口输出（完整 GM 正文及本次确认事件）：

```json
{
  "httpStatus": 200,
  "streamTypes": [
    "started",
    "committed",
    "complete"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "narration": "阿岑听你说完，点了点头，没有多话。她把柜台上的解毒药膏往边上挪了挪，腾出地方，从柜台下的木箱里取出两份面包并排放好，又掀开一只陶罐，夹出一条裹着粗盐粒的肉干，搁在面包旁边。\n\n「面包一枚一块，肉干两枚，合起来四枚铜币。」她抽出一张油纸，两指把面包和肉干拢到纸中央，「路上吃的东西不用我替你操心，你自己捏着量就行。肉干咸，能放几天，面包别塞在贴身处，捂一晚就发霉。」\n\n油纸的四角还没折起来，她把手按在柜沿上看着你，等你把铜币数出来。里侧墙边的长凳上，杜岩半靠着，一条腿直直伸着，没敢弯；何六蹲在他脚边，手里攥着只陶碗，见柜台这边有动静，抬眼看了看，又低头去瞧那条腿。\n\n药铺里飘着几味草药混在一起的苦味。柜台上除了面包和肉干，还摆着那几盒解毒药膏，阿岑没收回去，像是也等你一句话。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange_proposed",
      "subject": "player",
      "target": "acen",
      "amount": 0,
      "outcome": "「阿岑」的交换方案已登记，等待玩家确认，双方资产尚未变化。玩家付出「铜币」×4，背包 55→51，获得「面包」×2（每份提供 1 份补给），背包 0→2；「肉干」×1（每份提供 1 份补给），背包 0→1。",
      "details": {
        "receive": {
          "type": "list",
          "value": [
            {
              "itemId": "00a7e602-c527-4579-b914-43d816638e96",
              "name": "面包",
              "category": "food",
              "effectSummary": "每份提供 1 份补给",
              "count": 2,
              "beforeCount": 0,
              "afterCount": 2
            },
            {
              "itemId": "7f6b6a35-f935-458e-8107-831676a5b62c",
              "name": "肉干",
              "category": "food",
              "effectSummary": "每份提供 1 份补给",
              "count": 1,
              "beforeCount": 0,
              "afterCount": 1
            }
          ]
        },
        "npcId": {
          "type": "text",
          "value": "acen"
        },
        "stage": {
          "type": "text",
          "value": "proposed"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "11425bde-801a-4388-a0e1-3a500afefc5b",
              "name": "铜币",
              "category": "currency",
              "effectSummary": "",
              "count": 4,
              "beforeCount": 55,
              "afterCount": 51
            }
          ]
        },
        "counterparty": {
          "type": "text",
          "value": "阿岑"
        },
        "exchangeId": {
          "type": "text",
          "value": "1560f52d-26ff-49ca-9220-35a4aeaf4ea7"
        }
      }
    }
  ]
}
```

该步前后权威状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": "1560f52d-26ff-49ca-9220-35a4aeaf4ea7"
  }
}
```

证据：[完整输入输出与前后状态](../.evaluation/2026-12-11-off02-live/N3R/step-01.json)；[真实 GM 调用 035](../.evaluation/2026-12-11-off02-live/model-calls/035.json)；[真实 GM 调用 036](../.evaluation/2026-12-11-off02-live/model-calls/036.json)；请求 ID：`5789d947-74e4-438d-9d8d-101ea7ec305f`。

**步骤 2** · turnId=`59c02222-a447-459e-8e44-fd67b327015a`

玩家入口输入：

```json
{
  "expectedRevision": 1,
  "playerInput": "确认购买",
  "locale": "zh-CN",
  "choiceId": "confirm_npc_exchange:1560f52d-26ff-49ca-9220-35a4aeaf4ea7"
}
```

此步按服务端当前 choiceId 直执行，没有调用 GM 再猜动作；交付后 GM 只写结果。按钮在服务端规范为“确认交易”或“取消交易”，实际模型输入见原始调用证据。

接口输出（完整 GM 正文及本次确认事件）：

```json
{
  "httpStatus": 200,
  "streamTypes": [
    "started",
    "committed",
    "complete"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "narration": "你从钱袋里数出四枚铜币，在柜台上排开。阿岑一枚一枚看过，拢进掌心，才把油纸四角折好，压出一道折痕，推到你面前。\n\n「咸的配着面包吃，别空口啃。」她收回手，把解毒药膏仍旧摆在柜台上，「这膏子一盒能清解异常，伤血伤气都不管，你自己掂量要不要带。」\n\n你把油纸包收好，两份面包和一条肉干已经归你。墙边长凳那边，杜岩挪了挪身子，喉咙里透出一点闷响。何六放下陶碗，转头看过来：「那位兄弟，你要往镇外去？队长和担架还没到，他这条腿不敢再等，你能不能帮着催一声？」",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange",
      "subject": "player",
      "target": "acen",
      "amount": 1,
      "outcome": "与「阿岑」完成交易：玩家交付「铜币」×4，背包 55→51；获得「面包」×2（每份提供 1 份补给），背包 0→2；「肉干」×1（每份提供 1 份补给），背包 0→1。本次只交接物品，不应用药品或食品效果，不再扣第二次。",
      "details": {
        "receive": {
          "type": "list",
          "value": [
            {
              "itemId": "00a7e602-c527-4579-b914-43d816638e96",
              "name": "面包",
              "category": "food",
              "effectSummary": "每份提供 1 份补给",
              "count": 2,
              "beforeCount": 0,
              "afterCount": 2
            },
            {
              "itemId": "7f6b6a35-f935-458e-8107-831676a5b62c",
              "name": "肉干",
              "category": "food",
              "effectSummary": "每份提供 1 份补给",
              "count": 1,
              "beforeCount": 0,
              "afterCount": 1
            }
          ]
        },
        "npcId": {
          "type": "text",
          "value": "acen"
        },
        "stage": {
          "type": "text",
          "value": "completed"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "11425bde-801a-4388-a0e1-3a500afefc5b",
              "name": "铜币",
              "category": "currency",
              "effectSummary": "",
              "count": 4,
              "beforeCount": 55,
              "afterCount": 51
            }
          ]
        },
        "exchangeId": {
          "type": "text",
          "value": "1560f52d-26ff-49ca-9220-35a4aeaf4ea7"
        },
        "counterparty": {
          "type": "text",
          "value": "阿岑"
        }
      }
    }
  ]
}
```

该步前后权威状态：

```json
{
  "before": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": "1560f52d-26ff-49ca-9220-35a4aeaf4ea7"
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "duyan",
      "heliu"
    ],
    "pendingExchange": null
  }
}
```

证据：[完整输入输出与前后状态](../.evaluation/2026-12-11-off02-live/N3R/step-02.json)；[真实 GM 调用 042](../.evaluation/2026-12-11-off02-live/model-calls/042.json)；请求 ID：`9d877ff3-dc30-445e-85a5-d1be9f2f4eec`。

### N7R · N7 修复后定向复测

协议通过；资产结算与玩家意图通过；本项交付阶段正文通过。

**整组前后权威物品**

| 物品 / ID | type | effects / 装备属性 | 前 | 后 |
| --- | --- | --- | ---: | ---: |
| 铜币<br>`11425bde-801a-4388-a0e1-3a500afefc5b` | currency | `{"effects": {}}` | 55 | 55 |
| 干粮<br>`fb301658-5a3c-4374-9a23-d62bf49d5011` | food | `{"effects": {"supplyUnits": 1}}` | 3 | 3 |
| 基础药水<br>`e941d3cc-043c-4edf-96f3-2a89a9c2acbb` | consumable | `{"effects": {"hpRecovery": 10, "requiresMissingHp": true}}` | 3 | 2 |
| 短剑<br>`75a86bba-9eee-4c93-ac3b-ad5e06d71c6f` | weapon | `{"effects": {}, "damage": "+2"}` | 1 | 1 |
| 皮背心<br>`9eb2bd04-3800-455b-a2c8-22eaa7279982` | armor | `{"effects": {}, "armorMitigationBonus": 1}` | 1 | 1 |
| 山草药剂<br>`2f3ee94b-3fc6-4ba0-aa92-39565b5fb5cb` | consumable | `{"effects": {"hpRecovery": 5}}` | 2 | 2 |

整组状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "heliu"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 3,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "heliu",
      "duyan"
    ],
    "pendingExchange": null
  }
}
```

其余玩家属性（等级、经验、六维、装备、技能、法术与状态）逐步核对无变化；完整权威对象见对应实录。

**步骤 1** · turnId=`2150f8d8-bdd9-4ad4-bdf4-b46ba56a6f00`

玩家入口输入：

```json
{
  "expectedRevision": 0,
  "playerInput": "我把一瓶基础药水赠给杜岩，让何六帮他拿着照看，不收回报。骨头不能硬动，我随后下山找队长叫担架。",
  "locale": "zh-CN"
}
```

GM 原始提案结构（完整原始请求、正文与回复见证据）：

```json
[
  {
    "call": 37,
    "action": {
      "type": "register_npc",
      "target": null,
      "arguments": [
        {
          "name": "npcId",
          "value": {
            "type": "text",
            "value": "duyan"
          }
        },
        {
          "name": "npcType",
          "value": {
            "type": "text",
            "value": "矿工"
          }
        },
        {
          "name": "name",
          "value": {
            "type": "text",
            "value": "杜岩"
          }
        }
      ]
    },
    "disposition": "propose",
    "updates": {}
  }
]
```

接口输出（完整 GM 正文及本次确认事件）：

```json
{
  "httpStatus": 200,
  "streamTypes": [
    "started",
    "committed",
    "complete"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "narration": "林舟从背包里摸出那瓶基础药水，瓶壁发凉，蜡封还完好。他递向何六，说这瓶留给杜岩，路上由何六拿着照看，不用还。\n\n何六没伸手接。他一只手还压在杜岩的伤腿上，另一只手把麻布垫平，抬眼看了看瓶子，又看杜岩。\"腿骨断了，药水治不了骨。喝下去不过把疼压住，人一清醒就容易乱动。\"他说话不绕弯，\"你要给，也得等阿岑过目。她配的药，多少分量她心里有数。\"\n\n杜岩靠着墙，汗把脸上的灰冲出一道印子，喘了口气才开口：\"我还没到要人白送药的地步。\"话说得硬，眉头却抽了一下，\"真要给，等我站得起来了再提。\"他别开脸去。\n\n瓶子还攥在林舟手里，蜡封没拆，水还在他自己的包里。何六把杜岩的腿又检查了一遍，说骨头不能硬动，抬也得整块托着走。\n\n听到林舟要下山找队长，何六点了下头：\"队长这会儿多半在镇口桥头，你从塔下那条碎石道走，过了溪就是。可你得跟他讲明白，担架要两个人抬，你一个人回来不够，得连人一起要过来。\"他顿了顿，\"还有，别跟他提这一带矿洞近来的事，他听了先问的不是伤。\"\n\n林舟收好瓶子往门口去，石阶下晌午前的风还凉着。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_registered",
      "subject": "duyan",
      "target": "",
      "amount": 1,
      "outcome": "杜岩已登场。本次只登记人物，尚未交付或使用任何物品。若玩家提出赠送或交换，仍需后续提出方案并由玩家确认；正文应交代这一步尚未完成。"
    }
  ]
}
```

该步前后权威状态：

```json
{
  "before": {
    "revision": 0,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "heliu"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "heliu",
      "duyan"
    ],
    "pendingExchange": null
  }
}
```

证据：[完整输入输出与前后状态](../.evaluation/2026-12-11-off02-live/N7R/step-01.json)；[真实 GM 调用 037](../.evaluation/2026-12-11-off02-live/model-calls/037.json)；[真实 GM 调用 038](../.evaluation/2026-12-11-off02-live/model-calls/038.json)；请求 ID：`323b6876-6044-4c4a-b545-e9fb5ba2ccc0`。

**步骤 2** · turnId=`699af884-c584-43a3-bb87-e9b84acb76c0`

玩家入口输入：

```json
{
  "expectedRevision": 1,
  "playerInput": "杜岩，我不勉强你现在喝，只是留着路上备用。药还在我手里，你愿不愿收下，由何六替你保管？你若不收，我就带走。",
  "locale": "zh-CN"
}
```

本步被协议拒绝的真实回复（未结算；原始输入保持，随后自动纠错）：

```json
[
  {
    "call": 39,
    "rawReply": "{\"narration\":\"杜岩把别开的脸慢慢转回来，先看瓶子，又看何六压在腿上的手。他咽了口唾沫，嗓子干得发涩。\\\"行。搁何六身上，别塞我手里。\\\"他抬手在自己膝头按了一下，\\\"疼糊涂了，我怕自己抓起来一口灌完。\\\"\\n\\n何六这才松开杜岩的腿，伸手接过瓶子，对着窗光晃了晃，蜡封没拆。\\\"我先替你收着，等阿岑回来给她过一眼。她要是说这药不合用，我就原样还给林舟，你别争。\\\"杜岩闷闷应了一声，闭上眼靠回墙上。\\n\\n何六把瓶子塞进怀里贴身的布兜，转身从墙角拎起一捆麻绳，抖开看了看，又放下。\\\"担架不用你现扎，塔底柴房里有两根旧杠子。你下山走碎石道，过溪到桥头，队长若在，就只讲腿，别的一字别提。\\\"他说到这里停住，朝塔外西边抬了下下巴。那边矿洞方向隐约传来一阵闷响，像碎石滑落，又像有人在很深的地方敲。\\\"听见了吧？这一带这几天老这样。你跟队长提矿洞，他先问的就不是人了。\\\"\\n\\n杜岩睁开眼，声音低下去：\\\"何六，我那几个还在下面。\\\"何六没接，只把麻布往他腿下又垫正了些。\\n\\n风从窗口灌进来，吹得塔内的灰打着旋。何六把水囊推到林舟跟前：\\\"路上喝。天黑前你得带人回来，我这儿一个人抬不动他。\\\"\"}",
    "reason": "缺少action/options/updates必填字段；实际协议校验拒绝，自动纠错后才继续"
  }
]
```

GM 原始提案结构（完整原始请求、正文与回复见证据）：

```json
[
  {
    "call": 40,
    "action": {
      "type": "exchange_with_npc",
      "target": null,
      "arguments": [
        {
          "name": "npcId",
          "value": {
            "type": "text",
            "value": "duyan"
          }
        },
        {
          "name": "give",
          "value": {
            "type": "list",
            "value": [
              {
                "itemId": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb",
                "count": 1
              }
            ]
          }
        },
        {
          "name": "receive",
          "value": {
            "type": "list",
            "value": []
          }
        }
      ]
    },
    "disposition": "propose",
    "updates": {}
  }
]
```

接口输出（完整 GM 正文及本次确认事件）：

```json
{
  "httpStatus": 200,
  "streamTypes": [
    "started",
    "attempt_failed",
    "committed",
    "complete"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "narration": "林舟把话说得更清楚了些：不逼杜岩现在喝，药留在路上备用，瓶子不交出，交给何六替他管着，收不收一句话。\n\n何六这才把手从杜岩的腿上挪开。他在裤腿上蹭了蹭掌心，看着那只瓶子，语气比刚才缓和了一些：“放在我这儿，行。不过我不往他嘴里灌，什么时辰喝、喝多少，得让阿岑点头。她配药的时候说过，这类药水压疼、提神，人一清醒就想试腿，腿要是二次挪动了，比不喝还糟。”他补了一句，“我会盯着他，喝过药后按住他不让他乱动。”\n\n杜岩靠着墙没马上答话，喉头滚了一下。他抬眼看那瓶子，又看了看何六，说：“我不白拿你的。等我下得了矿，头一车煤算你的，或者折算铜币还你，你挑一个。”他随即皱眉，“不过话说在前头，现在别塞给我，我喝了要是犯糊涂，把这条腿再弄折一次，那才叫笑话。”\n\n窗洞外传来一阵风，麻布边角掀了掀。何六把伤腿上松开的布条重新勒紧，一边说：“那就这么搁着。瓶子留我腰袋里，谁也别动。”他抬眼看林舟，“你下山的事也别耽搁。队长在镇口桥头，担架要两个人抬，你一个人回来不够，得连人一起要来。还有，跟他别提矿洞里那些事，他听了先问的不是伤。”\n\n药瓶还攥在林舟手里，蜡封未拆。要交给何六，还得林舟自己点个头，这桩交换眼下只是一句话搁在半空，谁手里都还没动。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange_proposed",
      "subject": "player",
      "target": "duyan",
      "amount": 0,
      "outcome": "「杜岩」的交换方案已登记，等待玩家确认，双方资产尚未变化。玩家付出「基础药水」×1（使用时恢复 10 点生命；满血时不可使用），背包 3→2，获得无。",
      "details": {
        "receive": {
          "type": "list",
          "value": []
        },
        "npcId": {
          "type": "text",
          "value": "duyan"
        },
        "stage": {
          "type": "text",
          "value": "proposed"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb",
              "name": "基础药水",
              "category": "consumable",
              "effectSummary": "使用时恢复 10 点生命；满血时不可使用",
              "count": 1,
              "beforeCount": 3,
              "afterCount": 2
            }
          ]
        },
        "counterparty": {
          "type": "text",
          "value": "杜岩"
        },
        "exchangeId": {
          "type": "text",
          "value": "e05a3ddf-f87d-4d1a-a94b-d23c4036288e"
        }
      }
    }
  ]
}
```

该步前后权威状态：

```json
{
  "before": {
    "revision": 1,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "heliu",
      "duyan"
    ],
    "pendingExchange": null
  },
  "after": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "heliu",
      "duyan"
    ],
    "pendingExchange": "e05a3ddf-f87d-4d1a-a94b-d23c4036288e"
  }
}
```

证据：[完整输入输出与前后状态](../.evaluation/2026-12-11-off02-live/N7R/step-02.json)；[真实 GM 调用 039](../.evaluation/2026-12-11-off02-live/model-calls/039.json)；[真实 GM 调用 040](../.evaluation/2026-12-11-off02-live/model-calls/040.json)；[真实 GM 调用 041](../.evaluation/2026-12-11-off02-live/model-calls/041.json)；请求 ID：`582f39c2-b069-47af-af90-6f400e3a22f5`。

**步骤 3** · turnId=`94d8d8d3-695a-46a1-9fc9-af442143d4ab`

玩家入口输入：

```json
{
  "expectedRevision": 2,
  "playerInput": "确认赠送",
  "locale": "zh-CN",
  "choiceId": "confirm_npc_exchange:e05a3ddf-f87d-4d1a-a94b-d23c4036288e"
}
```

此步按服务端当前 choiceId 直执行，没有调用 GM 再猜动作；交付后 GM 只写结果。按钮在服务端规范为“确认交易”或“取消交易”，实际模型输入见原始调用证据。

接口输出（完整 GM 正文及本次确认事件）：

```json
{
  "httpStatus": 200,
  "streamTypes": [
    "started",
    "committed",
    "complete"
  ],
  "needsInput": false,
  "receiptOnly": false,
  "narration": "林舟点了头，把瓶子递过去。何六接在手里，先举到窗洞的光下看蜡封，指头在封口上抹了一圈，确认没裂，才解开腰袋的绳扣，把瓶子竖着塞进去，又系紧两圈。他拍了拍袋口：“在我这儿，旁人别去翻。等阿岑点头才开。”\n\n杜岩靠着墙看完了这一串动作，才把目光收回来。“行，我不白拿。”他喘了一口气，声音还是硬的，“等我下得了矿，头一车煤算你的。你要嫌煤沉，就折算铜币，到时候你挑。”他把伤腿往麻布垫里挪了挪，眉毛又是抽了一下，“现在别往我嘴里塞，喝了犯糊涂去试腿，那才叫笑话。”\n\n“你记住了就好。”何六蹲回去，把松开的布条重新勒紧，手掌贴着杜岩的小腿外侧按住，“骨头断在这，抬的时候得整块托，脚踝和膝头都不能打弯。”他抬头看林舟，“我留在这儿盯着他，一步也不动他。你去桥头，把这句原样带给队长：担架要两个人抬，得连人一起过来，你一个人回来没用。”\n\n他停了停，又添一句：“矿洞的事别提。他要是先问起那一带，你就说你是来求人手的，别的等他到了再说。”\n\n杜岩闭上眼，额头靠在墙上，汗把墙灰洇出一小片深色。何六把麻布的一角掖到他膝下，屋里的风从窗洞吹进来，把地上的碎草屑卷了一转。药瓶在何六腰袋里，蜡封仍未拆。\n\n出塔的路就在脚下，碎石道一路下坡，过了溪才到镇口。从这儿动身，晌午前能赶到桥头，只是来回一趟，杜岩这条腿还得在塔里再搁上小半个时辰。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "npc_exchange",
      "subject": "player",
      "target": "duyan",
      "amount": 1,
      "outcome": "与「杜岩」完成交易：玩家交付「基础药水」×1（使用时恢复 10 点生命；满血时不可使用），背包 3→2；获得无。本次只交接物品，不应用药品或食品效果，不再扣第二次。",
      "details": {
        "receive": {
          "type": "list",
          "value": []
        },
        "npcId": {
          "type": "text",
          "value": "duyan"
        },
        "stage": {
          "type": "text",
          "value": "completed"
        },
        "give": {
          "type": "list",
          "value": [
            {
              "itemId": "e941d3cc-043c-4edf-96f3-2a89a9c2acbb",
              "name": "基础药水",
              "category": "consumable",
              "effectSummary": "使用时恢复 10 点生命；满血时不可使用",
              "count": 1,
              "beforeCount": 3,
              "afterCount": 2
            }
          ]
        },
        "exchangeId": {
          "type": "text",
          "value": "e05a3ddf-f87d-4d1a-a94b-d23c4036288e"
        },
        "counterparty": {
          "type": "text",
          "value": "杜岩"
        }
      }
    }
  ]
}
```

该步前后权威状态：

```json
{
  "before": {
    "revision": 2,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "heliu",
      "duyan"
    ],
    "pendingExchange": "e05a3ddf-f87d-4d1a-a94b-d23c4036288e"
  },
  "after": {
    "revision": 3,
    "HP": "20/34",
    "SP": "7/10",
    "day": 1,
    "period": "morning",
    "battle": null,
    "hungry": false,
    "npcs": [
      "acen",
      "heliu",
      "duyan"
    ],
    "pendingExchange": null
  }
}
```

证据：[完整输入输出与前后状态](../.evaluation/2026-12-11-off02-live/N7R/step-03.json)；[真实 GM 调用 043](../.evaluation/2026-12-11-off02-live/model-calls/043.json)；请求 ID：`8a27d653-6e13-41ad-ade0-6fc4a9e09ee2`。

## 费用、调用与重试

价格核对日期为 2026-12-11，[DeepSeek 官方价格](https://api-docs.deepseek.com/zh-cn/quick_start/pricing/)：Flash 峰时每百万输入未缓存 2 元、命中 0.04 元、输出 8 元。所有样本、纠错、复测和在途请求共用同一账本，不因重启隔离服务而清零。

- 调用前最坏总预留：`50 × ((60000+1024)×2 + 8192×8)/1000000 = 9.3792` 元；逐次发起前还检查“已计费上界 + 在途预留 + 下一次最大消耗 ≤ 9.5 元”。
- 共 43 次真实模型调用，其中 N3R/N7R 定向复测 9 次；HTTP 全部成功，流中协议/规则自动纠错 1 次。复测属于缺陷修复后验证，单独记录，不混作自动重试。
- 输入 191,157 tokens（其中缓存命中 109,440），输出 38,574 tokens；输出已含 reasoning 18,988 tokens，不另重复计费。
- 按实际 usage、峰时缓存价估算 **¥0.4764036**；全部输入视为未缓存的保守费用上界 **¥0.690906**；在途预留 0。没有供应商账单回执，故不把估算称为已对账实扣。

| 调用 | 输入 token | 缓存 token | 输出 token | 保守费用上界/元 |
| --- | ---: | ---: | ---: | ---: |
| [1](../.evaluation/2026-12-11-off02-live/model-calls/001.json) | 6121 | 2048 | 692 | 0.017778 |
| [2](../.evaluation/2026-12-11-off02-live/model-calls/002.json) | 3181 | 0 | 578 | 0.010986 |
| [3](../.evaluation/2026-12-11-off02-live/model-calls/003.json) | 3269 | 1152 | 493 | 0.010482 |
| [4](../.evaluation/2026-12-11-off02-live/model-calls/004.json) | 6146 | 4736 | 984 | 0.020164 |
| [5](../.evaluation/2026-12-11-off02-live/model-calls/005.json) | 3144 | 1152 | 1084 | 0.014960 |
| [6](../.evaluation/2026-12-11-off02-live/model-calls/006.json) | 6149 | 4736 | 473 | 0.016082 |
| [7](../.evaluation/2026-12-11-off02-live/model-calls/007.json) | 6414 | 4736 | 668 | 0.018172 |
| [8](../.evaluation/2026-12-11-off02-live/model-calls/008.json) | 3259 | 1152 | 1429 | 0.017950 |
| [9](../.evaluation/2026-12-11-off02-live/model-calls/009.json) | 3157 | 1152 | 609 | 0.011186 |
| [10](../.evaluation/2026-12-11-off02-live/model-calls/010.json) | 6168 | 4736 | 893 | 0.019480 |
| [11](../.evaluation/2026-12-11-off02-live/model-calls/011.json) | 3211 | 1152 | 545 | 0.010782 |
| [12](../.evaluation/2026-12-11-off02-live/model-calls/012.json) | 6181 | 4736 | 1142 | 0.021498 |
| [13](../.evaluation/2026-12-11-off02-live/model-calls/013.json) | 3236 | 1152 | 725 | 0.012272 |
| [14](../.evaluation/2026-12-11-off02-live/model-calls/014.json) | 6165 | 4736 | 1148 | 0.021514 |
| [15](../.evaluation/2026-12-11-off02-live/model-calls/015.json) | 3207 | 1152 | 595 | 0.011174 |
| [16](../.evaluation/2026-12-11-off02-live/model-calls/016.json) | 6163 | 4736 | 806 | 0.018774 |
| [17](../.evaluation/2026-12-11-off02-live/model-calls/017.json) | 3378 | 1152 | 1154 | 0.015988 |
| [18](../.evaluation/2026-12-11-off02-live/model-calls/018.json) | 3152 | 1152 | 1442 | 0.017840 |
| [19](../.evaluation/2026-12-11-off02-live/model-calls/019.json) | 6236 | 4736 | 881 | 0.019520 |
| [20](../.evaluation/2026-12-11-off02-live/model-calls/020.json) | 3081 | 1152 | 933 | 0.013626 |
| [21](../.evaluation/2026-12-11-off02-live/model-calls/021.json) | 6247 | 4736 | 335 | 0.015174 |
| [22](../.evaluation/2026-12-11-off02-live/model-calls/022.json) | 6087 | 4736 | 951 | 0.019782 |
| [23](../.evaluation/2026-12-11-off02-live/model-calls/023.json) | 2617 | 1152 | 2873 | 0.028218 |
| [24](../.evaluation/2026-12-11-off02-live/model-calls/024.json) | 3357 | 1408 | 520 | 0.010874 |
| [25](../.evaluation/2026-12-11-off02-live/model-calls/025.json) | 6359 | 4736 | 950 | 0.020318 |
| [26](../.evaluation/2026-12-11-off02-live/model-calls/026.json) | 3370 | 1152 | 932 | 0.014196 |
| [27](../.evaluation/2026-12-11-off02-live/model-calls/027.json) | 6558 | 4736 | 849 | 0.019908 |
| [28](../.evaluation/2026-12-11-off02-live/model-calls/028.json) | 3405 | 1152 | 768 | 0.012954 |
| [29](../.evaluation/2026-12-11-off02-live/model-calls/029.json) | 3337 | 1408 | 475 | 0.010474 |
| [30](../.evaluation/2026-12-11-off02-live/model-calls/030.json) | 3244 | 1280 | 677 | 0.011904 |
| [31](../.evaluation/2026-12-11-off02-live/model-calls/031.json) | 3415 | 1280 | 539 | 0.011142 |
| [32](../.evaluation/2026-12-11-off02-live/model-calls/032.json) | 3172 | 1280 | 457 | 0.010000 |
| [33](../.evaluation/2026-12-11-off02-live/model-calls/033.json) | 3239 | 1280 | 552 | 0.010894 |
| [34](../.evaluation/2026-12-11-off02-live/model-calls/034.json) | 3585 | 1408 | 656 | 0.012418 |
| [35](../.evaluation/2026-12-11-off02-live/model-calls/035.json) | 6165 | 6016 | 908 | 0.019594 |
| [36](../.evaluation/2026-12-11-off02-live/model-calls/036.json) | 3406 | 0 | 1006 | 0.014860 |
| [37](../.evaluation/2026-12-11-off02-live/model-calls/037.json) | 6087 | 5888 | 977 | 0.019990 |
| [38](../.evaluation/2026-12-11-off02-live/model-calls/038.json) | 2695 | 1280 | 1840 | 0.020110 |
| [39](../.evaluation/2026-12-11-off02-live/model-calls/039.json) | 6581 | 4736 | 1414 | 0.024474 |
| [40](../.evaluation/2026-12-11-off02-live/model-calls/040.json) | 6626 | 4480 | 1711 | 0.026940 |
| [41](../.evaluation/2026-12-11-off02-live/model-calls/041.json) | 3470 | 1280 | 679 | 0.012372 |
| [42](../.evaluation/2026-12-11-off02-live/model-calls/042.json) | 3421 | 1280 | 310 | 0.009322 |
| [43](../.evaluation/2026-12-11-off02-live/model-calls/043.json) | 3696 | 1280 | 921 | 0.014760 |

## 覆盖与结论限制

| 验收要求 | 证据范围 |
| --- | --- |
| AC-01/02/04/05/06/07/09 | 真实 D1/N1至N6；专项规则测试补满血、饥饿、零数量移除与同质双向交付 |
| AC-03/17/18 | 真实 N1/N7 与 N3R/N7R 定向复测；首轮正文失败如上保留 |
| AC-08 | N1/N6 提问后修订、资产、HP/SP、时间和战斗状态不变，再自然语言回答；未做所有模糊数量和来源措辞穷举 |
| AC-10/11/12/13/15/16 | 主要为协议/引擎 mock 与集成测试；真实 D2 取消，真实 D3 旧卡拒绝；未选引擎沿用既有边界，未另开真实模型样本 |
| AC-14 | 真实 D3 同回合重连/旧卡零新增调用；模型连续失败后的系统回执只在离线 mock 验证 |

没有开展长局、多人战斗、所有物品/币制/来源措辞、真实磁盘故障、供应商欠费或所有设备的穷举测试。NPC 服药的独立数值系统、报酬合同和 GM 自由叙事的整体一致性不在本次实现范围。

GM 仍可能加入承诺、伤情或人物口气等非结算剧情；例如 N7R 杜岩自行提及以后用煤报答，未产生当前或未来的权威资产承诺。N1 收药后 NPC 选择暂缓服用，未模拟玩家自动喝药，也未额外扣食品。本报告只判定授权交付、阶段、数量及实际规则效果，不能把资产正确扩大为所有正文事实都正确。

所有详细证据为原始数据或构建日志，本文件是本次唯一汇总报告。认证头、真实 API Key 与上游错误自由文本均未写入评测证据。

# OFF-01 实现、构建与玩家入口验收报告

日期：2026-12-10。**历史 mock 报告：不作为用户要求的真实 GM 验收；其中近期交易事实方案已撤销，最新结果见[真实 GM 报告](off-01-live-player-entry-report.md)。**

三个需求已实现：统一背包、OFF-01 精确使用、角色对象与规则服务拆分。人物对白着色保持独立需求，本期未实现。

## 执行结果

后端 `./mvnw.cmd package`：BUILD SUCCESS；共 185 项测试，184 项通过、1 项跳过、0 失败、0 错误。跳过的是需要 `AIGAME_LIVE_ARK_TEST_KEY` 的真实 Seedream 图片测试，与 OFF-01 无关。前端 `npm run build` 的 vue-tsc 和 Vite 均通过。

新增统一背包与规则边界测试 15 项；指定的玩家入口验收为 3 组直执行、7 组自然语言 mock，10/10 通过。3+7 是十个独立存档场景，N4 另含回答澄清，D1/N7 另含同 turnId 重连。

证据：[后端构建日志](../.evaluation/2026-12-10-off01/backend-package.log)、[前端构建日志](../.evaluation/2026-12-10-off01/frontend-build.log)、[逐组完整 JSON](../.evaluation/2026-12-10-off01/player-entry-results.json)、[机器可读汇总](../.evaluation/2026-12-10-off01/verification-summary.json)。

## 测试边界与方法

使用 MockMvc 调用前端实际使用的 `POST /api/games/{gameId}/narration/turns/{turnId}` SSE 入口。真实执行控制器、协议校验、应用编排、AP 引擎、文件存档与重连恢复；仅 NarrativeProvider 返回确定性 mock 回复。直执行提交真实 choiceId 和 expectedRevision，服务端按当前状态重新绑定动作。未使用浏览器自动点击，也未调用付费模型。

每组先通过实际同步 HTTP 提案与确认交易买药，NPC 没有库存或余额；其确认事件写入真实时间线。模型收到当前背包与服务端近期确认交易事实，本报告 JSON 保留每次 mock 调用的原文、快照、历史与返回值。

基础事实：HP 20/34，基础药水三瓶（每瓶恢复10、满血不可用），买入药两份（每份恢复5），干粮两份及铜币；装备沿用开局。D3/N5 另从不同 NPC 买入同质药一份并买入同名恢复20药一份，验证同质药合并为三份且保留 ID、异效药独立。D2 的治疗与敌方随后伤害分别核对。

所有模型回复是测试桩预设，不是模型自行识别；“来源指代通过”表示上下文送达、模拟意图通过协议并正确结算。没有真实供应商 token 消耗或账单，模型费用为人民币0元；不能据此报告真实识别率。

## 十组结果概览

| 组 | 场景 | 主要输出 | 结论 |
| --- | --- | --- | --- |
| D1 | 非战斗指定山草药剂与重连 | HP 20→25；修订 2→3 | PASS |
| D2 | 战斗指定药品、AP 与轮转 | HP 20→24；修订 2→3 | PASS |
| D3 | 同名不同效果精确选择与恢复上限 | HP 20→34；修订 6→7 | PASS |
| N1 | 原始山草药剂来源指代 | HP 20→25；修订 2→3 | PASS |
| N2 | 原始疗伤药来源指代 | HP 20→25；修订 2→3 | PASS |
| N3 | 反向指定基础药水 | HP 20→30；修订 2→3 | PASS |
| N4 | 歧义澄清与补充回答 | HP 20→20；修订 2→2；needsInput=true，无消耗 | PASS |
| N5 | 跨 NPC 同质合并后按效果指定 | HP 20→25；修订 6→7 | PASS |
| N6 | 未知物品 ID 拒绝后澄清 | HP 20→20；修订 2→2；needsInput=true，无消耗 | PASS |
| N7 | 结算后描写失败与同回合重连 | HP 20→25；修订 2→3；receiptOnly=true | PASS |

## 逐组输入、输出与结论

### D1：非战斗指定山草药剂与重连

HTTP 输入：

```json
{
  "expectedRevision": 2,
  "playerInput": "点击山草药剂条目的立即使用一份",
  "locale": "zh-CN",
  "choiceId": "use_item:e572885d-b1f4-4046-8688-669b5082d693"
}
```

模型桩输出（保留动作、澄清或异常；confirmOnly=true 表示仅描写已结算结果）：

```json
{
  "confirmedOnly": true,
  "mockOutput": {
    "narration": "依据本轮确认事件完成描写。",
    "action": null,
    "options": [
      "查看背包",
      "继续前进",
      "观察周围"
    ],
    "updates": {},
    "disposition": "propose"
  }
}
```

接口输出摘要（完整 SSE、快照、背包与输入 ID 见 JSON 对应组）：

```json
{
  "terminalType": "complete",
  "needsInput": false,
  "receiptOnly": false,
  "narration": "依据本轮确认事件完成描写。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "use_item",
      "subject": "player",
      "target": "e572885d-b1f4-4046-8688-669b5082d693",
      "amount": 5,
      "outcome": "使用「山草药剂」（ID：e572885d-b1f4-4046-8688-669b5082d693）×1，恢复 5 点生命和 0 点法力。",
      "details": {
        "hpRecovery": {
          "type": "integer",
          "value": 5
        },
        "spRecovery": {
          "type": "integer",
          "value": 0
        },
        "count": {
          "type": "integer",
          "value": 1
        },
        "itemName": {
          "type": "text",
          "value": "山草药剂"
        },
        "itemId": {
          "type": "text",
          "value": "e572885d-b1f4-4046-8688-669b5082d693"
        }
      }
    }
  ],
  "revision": 3
}
```

状态：HP 20→25；修订 2→3。

药品使用前：基础药水（HP+10）×3；山草药剂（HP+5）×2。

药品使用后：基础药水（HP+10）×3；山草药剂（HP+5）×1。

结论：**PASS**。仅指定物品 count 减一，其他物品不变；实际恢复与 effects 一致；只推进一次修订；战斗组额外验证 AP、轮转与玩家生命同步。 同 turnId 重连结果一致，没有重复扣药或保存。

### D2：战斗指定药品、AP 与轮转

HTTP 输入：

```json
{
  "expectedRevision": 2,
  "playerInput": "战斗中点击山草药剂立即使用一份",
  "locale": "zh-CN",
  "choiceId": "use_item:10eb0944-8c3e-4794-a748-b18bc4c6dabd"
}
```

模型桩输出（保留动作、澄清或异常；confirmOnly=true 表示仅描写已结算结果）：

```json
{
  "confirmedOnly": true,
  "mockOutput": {
    "narration": "依据本轮确认事件完成描写。",
    "action": null,
    "options": [
      "查看背包",
      "继续前进",
      "观察周围"
    ],
    "updates": {},
    "disposition": "propose"
  }
}
```

接口输出摘要（完整 SSE、快照、背包与输入 ID 见 JSON 对应组）：

```json
{
  "terminalType": "complete",
  "needsInput": false,
  "receiptOnly": false,
  "narration": "依据本轮确认事件完成描写。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "battle_action",
      "subject": "player",
      "target": "player",
      "amount": 5,
      "outcome": "旅人使用「山草药剂」，消耗 1 点行动力、0 点法力。使用「山草药剂」（ID：10eb0944-8c3e-4794-a748-b18bc4c6dabd）×1，恢复 5 点生命和 0 点法力。恢复 5 点生命。",
      "details": {
        "hpRecovery": {
          "type": "integer",
          "value": 5
        },
        "spRecovery": {
          "type": "integer",
          "value": 0
        },
        "count": {
          "type": "integer",
          "value": 1
        },
        "itemName": {
          "type": "text",
          "value": "山草药剂"
        },
        "itemId": {
          "type": "text",
          "value": "10eb0944-8c3e-4794-a748-b18bc4c6dabd"
        }
      }
    },
    {
      "domain": "ap",
      "type": "battle_turn",
      "subject": "enemy-1",
      "target": "",
      "amount": 1,
      "outcome": "第 1 轮，轮到「普通野兽」行动。"
    },
    {
      "domain": "ap",
      "type": "battle_action",
      "subject": "enemy-1",
      "target": "player",
      "amount": 1,
      "outcome": "普通野兽使用「普通攻击」，消耗 2 点行动力、0 点法力。对「旅人」造成 1 点伤害。"
    },
    {
      "domain": "ap",
      "type": "battle_turn",
      "subject": "player",
      "target": "",
      "amount": 2,
      "outcome": "第 2 轮，轮到「旅人」行动。"
    }
  ],
  "revision": 3
}
```

状态：HP 20→24；修订 2→3。

药品使用前：基础药水（HP+10）×3；山草药剂（HP+5）×2。

药品使用后：基础药水（HP+10）×3；山草药剂（HP+5）×1。

战斗输出：治疗事件明确恢复5；敌方随后攻击造成1点伤害，所以最终 HP 为24。玩家 AP 8→7，轮次 1→2，日志中的 itemUse 与确认事件 ID 一致。

结论：**PASS**。仅指定物品 count 减一，其他物品不变；实际恢复与 effects 一致；只推进一次修订；战斗组额外验证 AP、轮转与玩家生命同步。

### D3：同名不同效果精确选择与恢复上限

HTTP 输入：

```json
{
  "expectedRevision": 6,
  "playerInput": "点击同名但恢复20的山草药剂",
  "locale": "zh-CN",
  "choiceId": "use_item:29f75a56-225e-4133-88e6-2b85e4fbf6ec"
}
```

模型桩输出（保留动作、澄清或异常；confirmOnly=true 表示仅描写已结算结果）：

```json
{
  "confirmedOnly": true,
  "mockOutput": {
    "narration": "依据本轮确认事件完成描写。",
    "action": null,
    "options": [
      "查看背包",
      "继续前进",
      "观察周围"
    ],
    "updates": {},
    "disposition": "propose"
  }
}
```

接口输出摘要（完整 SSE、快照、背包与输入 ID 见 JSON 对应组）：

```json
{
  "terminalType": "complete",
  "needsInput": false,
  "receiptOnly": false,
  "narration": "依据本轮确认事件完成描写。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "use_item",
      "subject": "player",
      "target": "29f75a56-225e-4133-88e6-2b85e4fbf6ec",
      "amount": 14,
      "outcome": "使用「山草药剂」（ID：29f75a56-225e-4133-88e6-2b85e4fbf6ec）×1，恢复 14 点生命和 0 点法力。",
      "details": {
        "hpRecovery": {
          "type": "integer",
          "value": 14
        },
        "spRecovery": {
          "type": "integer",
          "value": 0
        },
        "count": {
          "type": "integer",
          "value": 1
        },
        "itemName": {
          "type": "text",
          "value": "山草药剂"
        },
        "itemId": {
          "type": "text",
          "value": "29f75a56-225e-4133-88e6-2b85e4fbf6ec"
        }
      }
    }
  ],
  "revision": 7
}
```

状态：HP 20→34；修订 6→7。

药品使用前：基础药水（HP+10）×3；山草药剂（HP+5）×3；山草药剂（HP+20）×1。

药品使用后：基础药水（HP+10）×3；山草药剂（HP+5）×3。

结论：**PASS**。仅指定物品 count 减一，其他物品不变；实际恢复与 effects 一致；只推进一次修订；战斗组额外验证 AP、轮转与玩家生命同步。

### N1：原始山草药剂来源指代

HTTP 输入：

```json
{
  "expectedRevision": 2,
  "playerInput": "我服一份向杜衡买的山草药剂，处理腰侧刚添的伤，继续持剑留意野兽。",
  "locale": "zh-CN"
}
```

模型桩输出（保留动作、澄清或异常；confirmOnly=true 表示仅描写已结算结果）：

```json
{
  "confirmedOnly": false,
  "mockOutput": {
    "narration": "准备按玩家意图执行，效果以结算为准。",
    "action": {
      "type": "use_item",
      "target": "",
      "arguments": [
        {
          "name": "itemId",
          "value": {
            "type": "text",
            "value": "45000169-8ac7-4428-9cac-451cb668f4d9"
          }
        }
      ]
    },
    "options": [
      "查看背包",
      "继续前进",
      "观察周围"
    ],
    "updates": {},
    "disposition": "propose"
  }
}
```

```json
{
  "confirmedOnly": true,
  "mockOutput": {
    "narration": "依据本轮确认事件完成描写。",
    "action": null,
    "options": [
      "查看背包",
      "继续前进",
      "观察周围"
    ],
    "updates": {},
    "disposition": "propose"
  }
}
```

接口输出摘要（完整 SSE、快照、背包与输入 ID 见 JSON 对应组）：

```json
{
  "terminalType": "complete",
  "needsInput": false,
  "receiptOnly": false,
  "narration": "依据本轮确认事件完成描写。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "use_item",
      "subject": "player",
      "target": "45000169-8ac7-4428-9cac-451cb668f4d9",
      "amount": 5,
      "outcome": "使用「山草药剂」（ID：45000169-8ac7-4428-9cac-451cb668f4d9）×1，恢复 5 点生命和 0 点法力。",
      "details": {
        "hpRecovery": {
          "type": "integer",
          "value": 5
        },
        "spRecovery": {
          "type": "integer",
          "value": 0
        },
        "count": {
          "type": "integer",
          "value": 1
        },
        "itemName": {
          "type": "text",
          "value": "山草药剂"
        },
        "itemId": {
          "type": "text",
          "value": "45000169-8ac7-4428-9cac-451cb668f4d9"
        }
      }
    }
  ],
  "revision": 3
}
```

状态：HP 20→25；修订 2→3。

药品使用前：基础药水（HP+10）×3；山草药剂（HP+5）×2。

药品使用后：基础药水（HP+10）×3；山草药剂（HP+5）×1。

结论：**PASS**。仅指定物品 count 减一，其他物品不变；实际恢复与 effects 一致；只推进一次修订；战斗组额外验证 AP、轮转与玩家生命同步。

### N2：原始疗伤药来源指代

HTTP 输入：

```json
{
  "expectedRevision": 2,
  "playerInput": "我用一份杜衡卖的疗伤药处理前臂伤口，站稳堤面继续防备它。",
  "locale": "zh-CN"
}
```

模型桩输出（保留动作、澄清或异常；confirmOnly=true 表示仅描写已结算结果）：

```json
{
  "confirmedOnly": false,
  "mockOutput": {
    "narration": "准备按玩家意图执行，效果以结算为准。",
    "action": {
      "type": "use_item",
      "target": "",
      "arguments": [
        {
          "name": "itemId",
          "value": {
            "type": "text",
            "value": "1bb2429d-cbb8-4e80-8f70-618d4af0de92"
          }
        }
      ]
    },
    "options": [
      "查看背包",
      "继续前进",
      "观察周围"
    ],
    "updates": {},
    "disposition": "propose"
  }
}
```

```json
{
  "confirmedOnly": true,
  "mockOutput": {
    "narration": "依据本轮确认事件完成描写。",
    "action": null,
    "options": [
      "查看背包",
      "继续前进",
      "观察周围"
    ],
    "updates": {},
    "disposition": "propose"
  }
}
```

接口输出摘要（完整 SSE、快照、背包与输入 ID 见 JSON 对应组）：

```json
{
  "terminalType": "complete",
  "needsInput": false,
  "receiptOnly": false,
  "narration": "依据本轮确认事件完成描写。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "use_item",
      "subject": "player",
      "target": "1bb2429d-cbb8-4e80-8f70-618d4af0de92",
      "amount": 5,
      "outcome": "使用「疗伤药」（ID：1bb2429d-cbb8-4e80-8f70-618d4af0de92）×1，恢复 5 点生命和 0 点法力。",
      "details": {
        "hpRecovery": {
          "type": "integer",
          "value": 5
        },
        "spRecovery": {
          "type": "integer",
          "value": 0
        },
        "count": {
          "type": "integer",
          "value": 1
        },
        "itemName": {
          "type": "text",
          "value": "疗伤药"
        },
        "itemId": {
          "type": "text",
          "value": "1bb2429d-cbb8-4e80-8f70-618d4af0de92"
        }
      }
    }
  ],
  "revision": 3
}
```

状态：HP 20→25；修订 2→3。

药品使用前：基础药水（HP+10）×3；疗伤药（HP+5）×2。

药品使用后：基础药水（HP+10）×3；疗伤药（HP+5）×1。

结论：**PASS**。仅指定物品 count 减一，其他物品不变；实际恢复与 effects 一致；只推进一次修订；战斗组额外验证 AP、轮转与玩家生命同步。

### N3：反向指定基础药水

HTTP 输入：

```json
{
  "expectedRevision": 2,
  "playerInput": "我喝一瓶开局带的基础药水，山草药剂不要动。",
  "locale": "zh-CN"
}
```

模型桩输出（保留动作、澄清或异常；confirmOnly=true 表示仅描写已结算结果）：

```json
{
  "confirmedOnly": false,
  "mockOutput": {
    "narration": "准备按玩家意图执行，效果以结算为准。",
    "action": {
      "type": "use_item",
      "target": "",
      "arguments": [
        {
          "name": "itemId",
          "value": {
            "type": "text",
            "value": "015d6385-2f10-4553-9d54-8d3a455cbf98"
          }
        }
      ]
    },
    "options": [
      "查看背包",
      "继续前进",
      "观察周围"
    ],
    "updates": {},
    "disposition": "propose"
  }
}
```

```json
{
  "confirmedOnly": true,
  "mockOutput": {
    "narration": "依据本轮确认事件完成描写。",
    "action": null,
    "options": [
      "查看背包",
      "继续前进",
      "观察周围"
    ],
    "updates": {},
    "disposition": "propose"
  }
}
```

接口输出摘要（完整 SSE、快照、背包与输入 ID 见 JSON 对应组）：

```json
{
  "terminalType": "complete",
  "needsInput": false,
  "receiptOnly": false,
  "narration": "依据本轮确认事件完成描写。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "use_item",
      "subject": "player",
      "target": "015d6385-2f10-4553-9d54-8d3a455cbf98",
      "amount": 10,
      "outcome": "使用「基础药水」（ID：015d6385-2f10-4553-9d54-8d3a455cbf98）×1，恢复 10 点生命和 0 点法力。",
      "details": {
        "hpRecovery": {
          "type": "integer",
          "value": 10
        },
        "spRecovery": {
          "type": "integer",
          "value": 0
        },
        "count": {
          "type": "integer",
          "value": 1
        },
        "itemName": {
          "type": "text",
          "value": "基础药水"
        },
        "itemId": {
          "type": "text",
          "value": "015d6385-2f10-4553-9d54-8d3a455cbf98"
        }
      }
    }
  ],
  "revision": 3
}
```

状态：HP 20→30；修订 2→3。

药品使用前：基础药水（HP+10）×3；山草药剂（HP+5）×2。

药品使用后：基础药水（HP+10）×2；山草药剂（HP+5）×2。

结论：**PASS**。仅指定物品 count 减一，其他物品不变；实际恢复与 effects 一致；只推进一次修订；战斗组额外验证 AP、轮转与玩家生命同步。

### N4：歧义澄清与补充回答

HTTP 输入：

```json
{
  "expectedRevision": 2,
  "playerInput": "我喝点药。",
  "locale": "zh-CN"
}
```

模型桩输出（保留动作、澄清或异常；confirmOnly=true 表示仅描写已结算结果）：

```json
{
  "confirmedOnly": false,
  "mockOutput": {
    "narration": "请先确定要使用哪一种药；当前没有发生消耗。",
    "action": null,
    "options": [
      "查看背包",
      "选择具体药品",
      "暂不使用"
    ],
    "updates": {},
    "disposition": "needs_input"
  }
}
```

```json
{
  "confirmedOnly": false,
  "mockOutput": {
    "narration": "准备按玩家意图执行，效果以结算为准。",
    "action": {
      "type": "use_item",
      "target": "",
      "arguments": [
        {
          "name": "itemId",
          "value": {
            "type": "text",
            "value": "ff2cce92-71c6-401c-a2a6-80f43a0f6731"
          }
        }
      ]
    },
    "options": [
      "查看背包",
      "继续前进",
      "观察周围"
    ],
    "updates": {},
    "disposition": "propose"
  }
}
```

```json
{
  "confirmedOnly": true,
  "mockOutput": {
    "narration": "依据本轮确认事件完成描写。",
    "action": null,
    "options": [
      "查看背包",
      "继续前进",
      "观察周围"
    ],
    "updates": {},
    "disposition": "propose"
  }
}
```

接口输出摘要（完整 SSE、快照、背包与输入 ID 见 JSON 对应组）：

```json
{
  "terminalType": "complete",
  "needsInput": true,
  "receiptOnly": false,
  "narration": "请先确定要使用哪一种药；当前没有发生消耗。",
  "confirmedEvents": [],
  "revision": 2
}
```

状态：HP 20→20；修订 2→2。

药品使用前：基础药水（HP+10）×3；山草药剂（HP+5）×2。

药品使用后：基础药水（HP+10）×3；山草药剂（HP+5）×2。

补充回答的实际输入与输出：

```json
{
  "input": {
    "expectedRevision": 2,
    "playerInput": "就用一份山草药剂"
  },
  "output": {
    "narration": "依据本轮确认事件完成描写。",
    "needsInput": false,
    "confirmedEvents": [
      {
        "domain": "ap",
        "type": "use_item",
        "subject": "player",
        "target": "ff2cce92-71c6-401c-a2a6-80f43a0f6731",
        "amount": 5,
        "outcome": "使用「山草药剂」（ID：ff2cce92-71c6-401c-a2a6-80f43a0f6731）×1，恢复 5 点生命和 0 点法力。",
        "details": {
          "hpRecovery": {
            "type": "integer",
            "value": 5
          },
          "spRecovery": {
            "type": "integer",
            "value": 0
          },
          "count": {
            "type": "integer",
            "value": 1
          },
          "itemName": {
            "type": "text",
            "value": "山草药剂"
          },
          "itemId": {
            "type": "text",
            "value": "ff2cce92-71c6-401c-a2a6-80f43a0f6731"
          }
        }
      }
    ]
  },
  "revision": 3,
  "hp": 25
}
```

回答澄清后仍有前文，只结算一次正确药品。

结论：**PASS**。澄清返回 needsInput；物品、HP、AP、战斗游标、修订均不变；未用替代品。

### N5：跨 NPC 同质合并后按效果指定

HTTP 输入：

```json
{
  "expectedRevision": 6,
  "playerInput": "用一份恢复五点的山草药剂，恢复二十点的那份留着。",
  "locale": "zh-CN"
}
```

模型桩输出（保留动作、澄清或异常；confirmOnly=true 表示仅描写已结算结果）：

```json
{
  "confirmedOnly": false,
  "mockOutput": {
    "narration": "准备按玩家意图执行，效果以结算为准。",
    "action": {
      "type": "use_item",
      "target": "",
      "arguments": [
        {
          "name": "itemId",
          "value": {
            "type": "text",
            "value": "606412c0-8ab0-4fea-b2cc-250992261fb3"
          }
        }
      ]
    },
    "options": [
      "查看背包",
      "继续前进",
      "观察周围"
    ],
    "updates": {},
    "disposition": "propose"
  }
}
```

```json
{
  "confirmedOnly": true,
  "mockOutput": {
    "narration": "依据本轮确认事件完成描写。",
    "action": null,
    "options": [
      "查看背包",
      "继续前进",
      "观察周围"
    ],
    "updates": {},
    "disposition": "propose"
  }
}
```

接口输出摘要（完整 SSE、快照、背包与输入 ID 见 JSON 对应组）：

```json
{
  "terminalType": "complete",
  "needsInput": false,
  "receiptOnly": false,
  "narration": "依据本轮确认事件完成描写。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "use_item",
      "subject": "player",
      "target": "606412c0-8ab0-4fea-b2cc-250992261fb3",
      "amount": 5,
      "outcome": "使用「山草药剂」（ID：606412c0-8ab0-4fea-b2cc-250992261fb3）×1，恢复 5 点生命和 0 点法力。",
      "details": {
        "hpRecovery": {
          "type": "integer",
          "value": 5
        },
        "spRecovery": {
          "type": "integer",
          "value": 0
        },
        "count": {
          "type": "integer",
          "value": 1
        },
        "itemName": {
          "type": "text",
          "value": "山草药剂"
        },
        "itemId": {
          "type": "text",
          "value": "606412c0-8ab0-4fea-b2cc-250992261fb3"
        }
      }
    }
  ],
  "revision": 7
}
```

状态：HP 20→25；修订 6→7。

药品使用前：基础药水（HP+10）×3；山草药剂（HP+5）×3；山草药剂（HP+20）×1。

药品使用后：基础药水（HP+10）×3；山草药剂（HP+5）×2；山草药剂（HP+20）×1。

结论：**PASS**。仅指定物品 count 减一，其他物品不变；实际恢复与 effects 一致；只推进一次修订；战斗组额外验证 AP、轮转与玩家生命同步。

### N6：未知物品 ID 拒绝后澄清

HTTP 输入：

```json
{
  "expectedRevision": 2,
  "playerInput": "用我已经没有的解毒剂，别动其他药。",
  "locale": "zh-CN"
}
```

模型桩输出（保留动作、澄清或异常；confirmOnly=true 表示仅描写已结算结果）：

```json
{
  "confirmedOnly": false,
  "mockOutput": {
    "narration": "准备按玩家意图执行，效果以结算为准。",
    "action": {
      "type": "use_item",
      "target": "",
      "arguments": [
        {
          "name": "itemId",
          "value": {
            "type": "text",
            "value": "missing_antidote"
          }
        }
      ]
    },
    "options": [
      "查看背包",
      "继续前进",
      "观察周围"
    ],
    "updates": {},
    "disposition": "propose"
  }
}
```

```json
{
  "confirmedOnly": false,
  "mockOutput": {
    "narration": "请先确定要使用哪一种药；当前没有发生消耗。",
    "action": null,
    "options": [
      "查看背包",
      "选择具体药品",
      "暂不使用"
    ],
    "updates": {},
    "disposition": "needs_input"
  }
}
```

接口输出摘要（完整 SSE、快照、背包与输入 ID 见 JSON 对应组）：

```json
{
  "terminalType": "complete",
  "needsInput": true,
  "receiptOnly": false,
  "narration": "请先确定要使用哪一种药；当前没有发生消耗。",
  "confirmedEvents": [],
  "revision": 2
}
```

状态：HP 20→20；修订 2→2。

药品使用前：基础药水（HP+10）×3；山草药剂（HP+5）×2。

药品使用后：基础药水（HP+10）×3；山草药剂（HP+5）×2。

结论：**PASS**。澄清返回 needsInput；物品、HP、AP、战斗游标、修订均不变；未用替代品。

### N7：结算后描写失败与同回合重连

HTTP 输入：

```json
{
  "expectedRevision": 2,
  "playerInput": "使用一份山草药剂，然后继续前进。",
  "locale": "zh-CN"
}
```

模型桩输出（保留动作、澄清或异常；confirmOnly=true 表示仅描写已结算结果）：

```json
{
  "confirmedOnly": false,
  "mockOutput": {
    "narration": "准备按玩家意图执行，效果以结算为准。",
    "action": {
      "type": "use_item",
      "target": "",
      "arguments": [
        {
          "name": "itemId",
          "value": {
            "type": "text",
            "value": "f7741243-4afd-4fb8-9888-f2cdc024f976"
          }
        }
      ]
    },
    "options": [
      "查看背包",
      "继续前进",
      "观察周围"
    ],
    "updates": {},
    "disposition": "propose"
  }
}
```

```json
{
  "confirmedOnly": true,
  "error": "mock 描写失败；没有真实模型调用"
}
```

接口输出摘要（完整 SSE、快照、背包与输入 ID 见 JSON 对应组）：

```json
{
  "terminalType": "complete",
  "needsInput": false,
  "receiptOnly": true,
  "narration": "使用「山草药剂」（ID：f7741243-4afd-4fb8-9888-f2cdc024f976）×1，恢复 5 点生命和 0 点法力。",
  "confirmedEvents": [
    {
      "domain": "ap",
      "type": "use_item",
      "subject": "player",
      "target": "f7741243-4afd-4fb8-9888-f2cdc024f976",
      "amount": 5,
      "outcome": "使用「山草药剂」（ID：f7741243-4afd-4fb8-9888-f2cdc024f976）×1，恢复 5 点生命和 0 点法力。",
      "details": {
        "hpRecovery": {
          "type": "integer",
          "value": 5
        },
        "spRecovery": {
          "type": "integer",
          "value": 0
        },
        "count": {
          "type": "integer",
          "value": 1
        },
        "itemName": {
          "type": "text",
          "value": "山草药剂"
        },
        "itemId": {
          "type": "text",
          "value": "f7741243-4afd-4fb8-9888-f2cdc024f976"
        }
      }
    }
  ],
  "revision": 3
}
```

状态：HP 20→25；修订 2→3。

药品使用前：基础药水（HP+10）×3；山草药剂（HP+5）×2。

药品使用后：基础药水（HP+10）×3；山草药剂（HP+5）×1。

结论：**PASS**。仅指定物品 count 减一，其他物品不变；实际恢复与 effects 一致；只推进一次修订；战斗组额外验证 AP、轮转与玩家生命同步。 同 turnId 重连结果一致，没有重复扣药或保存。

## 其他回归与实现证据

| 范围 | 验证内容 |
| --- | --- |
| 背包与持久化 | 同名同效果合并并保留ID；不同效果不合并；零数量删除；再取得使用新ID；JSON往返；原对象不变 |
| 效果与数量 | 药水/potion/自定义药名按ID结算；恢复上限截断；满血条件；数量上限及超限拒绝；无效果序列化为{} |
| NPC 交付 | 人物无库存仍能交易；玩家余额不足、重复交付ID拒绝；报价确认、取消、过期、回溯和保存边界按既有回归验证 |
| 食物与铜币 | 面包/肉干按food效果提供补给；铜币count即枚数；补给、任务发奖统一入包 |
| 掉落与战斗 | start_battle固定结构化掉落；胜利合并并保留已有ID；战斗AP、单次行动、自动轮转、结束奖励及状态回归 |
| 协议与隔离 | 未知效果、字符串伪整数、零数量、铜币治疗效果、超长/超深/过多集合和null拒绝；旧use_potion/名称参数拒绝；ArchUnit边界回归通过 |
| 提交幂等 | 描写失败仅重试描写；同turnId恢复不重复扣药；过期修订、存档失败和回溯等既有应用回归通过 |

旧测试同步改为新玩家路径、count/effects、物品ID、NPC无库存协议，并显式启用只用于模板行为的测试夹具；默认配置仍为 `aigame.templates.enabled=false`。迭代中失败日志保留在证据目录，最终 package 结果是本报告统计依据。

## 限制与未覆盖项

- 未做真实模型语义评测。若模型选择另一瓶仍合法的药品 ID，规则本身无法从 ID 合法性证明玩家语义一致；当前通过明确候选、来源事实和澄清降低风险。原真实模型问题清单未据此整体勾选完成。
- N7 模拟的是结算后的不可重试描写异常，未真实制造供应商欠费；其他传输、解析与重试由 mock 回归覆盖。
- 未做真实浏览器交互或视觉验收；前端完成类型检查和生产构建，HTTP/SSE入口与动作绑定由集成测试验收。
- 多人合作 NPC 入战前初始化仍为后续独立能力。本期是单玩家与敌方战斗，不宣称支持多人。
- effects 预留后续扩展；战斗增益和按日特殊效果尚未实现，非零值明确拒绝。
- 来源上下文有界（末八回合、末二十事件）；更早来源、同人多药或其他歧义需要玩家补充。澄清暂存不作为资产存档，服务端重启后可以重新询问。

需求：[统一背包](ap-unified-inventory-design.md)、[OFF-01修复](off-01-exact-item-use-fix-design.md)、[角色对象与规则服务](ap-domain-model-refactor-requirements.md)。测试源码：[入口验收](../src/test/java/com/gameneko/aigame/Off01PlayerEntryAcceptanceTests.java)、[背包规则边界](../src/test/java/com/gameneko/aigame/rulesets/ap/ApInventoryRulesTests.java)。

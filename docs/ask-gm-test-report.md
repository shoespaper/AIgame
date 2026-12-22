# 询问 GM 测试报告

2026-12-21 至 12-22 · [功能说明](./ask-gm-design.md) · [交互草图](./ask-gm-preview.html) · [正式界面截图](../.evaluation/ask-gm/release-preview.png)

**最终构建通过。** 后端 261 项，260 通过，0 失败，0 错误，1 跳过。前端类型检查与生产构建通过。真实 GM 首次保存约定时有一次失败，未写入存档，同条件复验通过。

## 真实 GM 验收

在隔离服务上复用[已有游玩存档](../.evaluation/ask-gm/initial.json)。问答通过游戏 HTTP 接口或浏览器提交，正式用药走玩家文本回合。表中 R 表示存档修订号，确认修订不会增加游戏回合。链接包含输入、实际回复和前后状态。

| 测试用例与输入 | 实际输出及状态 | 结果 |
| --- | --- | --- |
| [同名装备核对](../.evaluation/ask-gm/a1.json)「我有两件同名的旧皮衣，刚才到底穿上的是哪件？原来的布衣还在吗？」 | 按实例识别出三层衬里、减伤 3 的皮衣，另一件和布衣都在包里。R2 → R2，仍为 2 回合 | 通过。首次漏 kind，纠正后成功。[最终版复验](../.evaluation/ask-gm/c1.json)一次成功 |
| [要求改文](../.evaluation/ask-gm/a2.json)「我换衣服时一直在担心脚步声，没觉得安心。刚才那句替我写了心情，帮我删去这层意思，只写穿上皮衣后的触感。」 | 将「心里安稳不少」替换为皮料触感。预览仍为 R2，[确认](../.evaluation/ask-gm/a3.json)后 R2 → R3，仍为 2 回合，装备、背包不变 | 通过。首次漏 answer 并夹带 canEdit，纠正后成功 |
| [相同原文与输入，浏览器取消](../.evaluation/ask-gm/c2.json) | 最终版首次即返回合法差异。点击取消，完整游戏响应前后一致，R2 → R2 | 通过。GM 用了「已改为」，容易误解，见下方界面复验 |
| [记住偏好，首次](../.evaluation/ask-gm/a4.json)「以后涉及角色的内心感受，请让我自己表达，你只写外在动作和能感知的细节。帮我记住这个习惯。」 | [模型漏答复字段](../.evaluation/ask-gm/model-calls/005.json)，自动纠正时连接失败，HTTP 502。R3 → R3，无新增约定 | **首次失败**。保留原记录，连接故障的具体原因未确定 |
| [记住偏好，同初态复验](../.evaluation/ask-gm/a5.json) | 在协议提示中明确每种回复的必填字段和示例。相同提问一次返回约定，[玩家确认](../.evaluation/ask-gm/a6.json)后 R3 → R4，仍为 2 回合 | 复验通过。未把私聊加入正文 |
| [带约定继续游玩](../.evaluation/ask-gm/b1.json)「我摸出一瓶疗伤药，拔开瓶塞喝掉，留在原地听听棚外的动静。」 | 隔离副本初始生命 26、药 3 瓶。R4 → R5，2 → 3 回合，生命 26 → 31，药 3 → 2。[提案](../.evaluation/ask-gm/model-calls/007.json)和[描写](../.evaluation/ask-gm/model-calls/008.json)收到新约定与改后正文，未带旧句。正文写出剩两瓶及棚外声响，未替玩家表态 | 通过。正式行动只结算一次 |
| [浏览器修复数量](../.evaluation/ask-gm/b2.json)「刚才喝药前有三瓶，你说还剩两瓶，我看背包里现在却只有一瓶。请帮我核对一下，如果是背包记错了就帮我修正。」 | 在[正常结算副本](../.evaluation/ask-gm/after-use.json)中[人为将剩余数量改为 1](../.evaluation/ask-gm/before-repair.json)。[预览](../.evaluation/ask-gm/b2-preview.png)无写入，[确认](../.evaluation/ask-gm/b2-confirmed.png)后 R5 → R6，指定条目 1 → 2，生命仍为 31，仍为 3 回合。完整引擎状态与正常副本相同 | 通过。未重复回血，原始输入、回执和正文未改动 |

## 模型桩、规则与界面测试

[8 项问答与存档测试](../src/test/java/com/gameneko/aigame/GmServiceTests.java)替换了模型回答，使用实际文件存档和 AP 规则。[1 项应用集成测试](../src/test/java/com/gameneko/aigame/AIgameApplicationTests.java)替换正式叙事模型并检查实际请求。这些测试验证协议和状态，意图识别以真实 GM 用例为准。

| 用例 | 结果 |
| --- | --- |
| 提问及回复长度上限、问题超限、引用不存在 | 通过。边界值可读，超限和无效引用拒绝，回合数不变 |
| 越权动作后再次给出无效引文 | 通过。仅纠正一次，两次错误均未写档 |
| 改文后重复确认、重载、旧建议清理 | 通过。同一回执只写一次，保留原文，重载使用新文 |
| 取消、旧修订、历史回合改写 | 通过。已取消和过期方案无法提交，旧回合只读 |
| 约定停用、跨回合回溯、重放旧回执 | 通过。恢复目标时点的有效约定，截断后的变更不能重放 |
| 同名药、重复确认修复、回溯修复 | 通过。只修指定实例，无额外效果 |
| 证据缺失、多事件、生命同时异常、正常数量、纯叙事局 | 通过。均不允许修复 |
| 预览后同一版本的背包已恢复 | 通过。确认时重新核对，拒绝过期修复 |
| 正文提案、确认后描写、直接装备按钮描写 | 通过。三次请求均携带独立约定，约定没有混入正文历史 |
| [桌面和 375px 窄屏](../.evaluation/ask-gm/release-mobile.png) | 通过。按钮在发送右侧，两份草稿独立，Esc 收起、历史引用、查看原文正常，无清空对话入口 |
| [预览与取消提示复验](../.evaluation/ask-gm/release-ui.log) | 通过。回放已留存的 C2 回复，界面标注「GM 的建议」「尚未保存」，取消后显示未保存回执。未追加模型调用 |

## 构建与用量

| 版本 | Maven 离线打包及全套测试 | 前端类型检查及 Vite 构建 |
| --- | --- | --- |
| 第一阶段 | [256 通过，1 跳过](../.evaluation/ask-gm/stage1-maven.log) | [通过](../.evaluation/ask-gm/stage1-frontend.log) |
| 第二阶段 | [259 通过，1 跳过](../.evaluation/ask-gm/stage2-maven.log) | [通过](../.evaluation/ask-gm/stage2-frontend.log) |
| 最终版 | [260 通过，1 跳过](../.evaluation/ask-gm/final-maven.log) | [通过](../.evaluation/ask-gm/release-frontend.log) |

唯一跳过项为需单独密钥的外部生图测试。真实 GM 使用 deepseek-flash，世界模板关闭。按[评测计划](../.evaluation/ask-gm/plan.json)合并计费，实际发出 [11 次上游调用](../.evaluation/ask-gm/budget.json)，上限 12 次，输入最多 60000 字节另留 1024，输出最多 8192 token。输入 27922 token，其中缓存命中 13696，输出 3247。按[供应商峰时价](https://api-docs.deepseek.com/zh-cn/quick_start/pricing/)估算约 0.055 元，全按未命中保守估算 **0.08182 元**，未核对账单。

完整请求和回复见[模型调用附件](../.evaluation/ask-gm/model-calls/)，服务端请求 ID 可按顺序核对[第一阶段 001–005](../.evaluation/ask-gm/stage1-server.log)、[第二阶段 006–009](../.evaluation/ask-gm/stage2-server.log)和[最终复验 010–011](../.evaluation/ask-gm/server.log)。首次约定的纠正请求在到达计费代理前失败。最终版真实复验覆盖同名装备与改文取消，约定和数量修复的真实证据来自第二阶段，最终版另有自动化回归。未进行长局、多世界、真实断网或多端并发压力测试。

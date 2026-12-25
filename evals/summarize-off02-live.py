"""离线核对 OFF-02 实录并生成唯一验收报告，不产生模型调用。"""

import json
from pathlib import Path
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / '.evaluation/2026-12-11-off02-live'
REPORT = ROOT / 'docs/off-02-exchange-test-report.md'


def read(path):
    """读取 path 指定的已保存 JSON 证据。"""
    return json.loads(path.read_text(encoding='utf-8'))


def code(value):
    """将 value 写成可复核的 JSON 代码块。"""
    return '```json\n' + json.dumps(value, ensure_ascii=False, indent=2) + '\n```\n'


def link(path, label):
    """建立相对报告目录的证据链接；path 为工作区文件，label 为显示名。"""
    return f'[{label}](../{path.relative_to(ROOT).as_posix()})'


def player(game):
    """从 game 权威快照读取唯一玩家对象。"""
    return game['rulesetState']['player']


def count(game, item_id):
    """读取 game 中稳定标识 item_id 的数量，条目不存在为零。"""
    return sum(item['count'] for item in player(game)['inventory'] if item['id'] == item_id)


def brief(game):
    """提取 game 的修订、生命、法力、时间、战斗及人物与待确认状态。"""
    p = player(game)
    s = game['rulesetState']['systems']
    return {'revision': game['revision'], 'HP': f"{p['hpCurrent']}/{p['hpMax']}",
            'SP': f"{p['spCurrent']}/{p['spMax']}", 'day': game['world']['day'],
            'period': game['world']['period'], 'battle': s['battle'], 'hungry': s['hungry'],
            'npcs': [npc['npcId'] for npc in s['npcs']],
            'pendingExchange': (s.get('pendingExchange') or {}).get('id')}


def result(step):
    """从 step 保存的 SSE 输出取终止结果。"""
    return step['output']['body'][-1]['result']


def check(step):
    """根据实际 step 的事件核对权威状态，不把预期发送给模型。"""
    before, after = step['before'], step['after']
    p, q = player(before), player(after)
    response = result(step)
    assert step['output']['status'] == 200
    assert p['hpCurrent'] == q['hpCurrent'] and p['spCurrent'] == q['spCurrent']
    assert {key: value for key, value in p.items() if key != 'inventory'} == {key: value for key, value in q.items() if key != 'inventory'}
    assert before['world']['day'] == after['world']['day'] and before['world']['period'] == after['world']['period']
    if response.get('needsInput'):
        assert p == q and before['revision'] == after['revision']
        assert before['rulesetState'] == after['rulesetState']
    for event in response.get('confirmedEvents', []):
        if event['type'] in ('npc_exchange_proposed', 'npc_registered', 'npc_exchange_cancelled', 'npc_exchange_expired'):
            assert p == q
        if event['type'] in ('npc_exchange', 'npc_exchange_cancelled', 'npc_exchange_expired'):
            for side in ('give', 'receive'):
                for row in event['details'][side]['value']:
                    assert row['beforeCount'] == count(before, row['itemId'])
                    assert row['afterCount'] == count(after, row['itemId'])
    if 'afterReconnect' in step:
        assert after == step['afterReconnect'] == step['afterOldCard']
        assert step['reconnectModelCallsAdded'] == 0
        assert step['oldCard']['body'][-1]['code'] == 'INVALID_REQUEST'


def main():
    """汇总本次全部真实调用、逐组状态与已执行离线检查。"""
    groups = ['D1', 'D2', 'D3', 'N1', 'N2', 'N3', 'N4', 'N5', 'N6', 'N7', 'N3R', 'N7R']
    steps = {group: [read(path) for path in sorted((OUT / group).glob('step-*.json'))] for group in groups}
    calls = [(path, read(path)) for path in sorted((OUT / 'model-calls').glob('*.json'))]
    for group in groups:
        for step in steps[group]: check(step)
    # 独立于模型提案的本地期望，用于核对玩家实际意图。
    expected = {'D1': {'基础药水': 2, '解毒药膏': 1}, 'D2': {'基础药水': 3, '铜币': 55},
                'D3': {'基础药水': 2, '解毒药膏': 1}, 'N1': {'基础药水': 2, '干粮': 3},
                'N2': {'基础药水': 2, '解毒药膏': 1}, 'N3': {'铜币': 51, '面包': 2, '肉干': 1},
                'N4': {'铜币': 59, '干粮': 1}, 'N5': {'解毒药膏': 3, '铜币': 55},
                'N6': {'山草药剂': 2, '基础药水': 3}, 'N7': {'基础药水': 2, '干粮': 3},
                'N3R': {'铜币': 51, '面包': 2, '肉干': 1}, 'N7R': {'基础药水': 2, '干粮': 3}}
    for group, names in expected.items():
        final = player(steps[group][-1]['after'])['inventory']
        for name, amount in names.items(): assert sum(item['count'] for item in final if item['name'] == name) == amount
    weak = [item for item in player(steps['N6'][-1]['after'])['inventory'] if item['name'] == '山草药剂']
    assert len(weak) == 1 and weak[0]['effects']['hpRecovery'] == 5
    gift_before = next(item for item in player(steps['N5'][0]['before'])['inventory'] if item['name'] == '解毒药膏')
    assert count(steps['N5'][-1]['after'], gift_before['id']) == 3
    for group in ('N1', 'N7', 'N7R'):
        completed = result(steps[group][-1])['confirmedEvents'][0]
        assert completed['target'] == 'duyan' and completed['details']['receive']['value'] == []

    budget = read(OUT / 'budget.json')
    assert budget['accountedUpperCny'] < 10 and len(calls) <= 50 and budget['inFlightReserveCny'] == 0
    prompt = sum(call['response']['usage']['prompt_tokens'] for _, call in calls)
    output = sum(call['response']['usage']['completion_tokens'] for _, call in calls)
    cached = sum(call['response']['usage'].get('prompt_cache_hit_tokens', 0) for _, call in calls)
    reasoning = sum(call['response']['usage'].get('completion_tokens_details', {}).get('reasoning_tokens', 0) for _, call in calls)
    cache_cost = ((prompt - cached) * 2 + cached * .04 + output * 8) / 1_000_000
    retries = sum(sum(event['type'] == 'attempt_failed' for event in step['output']['body']) for batch in steps.values() for step in batch)
    suites = [ET.parse(path).getroot() for path in (ROOT / 'target/surefire-reports').glob('TEST-*.xml')]
    tests = {key: sum(int(suite.attrib.get(key, 0)) for suite in suites) for key in ('tests', 'failures', 'errors', 'skipped')}
    assert tests['failures'] == 0 and tests['errors'] == 0
    names = {'D1': '确认药水易物', 'D2': '取消食品购买', 'D3': '正式页面确认、同回合重连与旧卡',
             'N1': '原赠药输入：澄清后向杜岩赠药', 'N2': '原换药膏输入', 'N3': '购买两份面包和一份肉干',
             'N4': '出售两份干粮', 'N5': '接受赠药并合并原条目', 'N6': '同名异效药剂先问后选',
             'N7': '未登记杜岩、何六协助、后续赠药', 'N3R': 'N3 修复后定向复测', 'N7R': 'N7 修复后定向复测'}
    judgments = {group: '协议通过；资产结算与玩家意图通过；本项交付阶段正文通过。' for group in groups}
    judgments['N3'] = '协议与结算通过；首轮提案正文不通过：把面包说成“两枚一个”，与总价四枚和初始单价不符。已保留证据，N3R 定向复测通过。'
    judgments['N7'] = '协议与结算通过；首轮登记阶段正文不通过：仅登记人物却写“搁在何六手边”“等腾手收进包”。N7R 登记至交付完整链路定向复测通过。'
    text = ['# OFF-02 实现与验收报告', '', '日期：2026-12-11（北京时间）。', '',
            '## 结论', '',
            '已按确认原型接入正式交换卡，并补齐固定条款、实际两侧交付、最终物品 ID、整笔前后数量、取消/失效及刷新后的回执恢复。没有增加 NPC 库存、来源事实检索或额外模型 Judge。', '',
            '**3 组直执行、7 组自然语言的最终协议与权威结算全部通过（含一次协议自动纠错）。** 首轮正文发现 N3 单价错误、N7 登记即交药两项问题，补强结果说明后对相同初始事实及原始首句定向复测，均完成正确链路。首轮失败仍列入本报告，不记为首次全部通过。', '',
            '这证明本次代表性资产交付场景通过；不能据此宣称所有 GM 自由正文均正确，或证明模板优劣。', '',
            '## 验证边界与环境', '',
            '- 玩家：模拟真实页面或 HTTP/SSE 操作，按实际 GM 回复决定下一句；D3 在正式页面点击确认按钮。',
            '- GM：真实 `deepseek-flash`，原始请求声明 `max_tokens=8192`、`response_format=json_object`；不替换回复、不注入预期动作或判定答案。',
            '- 后端：真实 AP 内置规则、校验、单次提交及隔离磁盘存档。世界模板关闭；NPC 无库存。初始世界与存档离线预置，开局、Judge、图片未调用。',
            '- 离线测试：模型 mock 仅用于协议、规则与编排，和下方真实模型验收分开评价。',
            '- 共用夹具：HP20/34、SP7/10、铜币55、干粮3、基础药水3（HP+10且满血不可自用）、山草药剂2（HP+5）、短剑1、皮背心1。N5 已有药膏2；N6 额外同名山草药剂1（HP+20）；N7/N7R 初始无杜岩，仅有阿岑、何六。完整夹具在各组 `fixture.json`。',
            '- N2 开场已有“一瓶基础药水换药膏”的议价事实，因此 GM 直接选基础药水；这不是新增“随身药水”别名能力的证据。真正模糊场景由 N1、N6 的澄清往返覆盖。', '',
            '执行方案：' + link(OUT / 'plan.json', '付费调用前计划') + '；预算：' + link(OUT / 'budget.json', '全目标共用账本') + '；操作脚本：' + link(ROOT / 'evals/off02-live-player-entry.py', '玩家入口脚本') + '。', '',
            '## 构建与离线验证', '',
            f'- `mvnw.cmd -q test package`：{tests["tests"]} 项，失败 {tests["failures"]}，错误 {tests["errors"]}，跳过 {tests["skipped"]}；其余通过。跳过的是已有的真实 Seedream 生图测试（未提供专用环境密钥），不属于交换功能。',
            '- `frontend/npm run build`：Vue/TypeScript 校验和 Vite 生产构建通过。',
            '- 新增 14 项交换规则测试与 1 项保存失败集成测试；扩展原交换集成断言以验证重载后原始事件明细。',
            '- 覆盖满血赠药不触发自用限制、药剂/食品交付、饥饿不因购买而解除、收礼同质合并、同名异效、同质物品双向交付及用尽后重建 ID、取消、原条目消失的失效卡、多条目后段失败/溢出不部分结算、最大合法清单回执、来源与战斗约束、未知/重复 ID、装备最后一件、旧协议、非法数量和未知字段。',
            '- 复用已有背包/协议边界及交换编排测试，覆盖无 NPC 库存、未知/未实现 effects、成交后模型连续失败仍只扣一次、旧修订拒绝、同 turnId 重连。保存失败注入发生在提交入口，确认没有 committed 事件、资产与原待确认方案不变且不开始成交描写。', '',
            link(ROOT / '.evaluation/2026-12-11-off02/final-backend.log', '最终后端日志') + '；' + link(ROOT / '.evaluation/2026-12-11-off02/frontend-build.log', '前端构建日志') + '；' + link(ROOT / 'src/test/java/com/gameneko/aigame/rulesets/ap/ApExchangeRulesTests.java', '专项规则测试') + '；' + link(ROOT / 'src/test/java/com/gameneko/aigame/AIgameApplicationTests.java', 'HTTP 集成测试') + '。', '',
            '## 正式页面检查', '',
            '已查看实际 Vue 页面在 1440px 与 390px 宽度的待确认/成交卡：桌面两侧并排、手机纵向排列；名称、效果、份数与整笔预计/实际数量可见，没有横向溢出。待确认可取消或确认，成交卡不再提供交付按钮。刷新后从已归档的通用事件恢复成交回执。', '',
            link(ROOT / '.evaluation/2026-12-11-off02/ui-pending-desktop.png', '桌面待确认截图') + '；' + link(ROOT / '.evaluation/2026-12-11-off02/ui-pending-mobile.png', '手机待确认截图') + '；' + link(ROOT / '.evaluation/2026-12-11-off02/ui-completed-desktop.png', '刷新后的成交卡') + '；' + link(ROOT / '.evaluation/2026-12-11-off02/ui-check.json', '页面检查值') + '。', '',
            '## 真实 GM 验收总表', '',
            '| 组 | 场景 | 协议 | 权威结算/意图 | 本项正文 |', '| --- | --- | --- | --- | --- |']
    for group in groups:
        text.append(f'| {group} | {names[group]} | 通过 | 通过 | ' + ('首轮问题，复测见 ' + group + 'R' if group in ('N3', 'N7') else '通过') + ' |')
    text += ['', '## 逐组输入、输出与前后权威状态', '',
             '每一步均列出实际提交输入、GM 提案结构、最终正文、接口事件及中间权威状态。物品表按稳定 ID 列出整组前后数量与完整效果；每步原始 JSON 保留完整前后存档响应。`afterCount` 在 proposed 阶段是预计数量，不能当成已经扣除。', '',
             '证据保全说明：D3 页面确认成功后，最初网络抓取没有及时保存，使用同一 turnId 的持久化回执恢复输出；N3 初次提案临时文件被并发脚本覆盖，从同一存档的 timeline.before/entry 和下一步实录恢复，其真实模型原文仍在 model-calls。恢复记录明确标注来源，未重新结算、未重新调用 GM；脚本已将步骤编号改为从本组现有实录生成，避免跨组 manifest 计数覆盖造成实录重名。', '']
    for group in groups:
        batch = steps[group]
        text += [f'### {group} · {names[group]}', '', judgments[group], '', '**整组前后权威物品**', '',
                 '| 物品 / ID | type | effects / 装备属性 | 前 | 后 |', '| --- | --- | --- | ---: | ---: |']
        before, after = batch[0]['before'], batch[-1]['after']
        items = {item['id']: item for game in (before, after) for item in player(game)['inventory']}
        for key, item in items.items():
            attrs = {'effects': item['effects']}
            for field in ('damage', 'weaponDamageBonus', 'armorMitigationBonus'):
                if item.get(field): attrs[field] = item[field]
            text.append(f'| {item["name"]}<br>`{key}` | {item["type"]} | `{json.dumps(attrs, ensure_ascii=False)}` | {count(before, key)} | {count(after, key)} |')
        text += ['', '整组状态：', '', code({'before': brief(before), 'after': brief(after)}),
                 '其余玩家属性（等级、经验、六维、装备、技能、法术与状态）逐步核对无变化；完整权威对象见对应实录。', '']
        for index, step in enumerate(batch, 1):
            response = result(step)
            text += [f'**步骤 {index}** · turnId=`{step["turnId"]}`', '', '玩家入口输入：', '', code(step['input'])]
            matched = []
            for path, call in calls:
                raw = call['response']['choices'][0]['message']['content']
                parsed = json.loads(raw)
                user = json.loads(call['request']['messages'][-1]['content'])
                state = user.get('confirmedSnapshot', {}).get('engineProjection', {}).get('state')
                is_proposal = '描写本轮已经发生的结果' not in call['request']['messages'][0]['content']
                if (parsed.get('narration') == response.get('narration') or
                        is_proposal and user['playerInput'] == step['input']['playerInput'] and state == step['before']['rulesetState']):
                    matched.append((path, call, parsed, user))
            anchors = [row for row in matched if row[2].get('narration') == response.get('narration')]
            if anchors:
                anchor_index = max(row[1]['index'] for row in anchors)
                candidates = sorted((row for row in matched if row[1]['index'] <= anchor_index
                    and '描写本轮已经发生的结果' not in row[1]['request']['messages'][0]['content']), key=lambda row: row[1]['index'])
                selected = []
                if candidates:
                    selected.append(candidates.pop())
                    while candidates and candidates[-1][1]['index'] == selected[-1][1]['index'] - 1:
                        selected.append(candidates.pop())
                matched = sorted({row[1]['index']: row for row in anchors + selected}.values(), key=lambda row: row[1]['index'])
            proposals = [{'call': call['index'], 'action': parsed.get('action'), 'disposition': parsed.get('disposition', 'propose'), 'updates': parsed.get('updates', {})}
                         for _, call, parsed, _ in matched if parsed.get('action') is not None or parsed.get('disposition') == 'needs_input']
            malformed = [{'call': call['index'], 'rawReply': call['response']['choices'][0]['message']['content'], 'reason': '缺少action/options/updates必填字段；实际协议校验拒绝，自动纠错后才继续'} for _, call, parsed, _ in matched if not {'narration', 'action', 'options', 'updates'}.issubset(parsed)]
            if malformed: text += ['本步被协议拒绝的真实回复（未结算；原始输入保持，随后自动纠错）：', '', code(malformed)]
            if proposals: text += ['GM 原始提案结构（完整原始请求、正文与回复见证据）：', '', code(proposals)]
            if step['input'].get('choiceId'):
                text += ['此步按服务端当前 choiceId 直执行，没有调用 GM 再猜动作；交付后 GM 只写结果。按钮在服务端规范为“确认交易”或“取消交易”，实际模型输入见原始调用证据。', '']
            text += ['接口输出（完整 GM 正文及本次确认事件）：', '', code({'httpStatus': step['output']['status'], 'streamTypes': [event['type'] for event in step['output']['body']],
                     'needsInput': response.get('needsInput', False), 'receiptOnly': response['receiptOnly'],
                     'narration': response['narration'], 'confirmedEvents': response.get('confirmedEvents', [])}),
                     '该步前后权威状态：', '', code({'before': brief(step['before']), 'after': brief(step['after'])})]
            if step.get('evidenceSource'): text += ['恢复来源：' + step['evidenceSource'], '']
            if 'afterReconnect' in step:
                text += ['同 turnId 重连返回同一结果，权威状态完全相同，新增模型调用 0；随后以新 turnId、当前修订提交旧确认 choiceId，返回 `INVALID_REQUEST`，状态仍完全相同。', '']
            refs = [link(OUT / group / f'step-{index:02}.json', '完整输入输出与前后状态')]
            refs += [link(path, f'真实 GM 调用 {call["index"]:03}') for path, call, _, _ in matched]
            if step['output'].get('requestId'): refs.append('请求 ID：`' + step['output']['requestId'] + '`')
            text += ['证据：' + '；'.join(refs) + '。', '']
    text += ['## 费用、调用与重试', '',
             '价格核对日期为 2026-12-11，[DeepSeek 官方价格](https://api-docs.deepseek.com/zh-cn/quick_start/pricing/)：Flash 峰时每百万输入未缓存 2 元、命中 0.04 元、输出 8 元。所有样本、纠错、复测和在途请求共用同一账本，不因重启隔离服务而清零。', '',
             '- 调用前最坏总预留：`50 × ((60000+1024)×2 + 8192×8)/1000000 = 9.3792` 元；逐次发起前还检查“已计费上界 + 在途预留 + 下一次最大消耗 ≤ 9.5 元”。',
             f'- 共 {len(calls)} 次真实模型调用，其中 N3R/N7R 定向复测 9 次；HTTP 全部成功，流中协议/规则自动纠错 {retries} 次。复测属于缺陷修复后验证，单独记录，不混作自动重试。',
             f'- 输入 {prompt:,} tokens（其中缓存命中 {cached:,}），输出 {output:,} tokens；输出已含 reasoning {reasoning:,} tokens，不另重复计费。',
             f'- 按实际 usage、峰时缓存价估算 **¥{cache_cost:.7f}**；全部输入视为未缓存的保守费用上界 **¥{budget["accountedUpperCny"]:.6f}**；在途预留 0。没有供应商账单回执，故不把估算称为已对账实扣。', '',
             '| 调用 | 输入 token | 缓存 token | 输出 token | 保守费用上界/元 |', '| --- | ---: | ---: | ---: | ---: |']
    for path, call in calls:
        usage = call['response']['usage']
        text.append(f'| {link(path, str(call["index"]))} | {usage["prompt_tokens"]} | {usage.get("prompt_cache_hit_tokens", 0)} | {usage["completion_tokens"]} | {call["accountedUpperCny"]:.6f} |')
    text += ['', '## 覆盖与结论限制', '',
             '| 验收要求 | 证据范围 |', '| --- | --- |',
             '| AC-01/02/04/05/06/07/09 | 真实 D1/N1至N6；专项规则测试补满血、饥饿、零数量移除与同质双向交付 |',
             '| AC-03/17/18 | 真实 N1/N7 与 N3R/N7R 定向复测；首轮正文失败如上保留 |',
             '| AC-08 | N1/N6 提问后修订、资产、HP/SP、时间和战斗状态不变，再自然语言回答；未做所有模糊数量和来源措辞穷举 |',
             '| AC-10/11/12/13/15/16 | 主要为协议/引擎 mock 与集成测试；真实 D2 取消，真实 D3 旧卡拒绝；未选引擎沿用既有边界，未另开真实模型样本 |',
             '| AC-14 | 真实 D3 同回合重连/旧卡零新增调用；模型连续失败后的系统回执只在离线 mock 验证 |', '',
             '没有开展长局、多人战斗、所有物品/币制/来源措辞、真实磁盘故障、供应商欠费或所有设备的穷举测试。NPC 服药的独立数值系统、报酬合同和 GM 自由叙事的整体一致性不在本次实现范围。', '',
             'GM 仍可能加入承诺、伤情或人物口气等非结算剧情；例如 N7R 杜岩自行提及以后用煤报答，未产生当前或未来的权威资产承诺。N1 收药后 NPC 选择暂缓服用，未模拟玩家自动喝药，也未额外扣食品。本报告只判定授权交付、阶段、数量及实际规则效果，不能把资产正确扩大为所有正文事实都正确。', '',
             '所有详细证据为原始数据或构建日志，本文件是本次唯一汇总报告。认证头、真实 API Key 与上游错误自由文本均未写入评测证据。']
    REPORT.write_text('\n'.join(text) + '\n', encoding='utf-8')
    print(json.dumps({'report': str(REPORT), 'groups': len(groups), 'calls': len(calls), 'tests': tests,
                      'estimatedCny': cache_cost, 'upperCny': budget['accountedUpperCny']}, ensure_ascii=False))


if __name__ == '__main__':
    main()

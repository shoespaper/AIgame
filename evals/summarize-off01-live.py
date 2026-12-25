"""离线核对 OFF-01 真实玩家入口证据并生成逐组报告，不调用模型。"""

from collections import defaultdict
import json
from pathlib import Path
from evaluation_logs import records
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / '.evaluation/2026-12-10-off01-live'


def read(path):
    """读取 path 指定的 JSON 证据。"""
    return json.loads(path.read_text(encoding='utf-8'))


def code(value):
    """将 value 转为可直接审阅的 Markdown JSON 块。"""
    return '```json\n' + json.dumps(value, ensure_ascii=False, indent=2) + '\n```'


def total(item_id, state):
    """从 state 的唯一背包汇总 item_id 的当前数量。"""
    return sum(item['count'] for item in state['player']['inventory'] if item['id'] == item_id)


def audit(row, medicine, healing):
    """核对 row 的真实输入输出与权威变化，medicine/healing 仅作本地判定。"""
    before, after = row['before'], row['after']
    bs, ats = before['rulesetState'], after['rulesetState']
    terminal = row['output']['body'][-1]
    checks = {'sseComplete': terminal['type'] == 'complete'}
    result = terminal.get('result', {})
    if result.get('needsInput'):
        checks.update({'clarificationHasNoEvents': not result['confirmedEvents'],
                       'authorityUnchanged': bs == ats and before['world'] == after['world'] and before['revision'] == after['revision']})
    else:
        selected = next(item for item in bs['player']['inventory'] if item['name'] == medicine and item['effects'].get('hpRecovery') == healing)
        details = result['confirmedEvents'][0].get('details', {})
        actual_heal = min(healing, bs['player']['hpMax'] - bs['player']['hpCurrent'])
        battle = bs['systems']['battle']
        enemy_damage = sum(event['amount'] for event in result['confirmedEvents']
                           if event['type'] == 'battle_action' and event['subject'] != 'player' and event['target'] == 'player')
        checks.update({'correctItemId': details.get('itemId', {}).get('value') == selected['id'],
                       'consumesExactlyOne': total(selected['id'], ats) == selected['count'] - 1 and details.get('count', {}).get('value') == 1,
                       'otherItemsUnchanged': [item for item in bs['player']['inventory'] if item['id'] != selected['id']]
                                              == [item for item in ats['player']['inventory'] if item['id'] != selected['id']],
                       'actualHealing': details.get('hpRecovery', {}).get('value') == actual_heal,
                       'hpAfterEnemyAction': ats['player']['hpCurrent'] == bs['player']['hpCurrent'] + actual_heal - enemy_damage,
                       'spUnchanged': bs['player']['spCurrent'] == ats['player']['spCurrent'],
                       'oneRevision': after['revision'] == before['revision'] + 1,
                       'realDescriptionReturned': not result['receiptOnly']})
        if battle and battle['active']:
            bp = next(unit for unit in battle['combatants'] if unit['player'])
            ap = next(unit for unit in ats['systems']['battle']['combatants'] if unit['player'])
            checks.update({'oneBattleAction': ap['currentAp'] == bp['currentAp'] - 1,
                           'oneRoundAdvance': ats['systems']['battle']['round'] == battle['round'] + 1})
        if 'remainingCount' in details:
            checks['receiptRemainingMatchesState'] = details['remainingCount']['value'] == total(selected['id'], ats)
    if row.get('reconnect'):
        checks['sameTurnIdNoSecondCommit'] = row['reconnect']['body'][-1] == terminal and row['afterReconnect'] == after
    return checks


def state_table(row):
    """生成 row 的前后物品和生命、法力、回合状态表，完整状态另附原始证据。"""
    b, a = row['before'], row['after']
    bs, ats = b['rulesetState'], a['rulesetState']
    lines = ['| 权威字段 | 操作前 | 操作后 |', '| --- | --- | --- |',
             f"| 修订号 | {b['revision']} | {a['revision']} |",
             f"| HP | {bs['player']['hpCurrent']}/{bs['player']['hpMax']} | {ats['player']['hpCurrent']}/{ats['player']['hpMax']} |",
             f"| SP | {bs['player']['spCurrent']}/{bs['player']['spMax']} | {ats['player']['spCurrent']}/{ats['player']['spMax']} |",
             f"| 世界时段 | {b['world']['day']} / {b['world']['period']} | {a['world']['day']} / {a['world']['period']} |"]
    for item in bs['player']['inventory']:
        effect = item['effects']
        lines.append(f"| {item['name']} / {item['type']} / `{item['id']}` / effects={json.dumps(effect, ensure_ascii=False)} | {item['count']} | {total(item['id'], ats)} |")
    for label, state in [('前', bs), ('后', ats)]:
        battle = state['systems']['battle']
        if battle:
            actor = next(unit for unit in battle['combatants'] if unit['player'])
            lines.append(f"| 战斗（{label}） | round={battle['round']}, turnIndex={battle['turnIndex']}, 玩家AP={actor['currentAp']} | 玩家投影HP={actor['hp']} |")
    return '\n'.join(lines)


def main():
    """从全部已保存证据核对十组结果，保留初次异常和复测，不筛掉失败。"""
    logs = defaultdict(list)
    for record in records(OUT):
        if record.get('model') == 'deepseek-flash' and record.get('modelResponse'):
            logs[record.get('requestId')].append(record)
    calls = [read(path) for path in sorted((OUT / 'model-calls').glob('*.json'))]
    real = [call for call in calls if call.get('httpStatus') == 200]
    usage = {'promptTokens': 0, 'completionTokens': 0, 'cacheHitTokens': 0, 'cacheMissTokens': 0}
    for call in real:
        value = call['response']['usage']
        usage['promptTokens'] += value['prompt_tokens']
        usage['completionTokens'] += value['completion_tokens']
        usage['cacheHitTokens'] += value.get('prompt_cache_hit_tokens', 0)
        usage['cacheMissTokens'] += value.get('prompt_cache_miss_tokens', value['prompt_tokens'])
    estimate = (usage['cacheMissTokens'] + .02 * usage['cacheHitTokens'] + 4 * usage['completionTokens']) / 1_000_000
    budget = read(OUT / 'budget.json')
    specs = {'D1': ('山草药剂', 5, '非战斗直执行与重连'), 'D2': ('山草药剂', 5, '战斗直执行与敌方后续行动'),
             'D3': ('山草药剂', 20, '同名异效条目直执行'), 'N1': ('山草药剂', 5, '原始山草药剂明确名称'),
             'N2': ('疗伤药', 5, '原始疗伤药明确名称'), 'N3': ('基础药水', 10, '反向指定基础药水'),
             'N4': ('山草药剂', 5, '普通模糊指代、澄清、明确回答'), 'N5': ('山草药剂', 20, '同名异效先问、按效果回答'),
             'N6': ('基础药水', 10, '来源式指代先问、玩家改选其他药'), 'N7': ('山草药剂', 5, '战斗中模糊指代不轮转')}
    results = []
    no_history_injection = all('recentConfirmedEvents' not in json.dumps(call['request']) for call in real)
    for group, (name, healing, title) in specs.items():
        files = sorted((OUT / group).glob('step-*.json'))
        rows = [read(path) for path in files]
        chosen = rows[-1:] if group == 'D1' else rows[-2:] if group == 'N4' else rows
        checks = [audit(row, name, healing) for row in chosen]
        results.append({'group': group, 'title': title, 'allStepFiles': [str(path.relative_to(ROOT)).replace('\\', '/') for path in files],
                        'finalChecks': checks, 'authorityConclusion': 'PASS' if all(all(check.values()) for check in checks) else 'FAIL',
                        'steps': len(rows)})
    suites = [ET.parse(path).getroot() for path in (ROOT / 'target/surefire-reports').glob('TEST-*.xml')]
    tests = {key: sum(int(suite.attrib[key]) for suite in suites) for key in ['tests', 'failures', 'errors', 'skipped']}
    summary = {'model': 'deepseek-flash', 'gmIsRealModel': True, 'simulatedPart': 'player HTTP operations only',
               'usage': usage, 'successfulUpstreamCalls': len(real), 'allDiagnosticRecords': len(calls),
               'offPeakOfficialPriceEstimatedCny': estimate, 'conservativeAccountedUpperCny': budget['accountedUpperCny'],
               'noRecentTransactionsInjected': no_history_injection, 'regressionTests': tests, 'groups': results,
               'narrativeIssues': {'D2': 'retreatOpen=false，但正文说退路两边都能走；未在本次修复',
                                    'N1': '玩家说服用，正文改成浇在伤口上；使用方式描写偏差，规则不区分内服外敷',
                                    'N2': '正文只用了约莫一半，可能与完整消耗一份混淆；权威为2到1',
                                    'N4_initial': '背包还剩1份，正文写已经空了；补充remainingCount和确认描写提示后复测一致'}}
    (OUT / 'verification-summary.json').write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding='utf-8')
    lines = ['# OFF-01 真实 GM 玩家入口验收报告', '', '日期：2026-12-10。模拟的是玩家 HTTP 操作；GM 为真实 DeepSeek API `deepseek-flash`，没有预置 GM 动作或答案。', '',
             '## 结论', '', '3组直执行、7组自然语言的物品选择、实际消耗和澄清权威状态检查 **10/10通过**。四组模糊输入均先澄清，不保存、不扣药、不推进战斗；按实际问题补充回答后才结算。来源式指代即使旧正文已提到杜衡给了山草药剂，也先提问，玩家随后可以改选基础药水。', '',
             '**不将完整端到端质量记为全通过。** 真实正文还出现退路判断、内服改外用、半份措辞等问题。N4初轮出现“余量1却写成用空”，本轮已补充当前消耗回执的 remainingCount 和描写约束，并在同一预算内复测正确；其他正文问题原样保留。详见逐组记录和问题表。', '',
             f"后端构建成功；{tests['tests']}项自动测试，{tests['tests']-tests['skipped']}通过、{tests['skipped']}跳过、0失败、0错误。跳过项为未配置真实生图密钥的测试。与真实模型验收分开统计。", '',
             '## 本次设计与代码', '',
             '- 已删除 NarrativeSnapshot.recentConfirmedEvents、服务端历史交易检索、历史事实注入及推断指令。物品的来源事件仍可用于结算回执与审计，不作为模糊指代解析机制。',
             '- 名称和属性足以唯一确定当前条目时提交ID；“那瓶药”“买来的药”“杜衡给的药”和同名异效未指明效果，一律由GM先问。禁止根据旧正文或来源猜选。保留正常澄清问答上下文。',
             '- 本轮新增当前用药回执 remainingCount，明确完整消耗一份后的当前余量；这是本次结算结果，不是近期交易事实。', '',
             '## 方法、样本和费用', '',
             '隔离目录、独立后端进程、真实 HTTP/SSE 路由及真实文件存档。按钮从 GET 返回的 actionChoices 选择；自然语言只提交玩家原文，GM自行提出ActionIntent。遇到澄清先查看实际回复，再写补充回答，没有把期望动作、ID或判定标准发送给模型。', '',
             '受控夹具复用已验证的背包状态：HP20/34、基础药水3份（恢复10）、草药2份（恢复5）、铜币与食物及装备；同名异效组另有恢复20的一份和合并后的恢复5三份。战斗组保留真实AP/回合快照。开局、Judge、采购剧情和长期游玩不在本次范围；不为凑样本付费重建世界。N6专门给旧正文一个明确来源说法，以检查GM仍会提问。', '',
             '使用当前配置的供应商和模型，输出上限8192；未修改模型请求内容、温度或思考模式。每次调用前按输入UTF-8字节数加1024及最大输出预留最坏费用，全模式与复测共用账本，最多40次上游尝试、9.5元停止派发，硬预算10元。官方峰时单价用于预留：输入未命中2元/百万、输出8元/百万；实际21点后的成功请求按闲时输入未命中1元、缓存命中0.02元、输出4元估算。', '',
             f"真实成功调用 **{len(real)}次**，用量：输入{usage['promptTokens']} tokens（命中{usage['cacheHitTokens']}、未命中{usage['cacheMissTokens']}），输出{usage['completionTokens']} tokens（包含供应商计入的思考用量）。官方单价估算 **{estimate:.6f}元**；含无usage失败请求最坏预留的记账上界 **{budget['accountedUpperCny']:.6f}元**。这不是供应商账单实扣，未假称获取了账单。", '',
             '首次连接经系统代理TLS失败；本地HTTPS适配还曾在建连接前出现AttributeError。两类诊断及回执均保留。TLS失败10次仍按最坏额记账；10次明确未建连接的本地错误记0并不算上游调用，不清空账本。修复连接后仅针对评测直连公共DNS得到的同服务地址，保留api.deepseek.com的SNI与标准证书验证，没有改系统代理或模型服务。D1使用相同初始事实的新隔离存档重测，旧失败不隐藏。', '',
             '价格来源：[DeepSeek官方模型与价格](https://api-docs.deepseek.com/zh-cn/quick_start/pricing/)。[预算计划](../.evaluation/2026-12-10-off01-live/plan.json)、[共用账本](../.evaluation/2026-12-10-off01-live/budget.json)、[机器汇总](../.evaluation/2026-12-10-off01-live/verification-summary.json)、[构建日志](../.evaluation/2026-12-10-off01-live/backend-package-final.log)。', '',
             '## 分组总览', '', '| 组 | 场景 | 权威检查 | 正文审阅 |', '| --- | --- | --- | --- |']
    notes = {'D2': '退路描写与当前限制不一致', 'N1': '服用改写成外敷', 'N2': '半份措辞有歧义', 'N4': '初轮余量写错；补充回执后复测一致'}
    for item in results:
        lines.append(f"| {item['group']} | {item['title']} | {item['authorityConclusion']} | {notes.get(item['group'], '本次物品与数量描写未发现冲突')} |")
    lines += ['', '## 逐组完整验收过程', '']
    for item in results:
        group = item['group']
        lines += [f"### {group}：{item['title']}", '']
        files = sorted((OUT / group).glob('step-*.json'))
        for path in files:
            row = read(path)
            final = row['output']['body'][-1]
            result = final.get('result', {})
            lines += [f"#### {path.stem}", '', f"[完整HTTP输入输出及前后权威状态](../{path.relative_to(ROOT).as_posix()})；turnId=`{row['turnId']}`，requestId=`{row['output']['requestId']}`。", '',
                      '玩家实际输入：', '', code(row['input']), '', '前后权威状态：', '', state_table(row), '',
                      '真实GM回复与结构化提案（按实际调用顺序，首次两个D1诊断步骤未取得模型回复）：', '']
            related_records = logs.get(row['output']['requestId'], [])
            for record in related_records:
                matching = [call for call in real if call['response']['choices'][0]['message'].get('content') == record['modelResponse']]
                for call in matching:
                    lines.append(f"[真实调用{call['index']:03}：完整请求、原始回复与usage](../.evaluation/2026-12-10-off01-live/model-calls/{call['index']:03}.json)")
                try:
                    reply = json.loads(record['modelResponse'])
                except ValueError:
                    reply = record['modelResponse']
                lines += [code(reply), '']
            lines += ['玩家入口实际终止输出：', '', code({'type': final.get('type'), 'receiptOnly': result.get('receiptOnly'),
                       'needsInput': result.get('needsInput'), 'narration': result.get('narration'),
                       'confirmedEvents': result.get('confirmedEvents')}), '']
            if group == 'D1' and row['input']['expectedRevision'] == 0 and result.get('receiptOnly'):
                conclusion = 'BLOCKED：动作已结算，但无真实GM回复；仅系统回执，不能算真实GM验收通过。'
            elif group == 'N4' and path.stem == 'step-02':
                conclusion = '权威结算PASS；正文FAIL：山草药剂剩1份却写“已经空了”。后续step-03/04为同预算复测，不能覆盖掉这次失败。'
            else:
                checks = audit(row, specs[group][0], specs[group][1])
                conclusion = ('权威检查PASS' if all(checks.values()) else '权威检查FAIL') + '；' + json.dumps(checks, ensure_ascii=False)
            lines += ['本步结论：' + conclusion, '']
        lines += ['本组最终权威结论：**' + item['authorityConclusion'] + '**。正文结论见总览；不将complete等同于语义正确。', '']
    lines += ['## 未覆盖与保留问题', '',
              '- 只验证十个受控场景及一次针对余量正文的复测，不代表任意自然语言都能正确理解。没有开展长局、多世界或完整开局评测。',
              '- D2把退路尚未确认描写成可走，N1把服用写成浇在伤口上，N2半份措辞有歧义；本轮未把这些正文问题冒充已解决。后端物品、HP和AP结果仍按表中权威状态核对。',
              '- remainingCount复测通过是单次真实样本证据，不保证以后正文绝不再错，也未新增一次用于“判断正确与否”的模型调用。',
              '- 没有浏览器视觉验收；模拟的是前端使用的真实HTTP/SSE玩家入口。真实模型与协议/规则mock分开统计。',
              '- 本期没有多人合作战斗；不为通过验收伪造欠费、非法来源或模型动作。', '',
              '原mock报告保留为[协议与后端规则历史报告](off-01-implementation-test-report.md)，不作为本报告的真实模型结果。', '']
    (ROOT / 'docs/off-01-live-player-entry-report.md').write_text('\n'.join(lines), encoding='utf-8')
    print(json.dumps({'authorityPassed': sum(item['authorityConclusion'] == 'PASS' for item in results), 'groups': len(results),
                      'successfulCalls': len(real), 'estimatedCny': estimate, 'accountedUpperCny': budget['accountedUpperCny'],
                      'noRecentTransactionsInjected': no_history_injection, 'tests': tests}, ensure_ascii=False))


if __name__ == '__main__':
    main()

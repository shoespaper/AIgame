"""仅离线汇总 2026-12-08 旧版证据，保留当时状态字段，不用于当前协议验收。"""
from collections import Counter
import json
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / '.evaluation/2026-12-08-manual-live'


def read(path):
    """读取一份证据文件。

    参数 path：本地 JSON 证据的完整路径。
    """
    return json.loads(path.read_text(encoding='utf-8'))


def accepted_action(record):
    """根据结算前最后一次成功提案或真实按钮确定已提交动作。

    参数 record：含请求日志和服务端流事件的完整回合证据。
    """
    events = record['response']['body']
    if not isinstance(events, list) or not any(e['type'] == 'committed' for e in events):
        return None
    if record['input'].get('choiceId'):
        return record['input']['choiceId'].split(':')[0]
    action = None
    for entry in record['modelCalls']:
        if entry['message'] == 'game.save.completed':
            break
        if entry['message'] == 'narrative.completed' and entry.get('outcome') == 'success':
            action = entry.get('proposedActionType')
    return action


def state_changes(record):
    """生成便于逐轮复核的权威状态变化摘要。

    参数 record：同一回合的前后快照及实际响应。
    """
    before = record['before']['rulesetState']
    after = record['after']['body']['rulesetState']
    changes = []
    for field, label in [('hpCurrent','HP'),('spCurrent','SP'),('xp','经验'),('level','等级')]:
        if before.get(field) != after.get(field):
            changes.append(f'{label} {before.get(field)}→{after.get(field)}')
    for field,label in [('copper','铜币'),('rations','口粮'),('potions','随身药水')]:
        a,b=before['resources'][field],after['resources'][field]
        if a != b:
            changes.append(f'{label} {a}→{b}')
    old_items={a['name']:a['quantity'] for a in before['inventory']}
    new_items={a['name']:a['quantity'] for a in after['inventory']}
    for name in sorted(set(old_items)|set(new_items)):
        a,b=old_items.get(name,0),new_items.get(name,0)
        if a != b:
            changes.append(f'背包{name} {a}→{b}')
    old_npcs={n['npcId'] for n in before['systems']['npcs']}
    changes.extend('新增NPC '+n['name'] for n in after['systems']['npcs'] if n['npcId'] not in old_npcs)
    old_abilities={a['id'] for a in before['skills']+before['spells']}
    changes.extend('学会 '+a['name'] for a in after['skills']+after['spells'] if a['id'] not in old_abilities)
    old_quests={q['questId']:q['status'] for q in before['systems']['questLog']}
    changes.extend('任务 '+q['title']+' '+old_quests.get(q['questId'],'无')+'→'+q['status']
                   for q in after['systems']['questLog'] if old_quests.get(q['questId'])!=q['status'])
    a=record['before']['world'];b=record['after']['body']['world']
    if (a['day'],a['period']) != (b['day'],b['period']):
        changes.append(f"时间 {a['day']}日{a['time']}→{b['day']}日{b['time']}")
    old_b=before['systems'].get('battle') or {};new_b=after['systems'].get('battle') or {}
    if old_b.get('active')!=new_b.get('active'):
        changes.append('战斗开启' if new_b.get('active') else '战斗结束')
    elif new_b.get('active'):
        changes.append(f"战斗回合 {old_b.get('round')}→{new_b.get('round')}")
    return '；'.join(changes) or '上述主要数值与清单无变化（地点、交谈等详见快照）'


def summarize(records):
    """统计回合完成、实际提交和失败原因。

    参数 records：同一统计总体中的真实回合记录列表。
    """
    totals = Counter()
    proposed = Counter()
    committed = Counter()
    failures = Counter()
    reasons = Counter()
    tokens = Counter()
    durations = []
    for key, record in records:
        totals['requests'] += 1
        durations.append(record['response']['durationSeconds'])
        events = record['response']['body']
        events = events if isinstance(events, list) else []
        result = (events[-1].get('result') or {}) if events else {}
        totals['complete'] += bool(events and events[-1]['type'] == 'complete')
        totals['failed'] += bool(events and events[-1]['type'] == 'failed')
        totals['receiptOnly'] += bool(result.get('receiptOnly'))
        totals['turnsWithRetry'] += any(e['type'] == 'attempt_failed' for e in events)
        totals['revisionUnchanged'] += record['before']['revision'] == record['after']['body']['revision']
        if record['input'].get('retryTurnId'):
            totals['failedTerminalReplays'] += 1
        if events and events[-1].get('code') == 'PENDING_CONFIRMATION':
            totals['pendingConfirmationGuards'] += 1
        after_commit = False
        for event in events:
            if event['type'] == 'committed':
                after_commit = True
            if event['type'] == 'attempt_failed':
                failures[('afterCommit: ' if after_commit else 'beforeCommit: ') + event.get('message', '')] += 1
        phase_action = None
        before_save = True
        for entry in record['modelCalls']:
            if entry['message'] == 'game.save.completed':
                before_save = False
            if entry['message'] != 'narrative.completed':
                continue
            totals['modelCalls'] += 1
            totals['modelCallSuccess'] += entry.get('outcome') == 'success'
            for field in ('promptTokens', 'completionTokens'):
                tokens[field] += entry.get(field) or 0
            if entry.get('reason'):
                reasons[entry['reason']] += 1
            if entry.get('upstreamStatus') == 402:
                totals['http402Calls'] += 1
            action = entry.get('proposedActionType')
            if action:
                proposed[action] += 1
            if before_save and entry.get('outcome') == 'success':
                phase_action = action
        action = accepted_action(record)
        if action:
            committed[action] += 1
        if events and events[-1]['type'] == 'complete' and not phase_action and not record['input'].get('choiceId'):
            totals['narrativeOnlyComplete'] += 1
    ordered = sorted(durations)
    return {'totals': dict(totals), 'submittedActions': dict(sorted(committed.items())),
            'proposedActionsIncludingRetries': dict(sorted(proposed.items())),
            'attemptFailures': dict(failures), 'modelFailureReasons': dict(reasons), 'tokensReported': dict(tokens),
            'durationSeconds': {'mean': round(sum(ordered)/len(ordered), 2), 'median': ordered[len(ordered)//2], 'max': max(ordered)}}


def main():
    """汇总两个模式和每局数据，写入 JSON 与动作覆盖表。"""
    records = []
    runs = {}
    for folder in sorted((OUT / 'runs').iterdir()):
        games = [(folder.name, read(p)) for p in sorted(folder.glob('turn-*.json')) if not p.name.endswith('-input.json')]
        records.extend(games)
        current = read(folder / 'current.json')['game']
        state = current['rulesetState']
        runs[folder.name] = {'gameId': current['gameId'], 'requests': len(games),
            'retainedHistoryTurns': len(current['history']['turns']),
            'statistics': summarize(games),
            'npcs': [(n['npcId'], n['name']) for n in state['systems']['npcs']],
            'abilities': [(a['id'], a['name']) for a in state['skills'] + state['spells']],
            'quests': [(q['questId'], q['status']) for q in state['systems']['questLog']],
            'resources': state['resources']}
    source = (ROOT / 'src/main/java/com/gameneko/aigame/rulesets/ap/ApGameEngineRuntime.java').read_text(encoding='utf-8')
    constants = dict(re.findall(r'private static final String (\w+) = "([^"]+)";', source))
    declarations = re.findall(r'new SupportedAction\(("[^"]+"|[A-Z_]+),', source[source.index('public List<SupportedAction> supportedActions()'):source.index('public void validateActionSource')])
    actions = sorted({a.strip('"') if a.startswith('"') else constants[a] for a in declarations} | {'confirm_npc_exchange', 'cancel_npc_exchange'})
    modes = {}
    for mode in ('on', 'off'):
        selected = [(k,r) for k,r in records if k.startswith(mode+'-')]
        modes[mode] = {'all': summarize(selected), 'first10Rounds': summarize([(k,r) for k,r in selected if r['number'] <= 10]),
                       'first11Rounds': summarize([(k,r) for k,r in selected if r['number'] <= 11])}
    evidence = {'manifest': read(OUT/'manifest.json'), 'runs': runs, 'modes': modes, 'supportedActions': actions,
                'all': summarize(records)}
    (OUT/'metrics.json').write_text(json.dumps(evidence,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
    lines = ['# 真实模型评测逐轮索引（阶段封存）', '',
             '本表由实际请求与权威快照生成，不是预设模型回答。动作列为空不代表识别失败；纯叙事、拒绝、已满足的操作与失败后退回叙事均需结合原文判断。', '',
             '文件号是每局请求序号，包含欠费与重放；批次号是并行传输分组，两者不同。两局执行过用户回溯，旧分支证据仍保留。', '']
    for key in sorted(runs):
        lines += ['## '+key, '', '| 请求 | 玩家输入 | 已提交动作 | 权威变化 | 重试事件 | 终态 |', '| --- | --- | --- | --- | --- | --- |']
        for run_key, record in records:
            if run_key != key:
                continue
            events=record['response']['body']
            terminal=events[-1] if isinstance(events,list) and events else {}
            number=record['number'];path=(OUT/'runs'/key/f'turn-{number:03d}.json').as_posix()
            player=record['input']['input'].replace('|','\\|').replace('\n',' ')
            if record['input'].get('choiceId'):
                player='[按钮] '+player
            outcome=terminal.get('code') or terminal.get('type') or str(record['response']['status'])
            if (terminal.get('result') or {}).get('receiptOnly'):
                outcome+='（仅系统回执）'
            if record['input'].get('retryTurnId'):
                outcome+='（重放失败终态）'
            retries=sum(e['type']=='attempt_failed' for e in events) if isinstance(events,list) else 0
            changes=state_changes(record).replace('|','\\|')
            lines.append(f'| [{number}]({path}) | {player} | {accepted_action(record) or "—"} | {changes} | {retries} | {outcome} |')
        lines.append('')
    (OUT/'round-index.md').write_text('\n'.join(lines)+'\n',encoding='utf-8')
    print(json.dumps({'all':evidence['all'],'modes':modes,'actions':actions},ensure_ascii=False,indent=2))


if __name__ == '__main__':
    main()

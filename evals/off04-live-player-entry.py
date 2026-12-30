"""OFF-04验收只模拟玩家HTTP/SSE操作，GM经预算代理调用真实模型。"""

import argparse
from copy import deepcopy
from datetime import datetime, timezone
import importlib.util
import json
from pathlib import Path
from urllib.request import HTTPSHandler
from uuid import uuid4

ROOT = Path(__file__).resolve().parents[1]
SPEC = importlib.util.spec_from_file_location('off04_gateway', ROOT / 'evals/off02-live-player-entry.py')
gateway = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(gateway)
OUT = ROOT / '.evaluation/2026-12-11-off04-live'
gateway.OUT = OUT
# 使用当前系统DNS和标准TLS，不沿用旧评测固定的网络地址。
gateway.VerifiedApiHandler = HTTPSHandler
read, save, api = gateway.read, gateway.save, gateway.api


def item(identity, name, kind, count, effects):
    """创建离线初始资产；identity为稳定ID，effects为已确认的物品配置。"""
    return {'id': identity, 'name': name, 'type': kind, 'count': count, 'effects': effects,
            'damage': '', 'weaponDamageBonus': 0, 'armorMitigationBonus': 0}


def prepare():
    """从已保存真实场景创建隔离前态，设定同目标预算，不产生模型调用。"""
    if (OUT / 'manifest.json').exists():
        raise RuntimeError('已有OFF-04账本，不能重置预算')
    source = ROOT / '.evaluation/2026-12-11-off03-live'
    worldbook = read(source / 'worldbooks/off03_eval.json')
    worldbook['_meta']['world_name'] = 'off04_eval'
    worldbook['world_setting']['world_desc_hint'] = ('青石镇是普通奇幻小镇，有粮铺、镇东驿站和镇外林地。'
        '粮店老板邵四娘愿意卖三份炒米拌豆，共六铜，玩家自带袋不收袋费。'
        '邵四娘还有一份送信到镇东驿站、回来报信的委托，尚未接取。'
        '镇外林地已知有灰背狼，可以由玩家决定何时前去挑战。')
    save(OUT / 'worldbooks/off04_eval.json', worldbook)
    manifest = {'created': datetime.now(timezone.utc).isoformat(), 'port': gateway.port(),
                'proxyPort': gateway.port(), 'model': 'deepseek-flash', 'groups': {}}
    for group, difficulty in [('A', 'adventure'), ('B', 'hard'), ('C', 'adventure')]:
        envelope = read(source / 'N1/fixture.json')
        game = 'off04-live-' + group.lower()
        envelope.update(gameId=game, worldId='off04_eval')
        state = envelope['state']
        state.update(gameId=game, worldId='off04_eval', revision=0)
        state['worldState'].update(worldId='off04_eval', revision=0, day=1, time='上午', period='morning',
                                   location='青石镇粮铺', currentRegion='青石镇', deadlineEvents=[], worldEvents=[], activePriceModifiers={})
        player = state['rulesetState']['player']
        player.update(difficulty=difficulty, hpCurrent=20, spCurrent=3, statusEffects=[])
        player['inventory'] = [item('off04-copper', '铜币', 'currency', 60, {}),
                               item('off04-potion', '基础药水', 'consumable', 3, {'hpRecovery': 10, 'requiresMissingHp': True})]
        if group != 'C':
            player['inventory'] += [item('off04-rice', '炒米拌豆', 'food', 3, {'supplyUnits': 1}),
                                    item('off04-meal', '药膳饭', 'food', 2, {'supplyUnits': 1, 'hpRecovery': 6, 'spRecovery': 2})]
        npc = deepcopy(state['rulesetState']['systems']['npcs'][0])
        npc.update(npcId='shao', name='邵四娘', type='粮店老板', location='青石镇粮铺', lifeEvents=[], interactions=[])
        state['rulesetState']['systems'] = {'questLog': [{'questId': 'letter', 'title': '送信到镇东', 'region': '镇东驿站',
            'questGiverNpcId': 'shao', 'goal': '到镇东驿站送信后回来报信', 'handInInstructions': '当面向邵四娘汇报',
            'status': 'AVAILABLE', 'objectives': [], 'reward': {'experience': 0, 'copper': 0, 'rations': 0, 'potions': 0},
            'generatedDay': 1, 'deadlineDays': 0, 'daysRemaining': 0, 'failureReason': ''}],
            'npcs': [npc], 'battle': None, 'pendingExchange': None,
            'hungerLevel': 2 if group == 'C' else 0,
            'mealWindowId': '1:daylight' if difficulty == 'adventure' else '1:morning', 'mealSatisfied': False}
        opening = ('你在青石镇粮铺。邵四娘已经登记为可互动人物，正等你开口。'
                   '炒米拌豆三份共六铜，自带袋不另收费，目前双方尚未交付。'
                   '送信到镇东的委托可接取；镇外林地有已知灰背狼，可自行决定何时去挑战。')
        envelope['timeline'] = {'opening': {'narration': opening, 'options': ['继续对话'], 'receiptOnly': False}}
        save(OUT / 'saves' / (game + '.json'), envelope)
        save(OUT / group / 'fixture.json', envelope)
        manifest['groups'][group] = {'gameId': game, 'steps': 0, 'difficulty': difficulty}
    save(OUT / 'manifest.json', manifest)
    save(OUT / 'budget.json', {'limitCny': 10, 'dispatchCeilingCny': 9.5, 'maxCalls': 48,
        'maxOutputTokens': 8192, 'maxInputUtf8Bytes': 60000,
        'pricingSource': 'https://api-docs.deepseek.com/zh-cn/quick_start/pricing/',
        'peakCnyPerMillion': {'inputMiss': 2, 'inputHit': 0.04, 'output': 8},
        'calls': [], 'inFlightReserveCny': 0, 'accountedUpperCny': 0})
    save(OUT / 'plan.json', {'objective': 'OFF-04分难度餐段、饥饿升级、主动进食与门槛解除',
        'scope': 'A冒险两餐连续操作，B艰难三餐连续操作，C原例食品购买确认；叙事/噩梦及边界先由离线规则测试覆盖。',
        'criteria': '不自动扣粮；首次饥饿正文；lv1无AP惩罚、lv2减半、lv3不接任务/战斗；自然语言吃一份清空等级并满足本餐，之后门槛解除；购买不算吃饭。',
        'simulation': '只模拟玩家正常HTTP/SSE输入及当前返回的交易确认选项；初始世界/存档离线预置，不预置GM回复，不向GM发送期望动作或答案。',
        'model': 'deepseek-flash / 官方当前版本DeepSeek-V4.1-Flash-1017', 'maxOutputTokens': 8192,
        'pricingChecked': '2026-12-11官方价格；峰时未缓存输入2元/百万、缓存0.04元/百万、输出8元/百万。全输入按未缓存作保守边界。',
        'estimatedCny': '预计35至43次上游调用，通常低于2元；含纠错与所有定向重跑总上限48次。',
        'worstCaseCny': 48 * ((60000 + 1024) * 2 + 8192 * 8) / 1_000_000,
        'limits': '共用持久化账本，每次发起前计入已用、在途和本次最坏费用；不足即拒绝新调用，不重置，不产生开局/Judge/生图费用。'})
    print('离线创建3组前态，0次付费调用；共同预算10元，48次最坏费用9.004032元。')


def operate(group, player_input, choice=None, reconnect=False):
    """依据上一步真实回复输入下一步；group为组别，choice仅选择当前交易确认卡。"""
    manifest = read(OUT / 'manifest.json')
    game = manifest['groups'][group]['gameId']
    before = api(manifest['port'], '/api/games/' + game)['body']
    payload = {'expectedRevision': before['revision'], 'playerInput': player_input, 'locale': 'zh-CN'}
    if choice:
        prefix = 'confirm_npc_exchange' if choice == 'confirm' else 'cancel_npc_exchange'
        selected = next(row for row in before['actionChoices'] if row['id'].startswith(prefix))
        payload['choiceId'] = selected['id']
    turn = str(uuid4())
    record = {'group': group, 'started': datetime.now(timezone.utc).isoformat(), 'turnId': turn, 'input': payload, 'before': before}
    record['output'] = api(manifest['port'], f'/api/games/{game}/narration/turns/{turn}', payload)
    record['after'] = api(manifest['port'], '/api/games/' + game)['body']
    if reconnect:
        count = len(read(OUT / 'budget.json')['calls'])
        record['reconnect'] = api(manifest['port'], f'/api/games/{game}/narration/turns/{turn}', payload)
        record['afterReconnect'] = api(manifest['port'], '/api/games/' + game)['body']
        record['reconnectModelCallsAdded'] = len(read(OUT / 'budget.json')['calls']) - count
    record['finished'] = datetime.now(timezone.utc).isoformat()
    index = max((int(file.stem.split('-')[1]) for file in (OUT / group).glob('step-*.json')), default=0) + 1
    save(OUT / group / f'step-{index:02}.json', record)
    manifest = read(OUT / 'manifest.json')
    manifest['groups'][group]['steps'] = index
    save(OUT / 'manifest.json', manifest)
    terminal = record['output']['body'][-1]
    result = terminal.get('result') or {}
    systems = record['after']['rulesetState']['systems']
    print(json.dumps({'group': group, 'step': index, 'terminal': terminal.get('type'),
        'narration': result.get('narration'), 'needsInput': result.get('needsInput'), 'events': result.get('confirmedEvents'),
        'world': record['after']['world'], 'hungerLevel': systems['hungerLevel'], 'mealSatisfied': systems['mealSatisfied'],
        'inventory': record['after']['rulesetState']['player']['inventory']}, ensure_ascii=False))


def main():
    """提供离线准备、启动隔离服务、真实玩家输入、预算查看和停止入口。"""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('command', choices=['prepare', 'serve', 'operate', 'status', 'stop'])
    parser.add_argument('--group')
    parser.add_argument('--input', default='')
    parser.add_argument('--choice', choices=['confirm', 'cancel'])
    parser.add_argument('--reconnect', action='store_true')
    args = parser.parse_args()
    if args.command == 'prepare': prepare()
    elif args.command == 'serve': gateway.serve()
    elif args.command == 'operate': operate(args.group, args.input, args.choice, args.reconnect)
    elif args.command == 'status': print(json.dumps(read(OUT / 'budget.json'), ensure_ascii=False))
    else: api(read(OUT / 'manifest.json')['proxyPort'], '/stop')


if __name__ == '__main__':
    main()

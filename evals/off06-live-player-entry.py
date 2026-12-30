"""OFF-06 复用真实 HTTP 玩家入口和累计预算代理，只替换隔离夹具。"""
import importlib.util
import json, argparse
from uuid import uuid4
from copy import deepcopy
from pathlib import Path
from datetime import datetime, timezone

ROOT = Path(__file__).resolve().parents[1]
SPEC = importlib.util.spec_from_file_location('player', ROOT / 'evals/off04-live-player-entry.py')
player = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(player)
OUT = player.OUT = player.gateway.OUT = ROOT / '.evaluation/2026-12-16-off06-live'
read, save = player.read, player.save


def prepare():
    """准备两个独立的玩家起点，同一目标的所有请求共享账本。"""
    if any((OUT / name).exists() for name in ['budget.json', 'manifest.json', 'model-calls']):
        raise RuntimeError('已有评测记录，禁止重置')
    source = ROOT / '.evaluation/2026-12-16-off05-live'
    book = read(source / 'worldbooks/off05_eval.json')
    book['_meta']['world_name'] = 'off06_eval'
    book['world_setting'].update(world_name_hint='苇港渡镇',world_desc_hint=(
        '苇港渡镇的船主阿芦守在码头。因涨水将至，她急需人查看旧闸口有无堵塞、闸板和绞盘铁销是否完好、闸内水深。'
        '最迟明天上午结束前当面回报。阿芦出三十枚铜币，接活即付十枚，验收再付二十枚。旧闸在码头旁，步行几分钟就到。'
        '镇里铁匠石亭另外在找人拓下老桥桥碑的落款给他辨认，随时交都行，没有期限。'
        '他开出的报酬是接活先给两枚银币，交差另给三枚银币、一柄青锋短剑和两份能充饥的面包。'
        '石亭只需看清拓印，不收走凭据。桥碑靠近铁匠铺，随时可以前往。'))
    save(OUT / 'worldbooks/off06_eval.json', book)
    manifest = dict(created=datetime.now(timezone.utc).isoformat(), port=player.gateway.port(),
                    proxyPort=player.gateway.port(), model='deepseek-flash', groups={})
    for group in ['A', 'B']:
        envelope = read(source / 'A/fixture.json')
        game = 'off06-live-' + group.lower()
        for obj in [envelope, envelope['state']]:
            obj.update(gameId=game, worldId='off06_eval')
        location = '苇港渡镇码头' if group=='A' else '苇港渡镇铁匠铺'
        envelope['state']['worldState'].update(worldId='off06_eval', location=location, currentRegion='苇港渡镇')
        rules = envelope['state']['rulesetState']
        rules['player']['inventory'] = [player.item('coin06','铜币','currency',50,{}),
                                        player.item('heal06','疗伤药','consumable',1,{'hpRecovery':5})]
        npc = rules['systems']['npcs'][0]
        npc.update(npcId='alu',name='阿芦',type='船主', location='苇港渡镇码头')
        smith=deepcopy(npc)
        smith.update(npcId='shiting',name='石亭',type='铁匠',location='苇港渡镇铁匠铺')
        rules['systems']['npcs'].append(smith)
        envelope['timeline']['opening']['narration'] = ('午后，你在苇港渡镇码头遇到正在为旧闸发愁的阿芦。' if group=='A'
            else '午后，你在苇港渡镇铁匠铺门前见到石亭，听说他在打听老桥的碑文。')
        save(OUT / group / 'fixture.json', envelope)
        save(OUT / 'saves' / (game+'.json'), envelope)
        manifest['groups'][group] = dict(gameId=game, steps=0)
    save(OUT / 'manifest.json', manifest)
    save(OUT / 'budget.json', dict(limitCny=10,dispatchCeilingCny=8,maxCalls=40,maxOutputTokens=8192,
         maxInputUtf8Bytes=60000,pricingSource='https://api-docs.deepseek.com/zh-cn/quick_start/pricing/',
         peakCnyPerMillion=dict(inputMiss=2,inputHit=0.04,output=8),calls=[],inFlightReserveCny=0,accountedUpperCny=0))
    save(OUT / 'plan.json',dict(objective='OFF-06，预付、验收、混合奖励和期限',
        scope='A旧闸有期限，B拓印无期限，C从A真实接取后存档分支等到逾期。文本与实际按钮，按回复决定后续操作。',
        criteria='发布不发奖，接取只发一次预付，完成另发约定奖励和经验，跨日无期限仍有效，有期限逾期无尾款、保留预付，重连无重复。分别评价正文、意图和结算。',
        pricingChecked='2026-12-16 官方Flash峰价，未命中2、命中0.04、输出8元每百万。按每次约9000输入1500输出、20至30次约0.6至0.9元估算。',
        limits='每轮10次尝试，含在途及重试共40次，输入60000字节另留1024，输出8192。共用账本，拒绝超过8元的派发。',worstCaseCny=7.50336))


def prepare_retest():
    """复用首轮原始世界和两个空任务栏存档，继承首轮全部调用及费用。"""
    source = ROOT / '.evaluation/2026-12-16-off06-live'
    if OUT.exists():
        raise RuntimeError('已有复测目录，禁止重置')
    budget = read(source / 'budget.json')
    if len(budget['calls']) != 38 or budget['inFlightReserveCny'] > 1e-8:
        raise RuntimeError('请核对首轮已结清的预算')
    budget.update(maxCalls=78, dispatchCeilingCny=9)
    save(OUT / 'budget.json', budget)
    save(OUT / 'worldbooks/off06_eval.json', read(source / 'worldbooks/off06_eval.json'))
    manifest = dict(created=datetime.now(timezone.utc).isoformat(), port=player.gateway.port(),
                    proxyPort=player.gateway.port(), model='deepseek-flash', groups={})
    for group in ['A', 'B']:
        envelope = read(source / group / 'fixture.json')
        game = envelope['gameId']
        save(OUT / group / 'fixture.json', envelope)
        save(OUT / 'saves' / (game+'.json'), envelope)
        manifest['groups'][group] = dict(gameId=game, steps=0)
    save(OUT / 'manifest.json', manifest)
    plan = read(source / 'plan.json')
    plan.update(objective='OFF-06 独立期限协议同场景复验，从空任务栏发布、接取和交差',
                limits='首轮38次已计费，最多新增40次，每阶段10次尝试，输入60000字节另留1024，输出8192，含在途9元停止。',
                worstCaseCny=budget['accountedUpperCny'] + 7.50336)
    save(OUT / 'plan.json', plan)


def branch():
    """保留实际接取结果，另建独立存档对照到期。仅替换游戏标识。"""
    manifest=read(OUT/'manifest.json')
    assert 'C' not in manifest['groups']
    game=manifest['groups']['A']['gameId']
    envelope=read(OUT/'saves'/(game+'.json'))
    assert envelope['state']['rulesetState']['systems']['questLog'][0]['status']=='ACTIVE'
    copy=json.loads(json.dumps(envelope).replace(game,'off06-live-c'))
    save(OUT/'C/fixture.json',copy)
    save(OUT/'saves/off06-live-c.json',copy)
    manifest['groups']['C']=dict(gameId='off06-live-c',steps=0,fromStep=manifest['groups']['A']['steps'])
    save(OUT/'manifest.json',manifest)


api=player.api
def operate(group, player_input, choice=None, reconnect=False):
    """依据上一步真实回复输入下一步；group为组别，choice仅选择当前任务栏接取选项。"""
    manifest = read(OUT / 'manifest.json')
    game = manifest['groups'][group]['gameId']
    before = api(manifest['port'], '/api/games/' + game)['body']
    payload = {'expectedRevision': before['revision'], 'playerInput': player_input, 'locale': 'zh-CN'}
    if choice:
        prefix = 'accept_quest:'
        selected = next(row for row in before['actionChoices'] if row['id'].startswith(prefix))
        payload.update(choiceId=selected['id'],playerInput=selected['label'])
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
        'quests':systems['questLog'], 'hungerLevel': systems['hungerLevel'], 'mealSatisfied': systems['mealSatisfied'],
        'inventory': record['after']['rulesetState']['player']['inventory']}, ensure_ascii=False))


def main():
    """提供离线准备、启动隔离服务、真实玩家输入、预算查看和停止入口。"""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('command', choices=['prepare', 'branch', 'serve', 'operate', 'status', 'stop'])
    parser.add_argument('--group')
    parser.add_argument('--input', default='')
    parser.add_argument('--choice', choices=['accept'])
    parser.add_argument('--reconnect', action='store_true')
    global OUT
    parser.add_argument('--deadline-retest', action='store_true')
    args = parser.parse_args()
    if args.deadline_retest:
        OUT = player.OUT = player.gateway.OUT = ROOT / '.evaluation/2026-12-16-off06-deadline-live'
    if args.command == 'prepare':
        if args.deadline_retest:
            prepare_retest()
        else:
            prepare()
    elif args.command == 'branch': branch()
    elif args.command == 'serve': player.gateway.serve()
    elif args.command == 'operate': operate(args.group, args.input, args.choice, args.reconnect)
    elif args.command == 'status': print(json.dumps(read(OUT / 'budget.json'), ensure_ascii=False))
    else: api(read(OUT / 'manifest.json')['proxyPort'], '/stop')


if __name__ == '__main__':
    main()



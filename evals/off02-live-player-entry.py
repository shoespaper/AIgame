"""模拟玩家 HTTP 操作，GM 经原协议调用真实模型；共用持久化费用边界。"""

import argparse
from copy import deepcopy
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from http.client import HTTPSConnection
import json
from pathlib import Path
import socket
import subprocess
import threading
import time
from urllib.error import HTTPError
from urllib.request import Request, urlopen, build_opener, ProxyHandler, HTTPSHandler
from uuid import uuid4

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / '.evaluation/2026-12-11-off02-live'
LOCK = threading.Lock()


class VerifiedApiConnection(HTTPSConnection):
    """使用公开 DNS 已验证地址连接原服务，仍按 api.deepseek.com 校验证书与 SNI。"""
    def connect(self):
        """只覆盖本评测上游连接的 DNS 地址，不改系统代理或证书校验。"""
        raw = socket.create_connection(('116.196.150.245', 443), timeout=self.timeout)
        self.sock = self._context.wrap_socket(raw, server_hostname=self.host)


class VerifiedApiHandler(HTTPSHandler):
    """为原 API 域名提供一次验证过的直接连接。"""
    def https_open(self, request):
        """转发 request 到相同认证服务，禁止代理改写路由。"""
        return self.do_open(VerifiedApiConnection, request, context=self._context)


def save(path, value):
    """将不含认证信息的证据原子落盘；path 为目标文件，value 为 JSON 数据。"""
    path.parent.mkdir(parents=True, exist_ok=True)
    temporary = path.with_suffix('.tmp')
    temporary.write_text(json.dumps(value, ensure_ascii=False, indent=2), encoding='utf-8')
    temporary.replace(path)


def read(path):
    """读取 path 指定的 UTF-8 JSON 文件。"""
    return json.loads(path.read_text(encoding='utf-8'))


def port():
    """获取独立本地服务的临时端口。"""
    with socket.socket() as probe:
        probe.bind(('127.0.0.1', 0))
        return probe.getsockname()[1]


def api(number, path, body=None):
    """调用本地玩家入口；number 为端口，path 为路由，body 为空时执行 GET。"""
    request_id = str(uuid4())
    data = None if body is None else json.dumps(body, ensure_ascii=False).encode('utf-8')
    request = Request(f'http://127.0.0.1:{number}{path}', data=data,
                      headers={'Content-Type': 'application/json', 'X-Request-Id': request_id})
    start = time.monotonic()
    try:
        with urlopen(request, timeout=600) as response:
            content = response.read().decode('utf-8')
            result = ([json.loads(line[5:]) for line in content.splitlines() if line.startswith('data:')]
                      if 'text/event-stream' in response.headers.get('Content-Type', '') else json.loads(content))
            return {'status': response.status, 'requestId': request_id,
                    'seconds': round(time.monotonic() - start, 3), 'body': result}
    except HTTPError as failure:
        return {'status': failure.code, 'requestId': request_id, 'body': json.loads(failure.read())}


def prepare():
    """离线准备交换场景与统一预算，不调用模型、不改正式存档。"""
    if (OUT / 'manifest.json').exists(): raise RuntimeError('已有账本，禁止重置')
    source = read(ROOT / '.evaluation/2026-12-10-off01-live/N1/fixture.json')
    manifest = {'created': datetime.now(timezone.utc).isoformat(), 'port': port(), 'proxyPort': port(), 'model': 'deepseek-flash', 'groups': {}}
    context = '石桥边镇是普通奇幻边镇。药师阿岑经营药铺，也出售旅行食物和收购完好的补给。铜币按枚计价。杜岩是腿骨受伤的矿工，何六是照顾他的护卫。伤者不能搬动，由护卫联系队长和担架。'
    save(OUT / 'worldbooks/off02_eval.json', {'_meta': {'version': '1.0', 'world_name': 'off02_eval', 'type': 'fantasy'}, 'world_setting': {'world_name_hint': '石桥边镇', 'world_desc_hint': context, 'type': 'fantasy'}})
    def item(name, category, count, effects):
        return {'id': str(uuid4()), 'name': name, 'type': category, 'count': count, 'effects': effects, 'damage': '', 'weaponDamageBonus': 0, 'armorMitigationBonus': 0}
    for group in ['D1','D2','D3','N1','N2','N3','N4','N5','N6','N7']:
        envelope = deepcopy(source); state = envelope['state']; game_id = 'off02-live-' + group.lower()
        envelope.update(gameId=game_id, worldId='off02_eval'); state.update(gameId=game_id, worldId='off02_eval', revision=0)
        state['worldState'].update(worldId='off02_eval', revision=0, location='旧哨塔' if group in ('N1','N7') else '阿岑药铺', currentRegion='town', time='上午', period='morning')
        state['character'].update(name='林舟',age=24,gender='男')
        player=state['rulesetState']['player'];player.update(characterName='林舟',age=24,gender='男',hpCurrent=20,spCurrent=7)
        player['inventory'][0]['count']=55;player['inventory'][1]['count']=3
        npcs=[]
        for id,name,kind in [('acen','阿岑','药师'),('duyan','杜岩','伤者'),('heliu','何六','护卫')]:
            if group=='N7' and id=='duyan': continue
            npc=deepcopy(state['rulesetState']['systems']['npcs'][0]);npc.update(npcId=id,name=name,type=kind,location=state['worldState']['location']);npcs.append(npc)
        state['rulesetState']['systems'].update(npcs=npcs,battle=None,pendingExchange=None,hungry=False)
        opening='阿岑正在药铺柜台前等你。柜台上有解毒药膏，每盒可清除异常状态，不恢复生命和法力。双方尚未交付物品。'
        if group in ('D1','D3','N2'): opening+='阿岑已答应拿一盒解毒药膏换一瓶基础药水，交付前还要由你核对。'
        if group=='D2': opening+='阿岑报出价格：两枚铜币买一份肉干。'
        if group=='N3': opening+='面包一份一枚铜币，肉干一份两枚铜币。'
        if group=='N4': opening+='阿岑愿意用四枚铜币收购两份干粮。'
        if group=='N5':
            player['inventory'].append(item('解毒药膏','consumable',2,{'clearStatuses':True}))
            opening+='阿岑感谢你送来消息，主动提出白送一盒同样的解毒药膏。'
        if group=='N6':
            player['inventory'].append(item('山草药剂','consumable',1,{'hpRecovery':20}))
            opening+='阿岑愿意用一盒解毒药膏换一瓶山草药剂。你背包有两种同名山草药剂，一种恢复5点生命，另一种恢复20点生命。'
        if group in ('N1','N7'): opening='你和何六在旧哨塔照看腿骨受伤的杜岩。何六正在固定他的伤腿，附近有清水。你背包里有基础药水和山草药剂，尚未取出或交给任何人。'
        envelope['timeline']={'opening':{'narration':opening,'options':['继续对话'],'receiptOnly':False}}
        save(OUT/'saves'/(game_id+'.json'),envelope);save(OUT/group/'fixture.json',envelope)
        manifest['groups'][group]={'gameId':game_id,'steps':0}
    save(OUT/'manifest.json',manifest)
    save(OUT/'budget.json',{'limitCny':10,'dispatchCeilingCny':9.5,'maxCalls':50,'maxOutputTokens':8192,'maxInputUtf8Bytes':60000,'pricingSource':'https://api-docs.deepseek.com/zh-cn/quick_start/pricing/','peakCnyPerMillion':{'inputMiss':2,'inputHit':0.04,'output':8},'calls':[],'inFlightReserveCny':0,'accountedUpperCny':0})
    save(OUT/'plan.json',{'objective':'OFF-02真实GM玩家验收，3组直执行+7组自然语言','criteria':'赠送不是自用；提案不扣款；确认才原子交付并按同质属性合并；取消/重连/旧卡不重复扣款；原始输入模糊时GM澄清，未登记收礼人先登记；正文与实际状态一致','scope':'玩家HTTP/SSE入口真实、GM真实、规则持久化真实；仅初始存档离线预置；不产生开局/Judge/模板/图片费用。预期动作和判定不发送给GM。','limits':'全部调用包括纠错重跑共用50次总上限，输入60000UTF8字节+1024预留，输出8192；9.5元停止新请求','worstCaseCny':9.3792,'estimatedCny':'约36次调用，预计1至2元；逐次按最坏请求预留并按usage累计峰时未缓存上界。','pricingChecked':'2026-12-11官方价格；输入未缓存2元/百万、输出8元/百万；缓存命中0.04元/百万。'})
    print('准备10组隔离场景，0次付费调用；总预算10元，最坏上界9.3792元')


class Proxy(BaseHTTPRequestHandler):
    """只转发真实 GM 请求并拦截预算，不预置动作、答案或正文。"""
    def log_message(self, *_args):
        """禁止默认 HTTP 日志输出认证或错误正文。"""

    def do_GET(self):
        """读取共用预算状态，或关闭本次创建的服务。"""
        if self.path == '/stop':
            self.server.stopping.set()
        self.reply(200, json.dumps(read(OUT / 'budget.json')).encode())

    def reply(self, status, payload):
        """回写 JSON；status 为状态码，payload 为编码后的安全内容。"""
        self.send_response(status)
        self.send_header('Content-Type', 'application/json')
        self.send_header('Content-Length', str(len(payload)))
        self.end_headers()
        self.wfile.write(payload)

    def do_POST(self):
        """检查费用预留后转发当前原始模型请求，记录真实输出与 usage。"""
        if self.headers.get('Transfer-Encoding', '').lower() == 'chunked':
            chunks = []
            while True:
                size = int(self.rfile.readline().split(b';', 1)[0].strip(), 16)
                if not size:
                    self.rfile.readline()
                    break
                chunks.append(self.rfile.read(size))
                self.rfile.read(2)
            raw = b''.join(chunks)
        else:
            raw = self.rfile.read(int(self.headers['Content-Length']))
        body = json.loads(raw)
        input_bytes = sum(len(message['content'].encode('utf-8')) for message in body['messages'])
        output_cap = body.get('max_tokens', 0)
        reserve = ((input_bytes + 1024) * 2 + output_cap * 8) / 1_000_000
        with LOCK:
            budget = read(OUT / 'budget.json')
            dispatched = sum(call.get('countsAsUpstreamAttempt', True) for call in budget['calls'])
            if (dispatched >= budget['maxCalls'] or input_bytes > budget['maxInputUtf8Bytes']
                    or not 0 < output_cap <= budget['maxOutputTokens']
                    or budget['accountedUpperCny'] + budget['inFlightReserveCny'] + reserve > budget['dispatchCeilingCny']):
                save(OUT / 'budget-rejection.json', {'inputBytes': input_bytes, 'outputCap': output_cap, 'reserve': reserve})
                self.reply(429, b'{"error":{"code":"evaluation_budget_limit","message":"Evaluation budget boundary"}}')
                return
            index = len(budget['calls']) + 1
            budget['calls'].append({'index': index, 'reservedCny': reserve, 'status': 'in_flight'})
            budget['inFlightReserveCny'] += reserve
            save(OUT / 'budget.json', budget)
        evidence = {'index': index, 'started': datetime.now(timezone.utc).isoformat(), 'request': body,
                    'reservedCny': reserve, 'inputUtf8Bytes': input_bytes}
        started = time.monotonic()
        settings = self.server.settings
        endpoint = settings['baseUrl'].rstrip('/') + '/chat/completions'
        request = Request(endpoint, data=raw, headers={'Authorization': 'Bearer ' + settings['apiKey'], 'Content-Type': 'application/json'})
        cost = reserve
        try:
            with self.server.upstream.open(request, timeout=100) as response:
                payload = response.read()
                result = json.loads(payload)
                evidence['response'] = result
                evidence['httpStatus'] = response.status
                usage = result.get('usage', {})
                if 'prompt_tokens' in usage and 'completion_tokens' in usage:
                    # 全输入按未命中、全时段按峰时计费，得到实际usage对应的保守上界。
                    cost = (usage['prompt_tokens'] * 2 + usage['completion_tokens'] * 8) / 1_000_000
                self.reply(response.status, payload)
        except HTTPError as failure:
            evidence['httpStatus'] = failure.code
            evidence['normalizedReason'] = 'upstream_http_error'
            self.reply(failure.code, b'{"error":{"code":"upstream_http_error","message":"Upstream request rejected"}}')
        except Exception as failure:
            evidence['normalizedReason'] = type(failure).__name__
            self.reply(502, b'{"error":{"code":"upstream_transport_error","message":"Upstream transport failed"}}')
        finally:
            evidence['seconds'] = round(time.monotonic() - started, 3)
            evidence['accountedUpperCny'] = cost
            save(OUT / 'model-calls' / f'{index:03}.json', evidence)
            with LOCK:
                budget = read(OUT / 'budget.json')
                budget['calls'][index - 1].update({'status': 'finished', 'accountedUpperCny': cost})
                budget['inFlightReserveCny'] = max(0, budget['inFlightReserveCny'] - reserve)
                budget['accountedUpperCny'] += cost
                save(OUT / 'budget.json', budget)


def serve():
    """启动隔离后端与费用代理；真实认证只在代理内存读取，不另存。"""
    manifest = read(OUT / 'manifest.json')
    directory = read(ROOT / 'data/narrative-settings.json')
    binding = directory['defaultBinding']
    provider = next(p for p in directory['providers'] if p['id'] == binding['providerId'])
    model = next(m for m in provider['models'] if m['id'] == binding['modelId'])
    if not directory['enabled'] or provider['protocol'] != 'OPENAI_CHAT' or model['tokenField'] != 'max_tokens' or not model['jsonObject']:
        raise RuntimeError('原评测仅支持已启用的 Chat JSON 模型和 max_tokens 预算。')
    settings = dict(provider, model=model['id'])
    if settings['model'] != 'deepseek-flash' or settings['baseUrl'].rstrip('/') != 'https://api.deepseek.com':
        raise RuntimeError('供应商或模型已变，必须重新核算价格。')
    server = ThreadingHTTPServer(('127.0.0.1', manifest['proxyPort']), Proxy)
    server.settings = settings
    server.upstream = build_opener(ProxyHandler({}), VerifiedApiHandler())
    server.stopping = threading.Event()
    threading.Thread(target=server.serve_forever, daemon=True).start()
    proxy = dict(provider, apiKey='local-budget-gateway', baseUrl=f"http://127.0.0.1:{manifest['proxyPort']}",
                 models=[dict(model, maxTokens=8192)])
    save(OUT / 'model.json', {'enabled': True, 'providers': [proxy], 'defaultBinding': binding,
                              'judgeBinding': None, 'revision': str(uuid4()), 'requiresSetup': False})
    properties = {'server.port': manifest['port'], 'server.address': '127.0.0.1',
                  'aigame.templates.enabled': 'false', 'aigame.content.root': OUT.as_posix(),
                  'aigame.persistence.root': (OUT / 'saves').as_posix(),
                  'aigame.narrative.settings-file': (OUT / 'model.json').as_posix(),
                  'aigame.image.settings-file': (OUT / 'disabled-image.json').as_posix(),
                  'aigame.image.assets-directory': (OUT / 'scenes').as_posix(),
                  'aigame.logging.directory': (OUT / 'logs').as_posix(),
                  'aigame.logging.run-id': OUT.name}
    config = OUT / 'launch.properties'
    config.write_text(''.join(f'{k}={v}\n' for k, v in properties.items()), encoding='utf-8')
    with (OUT / 'server.log').open('wb') as log:
        process = subprocess.Popen(['java', '-jar', str(ROOT / 'target/AIgame-0.0.1-SNAPSHOT.jar'),
                                    '--spring.config.additional-location=' + config.as_uri()], cwd=ROOT,
                                   stdout=log, stderr=log, creationflags=getattr(subprocess, 'CREATE_NO_WINDOW', 0))
        manifest['backendPid'] = process.pid
        save(OUT / 'manifest.json', manifest)
        try:
            while not server.stopping.wait(1):
                if process.poll() is not None:
                    raise RuntimeError('隔离后端提前退出，请查本地日志。')
        finally:
            process.terminate()
            process.wait(timeout=15)
            server.shutdown()


def operate(group, text, choice_name=None, healing=None, reconnect=False):
    """执行当前玩家决定；group 为组别，text 为原文，其余仅选择已显示按钮或重连。"""
    manifest = read(OUT / 'manifest.json')
    run = manifest['groups'][group]
    game_id = run['gameId']
    before = api(manifest['port'], '/api/games/' + game_id)['body']
    payload = {'expectedRevision': before['revision'], 'playerInput': text, 'locale': 'zh-CN'}
    if choice_name:
        prefix = 'confirm_npc_exchange' if choice_name == 'confirm' else 'cancel_npc_exchange'
        choice = next(choice for choice in before['actionChoices'] if choice['id'].startswith(prefix))
        payload['choiceId'] = choice['id']
    turn_id = str(uuid4())
    evidence = {'group': group, 'turnId': turn_id, 'input': payload, 'before': before}
    result = api(manifest['port'], f'/api/games/{game_id}/narration/turns/{turn_id}', payload)
    evidence['output'] = result
    evidence['after'] = api(manifest['port'], '/api/games/' + game_id)['body']
    if reconnect:
        evidence['reconnect'] = api(manifest['port'], f'/api/games/{game_id}/narration/turns/{turn_id}', payload)
        evidence['afterReconnect'] = api(manifest['port'], '/api/games/' + game_id)['body']
    manifest = read(OUT / 'manifest.json')
    run = manifest['groups'][group]
    run['steps'] = max((int(path.stem.split('-')[1]) for path in (OUT / group).glob('step-*.json')), default=0) + 1
    save(OUT / group / f"step-{run['steps']:02}.json", evidence)
    save(OUT / 'manifest.json', manifest)
    terminal = result['body'][-1] if isinstance(result['body'], list) else result['body']
    display = terminal.get('result', {})
    print(json.dumps({'group': group, 'terminal': terminal.get('type'), 'needsInput': display.get('needsInput'),
                      'narration': display.get('narration'), 'events': display.get('confirmedEvents'),
                      'beforeRevision': before['revision'], 'afterRevision': evidence['after']['revision']}, ensure_ascii=False))


def main():
    """接收离线准备、启动、模拟玩家操作、费用查询或关闭命令。"""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('command', choices=['prepare', 'serve', 'operate', 'status', 'stop'])
    parser.add_argument('--group')
    parser.add_argument('--input', default='')
    parser.add_argument('--choice-name')
    parser.add_argument('--healing', type=int)
    parser.add_argument('--reconnect', action='store_true')
    args = parser.parse_args()
    if args.command == 'prepare': prepare()
    elif args.command == 'serve': serve()
    elif args.command == 'operate': operate(args.group, args.input, args.choice_name, args.healing, args.reconnect)
    elif args.command == 'status': print(json.dumps(read(OUT / 'budget.json'), ensure_ascii=False))
    else:
        manifest = read(OUT / 'manifest.json')
        api(manifest['proxyPort'], '/stop')


if __name__ == '__main__':
    main()

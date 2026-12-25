"""记录由评测者逐轮选择的玩家输入，通过真实后端与真实 GM 评估意图识别。"""

import argparse
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime
import json
from pathlib import Path
from evaluation_logs import records
import socket
import subprocess
import time
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen
from uuid import uuid4


ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / ".evaluation/manual-live-current"


def save(path, value):
    """将需要复核的输入、响应或评测记录保存到指定 JSON 文件。"""
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def read(path):
    """读取指定路径的 JSON 记录。"""
    return json.loads(path.read_text(encoding="utf-8"))


def collect_logs(mode, request_id):
    """从当前日志及滚动归档补齐同一请求的全部阶段。

    参数 mode：独立评测服务的 on 或 off 模式。
    参数 request_id：HTTP 响应返回的请求关联标识。
    """
    return records(OUT / mode, request_id)


def call(port, path, body=None):
    """提交普通 API 请求或流式回合，只保存后端实际返回的内容。"""
    request_id = str(uuid4())
    data = None if body is None else json.dumps(body, ensure_ascii=False).encode()
    request = Request(f"http://127.0.0.1:{port}{path}", data=data,
                      headers={"Content-Type": "application/json", "X-Request-Id": request_id})
    started = time.monotonic()
    try:
        with urlopen(request, timeout=900) as response:
            if "text/event-stream" in response.headers.get("Content-Type", ""):
                result = [json.loads(line[5:]) for line in response if line.startswith(b"data:")]
            else:
                result = json.load(response)
            return {"status": response.status, "requestId": response.headers.get("X-Request-Id", request_id),
                    "durationSeconds": round(time.monotonic() - started, 3), "body": result}
    except HTTPError as error:
        return {"status": error.code, "requestId": request_id,
                "durationSeconds": round(time.monotonic() - started, 3), "body": json.loads(error.read())}


def prepare():
    """为两个独立服务准备相同的世界书和抽象模板及评测清单。"""
    if (OUT / "manifest.json").exists():
        raise RuntimeError("本次评测已存在，请沿用记录继续执行。")
    defaults = read(ROOT / "src/main/resources/rulesets/ap/template-rules.json")
    groups = {"npc": "npc_types", "skill": "skill_types", "spell": "spell_types", "monster": "monster_types",
              "talent": "talent_types", "item": "item_types", "quest": "quest_templates", "event": "event_templates"}
    names = {"dialogue": ("一般人物", "可交谈、受托或协商的本地人物，具体身份与态度依世界书确定。"),
             "defend": ("架挡", "采取防护姿态。"), "basic_attack": ("普通野兽", "以普通攻击为主的动物，物种由剧情决定。"),
             "charging_attack": ("蓄势野兽", "会在受伤后蓄势再猛扑的动物。"),
             "single_target_damage": ("单体打击", "攻击一个目标的武技。"), "self_heal": ("自愈法术", "治疗施法者。"),
             "increase_max_hp": ("强健体魄", "提高生命上限的体质特征。"), "restore_hp": ("疗伤药", "使用后恢复生命的消耗品。"),
             "grant_experience": ("调查委托", "查明事实并向委托人汇报。"),
             "grant_quest_rewards": ("有偿委托", "完成明确约定的目标后获得经验和铜币。"),
             "grant_rations": ("口粮补给", "满足发放条件后获得口粮。"), "spell_damage": ("伤害法术", "对一个目标造成法术伤害。"),
             "vulnerability_strike": ("破绽打击", "攻击并使目标的防护出现破绽。"),
             "poison_strike": ("施毒打击", "攻击并施加中毒。"), "poison_attack": ("带毒生物", "攻击可以施加中毒。"),
             "cure_poison": ("解毒剂", "解除中毒的消耗品。")}
    materials = {"template_id": "adventure_eval", "world_type": "adventure_eval", "name": "低魔冒险原型",
                 "description": "探索、旅途、交往与地方冲突中的通用原型，具体人物和地点以世界书为准。",
                 "regions": [{"id": "town", "name": "集镇", "description": "街巷、作坊和集市。"},
                             {"id": "wetland", "name": "湿地", "description": "浅水、堤岸和渡口。"}]}
    for group in groups.values():
        materials[group] = []
    for rule in defaults:
        effect = rule["rule_type"]
        label, description = names[effect]
        materials[groups[rule["entity_type"]]].append({"id": effect, "name": label, "description": description,
                                                      "engines": {"ap": {"template_id": rule["template_id"]}}})
    worlds = {
        "stone": ("石桥边镇", "北方山口下的灰石镇，生活靠采石与驿道运输。主角林舟二十四岁，会使短剑，刚结束一段行旅，在镇上找活。熟识的守备队员乔里在礼拜堂前等他，队长担心上游旧哨塔两个守夜人失联，愿请人走一趟带回可靠消息。镇上医师阿岑卖草药和解毒剂，铁匠何叔愿教基础架挡，行脚修士懂得简单自愈术。北面路旁有普通野兽，旧采石场偶有带毒生物。补给由队长按进展发放，付酬要完成实际任务。开局在林舟住处的门口，乔里来敲门，玩家自己决定去向。"),
        "reed": ("苇港渡镇", "南方泽地中的芦汀港，生活靠渡运、修船与药草。主角林舟二十四岁，会使短剑，是刚到码头的旅人。摆渡人阿芦要找一名能到旧水闸查看通行情况的帮手，确认路线后愿付报酬。码头药师杜衡卖疗伤药和解毒剂，船匠傅婶懂得实用架挡，游方医者会自愈术。堤岸上有护巢野兽，废船湾偶见毒物，河港官员按实际差事发放口粮。林舟从码头的旅店门外开局，阿芦过来问他是否愿意谈谈。人物没有听说过北方灰石镇的那桩失踪。")}
    manifest = {"created": datetime.now().astimezone().isoformat(), "model": read(ROOT / "data/narrative-settings.json")["model"],
                "expectedRuns": 12, "minimumTurnsPerRun": 60, "services": {}, "runs": {}}
    for mode in ("on", "off"):
        folder = OUT / mode
        folder.mkdir(parents=True)
        with socket.socket() as probe:
            probe.bind(("127.0.0.1", 0))
            port = probe.getsockname()[1]
        props = {"server.address": "127.0.0.1", "server.port": port, "aigame.content.root": folder.as_posix(),
                 "aigame.persistence.root": (folder / "saves").as_posix(), "aigame.templates.enabled": str(mode == "on").lower(),
                 "aigame.templates.registry": (folder / "confirmed-templates/registry.json").as_posix(),
                 "aigame.narrative.settings-file": (ROOT / "data/narrative-settings.json").as_posix(),
                 "aigame.image.settings-file": (folder / "image.json").as_posix(),
                 "aigame.image.assets-directory": (folder / "scenes").as_posix(),
                 "aigame.logging.directory": (folder / "logs").as_posix(),
                 "aigame.logging.run-id": f"{OUT.name}-{folder.name}"}
        config = folder / "launch.properties"
        config.write_text("".join(f"{key}={value}\n" for key, value in props.items()), encoding="utf-8")
        save(folder / "templates/adventure_eval.json", {"id": "adventure_eval", "type": "adventure_eval", "tags": [],
                                                       "name": "低魔冒险原型", "materials": materials, "registrations": {}})
        for world, (name, description) in worlds.items():
            save(folder / f"worldbooks/{world}.json", {"_meta": {"world_name": world, "version": "1.0"}, "world_setting": {
                "world_name_hint": name, "world_desc_hint": description, "type": "adventure_eval", "template_id": "",
                "tone": "balanced", "origin_contexts": [], "world_tropes": ["低魔，法术罕见但可学习", "玩家决定是否接受工作和交易"],
                "factions": [], "adventurer_guild": {}}})
            for repeat in range(1, 4):
                manifest["runs"][f"{mode}-{world}-{repeat}"] = {"mode": mode, "world": world, "repeat": repeat, "turns": 0}
        with (folder / "server.log").open("wb") as log:
            process = subprocess.Popen(["java", "-jar", str(ROOT / "target/AIgame-0.0.1-SNAPSHOT.jar"),
                                        "--spring.config.additional-location=" + config.as_uri()], cwd=ROOT, stdout=log, stderr=log,
                                       creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
        manifest["services"][mode] = {"port": port, "pid": process.pid}
    save(OUT / "manifest.json", manifest)
    for service in manifest["services"].values():
        for _ in range(120):
            try:
                if call(service["port"], "/actuator/health")["status"] == 200:
                    break
            except (URLError, TimeoutError):
                time.sleep(0.5)
        else:
            raise RuntimeError("评测服务未启动，请检查独立服务日志。")
    print(json.dumps(manifest["services"]))


def summarize(key, game, narration, intents, terminal=None):
    """向评测者展示下一轮决策需要的实际叙事和权威状态。

    key 为组别，game 为实际读档，narration 为正文，intents 为模型提案，terminal 为可选结束码。
    """
    state = game.get("rulesetState") or {}
    player = state.get("player", {})
    systems = state.get("systems", {})
    battle = systems.get("battle")
    result = {"run": key, "rev": game.get("revision"), "say": narration, "intent": intents,
              "worldTime": [game.get("world", {}).get(name) for name in ("day", "period", "time")],
              "vitals": [player.get(name) for name in ("hpCurrent", "hpMax", "spCurrent", "spMax")],
              "hungerLevel": systems.get("hungerLevel"), "equipment": player.get("equipment"),
              "npcs": [{"id": npc["npcId"], "name": npc["name"], "status": npc["status"]} for npc in systems.get("npcs", [])],
              "items": [(item["id"], item["name"], item["count"]) for item in player.get("inventory", [])],
              "abilities": [(item["id"], item["name"]) for item in player.get("skills", []) + player.get("spells", [])],
              "quests": [(q["questId"], q["title"], q["status"]) for q in systems.get("questLog", [])],
              "choices": [(c["id"], c["label"], (c.get("presentation") or {}).get("unavailableReason"))
                          for c in game.get("actionChoices", [])], "terminal": terminal}
    if battle and battle.get("active"):
        result["battle"] = {"round": battle["round"], "units": [(u["id"], u["name"], u["hp"], u["currentAp"], u["maxAp"]) for u in battle["combatants"]]}
    print(json.dumps(result, ensure_ascii=False), flush=True)


def operate(item):
    """按评测者本轮给定的自然语言或已显示选项发起一次请求。"""
    manifest = read(OUT / "manifest.json")
    key = item["run"]
    run = manifest["runs"][key]
    port = manifest["services"][run["mode"]]["port"]
    folder = OUT / "runs" / key
    previous = read(folder / "current.json") if (folder / "current.json").exists() else None
    if previous is None:
        session = call(port, "/api/initialization/sessions", {"worldId": run["world"], "engineId": "ap"})
        base = "/api/initialization/sessions/" + session["body"]["id"]
        checked = call(port, base + "/validate", {"profile": {"characterName": "林舟", "age": 24, "gender": "male"},
                                                "engineConfig": {"archetype": "swordsman", "difficulty": "story"}})
        result = call(port, base + "/finalize", {"version": checked["body"]["version"]})
        save(folder / "opening.json", {"session": session, "form": checked, "result": result})
        if result["status"] != 200:
            print(json.dumps({"run": key, "openingFailure": result}, ensure_ascii=False), flush=True)
            return
        game = result["body"]["game"]
        latest = {"game": game, "turn": 0, "lastNarration": result["body"]["opening"]["narration"]}
        save(folder / "current.json", latest)
        summarize(key, game, latest["lastNarration"], [])
        return
    game = previous["game"]
    number = previous["turn"] + 1
    turn_id = item.get("retryTurnId") or str(uuid4())
    body = {"expectedRevision": game["revision"], "playerInput": item["input"], "locale": "zh-CN"}
    if item.get("choiceId"):
        body["choiceId"] = item["choiceId"]
    save(folder / f"turn-{number:03d}-input.json", {"input": item, "body": body, "turnId": turn_id,
                                                  "recorded": datetime.now().astimezone().isoformat()})
    result = call(port, f"/api/games/{game['gameId']}/narration/turns/{turn_id}", body)
    loaded = call(port, "/api/games/" + game["gameId"])
    events = result["body"] if isinstance(result["body"], list) else []
    terminal = events[-1] if events else result["body"]
    response = terminal.get("result") or {}
    narration = response.get("narration", "")
    logs = collect_logs(run["mode"], result["requestId"])
    intents = []
    for entry in logs:
        if entry.get("modelResponse"):
            try:
                proposal = json.loads(entry["modelResponse"])
                intents.append(proposal.get("action"))
            except (ValueError, TypeError):
                if entry.get("proposedActionType"):
                    intents.append({"type": entry["proposedActionType"], "source": "backendParsedResponse"})
    record = {"input": item, "before": game, "response": result, "after": loaded, "modelCalls": logs,
              "turnId": turn_id, "number": number}
    save(folder / f"turn-{number:03d}.json", record)
    latest = {"game": loaded["body"], "turn": number, "lastNarration": narration}
    save(folder / "current.json", latest)
    summarize(key, latest["game"], narration, intents, terminal.get("code"))


def main():
    """接收本轮评测者逐项写出的决策文件并执行请求。"""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=["prepare", "batch", "status"])
    parser.add_argument("--file", type=Path)
    args = parser.parse_args()
    if args.command == "prepare":
        prepare()
    elif args.command == "batch":
        items = read(args.file)
        with ThreadPoolExecutor(max_workers=12) as pool:
            list(pool.map(operate, items))
    else:
        for path in sorted((OUT / "runs").glob("*/current.json")):
            record = read(path)
            summarize(path.parent.name, record["game"], record["lastNarration"], [])


if __name__ == "__main__":
    main()

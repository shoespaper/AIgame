"""从隔离的评测目录按尝试标识配对诊断和原文，历史证据只读。"""

import json


def records(folder, request_id=None):
    """读取某次评测的摘要，按需补全原文。

    参数 folder 为本次评测的工作目录，request_id 可限制到一个 HTTP 请求。
    """
    directory = folder / "logs"
    paths = (directory.glob("*.log*") if directory.is_dir() else folder.glob("application.jsonl*"))
    entries = []
    content = {}
    for path in sorted(paths):
        if not path.is_file():
            continue
        with path.open(encoding="utf-8") as stream:
            for line in stream:
                if not line.endswith("\n") or request_id and request_id not in line:
                    continue
                try:
                    entry = json.loads(line)
                except ValueError:
                    continue
                if request_id and entry.get("requestId") != request_id:
                    continue
                if entry.get("message") == "model.content":
                    content[entry["attemptId"]] = entry
                else:
                    entries.append(entry)
    for entry in entries:
        original = content.get(entry.get("attemptId"))
        if original:
            for key in ("systemMessage", "userMessage", "modelResponse", "modelRefusal"):
                if key in original:
                    entry[key] = original[key]
    return sorted(entries, key=lambda item: item.get("@timestamp", ""))

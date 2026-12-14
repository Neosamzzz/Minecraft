#!/usr/bin/env python3
"""保存一个独立的世界存档；不读档、不启动定时任务。用于 Linux 服务端。"""

import argparse
from contextlib import contextmanager
from datetime import datetime
import json
from pathlib import Path
import re
import shutil
import subprocess
import tarfile
import tempfile
import time
import uuid
from zoneinfo import ZoneInfo


@contextmanager
def exclusive_lock(path):
    import fcntl

    with path.open("a") as handle:
        try:
            fcntl.flock(handle, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            raise RuntimeError("另一个存档操作正在进行。") from None
        try:
            yield
        finally:
            fcntl.flock(handle, fcntl.LOCK_UN)


def server_running(root):
    for process in Path("/proc").iterdir():
        if not process.name.isdigit():
            continue
        try:
            if ((process / "cwd").resolve() == root
                    and (process / "comm").read_text().strip() == "java"):
                return True
        except OSError:
            continue
    return False


def console(root, session, command, expected, timeout=60):
    log = root / "logs/latest.log"
    offset = log.stat().st_size
    subprocess.run(
        ["screen", "-S", session, "-p", "0", "-X", "stuff", command + "\r"],
        check=True, capture_output=True,
    )
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        if not server_running(root):
            raise RuntimeError("服务器已退出，存档操作中止。")
        with log.open("rb") as handle:
            handle.seek(offset)
            response = handle.read().decode("utf-8", errors="replace")
        if any(message.casefold() in response.casefold() for message in expected):
            return response
        if "Unknown command" in response:
            raise RuntimeError("服务器不接受命令：" + command)
        time.sleep(0.1)
    raise RuntimeError("等待命令执行超时：" + command)


def prune_old_saves(slots, keep, current):
    if keep < 1:
        raise ValueError("至少保留 1 个存档。")
    slots = slots.resolve(strict=True)
    current = current.resolve(strict=True)
    if current.parent != slots:
        raise RuntimeError("新存档不在存档目录内。")
    pattern = re.compile(r"\d{8}-\d{6}-[0-9a-f]{8}\.tar\.gz")
    older = sorted(
        (path for path in slots.iterdir()
         if pattern.fullmatch(path.name) and not path.is_symlink()
         and path.is_file() and path.resolve() != current),
        key=lambda path: (path.stat().st_mtime_ns, path.name),
    )
    # 给本次成功的新存档留一个位置，即使系统时间回拨也不会删掉它。
    for path in older[:max(0, len(older) + 1 - keep)]:
        if path.resolve().parent != slots:
            raise RuntimeError("拒绝清理存档目录外的文件。")
        path.unlink()
        print("清理旧存档：" + path.name)


def save(root, session, label, keep=10):
    if keep < 1:
        raise RuntimeError("至少保留 1 个存档。")
    root = root.resolve(strict=True)
    properties = {}
    for line in (root / "server.properties").read_text().splitlines():
        if "=" in line and not line.startswith("#"):
            key, value = line.split("=", 1)
            properties[key] = value
    name = properties.get("level-name", "world")
    if not name or Path(name).name != name or name in (".", ".."):
        raise RuntimeError("存档目录必须是服务器目录下的直接子目录。")
    world = root / name
    if world.is_symlink() or world.resolve() != world or not (world / "level.dat").is_file():
        raise RuntimeError("世界目录不存在或指向服务器目录外。")
    slots = root / "savegames"
    if slots.is_symlink():
        raise RuntimeError("savegames 不能是符号链接。")
    slots.mkdir(exist_ok=True)

    with exclusive_lock(slots / ".save.lock"):
        now = datetime.now(ZoneInfo("Asia/Shanghai"))
        identifier = now.strftime("%Y%m%d-%H%M%S") + "-" + uuid.uuid4().hex[:8]
        output = slots / (identifier + ".tar.gz")
        partial = slots / (identifier + ".partial")
        online = server_running(root)
        with tempfile.TemporaryDirectory(prefix=".saving-", dir=slots) as directory:
            snapshot = Path(directory) / name
            reenable = False
            try:
                if online:
                    # 若命令已生效但日志确认超时，也必须尝试恢复自动保存。
                    reenable = True
                    response = console(root, session, "save-off", [
                        "Turned off world auto-saving", "already turned off",
                    ])
                    if "already turned off" in response.casefold():
                        reenable = False
                    console(root, session, "save-all flush", ["Saved the world"])
                for path in world.rglob("*"):
                    if path.is_symlink():
                        raise RuntimeError("世界目录含符号链接，拒绝跟随：" + str(path))
                shutil.copytree(world, snapshot, ignore=shutil.ignore_patterns("session.lock"))
            finally:
                if reenable:
                    console(root, session, "save-on", [
                        "Turned on world auto-saving", "already turned on",
                    ])

            metadata = Path(directory) / "savegame.json"
            metadata.write_text(json.dumps({
                "created_at": now.isoformat(), "label": label, "world": name,
            }, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
            try:
                with tarfile.open(partial, "w:gz", compresslevel=3) as archive:
                    archive.add(snapshot, arcname=name)
                    archive.add(metadata, arcname="savegame.json")
                # 完整解压读取校验 gzip 数据；成功后才发布正式存档文件。
                with tarfile.open(partial, "r:gz") as archive:
                    for member in archive:
                        if member.isfile():
                            with archive.extractfile(member) as data:
                                while data.read(1024 * 1024):
                                    pass
                partial.rename(output)
            finally:
                partial.unlink(missing_ok=True)
        print("存档完成：" + str(output))
        prune_old_saves(slots, keep, output)


def main():
    parser = argparse.ArgumentParser(description="把当前世界保存为独立存档，按数量上限保留历史存档。")
    parser.add_argument("--server-dir", type=Path, default=Path("/home/ling/NewEarth-Server"))
    parser.add_argument("--screen", default="mc", help="游戏服务器的 screen 会话名")
    parser.add_argument("--name", default="手动存档", help="这份存档的备注")
    parser.add_argument("--keep", type=int, default=10, metavar="X", help="最多保留 X 个存档，默认 10，至少 1")
    args = parser.parse_args()
    if args.keep < 1:
        parser.error("--keep 必须至少为 1。")
    try:
        save(args.server_dir, args.screen, args.name, args.keep)
    except (OSError, RuntimeError, subprocess.SubprocessError, tarfile.TarError) as error:
        parser.exit(1, "存档失败：" + str(error) + "\n")


if __name__ == "__main__":
    main()

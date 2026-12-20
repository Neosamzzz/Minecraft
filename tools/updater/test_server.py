#!/usr/bin/env python3
"""测试服自动更新：GitHub 打包（pack），服务器定时拉取（update），首次安装定时任务（install）。"""

import argparse
import getpass
import hashlib
import io
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import time
import urllib.request
import zipfile

SOURCE = "https://github.com/Neosamzzz/Minecraft/releases/download/test"
BUNDLE = "test-server.zip"
GAME = "minecraft.service"
TIMER = "newearth-test-update"
# 只认这三个模组的版本号 JAR，NewEarth-Server-Pause 等服务端专用模组不受影响。
MODS = re.compile(r"(NewEarth|FTBQuests|GSLaunchCompat)-\d[^/\\]*\.jar")
QUESTS = "config/ftbquests/normal/"
CONFIGS = ("config/ExtraPlanets.cfg", "config/GalaxySpace/dimensions.conf")


def pack(root, output, commit):
    jars = sorted(p for p in (root / "build/libs").glob("*.jar") if MODS.fullmatch(p.name))
    if sorted(p.name.split("-")[0] for p in jars) != ["FTBQuests", "GSLaunchCompat", "NewEarth"]:
        raise ValueError("build/libs 应各有一个 NewEarth、FTBQuests、GSLaunchCompat：" + str([p.name for p in jars]))
    quests = root / "project/FTB/quest-config/solar-system/normal"
    files = {"mods/" + p.name: p for p in jars}
    files.update({QUESTS + p.relative_to(quests).as_posix(): p for p in sorted(quests.rglob("*")) if p.is_file()})
    files.update({name: root / name for name in CONFIGS})
    output.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(output / BUNDLE, "w", zipfile.ZIP_DEFLATED) as bundle:
        for name, path in files.items():
            bundle.write(path, name)
    for jar in jars:
        shutil.copy2(jar, output / jar.name)
    info = {"commit": commit, "sha256": hashlib.sha256((output / BUNDLE).read_bytes()).hexdigest(),
            "mods": [p.name for p in jars]}
    (output / "latest.json").write_text(json.dumps(info, indent=2) + "\n", encoding="utf-8")
    print("已打包 {} 个文件：{}".format(len(files), "、".join(info["mods"])))


def fetch(name):
    request = urllib.request.Request(SOURCE + "/" + name, headers={"Cache-Control": "no-cache"})
    with urllib.request.urlopen(request, timeout=60) as response:
        return response.read()


def read_bundle(data):
    """返回 {相对路径: 内容}；出现约定之外的路径就拒绝整个包。"""
    files = {}
    with zipfile.ZipFile(io.BytesIO(data)) as bundle:
        for name in bundle.namelist():
            quest = name.startswith(QUESTS) and not {"", ".", ".."} & set(name.split("/")) and "\\" not in name
            mod = name.startswith("mods/") and MODS.fullmatch(name[5:])
            if not (quest or mod or name in CONFIGS):
                raise ValueError("更新包含有意外的文件：" + name)
            files[name] = bundle.read(name)
    kinds = sorted(name[5:].split("-")[0] for name in files if name.startswith("mods/"))
    if kinds != ["FTBQuests", "GSLaunchCompat", "NewEarth"] or not any(n.startswith(QUESTS) for n in files):
        raise ValueError("更新包不完整")
    return files


def systemctl(*args):
    return subprocess.run(["sudo", "-n", "systemctl", *args], capture_output=True, text=True)


def active():
    return subprocess.run(["systemctl", "is-active", "--quiet", GAME]).returncode == 0


def replace(server, files, previous):
    """换入新文件，换下的旧文件留在 previous（只保留最近一次）。"""
    shutil.rmtree(previous, ignore_errors=True)
    old = [p for p in (server / "mods").iterdir() if MODS.fullmatch(p.name)]
    old += [server / name for name in (QUESTS.rstrip("/"), *CONFIGS) if (server / name).exists()]
    for path in old:
        target = previous / path.relative_to(server)
        target.parent.mkdir(parents=True, exist_ok=True)
        os.replace(path, target)
    for name, data in files.items():
        target = server / name
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(data)


def wait_ready(server, started, timeout):
    log = server / "logs/latest.log"
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        time.sleep(1)
        if not active():
            return False
        if log.is_file() and log.stat().st_mtime >= started and "Done (" in log.read_text("utf-8", "replace"):
            return True
    return False


def update(server, timeout=300):
    if not (server / "mods").is_dir():
        raise ValueError("不是服务器目录：" + str(server))
    work = server / ".test-update"
    work.mkdir(exist_ok=True)
    state, restart = work / "installed.json", work / "restart"
    latest = json.loads(fetch("latest.json"))
    if state.is_file() and not restart.exists() and json.loads(state.read_text("utf-8"))["sha256"] == latest["sha256"]:
        return
    data = fetch(BUNDLE)
    if hashlib.sha256(data).hexdigest() != latest["sha256"]:
        # 正好赶上 GitHub 换文件，下一分钟再取。
        print("更新包还没传完，稍后重试")
        return
    files = read_bundle(data)
    print("更新到 {}：{}".format(latest["commit"][:7], "、".join(latest["mods"])), flush=True)
    # 手动停着的服务器只换文件、不启动；restart 标记让中断的更新下次接着做完。
    if active():
        restart.touch()
        stopped = systemctl("stop", GAME)
        if stopped.returncode or active():
            raise RuntimeError("停服失败：" + stopped.stderr.strip())
    replace(server, files, work / "previous")
    if restart.exists():
        started = time.time()
        result = systemctl("start", GAME)
        if result.returncode:
            raise RuntimeError("启动失败：" + result.stderr.strip())
    state.write_text(json.dumps(latest, indent=2) + "\n", encoding="utf-8")
    if not restart.exists():
        print("文件已更新，服务器原本没有运行，未启动")
        return
    restart.unlink()
    if not wait_ready(server, started, timeout):
        raise RuntimeError("文件已更新，但服务器没有正常启动，查看 logs/latest.log。旧文件在 .test-update/previous/")
    print("服务器已启动")


def install(server):
    script = server / ".test-update/test_server.py"
    script.parent.mkdir(exist_ok=True)
    if Path(__file__).resolve() != script:
        shutil.copyfile(__file__, script)
    units = {
        TIMER + ".service": """[Unit]
Description=NewEarth test server update
After=network-online.target
Wants=network-online.target

[Service]
Type=oneshot
User={user}
ExecStart=/usr/bin/python3 -u {script} update --server {server}
TimeoutStartSec=15min
""".format(user=getpass.getuser(), script=script, server=server),
        TIMER + ".timer": """[Unit]
Description=Check for a new NewEarth test build every minute

[Timer]
OnBootSec=1min
OnUnitInactiveSec=1min
AccuracySec=5s

[Install]
WantedBy=timers.target
""",
    }
    for name, text in units.items():
        subprocess.run(["sudo", "-n", "tee", "/etc/systemd/system/" + name], input=text, text=True,
                       stdout=subprocess.DEVNULL, check=True)
    for args in (("daemon-reload",), ("enable", "--now", TIMER + ".timer")):
        subprocess.run(["sudo", "-n", "systemctl", *args], check=True)
    print("已安装，每分钟检查一次")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    command = commands.add_parser("pack", help="把 build/libs 和任务配置打成更新包")
    command.add_argument("--output", type=Path, required=True)
    command.add_argument("--commit", required=True)
    for name, text in (("update", "检查并安装最新测试版"), ("install", "在服务器上安装定时任务")):
        commands.add_parser(name, help=text).add_argument("--server", type=Path, required=True)
    args = parser.parse_args()
    if args.command == "pack":
        pack(Path(__file__).resolve().parents[2], args.output, args.commit)
    else:
        {"update": update, "install": install}[args.command](args.server.resolve())


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, RuntimeError, zipfile.BadZipFile, subprocess.SubprocessError) as error:
        sys.exit("失败：" + str(error))

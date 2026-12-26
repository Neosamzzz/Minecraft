#!/usr/bin/env python3
"""NewEarth 存档管理：查看、备份、恢复。放在服务器文件夹里，用 ./saves 打开。

./saves          打开界面
./saves --list   只列出备份
./saves --auto   有人玩过就做一次自动备份，再清理旧的，由定时任务调用
                 加 --keep 则只备份不清理
"""

import curses
from datetime import datetime
import fcntl
import gzip
import io
import json
import locale
import os
from pathlib import Path
import shutil
import socket
import struct
import subprocess
import sys
import tarfile
import threading
import time
import traceback
import unicodedata
import zlib

ROOT = Path(__file__).resolve().parent
BACKUPS = ROOT / "backups"
LOG = BACKUPS / "backup.log"
INDEX = BACKUPS / ".saves-index.json"
JOB = BACKUPS / ".saves-job.json"
SWAP = BACKUPS / ".saves-swap"  # 恢复途中的新旧存档，正常结束后不会留下
SERVICE = "minecraft.service"
TIMER = "minecraft-backup.timer"
KEEP = {"自动": 12, "恢复前": 5, "更新前": 5}  # 各留最近几份，手动的不清理
WEEKLY_DAYS = 31  # 更早的自动备份，这么多天以内每周再留一份
IDLE = "没人玩过，不用备份"
AUTO_HOURS = 7  # 定时任务每 6 小时一次，超过这么久没有记录就是没在运行
START_TIMEOUT = 240
KINDS = ("自动", "手动", "恢复前", "更新前")


class Problem(Exception):
    """能直接给人看的原因。"""


# ---- 服务器 ----

def settings():
    found = {}
    try:
        lines = (ROOT / "server.properties").read_text(encoding="utf-8", errors="replace").splitlines()
    except OSError:
        raise Problem("这里不是服务器文件夹：找不到 server.properties") from None
    for line in lines:
        if "=" in line and not line.startswith("#"):
            key, value = line.split("=", 1)
            found[key.strip()] = value.strip()
    return found


def world_dir():
    name = settings().get("level-name") or "world"
    if Path(name).name != name or name in (".", ".."):
        raise Problem("存档目录设置不对：" + name)
    return ROOT / name


def run(*command, timeout=150):
    try:
        return subprocess.run(command, capture_output=True, text=True, timeout=timeout, stdin=subprocess.DEVNULL)
    except (OSError, subprocess.TimeoutExpired) as error:
        raise Problem("命令没有执行成功：%s（%s）" % (" ".join(command), error)) from None


def service_state():
    return run("systemctl", "is-active", SERVICE, timeout=20).stdout.strip()


def running():
    return service_state() in ("active", "activating", "deactivating", "reloading")


def control(verb):
    result = run("sudo", "-n", "systemctl", verb, SERVICE)
    if result.returncode:
        raise Problem("服务器没能%s：%s" % ({"start": "启动", "stop": "停下"}[verb], result.stderr.strip()[-120:]))


def connections():
    port = settings().get("server-port", "25565")
    result = run("ss", "-Htn", "state", "established", "( sport = :%s )" % port, timeout=20)
    if result.returncode:
        raise Problem("查不到有没有人在线")
    return len(result.stdout.split("\n")) - 1


class Console:
    """服务器的远程控制台。它有时会一直连不上，直到服务器重启，所以备份不能只靠它。"""

    def __init__(self):
        config = settings()
        try:
            password = (ROOT / ".rcon.pw").read_text(encoding="utf-8").strip()
        except OSError:
            password = config.get("rcon.password", "")
        if not password:
            raise Problem("没有设置控制台密码")
        try:
            self.sock = socket.create_connection(("127.0.0.1", int(config.get("rcon.port", 25575))), timeout=20)
            if self.exchange(3, password)[0] == -1:
                raise Problem("控制台密码不对")
        except OSError as error:
            raise Problem("连不上控制台（%s）" % error) from None

    def read(self, count):
        data = b""
        while len(data) < count:
            part = self.sock.recv(count - len(data))
            if not part:
                raise ConnectionError("连接断开")
            data += part
        return data

    def exchange(self, kind, text):
        body = struct.pack("<ii", 7, kind) + text.encode("utf-8") + b"\0\0"
        self.sock.sendall(struct.pack("<i", len(body)) + body)
        data = self.read(struct.unpack("<i", self.read(4))[0])
        return struct.unpack("<i", data[:4])[0], data[8:-2].decode("utf-8", "replace")

    def __call__(self, command):
        try:
            return self.exchange(2, command)[1]
        except OSError as error:
            raise Problem("控制台没有回应（%s）" % error) from None

    def __enter__(self):
        return self

    def __exit__(self, *_):
        self.sock.close()


def online_names():
    with Console() as console:
        reply = console("list")
    return [name.strip() for name in reply.partition(":")[2].replace("\n", ",").split(",") if name.strip()]


def next_auto():
    value = run("systemctl", "show", TIMER, "-p", "NextElapseUSecRealtime", "--value", timeout=20).stdout.split()
    return next((part[:5] for part in value if part.count(":") == 2), "")


def wait_ready(before):
    """等到新一次启动的日志出现 Done。before 是启动前日志的开头，用来分清新旧。"""
    deadline = time.monotonic() + START_TIMEOUT
    while time.monotonic() < deadline:
        time.sleep(1)
        if not running():
            return False
        try:
            text = (ROOT / "logs/latest.log").read_bytes()
        except OSError:
            continue
        if text[:4096] != before and b"Done (" in text:
            return True
    return False


def start_and_wait():
    try:
        before = (ROOT / "logs/latest.log").read_bytes()[:4096]
    except OSError:
        before = b""
    control("start")
    return wait_ready(before)


def stop():
    control("stop")
    if running():
        raise Problem("服务器还没有停下来")


# ---- 读存档 ----

def read_nbt(data):
    source = io.BytesIO(gzip.decompress(data))

    def number(kind):
        return struct.unpack(">" + kind, source.read(struct.calcsize(kind)))[0]

    def text():
        return source.read(number("H")).decode("utf-8", "replace")

    def value(kind):
        if kind in (1, 2, 3, 4, 5, 6):
            return number("bhiqfd"[kind - 1])
        if kind in (7, 11, 12):
            return source.read(number("i") * {7: 1, 11: 4, 12: 8}[kind])
        if kind == 8:
            return text()
        if kind == 9:
            inner, count = number("b"), number("i")
            return [value(inner) for _ in range(count)]
        if kind == 10:
            found = {}
            while True:
                inner = number("b")
                if not inner:
                    return found
                name = text()
                found[name] = value(inner)
        raise ValueError("NBT %d" % kind)

    kind = number("b")
    text()
    return value(kind)


def mod_version(level):
    for item in read_nbt(level).get("FML", {}).get("ModList", []):
        if item.get("ModId") == "newearth":
            return item.get("ModVersion", "")
    return ""


def player_info(data):
    tag = read_nbt(data)
    return {"items": len(tag.get("Inventory", [])), "level": tag.get("XpLevel", 0),
            "dim": tag.get("Dimension", 0), "pos": [int(part) for part in tag.get("Pos", [])]}


def inspect(path):
    """通读一遍压缩包：既取出要显示的内容，也确认文件没有损坏。"""
    name = world_dir().name
    found = {"version": "", "players": {}, "error": ""}
    try:
        with tarfile.open(path, "r:gz") as archive:
            has_level = False
            for member in archive:
                if not member.name.startswith(name + "/") or not member.isfile():
                    continue
                inner = member.name[len(name) + 1:]
                if inner == "level.dat":
                    has_level = True
                    found["version"] = mod_version(archive.extractfile(member).read())
                elif inner.startswith("playerdata/") and inner.endswith(".dat"):
                    try:
                        info = player_info(archive.extractfile(member).read())
                    except (OSError, ValueError, EOFError, struct.error, zlib.error):
                        continue
                    found["players"][inner[11:-4]] = dict(info, seen=int(member.mtime))
            while archive.fileobj.read(1 << 20):
                pass
        if not has_level:
            found["error"] = "里面没有存档"
    except (OSError, EOFError, ValueError, tarfile.TarError, struct.error, zlib.error):
        found["error"] = "文件损坏"
    return found


class Save:
    def __init__(self, path):
        stat = path.stat()
        self.path, self.size, self.time = path, stat.st_size, stat.st_mtime
        self.key = str(path.relative_to(BACKUPS))
        prefix = path.name.partition("-")[0] if path.parent == BACKUPS else ""
        self.kind = {"world": "自动", "manual": "手动", "before": "恢复前"}.get(prefix, "更新前")
        self.info = None

    @property
    def stamp(self):
        return [self.size, int(self.time)]


def saves():
    paths = [*BACKUPS.glob("*.tar.gz"), *BACKUPS.glob("*/pre.tar.gz"), *BACKUPS.glob("*/world-before.tar.gz")]
    found = []
    for path in paths:
        try:
            if path.is_file() and not path.is_symlink() and not path.relative_to(BACKUPS).parts[0].startswith("."):
                found.append(Save(path))
        except OSError:
            continue
    index = load(INDEX, {})
    for save in found:
        cached = index.get(save.key)
        if cached and cached.get("stamp") == save.stamp:
            save.info = cached["info"]
    return sorted(found, key=lambda save: save.time, reverse=True)


def load(path, default):
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return default


def store(path, data):
    partial = path.with_name("%s.%d-%d" % (path.name, os.getpid(), threading.get_ident()))
    partial.write_text(json.dumps(data, ensure_ascii=False), encoding="utf-8")
    partial.replace(path)


def remember(*items):
    index = load(INDEX, {})
    index.update({save.key: {"stamp": save.stamp, "info": save.info} for save in items})
    store(INDEX, {key: value for key, value in index.items() if (BACKUPS / key).exists()})


def names():
    found = dict(load(ROOT / "usernamecache.json", {}))
    for item in load(ROOT / "usercache.json", []):
        found[item.get("uuid")] = item.get("name")
    return found


# ---- 备份 ----

def log(text):
    with LOG.open("a", encoding="utf-8") as output:
        output.write("[%s] %s\n" % (datetime.now().strftime("%F %T"), text))


def last_auto():
    """最近一次自动备份的（时间, 是否成功, 说明）。"""
    try:
        lines = LOG.read_text(encoding="utf-8", errors="replace").splitlines()
    except OSError:
        return None
    for line in reversed(lines[-200:]):
        for word in ("] OK ", "] SKIP ", "] FAIL "):
            if word in line:
                note = line.partition(word)[2].strip()
                good = word == "] OK " or note == IDLE
                note = {"] OK ": "正常", "] FAIL ": "失败：" + note}.get(word, note)
                try:
                    return datetime.strptime(line[1:20], "%Y-%m-%d %H:%M:%S").timestamp(), good, note
                except ValueError:
                    break
    return None


def signature(folder):
    found = {}
    for base, folders, files in os.walk(folder):
        for name in files + folders:
            path = os.path.join(base, name)
            stat = os.lstat(path)
            if os.path.islink(path):
                raise Problem("存档里有链接文件，不能备份：" + path)
            if name in files and name != "session.lock":
                found[path] = stat.st_mtime_ns, stat.st_size
    return found


def snapshot(world, target, tries=40):
    """复制存档，并核对复制期间没有任何文件变过，保证不会拷到写了一半的内容。"""
    for _ in range(tries):
        try:
            before = signature(world)
            time.sleep(1)
            if signature(world) == before:
                shutil.copytree(world, target / world.name, ignore=shutil.ignore_patterns("session.lock"))
                if signature(world) == before:
                    return
        except (FileNotFoundError, shutil.Error):
            pass
        shutil.rmtree(target / world.name, ignore_errors=True)
    raise Problem("存档一直在写入，没等到能复制的空档")


def resume_saving(console):
    for attempt in range(5):
        try:
            if console is None:
                console = Console()
            console("save-on")
            return
        except Problem:
            console = None
            time.sleep(2)
    log("WARN 没能确认恢复自动保存，请在服务器里执行 save-on 或重启服务器")


def need_space(factor):
    size = sum(stat[1] for stat in signature(world_dir()).values())
    free = shutil.disk_usage(BACKUPS).free
    if free < size * factor + (200 << 20):
        raise Problem("磁盘空间不够，只剩 %d MB" % (free >> 20))


def back_up(prefix):
    """把当前存档做成一份备份，返回 Save。"""
    world = world_dir()
    if not (world / "level.dat").is_file():
        raise Problem("找不到当前存档：" + str(world))
    need_space(2)
    stamp = datetime.now().strftime("%Y%m%d-%H%M%S")
    target = BACKUPS / ("%s-%s.tar.gz" % (prefix, stamp))
    work = BACKUPS / (".saves-tmp-" + stamp)
    work.mkdir()
    try:
        console, held = None, False
        try:
            if running():
                try:
                    console = Console()
                    held = True  # 命令发出后即使没等到回应，也要负责恢复自动保存
                    console("save-off")
                    console("save-all")
                except Problem as error:
                    log("NOTE %s，改为等存档没有写入时再复制" % error)
            snapshot(world, work)
        finally:
            if held:
                resume_saving(console)
            if console:
                console.sock.close()
        partial = work / "partial"
        with tarfile.open(partial, "w:gz", compresslevel=6) as archive:
            archive.add(work / world.name, arcname=world.name)
        info = inspect(partial)
        if info["error"]:
            raise Problem("做好的备份没有通过检查：" + info["error"])
        partial.replace(target)
    finally:
        shutil.rmtree(work, ignore_errors=True)
    save = Save(target)
    save.info = info
    remember(save)
    return save


class Lock:
    """同一时间只做一件事：定时备份、手动备份和恢复互相等待。"""

    def __init__(self, wait=0):
        BACKUPS.mkdir(exist_ok=True)
        self.file = (BACKUPS / ".saves.lock").open("a")
        deadline = time.monotonic() + wait
        while True:
            try:
                fcntl.flock(self.file, fcntl.LOCK_EX | fcntl.LOCK_NB)
                return
            except BlockingIOError:
                if time.monotonic() >= deadline:
                    self.file.close()
                    raise Problem("另一个备份或恢复正在进行，等它结束再试") from None
                time.sleep(1)

    def __enter__(self):
        return self

    def __exit__(self, *_):
        self.file.close()


def unchanged():
    """上次自动备份以后没人玩过。玩家在线和下线时都会写自己的文件，全都没动就是没人玩。"""
    last = next((save for save in saves() if save.kind == "自动"), None)
    try:
        if not last or connections():
            return False
    except Problem:
        return False  # 查不到就当有人玩过，宁可多备一份
    if last.info is None:
        last.info = inspect(last.path)
        remember(last)
    now = {path.stem: int(path.stat().st_mtime) for path in (world_dir() / "playerdata").glob("*.dat")}
    return not last.info["error"] and now == {uuid: info["seen"] for uuid, info in last.info["players"].items()}


def outdated(found):
    """按保留规则该清理的备份。found 从新到旧。"""
    old = []
    for kind, count in KEEP.items():
        same = [save for save in found if save.kind == kind]
        weeks = {}
        if kind == "自动":
            for save in same:
                if time.time() - save.time < WEEKLY_DAYS * 86400:
                    weeks.setdefault(datetime.fromtimestamp(save.time).isocalendar()[:2], save)
        old += [save for save in same[count:] if save not in weeks.values()]
    return old


def prune():
    old = outdated(saves())
    for save in old:
        save.path.unlink()
    if old:
        log("PRUNE 清理旧备份 %d 份：%s" % (len(old), "、".join(save.key for save in old)))


def auto(tries=3, pause=60, keep=False):
    os.nice(10)  # 机器上还有别的服务，压缩时让着它们
    with Lock(wait=900):
        for attempt in range(1, tries + 1):
            try:
                if not running():
                    log("SKIP 服务器没开，没有备份")
                    return 0
                if unchanged():
                    log("SKIP " + IDLE)
                    break
                log("START 自动备份，第 %d 次尝试" % attempt)
                save = back_up("world")
                log("OK   归档完成 %s size=%dM" % (save.path.name, save.size >> 20))
                break
            except (Problem, OSError) as error:
                log(("FAIL " if attempt == tries else "RETRY ") + str(error))
                if attempt == tries:
                    return 1
                time.sleep(pause)
        if not keep:
            prune()
    return 0


# ---- 恢复。作为独立进程运行，断开连接也会做完 ----

class Job:
    def __init__(self, title, steps):
        self.data = {"pid": os.getpid(), "title": title, "result": "", "message": "", "steps": [[step, "wait"] for step in steps]}
        self.save()

    def save(self):
        store(JOB, self.data)

    def step(self, name):
        for item in self.data["steps"]:
            if item[1] == "run":
                item[1] = "ok"
            if item[0] == name:
                item[1] = "run"
        self.save()

    def finish(self, good, message):
        for item in self.data["steps"]:
            if item[1] == "run":
                item[1] = "ok" if good else "bad"
        self.data.update(result="ok" if good else "bad", message=message)
        self.save()
        log(("DONE " if good else "ERROR ") + self.data["title"] + "：" + message)


def when(stamp):
    return datetime.fromtimestamp(stamp).strftime("%m-%d %H:%M")


def find(key):
    save = next((save for save in saves() if save.key == key), None)
    if not save:
        raise Problem("这份备份已经不在了")
    return save


def unpack(save, wanted, target):
    """只取出需要的文件。压缩包里的链接和越界路径由 filter 拒绝。"""
    target.mkdir(parents=True)
    try:
        with tarfile.open(save.path, "r:gz") as archive:
            archive.extractall(target, members=(item for item in archive if wanted(item.name)), filter="data")
    except (tarfile.TarError, EOFError, zlib.error, OSError) as error:
        raise Problem("备份解不开：%s" % error) from None


def job_backup():
    job = Job("马上备份", ["备份当前存档"])
    try:
        with Lock(wait=5):
            job.step("备份当前存档")
            save = back_up("manual")
            job.finish(True, "备份好了，" + megabytes(save.size))
    except Problem as error:
        job.finish(False, str(error))


def job_world(key):
    steps = ["检查备份", "停下服务器", "备份当前存档", "换上旧存档", "启动服务器"]
    job = Job("恢复存档", steps)
    try:
        with Lock(wait=5):
            job.step(steps[0])
            save, world = find(key), world_dir()
            job.data["title"] = "恢复到 " + when(save.time)
            need_space(4)
            was_running = running()
            if SWAP.exists():
                raise Problem("上次恢复还没有收尾，请重新打开本程序")
            info = inspect(save.path)
            if info["error"]:
                raise Problem("这份备份不能用：" + info["error"])
            try:
                unpack(save, lambda name: name == world.name or name.startswith(world.name + "/"), SWAP / "new")
                if was_running and connections():
                    try:
                        with Console() as console:
                            console("say 服务器 10 秒后重启，存档将恢复到 " + when(save.time))
                        time.sleep(10)
                    except Problem:
                        pass
                job.step(steps[1])
                if was_running:
                    stop()
                job.step(steps[2])
                back_up("before-restore")
                job.step(steps[3])
                store(SWAP / "state.json", {"running": was_running, "time": save.time})
                world.rename(SWAP / "old")
                (SWAP / "new" / world.name).rename(world)
            except (Problem, OSError):
                if (SWAP / "old").exists() and not world.exists():
                    (SWAP / "old").rename(world)
                shutil.rmtree(SWAP, ignore_errors=True)
                if was_running and not running():
                    control("start")
                raise
            settle(job, steps[4])
    except (Problem, OSError) as error:
        job.finish(False, str(error))


def settle(job, step):
    """换完存档之后的收尾：能启动就清掉旧的，启动不了就换回来。"""
    world, state = world_dir(), load(SWAP / "state.json", {})
    job.step(step)
    if not state.get("running", True):
        shutil.rmtree(SWAP)
        job.finish(True, "存档已恢复到 %s。服务器原来就没开，没有启动它" % when(state["time"]))
        return
    try:
        good = running() and b"Done (" in (ROOT / "logs/latest.log").read_bytes() or start_and_wait()
    except Problem:
        good = False
    if good:
        shutil.rmtree(SWAP)
        job.finish(True, "存档已恢复到 %s，服务器已启动。恢复前的存档也留了一份备份" % when(state["time"]))
        return
    stop()
    world.rename(SWAP / "failed")
    (SWAP / "old").rename(world)
    shutil.rmtree(SWAP)
    back = start_and_wait()
    job.finish(False, "用这份存档启动不了服务器，已经换回原来的存档" + ("，服务器已启动" if back else "，但服务器还是没启动起来，请看 logs/latest.log"))


def job_recover():
    """上次恢复中途断电或被关掉时，把存档和服务器带回能用的状态。"""
    job = Job("处理上次中断的恢复", ["检查存档", "启动服务器"])
    try:
        with Lock(wait=5):
            job.step("检查存档")
            world = world_dir()
            if (SWAP / "old").exists() and world.exists():
                settle(job, "启动服务器")
                return
            if (SWAP / "old").exists():
                (SWAP / "old").rename(world)
            shutil.rmtree(SWAP, ignore_errors=True)
            job.step("启动服务器")
            if not running() and not start_and_wait():
                raise Problem("存档没有变，但服务器没启动起来，请看 logs/latest.log")
            job.finish(True, "上次的恢复没有做完，存档还是原来的，服务器正常运行")
    except (Problem, OSError) as error:
        job.finish(False, str(error))


def ensure_offline(name):
    if not running() or not connections():
        return
    try:
        present = online_names()
    except Problem:
        raise Problem("有人在线，又查不到是谁。请等所有人下线再试") from None
    if name.casefold() in (item.casefold() for item in present):
        raise Problem(name + " 还在线。先让他下线，不然恢复的内容会被覆盖")


def job_player(key, uuid):
    name = names().get(uuid) or uuid[:8]
    steps = ["检查备份", "备份当前存档", "换上 %s 的旧数据" % name]
    job = Job("恢复玩家 " + name, steps)
    work = BACKUPS / (".saves-tmp-player-%d" % os.getpid())
    try:
        with Lock(wait=5):
            job.step(steps[0])
            save, world = find(key), world_dir()
            inner = "%s/playerdata/%s.dat" % (world.name, uuid)
            ensure_offline(name)
            unpack(save, lambda item: item == inner, work)
            if not (work / inner).is_file():
                raise Problem("这份备份里没有 " + name)
            job.step(steps[1])
            back_up("before-restore")
            job.step(steps[2])
            ensure_offline(name)
            (work / inner).replace(world / "playerdata" / (uuid + ".dat"))
            job.finish(True, "%s 的背包和位置已恢复到 %s，重新进服就能看到" % (name, when(save.time)))
    except (Problem, OSError) as error:
        job.finish(False, str(error))
    finally:
        shutil.rmtree(work, ignore_errors=True)


JOBS = {"backup": job_backup, "world": job_world, "player": job_player, "recover": job_recover}


def launch(*arguments):
    JOB.unlink(missing_ok=True)
    with (BACKUPS / "saves.log").open("a") as output:
        return subprocess.Popen([sys.executable, str(Path(__file__).resolve()), "--job", *arguments], cwd=ROOT,
                                stdin=subprocess.DEVNULL, stdout=output, stderr=output, start_new_session=True)


def job_alive(data):
    """锁由正在做事的进程拿着，比只看进程号可靠。"""
    if not data or data.get("result"):
        return False
    try:
        os.kill(data["pid"], 0)
        with Lock():
            return False
    except Problem:
        return True
    except (OSError, KeyError):
        return False


# ---- 界面 ----

def width(text):
    return sum(2 if unicodedata.east_asian_width(char) in "WF" else 1 for char in text)


def clip(text, limit):
    used = 0
    for index, char in enumerate(text):
        used += width(char)
        if used > limit:
            return text[:index]
    return text


def pad(text, size):
    text = clip(text, size)
    return text + " " * (size - width(text))


def wrap(text, limit):
    lines = [""]
    for char in text:
        if char == "\n" or width(lines[-1]) + width(char) > limit:
            lines.append("")
        if char != "\n":
            lines[-1] += char
    return lines


def friendly(stamp):
    moment, today = datetime.fromtimestamp(stamp), datetime.now()
    days = (today.date() - moment.date()).days
    day = {0: "今天", 1: "昨天", 2: "前天"}.get(days) or moment.strftime("%m-%d" if moment.year == today.year else "%Y-%m-%d")
    return day + moment.strftime(" %H:%M")


def megabytes(size):
    return "%d MB" % max(1, size >> 20)


ESCAPES = {"A": curses.KEY_UP, "B": curses.KEY_DOWN, "H": curses.KEY_HOME, "F": curses.KEY_END, "5~": curses.KEY_PPAGE, "6~": curses.KEY_NPAGE,
           "1~": curses.KEY_HOME, "4~": curses.KEY_END}
DIMENSIONS = {0: "主世界", -1: "下界", 1: "末地"}


class App:
    def __init__(self, screen):
        self.screen = screen
        curses.curs_set(0)
        curses.use_default_colors()
        self.color = {"": 0}
        for number, (name, tone) in enumerate((("good", curses.COLOR_GREEN), ("bad", curses.COLOR_RED), ("note", curses.COLOR_YELLOW), ("title", curses.COLOR_CYAN)), 1):
            curses.init_pair(number, tone, -1)
            self.color[name] = curses.color_pair(number) | curses.A_BOLD
        self.color["dim"] = curses.A_DIM
        screen.timeout(200)
        self.selected, self.top, self.names = 0, 0, names()
        self.status, self.saves, self.closing = {}, saves(), False
        self.refresh = threading.Event()
        threading.Thread(target=self.watch, daemon=True).start()
        threading.Thread(target=self.read_all, daemon=True).start()

    # 后台：状态每几秒查一次，备份内容逐份读

    def watch(self):
        while not self.closing:
            status = {}
            try:
                state = service_state()
                status["state"] = state
                status["online"] = connections() if state == "active" else 0
                status["next"] = next_auto()
                status["version"] = mod_version((world_dir() / "level.dat").read_bytes())
            except (Problem, OSError, ValueError, EOFError, struct.error, zlib.error):
                pass
            status["auto"] = last_auto()
            self.status = status
            self.refresh.wait(4)
            self.refresh.clear()

    def read_all(self):
        while not self.closing:
            for save in list(self.saves):
                if save.info is None and not self.closing:
                    save.info = inspect(save.path)
                    if save.path.exists():
                        remember(save)
            time.sleep(0.5)

    def reload(self):
        key = self.current().key if self.current() else None
        known = {(save.key, *save.stamp): save.info for save in self.saves}
        self.saves = saves()
        for save in self.saves:
            save.info = save.info or known.get((save.key, *save.stamp))
        self.selected = next((index for index, save in enumerate(self.saves) if save.key == key), 0)
        self.names = names()
        self.refresh.set()

    def current(self):
        return self.saves[self.selected] if self.selected < len(self.saves) else None

    # 画

    def put(self, y, x, text, style=0):
        height, wide = self.screen.getmaxyx()
        if 0 <= y < height and x < wide:
            # 右下角最后一格写满会报错，留空
            text = clip(text, wide - x - (1 if y == height - 1 else 0))
            try:
                self.screen.addstr(y, x, text, self.color[style] if isinstance(style, str) else style)
            except curses.error:
                pass
        return x + width(text)

    def rule(self, y, text):
        self.put(y, 0, "━" * self.screen.getmaxyx()[1], "dim")
        self.put(y, 2, " " + text + " ", "title")

    def keys(self, *pairs):
        height, wide = self.screen.getmaxyx()
        self.put(height - 1, 0, " " * wide, curses.A_REVERSE)
        x = 1
        for key, text in pairs:
            x = self.put(height - 1, x, " %s " % key, curses.A_REVERSE | curses.A_BOLD)
            x = self.put(height - 1, x, text + "  ", curses.A_REVERSE)

    def draw(self):
        self.screen.erase()
        height, wide = self.screen.getmaxyx()
        if height < 14 or wide < 60:
            self.put(0, 0, "窗口太小，请拉大一点（至少 60×14）")
            return
        self.rule(0, "NewEarth 存档管理")
        status = self.status
        state = status.get("state")
        x = self.put(1, 1, "服务器 ")
        label, style = {"active": ("● 运行中", "good"), None: ("读取中", "dim"), "failed": ("✖ 异常停止", "bad"), "inactive": ("■ 没有运行", "bad")}.get(state, ("● 正在启动或停止", "note"))
        x = self.put(1, x, label, style)
        if state == "active":
            x = self.put(1, x + 4, "在线 %d 人" % status.get("online", 0), "note" if status.get("online") else "")
        if status.get("version"):
            self.put(1, x + 4, "NewEarth " + status["version"])
        x = self.put(2, 1, "自动备份 ")
        if status.get("auto"):
            moment, good, note = status["auto"]
            if time.time() - moment > AUTO_HOURS * 3600:
                good, note = False, "以后就没再运行"
            x = self.put(2, x, "%s %s %s" % ("✔" if good else "✖", friendly(moment), note), "good" if good else "bad")
        else:
            x = self.put(2, x, "还没有记录", "dim")
        if status.get("next"):
            x = self.put(2, x + 4, "下次 " + status["next"])
        self.put(2, x + 4, "共 %d 份 %.1f GB" % (len(self.saves), sum(save.size for save in self.saves) / (1 << 30)), "dim")

        self.rule(3, "备份")
        save = self.current()
        players = sorted((save.info or {}).get("players", {}).items(), key=lambda item: -item[1]["seen"]) if save else []
        detail = min(max(len(players), 1), max(1, min(6, height - 12)))
        rows = height - 4 - detail - 2 - 1
        self.top = max(0, min(self.top, self.selected, max(0, len(self.saves) - rows)), self.selected - rows + 1)
        old = outdated(self.saves)
        for line, item in enumerate(self.saves[self.top:self.top + rows]):
            chosen = self.top + line == self.selected
            info = item.info
            version = "读取中" if info is None else info["error"] or info["version"] or "旧版"
            text = " %s %s%s%s%s" % ("▶" if chosen else " ", pad(friendly(item.time), 18), pad(megabytes(item.size), 10), pad(version, 12), pad(item.kind, 8))
            text += "  待清理" if item in old else ""
            broken = bool(info and info["error"])
            style = curses.A_REVERSE | (curses.color_pair(2) if broken else 0) if chosen else "bad" if broken else ""
            self.put(4 + line, 0, pad(text, wide) if chosen else text, style)
        if not self.saves:
            self.put(5, 3, "还没有备份，按 B 马上做一份", "dim")
        elif len(self.saves) > rows:
            self.put(3, wide - 12, " %d/%d " % (self.selected + 1, len(self.saves)), "dim")

        base = 4 + rows
        self.rule(base, "这份备份里的玩家")
        if save and save.info is None:
            self.put(base + 1, 3, "读取中…", "dim")
        elif save and save.info["error"]:
            self.put(base + 1, 3, "这份备份不能用：" + save.info["error"], "bad")
        elif save and not players:
            self.put(base + 1, 3, "没有玩家数据", "dim")
        for line, (uuid, info) in enumerate(players[:detail]):
            self.put(base + 1 + line, 3, self.player_line(uuid, info))
        self.keys(("↑↓", "选择"), ("回车", "恢复"), ("P", "只恢复玩家"), ("B", "马上备份"), ("Q", "退出"))

    def player_line(self, uuid, info):
        place = DIMENSIONS.get(info["dim"], "维度 %d" % info["dim"])
        return "%s最后在线 %s%s级  背包 %s格  %s" % (pad(self.names.get(uuid) or uuid[:8], 18), pad(friendly(info["seen"]), 15), str(info["level"]).rjust(3), str(info["items"]).rjust(2), place)

    def key(self):
        try:
            key = self.screen.get_wch()
        except curses.error:
            return None
        if key != "\x1b":
            return key
        # 有的终端发来的方向键 curses 不认识，会拆成 Esc、[、B，不能当成按了 B。
        self.screen.timeout(30)
        rest = ""
        try:
            while len(rest) < 8 and not (len(rest) > 1 and (rest[-1].isalpha() or rest[-1] == "~")):
                rest += str(self.screen.get_wch())
        except curses.error:
            pass
        self.screen.timeout(200)
        return ESCAPES.get(rest[1:]) if rest else key

    def box(self, title, lines, footer):
        """居中弹窗。lines 是（文字, 样式）。"""
        self.draw()
        height, wide = self.screen.getmaxyx()
        inner = min(wide - 6, 64)
        shown = [(part, style) for text, style in lines for part in (wrap(text, inner) if text else [""])]
        tall = len(shown) + 4
        top, left = max(0, (height - tall) // 2), max(0, (wide - inner - 4) // 2)
        self.put(top, left, "┏" + "━" * (inner + 2) + "┓", "title")
        self.put(top, left + 2, " " + title + " ", "title")
        for line in range(1, tall - 1):
            text, style = shown[line - 2] if 2 <= line < len(shown) + 2 else ("", "")
            self.put(top + line, left, "┃ ", "title")
            self.put(top + line, left + 2, pad(text, inner), style)
            self.put(top + line, left + 2 + inner, " ┃", "title")
        self.put(top + tall - 1, left, "┗" + "━" * (inner + 2) + "┛", "title")
        self.keys(*footer)
        self.screen.refresh()

    def confirm(self, title, lines):
        typed = ""
        while True:
            self.box(title, [*lines, ("", ""), ("确定的话，输入 yes 再按回车：" + typed + "▏", "note")], (("回车", "确定"), ("Esc", "取消")))
            key = self.key()
            if key in ("\n", "\r", curses.KEY_ENTER):
                if typed.strip().lower() == "yes":
                    return True
                typed = ""
            elif key == "\x1b":
                return False
            elif key in ("\b", "\x7f", curses.KEY_BACKSPACE):
                typed = typed[:-1]
            elif isinstance(key, str) and key.isprintable() and len(typed) < 8:
                typed += key

    def tell(self, title, text, style=""):
        while self.key() is not None:
            pass
        while True:
            self.box(title, [(text, style)], (("任意键", "返回"),))
            if self.key() not in (None, curses.KEY_RESIZE):
                return

    def choose(self, title, lines, options):
        index = 0
        while True:
            rows = [(("▶ " if number == index else "  ") + text, curses.A_REVERSE if number == index else "") for number, text in enumerate(options)]
            self.box(title, [*lines, ("", ""), *rows], (("↑↓", "选择"), ("回车", "确定"), ("Esc", "取消")))
            key = self.key()
            if key == curses.KEY_UP:
                index = (index - 1) % len(options)
            elif key == curses.KEY_DOWN:
                index = (index + 1) % len(options)
            elif key in ("\n", "\r", curses.KEY_ENTER):
                return index
            elif key in ("\x1b", "q", "Q"):
                return None

    def follow(self, process=None):
        """显示后台任务的进度，直到它结束。"""
        started = time.monotonic()
        while True:
            data = load(JOB, None)
            if data and data["result"]:
                self.reload()
                self.tell(data["title"], ("✔ " if data["result"] == "ok" else "✖ ") + data["message"], "good" if data["result"] == "ok" else "bad")
                return
            if process and process.poll() is not None and not (load(JOB, None) or {}).get("result"):
                self.tell("出错了", "任务意外停止了，详细原因在 backups/saves.log。请重新打开本程序", "bad")
                return
            if not process and not job_alive(data):
                if (load(JOB, None) or {}).get("result"):
                    continue
                return
            spinner = "◐◓◑◒"[int((time.monotonic() - started) * 5) % 4]
            marks = {"wait": ("  ", "dim"), "run": (spinner + " ", "note"), "ok": ("✔ ", "good"), "bad": ("✖ ", "bad")}
            lines = [(marks[state][0] + step, marks[state][1]) for step, state in (data or {"steps": []})["steps"]]
            lines += [("", ""), ("已用 %d 秒。断开连接也会继续做完" % (time.monotonic() - started), "dim")]
            self.box((data or {}).get("title", "准备中"), lines, (("请稍等", ""),))
            self.key()

    # 操作

    def usable(self):
        save = self.current()
        if not save:
            return None
        if save.info is None:
            self.tell("请稍等", "这份备份还在读取，几秒后再试")
        elif save.info["error"]:
            self.tell("不能用", "这份备份不能用：" + save.info["error"], "bad")
        else:
            return save
        return None

    def restore_world(self):
        save = self.usable()
        if not save:
            return
        lines = [("所有人都会回到 %s，之后造的东西都会没有。" % friendly(save.time), "bad"),
                 ("恢复前会先把现在的存档备份一份，后悔了还能换回来。服务器要停大约一分钟。", "")]
        online = self.status.get("online")
        if online:
            lines.append(("现在有 %d 人在线，他们会被断开。" % online, "note"))
        mine, theirs = self.status.get("version"), save.info["version"]
        if theirs != mine:
            lines.append(("这份存档来自 NewEarth %s，现在是 %s。模组不会跟着换回去。" % (theirs or "旧版", mine or "未知"), "note"))
        if self.confirm("恢复整个存档", lines):
            self.follow(launch("world", save.key))

    def restore_player(self):
        save = self.usable()
        if not save:
            return
        players = sorted(save.info["players"].items(), key=lambda item: -item[1]["seen"])
        if not players:
            self.tell("没有玩家", "这份备份里没有玩家数据")
            return
        index = self.choose("恢复哪个玩家", [("只换他的背包、等级和位置，世界和别人都不变。他要先下线。", "")], [self.player_line(*item).replace("最后在线 ", "") for item in players])
        if index is None:
            return
        uuid, info = players[index]
        name = self.names.get(uuid) or uuid[:8]
        lines = [("%s 会变回这份备份里的样子：%d 级，背包 %d 格有东西。" % (name, info["level"], info["items"]), ""),
                 ("他现在身上的东西会被换掉。换之前会先备份现在的存档。", "bad")]
        if self.confirm("恢复玩家 " + name, lines):
            self.follow(launch("player", save.key, uuid))

    def main(self):
        data = load(JOB, None)
        if job_alive(data):
            self.follow()
        if SWAP.exists() and not job_alive(load(JOB, None)):
            self.tell("上次恢复没有做完", "可能中途断电或被关掉了。按任意键，把存档和服务器带回正常状态。", "note")
            self.follow(launch("recover"))
        checked = time.monotonic()
        while True:
            self.draw()
            self.screen.refresh()
            key = self.key()
            rows = max(1, self.screen.getmaxyx()[0] - 12)
            moves = {curses.KEY_UP: -1, curses.KEY_DOWN: 1, "k": -1, "j": 1, curses.KEY_PPAGE: -rows, curses.KEY_NPAGE: rows, curses.KEY_HOME: -10 ** 6, curses.KEY_END: 10 ** 6}
            if key in moves:
                self.selected = max(0, min(len(self.saves) - 1, self.selected + moves[key]))
            elif key in ("\n", "\r", curses.KEY_ENTER):
                self.restore_world()
            elif key in ("p", "P"):
                self.restore_player()
            elif key in ("b", "B"):
                self.follow(launch("backup"))
            elif key in ("q", "Q"):
                self.closing = True
                return
            if time.monotonic() - checked > 5:
                checked = time.monotonic()
                self.reload()


def show_list():
    found = saves()
    old = outdated(found)
    for save in found:
        if save.info is None:
            save.info = inspect(save.path)
            remember(save)
        print("%s  %s%s%s%s" % (when(save.time), pad(megabytes(save.size), 9), pad(save.info["error"] or save.info["version"] or "旧版", 12), pad(save.kind, 8), save.key + ("  待清理" if save in old else "")))


def main(arguments):
    try:
        settings()
        BACKUPS.mkdir(exist_ok=True)
        if arguments in (["--auto"], ["--auto", "--keep"]):
            return auto(keep="--keep" in arguments)
        if arguments[:1] == ["--job"] and arguments[1:2] and arguments[1] in JOBS:
            JOBS[arguments[1]](*arguments[2:])
            return 0
        if arguments == ["--list"]:
            show_list()
            return 0
        if arguments:
            print(__doc__.strip())
            return 2
        if not (sys.stdin.isatty() and sys.stdout.isatty()):
            print("请在终端里运行。只看列表用 ./saves --list")
            return 2
        for name in ("", "C.UTF-8", "en_US.UTF-8"):  # 界面有中文，需要 UTF-8
            try:
                locale.setlocale(locale.LC_ALL, name)
            except locale.Error:
                continue
            if locale.nl_langinfo(locale.CODESET).upper().replace("-", "") == "UTF8":
                break
        os.environ.setdefault("ESCDELAY", "25")
        curses.wrapper(lambda screen: App(screen).main())
        return 0
    except Problem as error:
        print(error, file=sys.stderr)
        return 1
    except KeyboardInterrupt:
        return 130
    except curses.error as error:
        print("这个终端画不了界面（%s）。只看列表用 ./saves --list" % error, file=sys.stderr)
        return 1
    except Exception:
        traceback.print_exc()
        return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

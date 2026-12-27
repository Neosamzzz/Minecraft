#!/usr/bin/env python3
"""把客户端实例 mods/ 下的 JAR、仓库里的整合包配置和更新器发布到 OSS，并生成 manifest.json。

用法：
    py -3 tools/updater/publish.py --local build/checks/updater/out
    py -3 tools/updater/publish.py --dry-run
    py -3 tools/updater/publish.py --jobs 16

OSS 上传需要环境变量：
    ALIYUN_OSS_AK / ALIYUN_OSS_SK

上传前先核对：NewEarth 已在 RELEASES.md 标为 Stable，且版本和正式服正在运行的一致。
正式服地址写在 .local/release-server.txt，内容为 主机:端口。

发布顺序固定为：先传文件，最后传 manifest.json。
manifest 里每个 JAR 的 mods 记录模组号和版本号，客户端据此移走同一模组的其他版本，
retired 是整合包不再包含的模组号。玩家自己添加的其他模组不受影响。
classes 记录入口类，用来认 MixinBooter 这类没有模组号的模组，旧版更新器也靠它。
"""

import argparse
import hashlib
import json
import os
import re
import socket
import stat
import struct
import sys
import tempfile
import threading
import time
import urllib.parse
import urllib.request
import zipfile
from concurrent.futures import CancelledError, ThreadPoolExecutor, as_completed
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
INSTANCE_FILE = ROOT / ".local" / "test-instance.txt"
SERVER_FILE = ROOT / ".local" / "release-server.txt"
RELEASES_FILE = ROOT / "project" / "NewEarth" / "RELEASES.md"
# 两端必须一致的固定配置。AE2 的配置由 NewEarth 启动时按项合入，不整份分发。
CONFIGS = ("ExtraPlanets.cfg", "GalaxySpace/dimensions.conf", "aquaacrobaticsunofficial.cfg", "futuremc/futuremc.cfg")
UPDATER_NAME = "NewEarthUpdater.exe"
NOTES_KEPT = 8
DEFAULT_BUCKET = "java-studyweb"
DEFAULT_ENDPOINT = "https://oss-cn-beijing.aliyuncs.com"
DEFAULT_PREFIX = "newearth/"
MANIFEST_NAME = "manifest.json"
MB = 1024 * 1024
PART_SIZE = MB  # 大文件按这个大小分块，几块同时传，断线只重传断掉的块
MOD_ANNOTATION = b"Lnet/minecraftforge/fml/common/Mod;"

# 服务端专用或临时文件，客户端不需要。
EXCLUDE_PREFIXES = ("NewEarth-Server-Pause", "newearth-server-admin")
PACK_VERSION = r"\d+\.\d+(?:\.\d+)?"


def log(message):
    print(message, flush=True)


def sha256(path):
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for block in iter(lambda: handle.read(MB), b""):
            digest.update(block)
    return digest.hexdigest()


def declared_mods(data):
    """class 文件里 @Mod 声明的模组，返回 {模组号: 版本号}。没有 @Mod 时返回 None。"""
    position = 10
    texts = {}
    index, count = 1, struct.unpack_from(">H", data, 8)[0]
    sizes = {3: 4, 4: 4, 5: 8, 6: 8, 7: 2, 8: 2, 9: 4, 10: 4, 11: 4, 12: 4, 15: 3, 16: 2, 17: 4, 18: 4, 19: 2, 20: 2}
    while index < count:
        tag = data[position]
        if tag == 1:
            length = struct.unpack_from(">H", data, position + 1)[0]
            texts[index] = data[position + 3:position + 3 + length]
            position += 3 + length
        else:
            position += 1 + sizes[tag]
        index += 2 if tag in (5, 6) else 1

    def u2(offset):
        return struct.unpack_from(">H", data, offset)[0]

    def attributes(offset):
        found = []
        total = u2(offset)
        offset += 2
        for _ in range(total):
            length = struct.unpack_from(">I", data, offset + 2)[0]
            found.append((texts.get(u2(offset)), offset + 6))
            offset += 6 + length
        return found, offset

    def text(offset):
        value = texts.get(u2(offset))
        return value.decode("utf-8", "replace") if value is not None else None

    def read_value(offset):
        tag = chr(data[offset])
        offset += 1
        if tag == "e":
            return None, offset + 4
        if tag == "@":
            return None, read_annotation(offset)[1]
        if tag == "[":
            total = u2(offset)
            offset += 2
            for _ in range(total):
                offset = read_value(offset)[1]
            return None, offset
        return text(offset) if tag == "s" else None, offset + 2

    def read_annotation(offset):
        values = {}
        pairs = u2(offset + 2)
        offset += 4
        for _ in range(pairs):
            name = text(offset)
            values[name], offset = read_value(offset + 2)
        return values, offset

    position += 6
    position += 2 + 2 * u2(position)
    for _ in range(2):  # 字段和方法
        members = u2(position)
        position += 2
        for _ in range(members):
            position = attributes(position + 6)[1]
    found = None
    for name, offset in attributes(position)[0]:
        if name != b"RuntimeVisibleAnnotations":
            continue
        total = u2(offset)
        offset += 2
        for _ in range(total):
            matched = texts.get(u2(offset)) == MOD_ANNOTATION
            values, offset = read_annotation(offset)
            if matched:
                found = found or {}
                if values.get("modid"):
                    found[values["modid"]] = values.get("version") or None
    return found


def read_mod(jar):
    """JAR 的入口类路径和 @Mod 声明的模组。不看文件名和 mcmod.info，GalaxySpace 的 mcmod.info 写的就是别人的模组号。"""
    names = set(jar.namelist())
    found, mods = set(), {}
    for name in names:
        if name.endswith(".class") and MOD_ANNOTATION in (data := jar.read(name)):
            declared = declared_mods(data)
            if declared is not None:
                found.add(name)
                mods.update(declared)
    if "META-INF/MANIFEST.MF" in names:
        text = jar.read("META-INF/MANIFEST.MF").decode("utf-8", "replace")
        for line in text.replace("\r\n", "\n").replace("\n ", "").split("\n"):
            key, _, value = line.partition(":")
            plugin = value.strip().replace(".", "/") + ".class"
            if key == "FMLCorePlugin" and plugin in names:
                found.add(plugin)
    return sorted(found), dict(sorted(mods.items()))


def reject_duplicates(contents):
    """发布源里同一模组有两个 JAR 时停止，避免把新旧版本一起发给玩家。"""
    owners = {}
    for classes, mods, _ in contents.values():
        for name in [*classes, *("@" + mod for mod in mods)]:
            owners.setdefault(name, set())
    for path, (_, mods, names) in contents.items():
        for name in owners.keys() & {*names, *("@" + mod for mod in mods)}:
            owners[name].add(path)
    groups = sorted({tuple(sorted(paths)) for paths in owners.values() if len(paths) > 1})
    if groups:
        lines = ["  " + "  和  ".join(group) for group in groups]
        sys.exit("同一模组有多个 JAR，请只留一个再发布：\n" + "\n".join(lines))


def collect(instance):
    mods = instance / "mods"
    if not mods.is_dir():
        sys.exit("找不到 mods 目录：" + str(mods))
    if is_link(mods):
        sys.exit("发布源的 mods 目录是链接：" + str(mods))
    files = []
    contents = {}
    for root, directories, names in os.walk(mods, onerror=raise_walk_error):
        parent = Path(root)
        directories[:] = [
            name for name in sorted(directories) if not name.startswith(".") and not is_link(parent / name)
        ]
        for name in sorted(names):
            if name.startswith(".") or not name.lower().endswith(".jar"):
                continue
            if name.startswith(EXCLUDE_PREFIXES):
                continue
            path = parent / name
            if is_link(path) or not path.is_file():
                continue
            digest = sha256(path)
            relative = path.relative_to(instance).as_posix()
            try:
                with zipfile.ZipFile(path) as jar:
                    classes, mods_inside = read_mod(jar)
                    contents[relative] = classes, mods_inside, set(jar.namelist())
            except (zipfile.BadZipFile, struct.error, IndexError, KeyError) as error:
                raise RuntimeError("无法读取模组：" + relative + " - " + str(error)) from None
            item = {
                "path": relative,
                "key": "files/sha256/" + digest,
                "sha256": digest,
                "size": path.stat().st_size,
            }
            if classes:
                item["classes"] = classes
            if mods_inside:
                item["mods"] = mods_inside
            files.append(item)
    if len({item["path"].casefold() for item in files}) != len(files):
        raise RuntimeError("发布源存在仅大小写不同的 Windows 路径")
    reject_duplicates(contents)
    return files


def is_link(path):
    metadata = path.lstat()
    return stat.S_ISLNK(metadata.st_mode) or bool(
        getattr(metadata, "st_file_attributes", 0) & stat.FILE_ATTRIBUTE_REPARSE_POINT
    )


def raise_walk_error(error):
    raise error


def load_previous_local(out_dir):
    manifest = out_dir / MANIFEST_NAME
    return json.loads(manifest.read_text(encoding="utf-8")) if manifest.is_file() else {}


def published_keys(previous):
    items = [*previous.get("files", []), *previous.get("configs", []), previous.get("updater") or {}]
    return {item["key"] for item in items if item.get("key")}


def number(version):
    return tuple(int(part) for part in version.split("."))


def pack_version(files):
    """发布源里的 NewEarth 版本。"""
    names = [(re.fullmatch(rf"NewEarth-({PACK_VERSION})\.jar", item["path"].rsplit("/", 1)[-1]), item) for item in files]
    found = [(match.group(1), item) for match, item in names if match]
    if len(found) != 1:
        raise RuntimeError("发布源里应当正好有一个 NewEarth-<版本>.jar，现在有 %d 个" % len(found))
    version, item = found[0]
    inside = item.get("mods", {}).get("newearth")
    if inside and inside != version:
        raise RuntimeError("NewEarth-%s.jar 里面写的版本是 %s，可能放错了文件" % (version, inside))
    return version


def read_releases(text):
    """RELEASES.md 的各节：版本、是否 Stable、说明。"""
    releases = []
    for part in re.split(r"^## ", text, flags=re.M)[1:]:
        title, _, body = part.partition("\n")
        match = re.fullmatch(rf"({PACK_VERSION})\s*(\(Stable\))?\s*", title)
        if match:
            lines = [re.sub(r"[`*]|\[([^]]*)\]\([^)]*\)", r"\1", line[2:]).strip() for line in body.splitlines() if line.startswith("- ")]
            releases.append({"version": match.group(1), "stable": bool(match.group(2)), "lines": lines})
    return releases


def player_notes(releases, pack):
    return [
        {"version": item["version"], "lines": item["lines"]}
        for item in releases if number(item["version"]) <= number(pack)
    ][:NOTES_KEPT]


def check_stable(releases, pack):
    if not any(item["version"] == pack and item["stable"] for item in releases):
        raise RuntimeError("NewEarth %s 没有在 RELEASES.md 标为 Stable，不能发给玩家。已经标过的话，先 git pull 更新仓库" % pack)


def server_mods(address, timeout=10):
    """读取服务器列表里公开的模组版本，不需要登录。"""
    host, _, port = address.strip().rpartition(":")
    if not host or not port.isdigit():
        raise ValueError("正式服地址应为 主机:端口，现在是：" + address)

    def varint(value):
        out = bytearray()
        while True:
            value, low = value >> 7, value & 127
            out.append(low | (128 if value else 0))
            if not value:
                return bytes(out)

    def read_varint(stream):
        value = shift = 0
        while True:
            byte = stream.read(1)
            if not byte:
                raise OSError("服务器提前断开")
            value |= (byte[0] & 127) << shift
            shift += 7
            if byte[0] < 128:
                return value

    name = host.encode("idna")
    hello = b"\0" + varint(340) + varint(len(name)) + name + struct.pack(">H", int(port)) + b"\1"
    with socket.create_connection((host, int(port)), timeout) as connection:
        connection.sendall(varint(len(hello)) + hello + b"\1\0")
        with connection.makefile("rb") as stream:
            read_varint(stream)
            read_varint(stream)
            size = read_varint(stream)
            body = stream.read(size)
    if len(body) != size:
        raise OSError("服务器提前断开")
    return {item["modid"]: item["version"] for item in json.loads(body).get("modinfo", {}).get("modList", [])}


def server_address():
    if SERVER_FILE.is_file():
        return SERVER_FILE.read_text(encoding="utf-8-sig").strip()
    if not sys.stdin.isatty():
        raise RuntimeError("请把正式服地址（主机:端口）写进 .local/release-server.txt")
    address = input("第一次发布，请输入正式服地址（主机:端口）：").strip()
    server_mods(address)
    SERVER_FILE.parent.mkdir(exist_ok=True)
    SERVER_FILE.write_text(address + "\n", encoding="utf-8")
    return address


def check_server(pack):
    try:
        running = with_retry(lambda: server_mods(server_address())).get("newearth")
    except OSError as error:
        raise RuntimeError("读不到正式服的版本（%s）。服务器开着再发布，或加 --skip-server-check" % error) from None
    if running != pack:
        raise RuntimeError("要发布的是 NewEarth %s，正式服运行的是 %s。版本不同玩家进不了服，请先统一版本" % (pack, running or "未知版本"))
    log("正式服也是 NewEarth " + pack)


def blob_item(path, data):
    digest = hashlib.sha256(data).hexdigest()
    return {"path": path, "key": "files/sha256/" + digest, "sha256": digest, "size": len(data)}


def collect_configs(blobs):
    items = []
    for name in CONFIGS:
        # Windows 检出时可能换成 CRLF，统一后同一份配置在哪台电脑发布都是同一个哈希。
        data = (ROOT / "config" / name).read_bytes().replace(b"\r\n", b"\n")
        item = blob_item("config/" + name, data)
        blobs[item["key"]] = data
        items.append(item)
    return items


def collect_updater(previous, blobs):
    """更新器版本号变大才重新编译和分发，否则沿用线上那份。"""
    import build

    published = previous.get("updater")
    version = build.version()
    if published and number(published["version"]) >= number(version):
        return published
    if not build.compiler():
        log("这台电脑不能编译更新器，沿用线上的 " + (published["version"] if published else "空缺"))
        return published
    data = build.build_updater(ROOT).read_bytes()
    item = blob_item(UPDATER_NAME, data)
    blobs[item["key"]] = data
    log("更新器 %s（%.0f KB）" % (version, len(data) / 1024))
    return {"version": version, "key": item["key"], "sha256": item["sha256"], "size": item["size"]}


def prepare(instance, previous):
    """整理出这次要发布的全部内容。返回清单、需要上传的条目和内存里的文件。"""
    files = collect(instance)
    pack = pack_version(files)
    releases = read_releases(RELEASES_FILE.read_text(encoding="utf-8"))
    blobs = {}
    configs = collect_configs(blobs)
    updater = collect_updater(previous, blobs)
    manifest = build_manifest(files, compute_retired(files, previous))
    manifest.update(pack=pack, notes=player_notes(releases, pack), configs=configs)
    if updater:
        manifest["updater"] = updater
    entries = [*files, *configs]
    if updater and updater["key"] in blobs:
        entries.append({"path": UPDATER_NAME, **updater})
    return manifest, entries, blobs, releases


def with_retry(action, attempts=5, notice=None):
    """网络抖动时重试；权限和不存在等明确的错误直接抛出。notice 收到即将进行第几次尝试。"""
    for attempt in range(1, attempts + 1):
        try:
            return action()
        except CancelledError:
            raise
        except Exception as error:  # noqa: BLE001 - OSS SDK 的网络异常类型不统一
            status = getattr(error, "status", None)
            if attempt == attempts or (isinstance(status, int) and 400 <= status < 500 and status != 408):
                raise
            if notice:
                notice(attempt + 1, attempts)
            time.sleep(min(8, 2 ** (attempt - 1)))


def load_previous_oss(bucket, prefix):
    import oss2

    try:
        body = with_retry(lambda: bucket.get_object(prefix + MANIFEST_NAME).read())
    except oss2.exceptions.NoSuchKey:
        return {}
    return json.loads(body.decode("utf-8"))


def mod_ids(files):
    return {mod for item in files for mod in item.get("mods", {})}


def compute_retired(files, previous):
    """整合包发布过、现在不再包含的模组号。只换版本的模组不在其中。"""
    return sorted({*previous.get("retired", []), *mod_ids(previous.get("files", []))} - mod_ids(files))


def build_manifest(files, retired):
    version = time.strftime("%Y%m%d-%H%M%S", time.localtime())
    return {
        "version": version,
        "generated": time.strftime("%Y-%m-%dT%H:%M:%S%z", time.localtime()),
        "retired": retired,
        "removed": [],  # 1.0.1 及更早的更新器会读，留空即可
        "files": files,
    }


def pending_files(files, known):
    known = set(known)
    pending = []
    for item in files:
        if item["key"] not in known:
            pending.append(item)
            known.add(item["key"])
    return pending


def read_verified(instance, item, blobs):
    data = blobs[item["key"]] if item["key"] in blobs else (instance / item["path"]).read_bytes()
    if hashlib.sha256(data).hexdigest() != item["sha256"]:
        raise RuntimeError("生成清单后源文件发生变化：" + item["path"])
    return data


class Progress:
    """上传进度。窗口里原地刷新一行，输出到文件时隔几秒写一行。"""

    def __init__(self, total):
        self.total = total
        self.sent = {}
        self.lock = threading.Lock()
        self.live = sys.stdout.isatty()
        self.width = 0
        self.samples = [(time.monotonic(), 0)]
        self.stopped = threading.Event()
        self.thread = threading.Thread(target=self.run, daemon=True)

    def __enter__(self):
        self.thread.start()
        return self

    def __exit__(self, *_):
        self.stopped.set()
        self.thread.join()
        with self.lock:
            self.show()
            if self.live:
                print(flush=True)

    def run(self):
        while not self.stopped.wait(0.5 if self.live else 5):
            with self.lock:
                self.show()

    def counter(self, name):
        def update(sent, _total):
            with self.lock:
                self.sent[name] = sent
        return update

    def show(self):
        now, sent = time.monotonic(), sum(self.sent.values())
        self.samples = [item for item in self.samples if now - item[0] <= 10] or self.samples[-1:]
        self.samples.append((now, sent))
        started, before = self.samples[0]
        speed = max(0, sent - before) / max(now - started, 0.001)
        text = "  上传 %d%%（%.1f/%.1f MB" % (100 * sent // max(self.total, 1), sent / MB, self.total / MB)
        if sent < self.total:
            text += "，%.0f KB/s" % (speed / 1024)
            if speed > 1024:
                left = (self.total - sent) / speed
                text += "，约剩 " + ("%.0f 分钟" % (left / 60) if left >= 90 else "%.0f 秒" % left)
        text += "）"
        if self.live:
            print("\r" + text + " " * (2 * max(0, self.width - len(text))), end="", flush=True)
            self.width = len(text)
        else:
            print(text, flush=True)

    def retrying(self, path):
        def notice(attempt, attempts):
            with self.lock:
                if self.live:
                    print("\r" + " " * (2 * self.width) + "\r", end="")
                log("  网络中断，重试第 %d/%d 次：%s" % (attempt, attempts, path))
        return notice


def upload_all(bucket, prefix, pending, read, jobs):
    """上传全部条目。大文件分块，和小文件共用 jobs 条连接。出错时停下，已传的块作废。"""
    import oss2

    def failed(item, error):
        return RuntimeError("上传失败：" + item["path"] + " - " + oss_error(error))

    def send(item, action, name):
        def attempt():
            if stopping.is_set():  # 别的文件已经失败，不用再试
                raise CancelledError
            return action(progress.counter(name))

        try:
            return with_retry(attempt, notice=lambda *times: stopping.is_set() or progress.retrying(item["path"])(*times))
        except CancelledError:
            raise
        except Exception as error:  # noqa: BLE001 - 统一成不含请求细节的提示
            raise failed(item, error) from None

    def put(item, key, data, headers):
        send(item, lambda report: bucket.put_object(key, data, headers=headers, progress_callback=report), key)

    def put_part(item, key, upload, number, data):
        result = send(item, lambda report: bucket.upload_part(key, upload, number, data, progress_callback=report), (key, number))
        return oss2.models.PartInfo(number, result.etag, size=len(data), part_crc=result.crc)

    def finish(item, key, upload, parts, headers):
        acl = {"x-oss-object-acl": headers["x-oss-object-acl"]}  # SDK 只在合并这一步认公开权限
        try:
            with_retry(lambda: bucket.complete_multipart_upload(key, upload, parts, headers=acl), notice=progress.retrying(item["path"]))
        except oss2.exceptions.NoSuchUpload:
            pass  # 上一次其实已经合并成功，只是没收到回应；之后会从公开地址核对
        except Exception as error:  # noqa: BLE001
            raise failed(item, error) from None

    unfinished, futures, stopping = {}, {}, threading.Event()
    with Progress(sum(item["size"] for item in pending)) as progress, ThreadPoolExecutor(max_workers=jobs) as pool:
        try:
            for item in pending:
                key, data = prefix + item["key"], read(item)
                headers = {
                    "Content-Type": "application/java-archive" if item["path"].endswith(".jar") else "application/octet-stream",
                    "Cache-Control": "public, max-age=31536000, immutable",
                    "x-oss-object-acl": "public-read",
                }
                if len(data) <= PART_SIZE:
                    futures[pool.submit(put, item, key, data, headers)] = None
                    continue
                try:
                    upload = with_retry(lambda: bucket.init_multipart_upload(key, headers=headers), notice=progress.retrying(item["path"])).upload_id
                except Exception as error:  # noqa: BLE001
                    raise failed(item, error) from None
                blocks = range(0, len(data), PART_SIZE)
                unfinished[key] = item, upload, [], len(blocks), headers
                for number, start in enumerate(blocks, 1):
                    futures[pool.submit(put_part, item, key, upload, number, data[start:start + PART_SIZE])] = key
            for future in as_completed(futures):
                part, key = future.result(), futures[future]
                if key is None:
                    continue
                item, upload, parts, count, headers = unfinished[key]
                parts.append(part)
                if len(parts) == count:
                    finish(item, key, upload, sorted(parts, key=lambda one: one.part_number), headers)
                    del unfinished[key]
        except BaseException:
            stopping.set()
            for future in futures:
                future.cancel()
            pool.shutdown()
            for key, (_, upload, *_) in unfinished.items():
                try:
                    bucket.abort_multipart_upload(key, upload)
                except Exception:  # noqa: BLE001 - 清不掉只会留下碎片，不影响玩家
                    pass
            raise


def check_public(public, prefix, pending, jobs):
    """清单发出之前，确认玩家能从公开地址拿到每个新文件。"""
    def check(item):
        try:
            size = with_retry(lambda: public.head_object(prefix + item["key"]).content_length)
        except Exception as error:  # noqa: BLE001
            raise RuntimeError("传完后公开地址读不到：" + item["path"] + " - " + oss_error(error)) from None
        if size != item["size"]:
            raise RuntimeError("传完后大小不对：" + item["path"])

    with ThreadPoolExecutor(max_workers=jobs) as pool:
        list(pool.map(check, pending))


def system_proxy(endpoint):
    """上传会经过的系统代理，没有时返回 None。"""
    host = urllib.parse.urlsplit(endpoint).hostname or ""
    proxy = urllib.request.getproxies().get(urllib.parse.urlsplit(endpoint).scheme)
    if not proxy or urllib.request.proxy_bypass(host):
        return None
    return proxy.rsplit("@", 1)[-1].split("://", 1)[-1]


def oss_error(error):
    return " ".join(str(value) for value in (
        type(error).__name__, getattr(error, "status", None), getattr(error, "code", None),
    ) if value is not None)


def oss_credentials():
    names = ("ALIYUN_OSS_AK", "ALIYUN_OSS_SK")
    current = tuple(os.environ.get(name) for name in names)
    if all(current) or os.name != "nt":
        return current

    # A desktop process opened before the variables were set may have an older environment.
    import winreg

    for hive, path in (
        (winreg.HKEY_CURRENT_USER, r"Environment"),
        (winreg.HKEY_LOCAL_MACHINE, r"SYSTEM\CurrentControlSet\Control\Session Manager\Environment"),
    ):
        try:
            with winreg.OpenKey(hive, path) as key:
                pair = tuple(winreg.QueryValueEx(key, name)[0] for name in names)
        except FileNotFoundError:
            continue
        if all(isinstance(value, str) and value.strip() for value in pair):
            return pair
    return current


def summarize(files, pending, retired):
    total = sum(item["size"] for item in pending) / MB
    log(
        "扫描 %d 个文件；需写入 %d 个内容对象（%.1f MB）"
        % (len(files), len(pending), total)
    )
    if retired:
        log("整合包不再包含的模组（客户端会移走）：" + "、".join(retired))


def publish_local_run(instance, out_dir):
    previous = load_previous_local(out_dir)
    manifest, entries, blobs, _ = prepare(instance, previous)
    pending = pending_files(entries, {key for key in published_keys(previous) if (out_dir / key).is_file()})
    summarize(entries, pending, manifest["retired"])

    out_dir.mkdir(parents=True, exist_ok=True)
    (out_dir / "files").mkdir(exist_ok=True)
    for index, item in enumerate(pending, 1):
        target = out_dir / item["key"]
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(read_verified(instance, item, blobs))
        if index % 50 == 0 or index == len(pending):
            log("  写入 %d/%d" % (index, len(pending)))

    with tempfile.NamedTemporaryFile(mode="w", encoding="utf-8", dir=out_dir, delete=False) as handle:
        path = Path(handle.name)
        try:
            json.dump(manifest, handle, ensure_ascii=False, indent=2)
            handle.write("\n")
            handle.close()
            path.replace(out_dir / MANIFEST_NAME)
        finally:
            path.unlink(missing_ok=True)
    log("本地输出：" + str(out_dir))


def publish_oss(instance, bucket_name, endpoint, prefix, jobs, dry_run, skip_server_check=False):
    import oss2

    ak, sk = oss_credentials()
    if not ak or not sk:
        if dry_run:
            manifest, entries, _, _ = prepare(instance, {})
            summarize(entries, entries, [])
            log("缺少 ALIYUN_OSS_AK / ALIYUN_OSS_SK，无法读取上一版清单；以上按全量统计")
            return
        sys.exit("缺少 ALIYUN_OSS_AK / ALIYUN_OSS_SK 环境变量")

    if "://" not in endpoint:
        endpoint = "https://" + endpoint
    oss2.defaults.connection_pool_size = max(oss2.defaults.connection_pool_size, jobs)
    bucket = oss2.Bucket(oss2.Auth(ak, sk), endpoint, bucket_name, connect_timeout=30)
    public = oss2.Bucket(oss2.AnonymousAuth(), endpoint, bucket_name, connect_timeout=30)
    previous = load_previous_oss(bucket, prefix)
    manifest, entries, blobs, releases = prepare(instance, previous)
    pending = pending_files(entries, published_keys(previous))
    summarize(entries, pending, manifest["retired"])
    check_stable(releases, manifest["pack"])
    if skip_server_check:
        log("已跳过正式服版本核对")
    else:
        check_server(manifest["pack"])

    if dry_run:
        log("--dry-run：不上传")
        return
    if not pending:
        log("没有需要上传的文件，只更新 manifest")
    else:
        proxy = system_proxy(endpoint)
        if proxy:
            log("上传会经过系统代理 %s；太慢的话，关掉代理再试" % proxy)
        upload_all(bucket, prefix, pending, lambda item: read_verified(instance, item, blobs), jobs)
        check_public(public, prefix, pending, jobs)

    updater = manifest.get("updater")
    if updater and updater["key"] in blobs:
        # 固定地址，发给第一次使用的玩家。
        headers = {"Content-Type": "application/octet-stream", "Cache-Control": "no-cache", "x-oss-object-acl": "public-read"}
        with_retry(lambda: bucket.put_object(prefix + UPDATER_NAME, blobs[updater["key"]], headers=headers))

    key = prefix + MANIFEST_NAME
    payload = json.dumps(manifest, ensure_ascii=False, indent=2).encode("utf-8")
    manifest_headers = {
        "Content-Type": "application/json",
        "Cache-Control": "no-cache",
        "x-oss-object-acl": "public-read",
    }
    with_retry(lambda: bucket.put_object(key, payload, headers=manifest_headers))
    log("manifest 已更新")

    def read_public():
        with public.get_object(key, headers={"Cache-Control": "no-cache"}) as response:
            return response.read()

    if with_retry(read_public) != payload:
        raise RuntimeError("已写入清单，但公开地址读回的内容不一致")
    log("公开清单校验通过")
    scheme, host = endpoint.rstrip("/").split("://", 1)
    log("NewEarth %s 已发布：%s://%s.%s/%s%s" % (manifest["pack"], scheme, bucket_name, host, prefix, MANIFEST_NAME))
    if updater:
        log("更新器下载地址：%s://%s.%s/%s%s" % (scheme, bucket_name, host, prefix, UPDATER_NAME))


def main():
    parser = argparse.ArgumentParser(description="发布模组、整合包配置和更新器到 OSS")
    parser.add_argument("--instance", type=Path, help="发布源，默认读取 .local/test-instance.txt")
    parser.add_argument("--local", type=Path, help="只写到本地目录，不上传")
    parser.add_argument("--bucket", default=DEFAULT_BUCKET)
    parser.add_argument("--endpoint", default=DEFAULT_ENDPOINT)
    parser.add_argument("--prefix", default=DEFAULT_PREFIX)
    parser.add_argument("--jobs", type=int, default=8, help="同时上传的连接数，默认 8")
    parser.add_argument("--dry-run", action="store_true", help="只统计和核对，不上传")
    parser.add_argument("--skip-server-check", action="store_true", help="不核对正式服版本")
    args = parser.parse_args()

    if args.instance is None:
        if not INSTANCE_FILE.is_file():
            parser.error("请用 --instance 指定本地客户端实例，或配置 .local/test-instance.txt")
        args.instance = Path(INSTANCE_FILE.read_text(encoding="utf-8-sig").strip())
    instance = args.instance.resolve()
    if args.local:
        publish_local_run(instance, args.local.resolve())
    else:
        try:
            import oss2
        except ModuleNotFoundError as error:
            if error.name != "oss2":
                raise
            sys.exit("缺少 OSS SDK，请先运行 py -3 -m pip install oss2")

        try:
            publish_oss(instance, args.bucket, args.endpoint, args.prefix, args.jobs, args.dry_run, args.skip_server_check)
        except oss2.exceptions.OssError as error:
            sys.exit("OSS 请求失败：" + oss_error(error))


if __name__ == "__main__":
    main()

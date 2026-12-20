#!/usr/bin/env python3
"""把客户端实例 mods/ 下的 JAR 发布到 OSS，并生成 manifest.json。

用法：
    py -3 tools/updater/publish.py --local build/checks/updater/out
    py -3 tools/updater/publish.py --dry-run
    py -3 tools/updater/publish.py --jobs 16

OSS 上传需要环境变量：
    ALIYUN_OSS_AK / ALIYUN_OSS_SK

发布顺序固定为：先传文件，最后传 manifest.json。
manifest 里的 removed 记录过往版本分发过、当前版本已移除的 JAR 路径，
客户端据此删除。classes 记录每个模组的入口类，客户端据此移走同一模组的其他版本；
玩家自己添加的其他模组不受影响。
"""

import argparse
import hashlib
import json
import os
import stat
import struct
import sys
import tempfile
import threading
import time
import zipfile
from concurrent.futures import ThreadPoolExecutor, as_completed
from pathlib import Path

INSTANCE_FILE = Path(__file__).resolve().parents[2] / ".local" / "test-instance.txt"
DEFAULT_BUCKET = "java-studyweb"
DEFAULT_ENDPOINT = "https://oss-cn-beijing.aliyuncs.com"
DEFAULT_PREFIX = "newearth/"
MANIFEST_NAME = "manifest.json"
MB = 1024 * 1024
MOD_ANNOTATION = b"Lnet/minecraftforge/fml/common/Mod;"

# 服务端专用或临时文件，客户端不需要。
EXCLUDE_PREFIXES = ("NewEarth-Server-Pause", "newearth-server-admin")


def log(message):
    print(message, flush=True)


def sha256(path):
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for block in iter(lambda: handle.read(MB), b""):
            digest.update(block)
    return digest.hexdigest()


def has_mod_annotation(data):
    """判断 class 文件的类级注解里是否有 Forge 的 @Mod。"""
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

    def skip_value(offset):
        tag = chr(data[offset])
        offset += 1
        if tag == "e":
            return offset + 4
        if tag == "@":
            return skip_annotation(offset)
        if tag == "[":
            total = u2(offset)
            offset += 2
            for _ in range(total):
                offset = skip_value(offset)
            return offset
        return offset + 2

    def skip_annotation(offset):
        pairs = u2(offset + 2)
        offset += 4
        for _ in range(pairs):
            offset = skip_value(offset + 2)
        return offset

    position += 6
    position += 2 + 2 * u2(position)
    for _ in range(2):  # 字段和方法
        members = u2(position)
        position += 2
        for _ in range(members):
            position = attributes(position + 6)[1]
    for name, offset in attributes(position)[0]:
        if name != b"RuntimeVisibleAnnotations":
            continue
        total = u2(offset)
        offset += 2
        for _ in range(total):
            if texts.get(u2(offset)) == MOD_ANNOTATION:
                return True
            offset = skip_annotation(offset)
    return False


def entry_classes(jar):
    """模组的入口类路径。同一模组的新旧版本通常相同，不依赖文件名或 mcmod.info。"""
    names = set(jar.namelist())
    found = {
        name for name in names
        if name.endswith(".class") and MOD_ANNOTATION in (data := jar.read(name)) and has_mod_annotation(data)
    }
    if "META-INF/MANIFEST.MF" in names:
        text = jar.read("META-INF/MANIFEST.MF").decode("utf-8", "replace")
        for line in text.replace("\r\n", "\n").replace("\n ", "").split("\n"):
            key, _, value = line.partition(":")
            plugin = value.strip().replace(".", "/") + ".class"
            if key == "FMLCorePlugin" and plugin in names:
                found.add(plugin)
    return sorted(found)


def reject_duplicates(contents):
    """发布源里同一模组有两个 JAR 时停止，避免把新旧版本一起发给玩家。"""
    owners = {}
    for path, (classes, _) in contents.items():
        for name in classes:
            owners.setdefault(name, set())
    for path, (_, names) in contents.items():
        for name in owners.keys() & names:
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
                    classes = entry_classes(jar)
                    contents[relative] = classes, set(jar.namelist())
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
    if not manifest.is_file():
        return {}, []
    data = json.loads(manifest.read_text(encoding="utf-8"))
    files = {item["path"]: item.get("key") for item in data.get("files", [])}
    return files, list(data.get("removed", []))


def with_retry(action, attempts=5):
    """网络抖动时重试；权限和不存在等明确的错误直接抛出。"""
    for attempt in range(1, attempts + 1):
        try:
            return action()
        except Exception as error:  # noqa: BLE001 - OSS SDK 的网络异常类型不统一
            status = getattr(error, "status", None)
            if attempt == attempts or (isinstance(status, int) and 400 <= status < 500 and status != 408):
                raise
            time.sleep(min(8, 2 ** (attempt - 1)))


def load_previous_oss(bucket, prefix):
    import oss2

    try:
        body = with_retry(lambda: bucket.get_object(prefix + MANIFEST_NAME).read())
    except oss2.exceptions.NoSuchKey:
        return {}, []
    data = json.loads(body.decode("utf-8"))
    files = {item["path"]: item.get("key") for item in data.get("files", [])}
    return files, list(data.get("removed", []))


def compute_removed(files, previous, previous_removed):
    """累积历史移除项，避免玩家跨版本升级时漏删。"""
    current = {item["path"].casefold() for item in files}
    historical = {
        path.casefold(): path
        for path in [*previous_removed, *previous]
        if path.lower().endswith(".jar")
    }
    return sorted(path for folded, path in historical.items() if folded not in current)


def build_manifest(files, removed):
    version = time.strftime("%Y%m%d-%H%M%S", time.localtime())
    return {
        "version": version,
        "generated": time.strftime("%Y-%m-%dT%H:%M:%S%z", time.localtime()),
        "removed": removed,
        "files": files,
    }


def pending_files(files, previous):
    known = set(previous.values())
    pending = []
    for item in files:
        if item["key"] not in known:
            pending.append(item)
            known.add(item["key"])
    return pending


def read_verified(instance, item):
    data = (instance / item["path"]).read_bytes()
    if hashlib.sha256(data).hexdigest() != item["sha256"]:
        raise RuntimeError("生成清单后源文件发生变化：" + item["path"])
    return data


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


def summarize(files, pending, removed):
    total = sum(item["size"] for item in pending) / MB
    log(
        "扫描 %d 个文件；需写入 %d 个内容对象（%.1f MB）"
        % (len(files), len(pending), total)
    )
    if removed:
        log("清单中标记为移除的路径（客户端会删除）：")
        for path in removed:
            log("  " + path)


def publish_local_run(instance, out_dir):
    files = collect(instance)
    previous, previous_removed = load_previous_local(out_dir)
    existing = {path: key for path, key in previous.items() if key and (out_dir / key).is_file()}
    pending = pending_files(files, existing)
    removed = compute_removed(files, previous, previous_removed)
    summarize(files, pending, removed)

    out_dir.mkdir(parents=True, exist_ok=True)
    (out_dir / "files").mkdir(exist_ok=True)
    for index, item in enumerate(pending, 1):
        target = out_dir / item["key"]
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(read_verified(instance, item))
        if index % 50 == 0 or index == len(pending):
            log("  写入 %d/%d" % (index, len(pending)))

    manifest = build_manifest(files, removed)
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


def publish_oss(instance, bucket_name, endpoint, prefix, jobs, dry_run):
    import oss2

    ak, sk = oss_credentials()
    if not ak or not sk:
        if dry_run:
            files = collect(instance)
            summarize(files, files, [])
            log("缺少 ALIYUN_OSS_AK / ALIYUN_OSS_SK，无法读取上一版清单；以上按全量统计")
            return
        sys.exit("缺少 ALIYUN_OSS_AK / ALIYUN_OSS_SK 环境变量")

    if "://" not in endpoint:
        endpoint = "https://" + endpoint
    bucket = oss2.Bucket(oss2.Auth(ak, sk), endpoint, bucket_name)
    files = collect(instance)
    previous, previous_removed = load_previous_oss(bucket, prefix)
    pending = pending_files(files, previous)
    removed = compute_removed(files, previous, previous_removed)
    summarize(files, pending, removed)

    if dry_run:
        log("--dry-run：不上传")
        return
    if not pending:
        log("没有需要上传的文件，只更新 manifest")
    else:
        total = len(pending)
        done = 0
        done_bytes = 0
        lock = threading.Lock()

        def upload(item):
            key = prefix + item["key"]
            data = read_verified(instance, item)
            headers = {
                "Content-Type": "application/java-archive",
                "Cache-Control": "public, max-age=31536000, immutable",
                "x-oss-object-acl": "public-read",
            }
            try:
                with_retry(lambda: bucket.put_object(key, data, headers=headers))
            except Exception as error:  # noqa: BLE001 - 统一成不含请求细节的提示
                raise RuntimeError("上传失败：" + item["path"] + " - " + oss_error(error)) from None
            return item["size"]

        with ThreadPoolExecutor(max_workers=jobs) as pool:
            futures = [pool.submit(upload, item) for item in pending]
            for future in as_completed(futures):
                size = future.result()
                with lock:
                    done += 1
                    done_bytes += size
                    if done % 50 == 0 or done == total:
                        log("  上传 %d/%d（%.1f MB）" % (done, total, done_bytes / MB))

    manifest = build_manifest(files, removed)
    key = prefix + MANIFEST_NAME
    payload = json.dumps(manifest, ensure_ascii=False, indent=2).encode("utf-8")
    manifest_headers = {
        "Content-Type": "application/json",
        "Cache-Control": "no-cache",
        "x-oss-object-acl": "public-read",
    }
    with_retry(lambda: bucket.put_object(key, payload, headers=manifest_headers))
    log("manifest 已更新")
    public = oss2.Bucket(oss2.AnonymousAuth(), endpoint, bucket_name)

    def read_public():
        with public.get_object(key, headers={"Cache-Control": "no-cache"}) as response:
            return response.read()

    if with_retry(read_public) != payload:
        raise RuntimeError("已写入清单，但公开地址读回的内容不一致")
    log("公开清单校验通过")
    scheme, host = endpoint.rstrip("/").split("://", 1)
    log("OSS 地址：%s://%s.%s/%s%s" % (scheme, bucket_name, host, prefix, MANIFEST_NAME))


def main():
    parser = argparse.ArgumentParser(description="发布客户端 mods/ 下的 JAR 到 OSS")
    parser.add_argument("--instance", type=Path, help="发布源，默认读取 .local/test-instance.txt")
    parser.add_argument("--local", type=Path, help="只写到本地目录，不上传")
    parser.add_argument("--bucket", default=DEFAULT_BUCKET)
    parser.add_argument("--endpoint", default=DEFAULT_ENDPOINT)
    parser.add_argument("--prefix", default=DEFAULT_PREFIX)
    parser.add_argument("--jobs", type=int, default=8, help="并发上传数，默认 8")
    parser.add_argument("--dry-run", action="store_true", help="只统计，不上传")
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
            publish_oss(instance, args.bucket, args.endpoint, args.prefix, args.jobs, args.dry_run)
        except oss2.exceptions.OssError as error:
            sys.exit("OSS 请求失败：" + oss_error(error))


if __name__ == "__main__":
    main()

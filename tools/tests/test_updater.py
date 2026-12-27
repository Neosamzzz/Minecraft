"""用会出故障的本地服务器检查玩家更新器和发布脚本。

更新器部分需要先运行 tools/build.py --target updater，没有程序时跳过。
"""
import hashlib
import http.server
import io
import json
import os
from pathlib import Path
import re
import shutil
import struct
import subprocess
import sys
import tempfile
import threading
import time
import unittest
from unittest import mock
import urllib.parse
import zipfile

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'tools/updater'))
import build as updater_build  # noqa: E402
import publish  # noqa: E402

EXE = Path(os.environ.get('UPDATER_EXE', ROOT / 'build/libs/NewEarthUpdater.exe'))
WINDOWS = os.name == 'nt'
RUNNER = [] if WINDOWS else ['mono']
ENTRY = 'newearth/NewEarth.class'
V27, V28 = 'mods/NewEarth-2.0.27.jar', 'mods/NewEarth-2.0.28.jar'
ODD, LIB, CFG = 'mods/[玉 🔍] Jade.jar', 'mods/1.12.2/lib.jar', 'config/GalaxySpace/dimensions.conf'


def sha(data):
    return hashlib.sha256(data).hexdigest()


def blob(name, version):
    return ('%s:%s;' % (name, version)).encode() * 30000


def jar(*names):
    out = io.BytesIO()
    with zipfile.ZipFile(out, 'w') as archive:
        for name in names:
            archive.writestr(zipfile.ZipInfo(name), name * 50)
    return out.getvalue()


def mod_class(mod, version=None):
    """只有类级 @Mod 声明的 class 文件，前面混入 long 常量、别的注解和数组、枚举、嵌套注解的值。"""
    texts = ['A', 'java/lang/Object', 'RuntimeVisibleAnnotations', 'Lx/Other;', 'Lnet/minecraftforge/fml/common/Mod;', 'modid', mod, 'version', version or '', 'list']
    pool = b''.join(b'\1' + struct.pack('>H', len(item.encode())) + item.encode() for item in texts)
    pool += b'\5' + bytes(8) + b'\7' + struct.pack('>H', 1) + b'\7' + struct.pack('>H', 2)  # 11、12 是 long，13 和 14 是类

    def note(kind, *pairs):
        return struct.pack('>HH', kind, len(pairs)) + b''.join(struct.pack('>H', name) + value for name, value in pairs)

    def text(index):
        return b's' + struct.pack('>H', index)

    other = note(4, (10, b'[' + struct.pack('>H', 3) + text(7) + b'e' + struct.pack('>HH', 4, 7) + b'@' + note(4, (6, text(8)))))
    mine = note(5, (10, b'[' + struct.pack('>H', 1) + text(8)), (6, text(7)), *([(8, text(9))] if version is not None else []))
    body = struct.pack('>H', 2) + other + mine
    member = struct.pack('>HHHH', 1, 6, 8, 1) + struct.pack('>HI', 10, 3) + b'abc'
    return (b'\xca\xfe\xba\xbe' + struct.pack('>HHH', 0, 52, 15) + pool + struct.pack('>HHHH', 33, 13, 14, 0)
            + (struct.pack('>H', 1) + member) * 2 + struct.pack('>H', 1) + struct.pack('>HI', 3, len(body)) + body)


def mod_jar(mod, version=None, entry='some/Main.class', **extra):
    out = io.BytesIO()
    with zipfile.ZipFile(out, 'w', zipfile.ZIP_DEFLATED) as archive:
        archive.writestr(zipfile.ZipInfo(entry), mod_class(mod, version))
        for name, data in extra.items():
            archive.writestr(zipfile.ZipInfo(name), data)
    return out.getvalue()


class Server:
    """按计划出错的下载服务器。faults 的键是对象路径，值是依次发生的故障。"""

    def __init__(self):
        self.files, self.faults, self.requests = {}, {}, []
        owner = self

        class Handler(http.server.BaseHTTPRequestHandler):
            def log_message(self, *args):
                pass

            def do_GET(self):
                key, span = urllib.parse.unquote(self.path).lstrip('/'), self.headers.get('Range')
                owner.requests.append((key, span))
                planned = owner.faults.get(key, [])
                fault = planned.pop(0) if planned else None
                body = owner.files.get(key)
                if fault == '500' or body is None:
                    self.send_error(500 if fault else 404)
                    return
                if fault == 'html':
                    body = b'<html>login</html>'
                elif fault == 'corrupt':
                    body = b'X' * len(body)
                match = re.match(r'bytes=(\d+)-$', span or '')
                start = int(match[1]) if match else 0
                self.send_response(206 if match else 200)
                if match:
                    self.send_header('Content-Range', 'bytes %d-%d/%d' % (start, len(body) - 1, len(body)))
                part = body[start:]
                self.send_header('Content-Length', str(len(part)))
                self.end_headers()
                if fault == 'cut':
                    self.wfile.write(part[:len(part) // 2])
                    self.wfile.flush()
                    self.close_connection = True
                    self.connection.shutdown(2)
                    return
                self.wfile.write(part)

        self.http = http.server.ThreadingHTTPServer(('127.0.0.1', 0), Handler)
        threading.Thread(target=self.http.serve_forever, daemon=True).start()
        self.url = 'http://127.0.0.1:%d' % self.http.server_port

    def put(self, data):
        self.files['files/sha256/' + sha(data)] = data
        return {'key': 'files/sha256/' + sha(data), 'sha256': sha(data), 'size': len(data)}

    def publish(self, version, mods, retired=(), configs=None, ids=None, **more):
        files = []
        for path, data in mods.items():
            files.append({'path': path, **self.put(data), **({'classes': [ENTRY], 'mods': {'newearth': None}} if 'NewEarth-' in path else {}),
                          **({'mods': ids[path]} if path in (ids or {}) else {})})
        manifest = {'version': version, 'retired': list(retired), 'removed': [], 'files': files, **more}
        if configs is not None:
            manifest['configs'] = [{'path': path, **self.put(data)} for path, data in configs.items()]
        self.files['manifest.json'] = json.dumps(manifest, ensure_ascii=False).encode()


class UpdaterCase(unittest.TestCase):
    def setUp(self):
        self.server = Server()
        self.addCleanup(self.server.http.server_close)
        self.addCleanup(self.server.http.shutdown)
        temporary = tempfile.TemporaryDirectory(prefix='更新 器[1] ', ignore_cleanup_errors=True)
        self.addCleanup(temporary.cleanup)
        self.game = Path(temporary.name) / '实例'
        self.own = {'mods/mine.jar': b'mine', 'mods/empty.jar': b'', 'mods/own/cool (2).jar': jar('cool/Cool.class'),
                    'mods/addon.jar': jar('newearth/rocket/Models.class'), 'mods/off.jar.disabled': b'off', 'mods/opt.cfg': b'cfg', 'options.txt': b'keys'}
        self.old = {V27: jar(ENTRY, 'v27'), LIB: blob('lib', 1), 'mods/gone.jar': mod_jar('gone', '1.0')}
        self.new = {V28: jar(ENTRY, 'v28'), LIB: blob('lib', 2), ODD: blob('jade', 1)}
        self.put({**self.own, **self.old})
        self.server.publish('t28', self.new, ['gone'], {CFG: b'a=1\n'})
        self.updated = {**self.own, **self.new, CFG: b'a=1\n'}

    def put(self, files):
        for name, data in files.items():
            target = self.game / name
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(data)

    def files(self):
        return {path.relative_to(self.game).as_posix(): path.read_bytes() for path in self.game.rglob('*')
                if path.is_file() and '.updater' not in path.relative_to(self.game).parts}

    def backup(self, name):
        return (self.game / '.updater/replaced' / name).read_bytes()

    def command(self, *args, exe=EXE, url=None):
        return [*RUNNER, str(exe), '--headless', '--instance', str(self.game), '--url', url or self.server.url, *args]

    def run_updater(self, *args, code=0, **options):
        result = subprocess.run(self.command(*args, **options), capture_output=True, timeout=150)
        log = self.game / '.updater/update.log'
        self.log = (log.read_text('utf-8-sig') if log.exists() else '') + result.stderr.decode(errors='replace')
        self.assertEqual(result.returncode, code, self.log)
        return self.log

    def check(self, expected):
        actual = self.files()
        self.assertEqual(sorted(actual), sorted(expected), self.log)
        self.assertEqual(actual, expected)
        left = {path.name for path in (self.game / '.updater').iterdir()}
        self.assertLessEqual(left, {'NewEarthUpdater.exe', 'state.json', 'update.log', 'update.lock', 'undo', 'replaced', 'installed.txt', 'update.ps1', 'update.ps1.old'})


@unittest.skipUnless(EXE.is_file() and (WINDOWS or shutil.which('mono')), '没有编译好的更新器')
class UpdaterTests(UpdaterCase):
    def test_update_then_nothing_to_do(self):
        self.run_updater()
        self.check(self.updated)
        self.assertEqual(self.backup(V27), self.old[V27])
        self.server.requests.clear()
        self.assertIn('已是最新', self.run_updater())
        self.assertEqual(len(self.server.requests), 1)
        self.check(self.updated)

    def test_check_changes_nothing(self):
        before = self.files()
        self.assertIn('将下载：' + V28, self.run_updater('--check'))
        self.assertEqual(self.files(), before)

    def test_unstable_network_resumes(self):
        key = 'files/sha256/' + sha(self.new[ODD])
        self.server.faults = {'manifest.json': ['500', 'html'], key: ['cut', '500', 'cut']}
        self.run_updater()
        self.check(self.updated)
        self.assertTrue(any(span for name, span in self.server.requests if name == key))

    def test_failed_download_keeps_game_and_progress(self):
        key = 'files/sha256/' + sha(self.new[ODD])
        self.server.faults = {key: ['cut'] + ['500'] * 5}
        before = self.files()
        self.assertIn('下载没有完成', self.run_updater())
        self.assertEqual(self.files(), before)
        self.server.requests.clear()
        self.run_updater()
        self.check(self.updated)
        self.assertTrue([span for name, span in self.server.requests if name == key][0])

    def test_corrupt_download_is_rejected(self):
        self.server.faults = {'files/sha256/' + sha(self.new[ODD]): ['corrupt'] * 6}
        before = self.files()
        self.run_updater()
        self.assertEqual(self.files(), before)

    def test_offline_keeps_game(self):
        before = self.files()
        self.assertIn('连不上更新服务器', self.run_updater(url='http://127.0.0.1:9'))
        self.assertEqual(self.files(), before)

    def test_undo_restores_exactly_and_is_not_reinstalled(self):
        before = self.files()
        self.run_updater()
        self.run_updater('--undo')
        self.check(before)
        self.assertIn('已退回上一版，跳过', self.run_updater())
        self.check(before)
        self.server.publish('t29', self.new, ['gone'], {CFG: b'a=1\n'})
        self.run_updater()
        self.check(self.updated)

    def test_undo_twice_returns_to_new_version(self):
        self.run_updater()
        self.run_updater('--undo')
        self.run_updater('--undo')
        self.check(self.updated)

    def test_undo_keeps_players_edits_in_backup(self):
        self.run_updater()
        self.put({LIB: b'edited'})
        self.run_updater('--undo')
        self.assertEqual(self.files()[LIB], self.old[LIB])
        self.assertEqual(self.backup(LIB), b'edited')

    def test_config_is_written_once_and_repair_resets_it(self):
        self.put({CFG: b'mine'})
        self.run_updater()
        self.assertEqual(self.backup(CFG), b'mine')
        self.put({CFG: b'a=1\nrewritten by the game\n'})
        self.run_updater()
        self.assertEqual(self.files()[CFG], b'a=1\nrewritten by the game\n')
        self.server.publish('t29', self.new, configs={CFG: b'a=2\n'})
        self.run_updater()
        self.assertEqual(self.files()[CFG], b'a=2\n')
        self.put({CFG: b'broken'})
        (self.game / LIB).write_bytes(b'broken')
        self.run_updater('--repair')
        self.assertEqual(self.files()[CFG], b'a=2\n')
        self.assertEqual(self.files()[LIB], self.new[LIB])

    def test_retired_config_is_removed(self):
        self.run_updater()
        self.server.publish('t29', self.new, configs={})
        self.run_updater()
        self.assertNotIn(CFG, self.files())
        self.assertEqual(self.backup(CFG), b'a=1\n')

    def test_old_manifest_without_new_fields(self):
        self.server.publish('old', self.new)
        manifest = json.loads(self.server.files['manifest.json'])
        manifest.pop('retired')
        manifest['removed'] = ['mods/gone.jar', V27]
        for item in manifest['files']:
            item.pop('mods', None)
        self.server.files['manifest.json'] = json.dumps(manifest).encode()
        self.run_updater()
        self.updated.pop(CFG)
        self.check({**self.updated, 'mods/gone.jar': self.old['mods/gone.jar']})

    def test_newer_local_version_is_left_alone(self):
        (self.game / V27).unlink()
        self.put({'mods/NewEarth-2.0.30.jar': jar(ENTRY, 'v30')})
        before = self.files()
        self.assertIn('不处理', self.run_updater())
        self.assertEqual(self.files(), before)
        self.run_updater('--repair')
        self.check(self.updated)
        self.assertEqual(self.backup('mods/NewEarth-2.0.30.jar'), jar(ENTRY, 'v30'))

    def test_duplicates_move_to_backup(self):
        self.put({'mods/own/NewEarth-2.0.20.jar': jar(ENTRY, 'v20'), 'mods/copy (1).jar': self.new[ODD], 'mods/NewEarth-2.0.21.jar.disabled': jar(ENTRY, 'v21')})
        self.run_updater()
        self.check({**self.updated, 'mods/NewEarth-2.0.21.jar.disabled': jar(ENTRY, 'v21')})
        self.assertEqual(self.backup('mods/copy (1).jar'), self.new[ODD])

    def test_players_own_retired_mod_survives(self):
        self.run_updater()
        self.assertEqual(self.backup('mods/gone.jar'), self.old['mods/gone.jar'])
        self.put({'mods/gone.jar': self.old['mods/gone.jar'], 'mods/again.jar': mod_jar('gone', '2.0')})
        for _ in range(2):
            self.run_updater()
        self.check({**self.updated, 'mods/gone.jar': self.old['mods/gone.jar'], 'mods/again.jar': mod_jar('gone', '2.0')})

    def test_same_mod_is_found_by_id(self):
        """文件名和入口类都变了，只有模组号相同。"""
        tool = 'mods/tool-2.jar'
        ids = {tool: {'tool': '2'}}
        self.put({'mods/随便 起名.jar': mod_jar('tool', '1', 'old/Entry.class'), 'mods/friend.jar': mod_jar('toolbox', '1'), 'mods/tool-1.jar.disabled': mod_jar('tool', '1'),
                  'mods/fake.jar': jar('mcmod.info', 'Lnet/minecraftforge/fml/common/Mod;.class')})
        kept = {name: data for name, data in self.files().items() if name in ('mods/friend.jar', 'mods/tool-1.jar.disabled', 'mods/fake.jar')}
        self.new[tool] = mod_jar('tool', '2', 'fresh/Main.class')
        self.server.publish('t28', self.new, ['gone'], {CFG: b'a=1\n'}, ids)
        self.run_updater()
        self.check({**self.updated, tool: self.new[tool], **kept})
        self.assertEqual(self.backup('mods/随便 起名.jar'), mod_jar('tool', '1', 'old/Entry.class'))
        self.new.pop(tool)
        self.new['mods/tool-1.jar'] = mod_jar('tool', '1', 'fresh/Main.class')
        self.server.publish('t29', self.new, ['gone'], {CFG: b'a=1\n'}, {'mods/tool-1.jar': {'tool': '1'}})
        self.run_updater()
        self.check({**self.updated, 'mods/tool-1.jar': self.new['mods/tool-1.jar'], **kept})

    def test_same_version_with_other_content_is_replaced(self):
        fixed = {'mods/space-2.2.0.jar': mod_jar('space', '2.2.0', fix=b'fixed')}
        self.put({'mods/space-2.2.0.jar': mod_jar('space', '2.2.0')})
        self.server.publish('t28', {**self.new, **fixed}, ['gone'], {CFG: b'a=1\n'}, {'mods/space-2.2.0.jar': {'space': '2.2.0'}})
        self.run_updater()
        self.check({**self.updated, **fixed})

    def test_renamed_newearth_keeps_its_version(self):
        (self.game / V27).unlink()
        self.put({'mods/NewEarth 旧.jar': mod_jar('newearth', '2.0.27', 'elsewhere/Main.class')})
        self.assertIn('NewEarth 2.0.27 → 2.0.28', self.run_updater())
        self.check(self.updated)
        (self.game / V28).unlink()
        self.put({'mods/NewEarth 试玩.jar': mod_jar('newearth', '2.0.30')})
        self.assertIn('本地 2.0.30 比线上 2.0.28 新', self.run_updater())

    def test_retired_mod_is_deleted(self):
        self.run_updater()
        self.server.publish('t29', {V28: self.new[V28]}, configs={CFG: b'a=1\n'})
        self.run_updater()
        self.check({**self.own, V28: self.new[V28], CFG: b'a=1\n'})
        self.assertFalse((self.game / '.updater/replaced' / ODD).exists())

    def test_takes_over_powershell_updater(self):
        lines = [sha(data) + '\t' + name[5:].replace('/', '\\') for name, data in self.old.items()]
        self.put({'.updater/installed.txt': '\r\n'.join(lines).encode(), '.updater/update.ps1': '\ufeff# 旧脚本'.encode()})
        self.run_updater()
        self.check(self.updated)
        self.assertIn('--auto', (self.game / '.updater/update.ps1').read_text('utf-8-sig'))
        self.assertEqual((self.game / '.updater/update.ps1.old').read_bytes(), '\ufeff# 旧脚本'.encode())
        self.assertFalse((self.game / '.updater/replaced/mods/gone.jar').exists())

    def test_recovers_powershell_interruption(self):
        before = self.files()
        self.put({'.updater/rollback/1.12.2/lib.jar': self.old[LIB], LIB: b'half', ODD: b'half', '.updater/apply.txt': (ODD[5:] + '\n').encode()})
        self.run_updater(url='http://127.0.0.1:9')
        self.assertEqual(self.files(), before)

    def test_recovers_own_interruption(self):
        before = self.files()
        self.put({'.updater/pending/files/' + LIB: self.old[LIB], LIB: b'half', ODD: b'half', '.updater/pending/journal.txt': ('A %s\nO %s\nO %s\n' % (ODD, LIB, V27)).encode()})
        self.run_updater(url='http://127.0.0.1:9')
        self.assertEqual(self.files(), before)

    def test_damaged_records(self):
        self.put({'.updater/state.json': b'{"files": [', '.updater/installed.txt': b'\xff\xfe garbage\n\t\nno tab\n'})
        self.run_updater()
        self.assertEqual(self.files()[V28], self.new[V28])

    def test_empty_instance(self):
        shutil.rmtree(self.game)
        self.game.mkdir()
        self.run_updater()
        self.check({**self.new, CFG: b'a=1\n'})

    def test_target_is_folder(self):
        self.put({ODD + '/x.txt': b'x'})
        before = self.files()
        self.assertIn('是文件夹', self.run_updater())
        self.assertEqual(self.files(), before)

    def test_unsafe_manifest_paths(self):
        before = self.files()
        for root, path in (('files', 'mods/../evil.jar'), ('files', 'evil/x.jar'), ('files', 'mods/a:b.jar'), ('configs', 'config/../../x.cfg'), ('configs', 'config/run.exe'), ('configs', 'options.txt')):
            with self.subTest(path=path):
                self.server.publish('bad', self.new, configs={})
                manifest = json.loads(self.server.files['manifest.json'])
                manifest[root].append({'path': path, **self.server.put(b'evil')})
                self.server.files['manifest.json'] = json.dumps(manifest).encode()
                self.assertIn('本次未更新', self.run_updater())
                self.assertEqual(self.files(), before)

    def test_two_at_once(self):
        self.server.faults = {'files/sha256/' + sha(self.new[ODD]): ['cut', 'cut']}
        both = [subprocess.Popen(self.command(), stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL) for _ in range(2)]
        codes = sorted(process.wait(120) for process in both)
        self.assertIn(codes, ([0, 0], [0, 1]))
        self.log = ''
        self.check(self.updated)

    def test_broken_self_update_does_not_block_mods(self):
        self.server.publish('t28', self.new, ['gone'], {CFG: b'a=1\n'},
                            updater={'version': '99.0.0', 'key': 'files/sha256/' + 'a' * 64, 'sha256': 'a' * 64, 'size': 9})
        self.assertIn('更新器没有更新', self.run_updater())
        self.check(self.updated)


@unittest.skipUnless(WINDOWS and EXE.is_file(), '只在 Windows 上检查')
class WindowsUpdaterTests(UpdaterCase):
    def lock(self, name, share, seconds):
        script = "$f=[IO.File]::Open($env:LOCKED,'Open','Read','%s');'ready';Start-Sleep %d;$f.Dispose()" % (share, seconds)
        process = subprocess.Popen(['powershell', '-NoProfile', '-Command', script], env={**os.environ, 'LOCKED': str(self.game / name)}, stdout=subprocess.PIPE)
        self.addCleanup(lambda: (process.kill(), process.wait(), process.stdout.close()))
        self.assertIn(b'ready', process.stdout.readline())
        return process

    def test_running_game_blocks_replacement_only(self):
        process = self.lock(LIB, 'Read', 90)
        before = self.files()
        self.assertIn('正被占用', self.run_updater())
        self.assertEqual(self.files(), before)
        process.kill()
        process.wait()
        self.server.requests.clear()
        self.run_updater()
        self.check(self.updated)
        self.assertEqual(len(self.server.requests), 1)

    def test_short_lock_is_waited_out(self):
        self.lock(LIB, 'Read', 4)
        self.run_updater()
        self.check(self.updated)

    def test_locked_own_mod_is_skipped(self):
        process = self.lock('mods/mine.jar', 'None', 90)
        self.assertIn('跳过无法读取的模组：mods/mine.jar', self.run_updater())
        process.kill()
        process.wait()
        self.check(self.updated)

    def test_read_only_files(self):
        for name in self.old:
            os.chmod(self.game / name, 0o444)
        self.run_updater()
        self.check(self.updated)

    def test_links_are_not_followed(self):
        outside = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, outside, True)
        (outside / 'linked.jar').write_bytes(jar(ENTRY, 'v1'))
        subprocess.run(['cmd', '/c', 'mklink', '/J', str(self.game / 'mods/links'), str(outside)], check=True, capture_output=True)
        self.run_updater()
        self.assertEqual((outside / 'linked.jar').read_bytes(), jar(ENTRY, 'v1'))
        self.assertEqual((self.game / V28).read_bytes(), self.new[V28])
        os.rmdir(self.game / 'mods/links')
        shutil.move(self.game / 'mods/1.12.2', outside / 'moved')
        subprocess.run(['cmd', '/c', 'mklink', '/J', str(self.game / 'mods/1.12.2'), str(outside / 'moved')], check=True, capture_output=True)
        self.server.publish('t29', {**self.new, LIB: blob('lib', 3)})
        self.assertIn('是链接', self.run_updater())
        self.assertEqual((outside / 'moved/lib.jar').read_bytes(), self.new[LIB])
        os.rmdir(self.game / 'mods/1.12.2')

    def test_killed_while_replacing(self):
        before = self.files()
        big = {'mods/big%d.jar' % index: os.urandom(20 << 20) for index in range(6)}
        self.server.publish('t28', {**self.new, **big}, ['gone'], {CFG: b'a=1\n'})
        process = subprocess.Popen(self.command())
        journal, deadline = self.game / '.updater/pending/journal.txt', time.time() + 60
        while not journal.exists():
            self.assertLess(time.time(), deadline)
            self.assertIsNone(process.poll())
            time.sleep(0.002)
        process.kill()
        process.wait()
        self.run_updater(url='http://127.0.0.1:9')
        self.assertEqual(self.files(), before)
        self.run_updater()
        self.check({**self.updated, **big})

    def test_self_update_restarts_and_finishes(self):
        newer = os.environ.get('UPDATER_EXE_NEXT')
        if not newer:
            self.skipTest('没有更高版本的更新器')
        data = Path(newer).read_bytes()
        self.server.publish('t28', self.new, ['gone'], {CFG: b'a=1\n'}, updater={'version': '99.0.0', **self.server.put(data)})
        exe = self.game.parent / '下载 目录/NewEarth 更新器.exe'
        exe.parent.mkdir()
        shutil.copy(EXE, exe)
        self.run_updater(exe=exe)
        self.check(self.updated)
        self.assertEqual(exe.read_bytes(), data)
        self.assertEqual((self.game / '.updater/NewEarthUpdater.exe').read_bytes(), data)
        self.run_updater(exe=exe)
        self.assertEqual([path.name for path in exe.parent.iterdir()], [exe.name])

    def test_powershell_command_still_works(self):
        self.put({'.updater/update.ps1': '\ufeff# 旧脚本'.encode()})
        self.run_updater()
        self.put({LIB: b'broken'})
        script = self.game / '.updater/update.ps1'
        # 脚本不带地址参数，这里只确认它能找到并等待新程序。
        script.write_text(script.read_text('utf-8-sig').replace("'--auto'", "'--headless --url " + self.server.url + "'"), 'utf-8-sig')
        result = subprocess.run(['powershell', '-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', str(script)], capture_output=True, timeout=120)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(self.files()[LIB], self.new[LIB])

    # ---- 窗口 ----

    def open_window(self, *args, known=True):
        """known=False 时像第一次使用那样，不知道游戏在哪。"""
        if not known:
            (Path(os.environ['LOCALAPPDATA']) / 'NewEarthUpdater/instance.txt').unlink(missing_ok=True)
        process = subprocess.Popen([str(EXE), *(['--instance', str(self.game)] if known else []), '--url', self.server.url, *args])
        self.addCleanup(lambda: (process.kill(), process.wait()))
        return process

    def wait_text(self, process, text, seconds=40):
        """等窗口里出现某段文字，返回窗口和控件句柄。"""
        import ctypes
        from ctypes import wintypes
        user = ctypes.windll.user32
        kind = ctypes.WINFUNCTYPE(wintypes.BOOL, wintypes.HWND, wintypes.LPARAM)
        user.SendMessageW.argtypes = [wintypes.HWND, wintypes.UINT, ctypes.c_size_t, ctypes.c_void_p]

        def read(handle):
            buffer = ctypes.create_unicode_buffer(2000)
            user.SendMessageW(handle, 0x000D, 2000, ctypes.cast(buffer, ctypes.c_void_p))
            return buffer.value

        deadline, seen = time.time() + seconds, []
        while time.time() < deadline:
            seen = []

            def child(handle, _, top=None):
                seen.append((top, handle, read(handle)))
                return True

            def window(top, _):
                owner = wintypes.DWORD()
                user.GetWindowThreadProcessId(top, ctypes.byref(owner))
                if owner.value == process.pid and user.IsWindowVisible(top):
                    user.EnumChildWindows(top, kind(lambda handle, extra: child(handle, extra, top)), 0)
                return True

            user.EnumWindows(kind(window), 0)
            for top, handle, value in seen:
                if text in value:
                    return top, handle
            if process.poll() is not None:
                break
            time.sleep(0.05)
        self.fail('窗口里没有“%s”，只有 %s' % (text, [value for _, _, value in seen]))

    def click(self, handle):
        import ctypes
        ctypes.windll.user32.PostMessageW(handle, 0x00F5, 0, 0)

    def shot(self, name):
        folder = os.environ.get('UPDATER_SHOTS')
        if folder:
            time.sleep(0.5)
            Path(folder).mkdir(parents=True, exist_ok=True)
            script = ('Add-Type -A System.Windows.Forms,System.Drawing;$s=[Windows.Forms.Screen]::PrimaryScreen.Bounds;$b=New-Object Drawing.Bitmap $s.Width,$s.Height;'
                      '[Drawing.Graphics]::FromImage($b).CopyFromScreen($s.Location,[Drawing.Point]::Empty,$s.Size);$b.Save($env:SHOT)')
            subprocess.run(['powershell', '-NoProfile', '-Command', script], env={**os.environ, 'SHOT': str(Path(folder) / (name + '.png'))}, check=True)

    def publish_for_window(self):
        notes = [{'version': '2.0.28', 'lines': ['工作台新增无序合成配方，1 个任意颜色的羊毛可拆成 4 根线。', '客户端和服务端同步更新。']}]
        self.server.publish('t28', self.new, ['gone'], {CFG: b'a=1\n'}, notes=notes)

    def test_window_updates_and_goes_back(self):
        before = self.files()
        self.publish_for_window()
        process = self.open_window()
        _, button = self.wait_text(process, '更新到 2.0.28')
        self.shot('1-有更新')
        self.click(button)
        self.wait_text(process, '更新完成')
        self.log = ''
        self.check(self.updated)
        self.shot('2-更新完成')
        self.click(self.wait_text(process, '退回 2.0.27')[1])
        self.shot('3-退回确认')
        self.click(self.wait_text(process, '确定' if self.chinese() else 'OK')[1])
        self.wait_text(process, '已经退回')
        self.check(before)
        self.shot('4-已退回')

    @staticmethod
    def chinese():
        import ctypes
        return ctypes.windll.kernel32.GetUserDefaultUILanguage() & 0x3FF == 4

    def test_window_reports_problems(self):
        self.server.files.clear()
        self.wait_text(self.open_window(), '重试')
        self.shot('5-连不上')

    # 代替系统的选择窗口。文件名决定行为：崩溃、开着窗口卡死、连窗口都没出来、返回一个目录。
    STAND_IN = '''
        using System; using System.IO; using System.Runtime.InteropServices; using System.Threading; using System.Windows.Forms;
        static class P {
            [DllImport("kernel32.dll")] static extern void ExitProcess(uint code);
            [STAThread] static void Main(string[] args) {
                var me = Path.GetFileNameWithoutExtension(Application.ExecutablePath);
                if (me == "crash") { Thread.Sleep(500); ExitProcess(0xC0000005); }
                if (me == "silent") Thread.Sleep(-1);
                if (me == "hang") { var form = new Form { Text = "stuck" }; form.Shown += (s, e) => Thread.Sleep(-1); Application.Run(form); }
                File.Copy(Path.ChangeExtension(Application.ExecutablePath, ".txt"), args[1] + ".part"); File.Move(args[1] + ".part", args[1]);
                Thread.Sleep(-1);
            }
        }'''

    def stand_in(self, name):
        folder = Path(tempfile.mkdtemp(prefix='picker '))
        self.addCleanup(shutil.rmtree, folder, ignore_errors=True)
        (folder / 'p.cs').write_text(self.STAND_IN, 'utf-8')
        program = folder / (name + '.exe')
        subprocess.run([updater_build.compiler(), '-nologo', '-target:winexe', '-out:' + str(program), '-r:System.Windows.Forms.dll', str(folder / 'p.cs')],
                       check=True, capture_output=True)
        (folder / (name + '.txt')).write_text(str(self.game), 'utf-8')
        return str(program)

    def type_path(self, process, text):
        """往唯一的输入框里填字。"""
        import ctypes
        from ctypes import wintypes
        user, found = ctypes.windll.user32, []
        top, _ = self.wait_text(process, '浏览…')
        name = ctypes.create_unicode_buffer(200)

        def child(handle, _):
            user.GetClassNameW(handle, name, 200)
            if '.EDIT.' in name.value.upper():
                found.append(handle)
            return True

        user.EnumChildWindows(top, ctypes.WINFUNCTYPE(wintypes.BOOL, wintypes.HWND, wintypes.LPARAM)(child), 0)
        self.assertEqual(len(found), 1)
        deadline = time.time() + 20
        while not user.IsWindowEnabled(found[0]) and time.time() < deadline:
            time.sleep(0.05)
        user.SendMessageW(found[0], 0x000C, 0, ctypes.cast(ctypes.c_wchar_p(text), ctypes.c_void_p))

    def test_first_use_accepts_a_pasted_path(self):
        self.publish_for_window()
        process = self.open_window(known=False)
        self.wait_text(process, '没找到装了 NewEarth 的游戏目录', 90)
        self.shot('7-第一次使用')
        for wrong in ('abc', str(self.game.parent), 'C:\\no\\such', 'a<b>|c', '\\\\'):
            self.type_path(process, wrong)
            self.click(self.wait_text(process, '用这个目录')[1])
            time.sleep(0.5)
            self.wait_text(process, '这里没有游戏版本')
            self.type_path(process, '')
        self.type_path(process, ' "%s" ' % (self.game / 'mods'))
        self.click(self.wait_text(process, '用这个目录')[1])
        self.wait_text(process, '更新到 2.0.28')

    def test_folder_window_trouble_does_not_stop_updater(self):
        self.publish_for_window()
        for name, message in (('crash', '意外关闭'), ('hang', '没有反应'), ('silent', '没有反应')):
            with self.subTest(name):
                process = self.open_window('--browser', self.stand_in(name), known=False)
                self.click(self.wait_text(process, '浏览…')[1])
                self.wait_text(process, message, 60)
                self.shot('8-浏览窗口' + name)
                self.type_path(process, str(self.game))
                self.click(self.wait_text(process, '用这个目录')[1])
                self.wait_text(process, '更新到 2.0.28')
                process.kill()
                process.wait()

    def test_folder_window_answer_is_used(self):
        self.publish_for_window()
        process = self.open_window('--browser', self.stand_in('answer'), known=False)
        self.click(self.wait_text(process, '浏览…')[1])
        self.wait_text(process, '更新到 2.0.28')

    def test_real_folder_window(self):
        """真正打开系统的选择窗口，确认默认目录，点按钮后写出这个目录。"""
        answer = self.game.parent / 'answer.txt'
        for button in (1, 2):
            process = subprocess.Popen([str(EXE), '--pick', str(answer), '--instance', str(self.game)])
            self.addCleanup(lambda running=process: (running.kill(), running.wait()))
            top, _ = self.wait_text(process, '实例')
            time.sleep(1)
            self.shot('9-系统选择窗口%d' % button)
            import ctypes
            ctypes.windll.user32.PostMessageW(top, 0x0111, button, 0)
            process.wait(30)
            chosen = answer.read_text('utf-8')
            self.assertTrue(os.path.samefile(chosen, self.game) if button == 1 else chosen == '', chosen)
            answer.unlink()

    def test_folder_with_renamed_newearth_is_accepted(self):
        (self.game / V27).unlink()
        self.put({'mods/NewEarth 旧.jar': mod_jar('newearth', '2.0.27')})
        self.publish_for_window()
        process = self.open_window(known=False)
        self.type_path(process, str(self.game))
        self.click(self.wait_text(process, '用这个目录')[1])
        self.wait_text(process, '更新到 2.0.28')  # 认不出版本时按钮是“安装”

    def test_change_folder_and_return(self):
        self.publish_for_window()
        process = self.open_window()
        self.wait_text(process, '更新到 2.0.28')
        self.click_link(process, '更换目录')
        self.wait_text(process, '用这个目录')
        self.shot('10-更换目录')
        self.click_link(process, '返回')
        self.wait_text(process, '更新到 2.0.28')

    def click_link(self, process, text):
        import ctypes
        handle = self.wait_text(process, text)[1]
        for message, held in ((0x0200, 0), (0x0201, 1), (0x0202, 0)):
            ctypes.windll.user32.PostMessageW(handle, message, held, 8 << 16 | 12)

    def test_launcher_opens_window_only_for_updates(self):
        self.publish_for_window()
        self.assertEqual(self.open_window('--auto').wait(60), 0)
        self.log = ''
        self.check(self.updated)
        started = time.time()
        self.assertEqual(self.open_window('--auto').wait(60), 0)
        self.assertLess(time.time() - started, 15)

    def test_launcher_continues_after_failure(self):
        self.publish_for_window()
        self.server.faults = {'files/sha256/' + sha(self.new[ODD]): ['500'] * 99}
        before = self.files()
        process = self.open_window('--auto')
        _, button = self.wait_text(process, '启动游戏', 60)
        self.shot('6-启动前更新失败')
        self.click(button)
        self.assertEqual(process.wait(30), 0)
        self.assertEqual(self.files(), before)

    def test_published_manifest_can_be_read(self):
        before = self.files()
        self.assertIn('将下载：mods/', self.run_updater('--check', url='https://java-studyweb.oss-cn-beijing.aliyuncs.com/newearth'))
        self.assertEqual(self.files(), before)


class PublishTests(unittest.TestCase):
    TEXT = '# 说明\n\n## 2.0.30\n- 新 `内容`，见[文档](a.md)。\n\n## 2.0.29(Stable)\n- 旧内容。\n'

    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.instance, self.out = Path(temporary.name) / 'game', Path(temporary.name) / 'out'
        (self.instance / 'mods').mkdir(parents=True)
        (self.instance / 'mods/NewEarth-2.0.29.jar').write_bytes(jar(ENTRY))
        (self.instance / 'mods/other.jar').write_bytes(mod_jar('other', '1.5'))

    def test_release_notes_and_stable_mark(self):
        releases = publish.read_releases(self.TEXT)
        self.assertEqual(releases[0], {'version': '2.0.30', 'stable': False, 'lines': ['新 内容，见文档。']})
        self.assertEqual([item['version'] for item in publish.player_notes(releases, '2.0.29')], ['2.0.29'])
        publish.check_stable(releases, '2.0.29')
        for version in ('2.0.30', '2.0.31'):
            with self.assertRaises(RuntimeError):
                publish.check_stable(releases, version)

    def test_two_part_pack_version(self):
        pack = publish.pack_version([{'path': 'mods/NewEarth-3.0.jar'}])
        self.assertEqual(pack, '3.0')
        releases = publish.read_releases('## 3.0(Stable)\n- 探索车。\n\n' + self.TEXT)
        publish.check_stable(releases, pack)
        self.assertEqual(publish.player_notes(releases, pack)[0], {'version': '3.0', 'lines': ['探索车。']})
        self.assertNotIn('3.0', [item['version'] for item in publish.player_notes(releases, '2.0.30')])
        with self.assertRaises(RuntimeError):
            publish.pack_version([{'path': 'mods/NewEarth-3.0.jar'}, {'path': V28}])

    def test_exactly_one_newearth(self):
        for names in ([], ['mods/NewEarth-2.0.1.jar', 'mods/NewEarth-2.0.2.jar']):
            with self.assertRaises(RuntimeError):
                publish.pack_version([{'path': name} for name in names])

    def test_mod_ids_come_from_the_annotation(self):
        with zipfile.ZipFile(io.BytesIO(mod_jar('space', None, **{'mcmod.info': b'[{"modid": "other"}]', 'x.class': mod_class('second', '3')}))) as archive:
            self.assertEqual(publish.read_mod(archive), (['some/Main.class', 'x.class'], {'second': '3', 'space': None}))

    def test_same_mod_twice_or_wrong_version_stops_publishing(self):
        copy = self.instance / 'mods/another name.jar'
        copy.write_bytes(mod_jar('other', '1.6', 'moved/Main.class'))
        with self.assertRaises(SystemExit) as stopped:
            publish.collect(self.instance)
        self.assertIn('mods/another name.jar  和  mods/other.jar', str(stopped.exception))
        copy.unlink()
        (self.instance / 'mods/NewEarth-2.0.29.jar').write_bytes(mod_jar('newearth', '2.0.28', ENTRY))
        with self.assertRaisesRegex(RuntimeError, '里面写的版本是 2.0.28'):
            publish.pack_version(publish.collect(self.instance))

    def test_server_must_run_the_same_version(self):
        with mock.patch.object(publish, 'server_address', return_value='x:1'), mock.patch.object(publish, 'server_mods', return_value={'newearth': '2.0.29'}):
            publish.check_server('2.0.29')
            with self.assertRaises(RuntimeError):
                publish.check_server('2.0.30')

    def test_local_publish_carries_configs_and_updater(self):
        updater = {'version': '99.0.0', 'key': 'files/sha256/' + 'b' * 64, 'sha256': 'b' * 64, 'size': 5}
        self.out.mkdir()
        previous = [{'path': 'mods/gone.jar', 'key': 'x', 'mods': {'gone': '1'}}, {'path': 'mods/other-1.jar', 'key': 'y', 'mods': {'other': '1'}}, {'path': 'mods/lib.jar', 'key': 'z'}]
        (self.out / 'manifest.json').write_text(json.dumps({'files': previous, 'retired': ['older'], 'removed': ['mods/NewEarth-2.0.1.jar'], 'updater': updater}))
        publish.publish_local_run(self.instance, self.out)
        manifest = json.loads((self.out / 'manifest.json').read_text('utf-8'))
        self.assertEqual(manifest['pack'], '2.0.29')
        self.assertEqual(manifest['retired'], ['gone', 'older'])
        self.assertEqual(manifest['removed'], [])
        self.assertEqual([item.get('mods') for item in manifest['files']], [None, {'other': '1.5'}])
        self.assertEqual(manifest['updater'], updater)
        self.assertEqual(manifest['notes'][0]['version'], '2.0.29')
        self.assertEqual([item['path'] for item in manifest['configs']], ['config/' + name for name in publish.CONFIGS])
        for item in [*manifest['files'], *manifest['configs']]:
            self.assertEqual(sha((self.out / item['key']).read_bytes()), item['sha256'])

    def upload(self, faults, denied=()):
        """用假的 OSS 传一大一小两个文件。faults 是每一块开头要断线几次。"""
        class NoSuchUpload(Exception):
            status = 404

        class Denied(Exception):
            status = 403

        stored, parts, aborted, sent = {}, {}, [], []

        def receive(name, data, report):
            sent.append(name)
            if name in denied:
                raise Denied()
            if faults.get(name):
                faults[name] -= 1
                raise OSError('断线')
            report(len(data), len(data))

        class Bucket:
            def put_object(self, key, data, headers, progress_callback):
                receive(key, data, progress_callback)
                stored[key] = data, headers['x-oss-object-acl']

            def init_multipart_upload(self, key, headers):
                return mock.Mock(upload_id='id')

            def upload_part(self, key, upload, number, data, progress_callback):
                receive(number, data, progress_callback)
                parts[number] = data
                return mock.Mock(etag=str(number), crc=0)

            def complete_multipart_upload(self, key, upload, listed, headers):
                if key in stored:
                    raise NoSuchUpload()
                stored[key] = b''.join(parts[number] for number, *_ in listed), headers['x-oss-object-acl']
                if faults.pop('回应', 0):
                    raise OSError('断线')

            def abort_multipart_upload(self, key, upload):
                aborted.append(key)

        class Part(tuple):
            part_number = property(lambda self: self[0])

        sdk = mock.Mock()
        sdk.exceptions.NoSuchUpload = NoSuchUpload
        sdk.models.PartInfo = lambda number, etag, size, part_crc: Part((number, etag))
        data = {'big': os.urandom(publish.PART_SIZE * 3 + 5), 'small': b'config'}
        pending = [{'path': name, 'key': name, 'size': len(value)} for name, value in data.items()]
        with mock.patch.dict(sys.modules, oss2=sdk), mock.patch.object(publish.time, 'sleep'), mock.patch.object(publish, 'log') as log:
            try:
                publish.upload_all(Bucket(), 'p/', pending, lambda item: data[item['path']], 4)
            finally:
                self.sent, self.aborted, self.logged = sent, aborted, [call.args[0] for call in log.call_args_list]
        self.assertEqual(stored, {'p/' + name: (value, 'public-read') for name, value in data.items()})

    def test_upload_resends_only_the_broken_part(self):
        self.upload({})
        self.assertEqual(sorted(map(str, self.sent)), ['1', '2', '3', '4', 'p/small'])
        self.upload({3: 2})
        self.assertEqual([self.sent.count(number) for number in (1, 2, 3, 4)], [1, 1, 3, 1])
        self.assertEqual(self.logged, ['  网络中断，重试第 %d/5 次：big' % number for number in (2, 3)])

    def test_upload_survives_a_lost_reply(self):
        self.upload({'回应': 1})
        self.assertEqual(self.aborted, [])

    def test_failed_upload_stops_and_is_discarded(self):
        for faults, denied in (({2: 99}, ()), ({}, (2,))):
            with self.assertRaisesRegex(RuntimeError, '上传失败：big'):
                self.upload(faults, denied)
            self.assertEqual(self.aborted, ['p/big'])

    def test_public_address_is_checked_before_the_manifest(self):
        item = {'path': 'a.jar', 'key': 'a', 'size': 5}
        public = mock.Mock()
        public.head_object.return_value.content_length = 5
        publish.check_public(public, 'p/', [item], 2)
        public.head_object.return_value.content_length = 4
        with self.assertRaisesRegex(RuntimeError, '大小不对：a.jar'):
            publish.check_public(public, 'p/', [item], 2)

    def test_double_click_shows_the_reason_before_closing(self):
        import publish_one_click

        for error, expected in ((RuntimeError('没标'), '发布失败：没标'), (SystemExit('缺少密钥'), '发布失败：缺少密钥'), (KeyError('意外'), 'KeyError'), (KeyboardInterrupt(), '已取消')):
            with mock.patch.object(publish_one_click, 'main', side_effect=error), mock.patch('sys.stderr', io.StringIO()) as shown:
                self.assertEqual(publish_one_click.run(), 1)
            self.assertIn(expected, shown.getvalue())
        with mock.patch.object(publish_one_click, 'main'):
            self.assertEqual(publish_one_click.run(), 0)


if __name__ == '__main__':
    unittest.main()

"""存档管理的检查：在临时文件夹里用假的系统服务和控制台，走完整的备份与恢复。"""

import gzip
import io
import json
import os
from pathlib import Path
import shutil
import socketserver
import struct
import subprocess
import sys
import tarfile
import tempfile
import threading
import time
import unittest

SCRIPT = Path(__file__).resolve().parents[2] / 'project/NewEarth/server/saves.py'
ALICE, BOB = '00000000-0000-3000-8000-00000000000a', '00000000-0000-3000-8000-00000000000b'

SYSTEMCTL = '''#!/bin/sh
cd "$(dirname "$0")/.."
case "$1" in
is-active) [ -f up ] && echo active || { echo inactive; exit 3; };;
show) echo "Sun 2026-12-27 06:00:00 CST";;
stop) [ -f stuck ] || rm -f up; echo stop >> calls;;
start) echo start >> calls; n=$(cat broken 2>/dev/null || echo 0)
  if [ "$n" -gt 0 ]; then echo $((n - 1)) > broken; exit 0; fi
  [ -f server/world/level.dat ] || touch server/generated
  touch up; echo "start $(grep -c start calls) Done (1s)!" > server/logs/latest.log;;
esac
'''


def nbt(fields):
    def text(value):
        return struct.pack('>H', len(value.encode())) + value.encode()

    def value(item):
        if isinstance(item, dict):
            return 10, b''.join(bytes([value(inner)[0]]) + text(name) + value(inner)[1] for name, inner in item.items()) + b'\0'
        if isinstance(item, list):
            parts = [value(inner) for inner in item]
            return 9, bytes([parts[0][0] if parts else 0]) + struct.pack('>i', len(parts)) + b''.join(part for _, part in parts)
        if isinstance(item, str):
            return 8, text(item)
        if isinstance(item, float):
            return 6, struct.pack('>d', item)
        return 3, struct.pack('>i', item)

    return gzip.compress(b'\x0a\0\0' + value(fields)[1])


def level(version):
    return nbt({'Data': {'LevelName': '世界'}, 'FML': {'ModList': [{'ModId': 'minecraft', 'ModVersion': '1.12.2'}, {'ModId': 'newearth', 'ModVersion': version}]}})


def player(items, experience):
    return nbt({'Inventory': [{'id': 'stone'}] * items, 'XpLevel': experience, 'Dimension': 0, 'Pos': [1.5, 64.0, -3.5]})


class Rcon(socketserver.ThreadingTCPServer):
    allow_reuse_address = daemon_threads = True

    class Handler(socketserver.StreamRequestHandler):
        def handle(self):
            while head := self.rfile.read(4):
                data = self.rfile.read(struct.unpack('<i', head)[0])
                number, kind, text = *struct.unpack('<ii', data[:8]), data[8:-2].decode()
                if kind == 3:
                    number, reply = (number, '') if text == 'secret' else (-1, '')
                else:
                    self.server.commands.append(text)
                    reply = 'There are 1/5 players online:\n' + self.server.online if text == 'list' else 'ok'
                    if self.server.on_command:
                        self.server.on_command(text)
                body = struct.pack('<ii', number, 0) + reply.encode() + b'\0\0'
                self.wfile.write(struct.pack('<i', len(body)) + body)


@unittest.skipIf(os.name == 'nt', '服务端工具只在 Linux 上使用')
class SavesTests(unittest.TestCase):
    def setUp(self):
        self.home = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.home, True)
        self.root = self.home / 'server'
        self.world, self.backups = self.root / 'world', self.root / 'backups'
        for folder in ('world/playerdata', 'world/region', 'logs', 'backups'):
            (self.root / folder).mkdir(parents=True)
        (self.home / 'bin').mkdir()
        for name, text in (('systemctl', SYSTEMCTL), ('sudo', '#!/bin/sh\nshift\nexec "$@"\n'), ('ss', '#!/bin/sh\ncat "$(dirname "$0")/../online" 2>/dev/null; true\n')):
            (self.home / 'bin' / name).write_text(text)
            (self.home / 'bin' / name).chmod(0o755)
        self.rcon = Rcon(('127.0.0.1', 0), Rcon.Handler)
        self.rcon.commands, self.rcon.online, self.rcon.on_command = [], '', None
        threading.Thread(target=self.rcon.serve_forever, daemon=True).start()
        self.addCleanup(self.rcon.server_close)
        self.addCleanup(self.rcon.shutdown)
        shutil.copy(SCRIPT, self.root / 'saves')
        (self.root / 'server.properties').write_text('level-name=world\nserver-port=34725\nrcon.port=%d\n' % self.rcon.server_address[1])
        (self.root / '.rcon.pw').write_text('secret\n')
        (self.root / 'usernamecache.json').write_text(json.dumps({ALICE: 'Alice', BOB: 'Bob'}))
        (self.root / 'logs/latest.log').write_text('old Done (1s)!')
        (self.home / 'up').touch()
        self.fill('old', '3.1.3', 5)

    def fill(self, text, version, items):
        (self.world / 'level.dat').write_bytes(level(version))
        (self.world / 'region/r.0.0.mca').write_bytes(text.encode() * 1000)
        (self.world / 'session.lock').write_bytes(b'x')
        for uuid in (ALICE, BOB):
            (self.world / 'playerdata' / (uuid + '.dat')).write_bytes(player(items, items * 2))

    def files(self):
        return {str(path.relative_to(self.world)): path.read_bytes() for path in self.world.rglob('*') if path.is_file() and path.name != 'session.lock'}

    def start(self, *arguments):
        return subprocess.Popen([sys.executable, self.root / 'saves', *arguments], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True,
                                env={**os.environ, 'PATH': '%s:%s' % (self.home / 'bin', os.environ['PATH'])})

    def saves(self, *arguments):
        process = self.start(*arguments)
        output = process.communicate(timeout=60)[0]
        self.assertNotIn('Traceback', output)
        return output

    def job(self, *arguments):
        self.saves('--job', *arguments)
        data = json.loads((self.backups / '.saves-job.json').read_text())
        return data['result'], data['message']

    def archive(self, prefix):
        found = sorted(self.backups.glob(prefix + '-*.tar.gz'))
        self.assertEqual(len(found), 1, found)
        return found[0]

    def content(self, path):
        with tarfile.open(path) as archive:
            return {item.name[6:]: archive.extractfile(item).read() for item in archive if item.isfile()}

    def clean(self):
        self.assertEqual([path.name for path in self.backups.iterdir() if path.name.startswith(('.saves-tmp', '.saves-swap'))], [])

    def made(self):
        """做一份旧备份，然后把世界改成新的。"""
        self.assertEqual(self.job('backup')[0], 'ok')
        old, key = self.files(), self.archive('manual').name
        self.fill('new', '3.1.4', 9)
        return key, old, self.files()

    def test_backup_is_complete_and_resumes_saving(self):
        self.assertEqual(self.job('backup')[0], 'ok')
        self.assertEqual(self.content(self.archive('manual')), self.files())
        self.assertEqual(self.rcon.commands, ['save-off', 'save-all', 'save-on'])
        output = self.saves('--list')
        self.assertIn('3.1.3', output)
        self.assertIn('手动', output)
        self.clean()

    def test_backup_works_without_console(self):
        (self.root / '.rcon.pw').write_text('wrong')
        self.assertEqual(self.job('backup')[0], 'ok')
        self.assertEqual(self.content(self.archive('manual')), self.files())
        self.assertIn('NOTE 控制台密码不对', (self.backups / 'backup.log').read_text())

    def test_backup_waits_for_writes_to_finish(self):
        (self.root / '.rcon.pw').write_text('wrong')
        region, stop = self.world / 'region/r.0.0.mca', time.monotonic() + 3

        def write():
            while time.monotonic() < stop:
                region.write_bytes(os.urandom(5000))
                time.sleep(0.05)

        writer = threading.Thread(target=write)
        writer.start()
        self.assertEqual(self.job('backup')[0], 'ok')
        writer.join()
        self.assertEqual(self.content(self.archive('manual')), self.files())

    def log(self):
        return (self.backups / 'backup.log').read_text()

    def old(self, name, days):
        path = self.backups / name
        path.parent.mkdir(exist_ok=True)
        path.write_bytes(b'x')
        os.utime(path, (time.time() - days * 86400,) * 2)
        return name

    def left(self):
        return {str(path.relative_to(self.backups)) for path in self.backups.rglob('*.tar.gz')}

    def test_auto_skips_when_nobody_played(self):
        self.saves('--auto')
        first = self.archive('world')
        self.saves('--auto')
        self.assertEqual(self.archive('world'), first)
        self.assertIn('] SKIP 没人玩过', self.log())
        with self.subTest('有人在线'):
            (self.home / 'online').write_text('0 0 a b\n')
            time.sleep(1)
            self.saves('--auto')
            self.assertEqual(len(self.left()), 2)
            (self.home / 'online').unlink()
        with self.subTest('玩过又下线了'):
            path = self.world / 'playerdata' / (ALICE + '.dat')
            os.utime(path, (time.time() + 5,) * 2)
            time.sleep(1)
            self.saves('--auto')
            self.assertEqual(len(self.left()), 3)
        with self.subTest('上一份坏了'):
            newest = max(self.backups.glob('world-*.tar.gz'), key=lambda item: item.stat().st_mtime)
            newest.write_bytes(newest.read_bytes()[:200])
            time.sleep(1)
            self.saves('--auto')
            self.assertEqual(len(self.left()), 4)
        with self.subTest('服务器没开'):
            (self.home / 'up').unlink()
            self.saves('--auto')
            self.assertEqual(len(self.left()), 4)
            self.assertIn('] SKIP 服务器没开', self.log())

    def test_auto_cleans_by_the_rules(self):
        recent = [self.old('world-recent-%02d.tar.gz' % number, 0.001 + number / 10000) for number in range(12)]  # 几分钟内，免得跨周
        weekly = [self.old('world-weekly-%d.tar.gz' % week, 7 * week) for week in (1, 2, 3)]
        same_week = [self.old('world-double-%d.tar.gz' % week, 7 * week + 0.0001) for week in (1, 2, 3)]
        ancient = self.old('world-ancient.tar.gz', 40)
        restores = [self.old('before-restore-%d.tar.gz' % number, number + 1) for number in range(7)]
        updates = [self.old('update-%d/pre.tar.gz' % number, number + 1) for number in range(7)]
        (self.backups / 'update-6/NewEarth.jar').write_bytes(b'x')
        manual = [self.old('manual-%d.tar.gz' % number, 100 + number) for number in range(20)]
        before = self.left()
        self.saves('--auto', '--keep')
        self.assertLess(before, self.left())
        marked = {line.split()[-2] for line in self.saves('--list').splitlines() if line.endswith('待清理')}
        doomed = {recent[11], *same_week, ancient, *restores[5:], *updates[5:]}
        self.assertEqual(marked, doomed)
        kept = self.left() - doomed
        self.saves('--auto')  # 没人玩过，不再备份，但照样清理
        self.assertEqual(self.left(), kept)
        self.assertLess({*recent[:11], *weekly, *restores[:5], *updates[:5], *manual}, kept)
        self.assertTrue((self.backups / 'update-6/NewEarth.jar').exists())
        self.assertIn('] PRUNE 清理旧备份 %d 份' % len(doomed), self.log())

    def test_failed_auto_cleans_nothing(self):
        for number in range(14):
            self.old('world-%02d.tar.gz' % number, 40 + number)
        before = self.left()
        (self.world / 'level.dat').unlink()
        script = 'import runpy, sys; sys.argv = ["saves"]; tool = runpy.run_path(%r); sys.exit(tool["auto"](pause=0))' % str(self.root / 'saves')
        process = subprocess.run([sys.executable, '-c', script], env={**os.environ, 'PATH': '%s:%s' % (self.home / 'bin', os.environ['PATH'])}, timeout=60)
        self.assertEqual(process.returncode, 1)
        self.assertEqual(self.left(), before)
        self.assertEqual((self.log().count('] RETRY '), self.log().count('] FAIL ')), (2, 1))

    def test_restore_world(self):
        key, old, new = self.made()
        result, message = self.job('world', key)
        self.assertEqual(result, 'ok', message)
        self.assertEqual(self.files(), old)
        self.assertEqual(self.content(self.archive('before-restore')), new)
        self.assertEqual((self.home / 'calls').read_text(), 'stop\nstart\n')
        self.clean()
        result, message = self.job('world', self.archive('before-restore').name)  # 后悔了再换回来
        self.assertEqual((result, self.files()), ('ok', new), message)

    def test_restore_keeps_stopped_server_stopped(self):
        key, old, _ = self.made()
        (self.home / 'up').unlink()
        self.assertEqual(self.job('world', key)[0], 'ok')
        self.assertEqual(self.files(), old)
        self.assertFalse((self.home / 'calls').exists())
        self.clean()

    def test_failed_start_puts_the_world_back(self):
        key, _, new = self.made()
        (self.home / 'broken').write_text('1')
        result, message = self.job('world', key)
        self.assertEqual(result, 'bad')
        self.assertIn('已经换回原来的存档，服务器已启动', message)
        self.assertEqual(self.files(), new)
        self.assertFalse((self.root / 'generated').exists())
        self.clean()

    def test_bad_archives_change_nothing(self):
        key, _, new = self.made()
        good = (self.backups / key).read_bytes()
        flipped = bytearray(good)
        flipped[-6] ^= 1  # 只有末尾的校验值不对
        with tarfile.open(self.backups / 'manual-empty.tar.gz', 'w:gz'):
            pass
        (self.backups / 'manual-cut.tar.gz').write_bytes(good[:len(good) // 2])
        (self.backups / 'manual-flip.tar.gz').write_bytes(flipped)
        for name in ('manual-empty.tar.gz', 'manual-cut.tar.gz', 'manual-flip.tar.gz', 'manual-gone.tar.gz'):
            result, message = self.job('world', name)
            self.assertEqual(result, 'bad', name)
            self.assertNotIn('Errno', message)
        self.assertEqual(self.files(), new)
        self.assertFalse((self.home / 'calls').exists())
        self.assertEqual(self.saves('--list').count('损坏'), 2)
        self.clean()

    def test_escaping_archive_is_refused(self):
        self.made()
        with tarfile.open(self.backups / 'manual-evil.tar.gz', 'w:gz') as archive:
            archive.add(self.world, 'world')
            item = tarfile.TarInfo('world/../../escaped')
            archive.addfile(item, io.BytesIO())
        new = self.files()
        self.assertEqual(self.job('world', 'manual-evil.tar.gz')[0], 'bad')
        self.assertFalse((self.root / 'escaped').exists() or (self.home / 'escaped').exists() or (self.backups / 'escaped').exists())
        self.assertEqual(self.files(), new)
        self.clean()

    def test_server_that_will_not_stop_is_left_alone(self):
        key, _, new = self.made()
        (self.home / 'stuck').touch()
        result, message = self.job('world', key)
        self.assertEqual((result, message), ('bad', '服务器还没有停下来'))
        self.assertEqual(self.files(), new)
        self.clean()

    def test_interrupted_restore_is_recovered(self):
        key, old, new = self.made()
        swap = self.backups / '.saves-swap'
        with self.subTest('断在换存档的一瞬间'):
            (swap / 'new').mkdir(parents=True)
            shutil.copytree(self.world, swap / 'new/world')
            self.world.rename(swap / 'old')
            (self.home / 'up').unlink()
            self.assertEqual(self.job('recover')[0], 'ok')
            self.assertEqual(self.files(), new)
            self.assertTrue((self.home / 'up').exists())
            self.clean()
        with self.subTest('断在启动服务器之前'):
            (swap / 'new').mkdir(parents=True)
            self.world.rename(swap / 'old')
            with tarfile.open(self.backups / key) as archive:
                archive.extractall(self.root, filter='data')
            (swap / 'state.json').write_text(json.dumps({'running': True, 'time': 1}))
            (self.home / 'up').unlink()
            self.assertEqual(self.job('recover')[0], 'ok')
            self.assertEqual(self.files(), old)
            self.clean()

    def test_restore_one_player(self):
        key, old, new = self.made()
        result, message = self.job('player', key, ALICE)
        self.assertEqual(result, 'ok', message)
        name = 'playerdata/%s.dat' % ALICE
        self.assertEqual(self.files(), {**new, name: old[name]})
        self.assertEqual(self.content(self.archive('before-restore')), new)
        self.assertFalse((self.home / 'calls').exists())
        self.clean()

    def test_player_must_be_offline(self):
        key, _, new = self.made()
        (self.home / 'online').write_text('0 0 a b\n')
        self.rcon.online = 'Bob, alice'
        self.assertIn('还在线', self.job('player', key, ALICE)[1])
        (self.root / '.rcon.pw').write_text('wrong')
        self.assertIn('查不到是谁', self.job('player', key, ALICE)[1])
        self.assertEqual(self.files(), new)
        (self.root / '.rcon.pw').write_text('secret')
        self.rcon.online = 'Bob'
        self.assertEqual(self.job('player', key, ALICE)[0], 'ok')

    def test_interface_opens_and_arrow_keys_never_start_a_backup(self):
        import pty
        import select
        key, _, _ = self.made()
        shutil.copy(self.backups / key, self.backups / 'world-20261201-000000.tar.gz')
        pid, terminal = pty.fork()
        if not pid:
            os.environ.update(TERM='xterm-256color', LC_ALL='en_US.UTF-8' if sys.platform == 'darwin' else 'C.UTF-8', PATH='%s:%s' % (self.home / 'bin', os.environ['PATH']))
            os.execv(sys.executable, [sys.executable, str(self.root / 'saves')])
        shown = b''

        def read(seconds):
            nonlocal shown
            until = time.monotonic() + seconds
            while time.monotonic() < until:
                if select.select([terminal], [], [], 0.1)[0]:
                    try:
                        shown += os.read(terminal, 65536)
                    except OSError:
                        return

        import fcntl
        import termios
        fcntl.ioctl(terminal, termios.TIOCSWINSZ, struct.pack('HHHH', 24, 80, 0, 0))
        read(2)
        for keys in (b'\x1b[B', b'\x1bOB', b'\x1b[A', b'\x1b[1;5B', b'\r', b'no\r', b'\x1b', b'q'):
            os.write(terminal, keys)
            read(0.5)
        self.assertEqual(os.waitpid(pid, 0)[1], 0)
        os.close(terminal)
        text = shown.decode('utf-8', 'replace')
        for word in ('存档管理', '运行中', 'Alice', '恢复整个存档'):
            self.assertIn(word, text)
        self.assertEqual(len(list(self.backups.glob('*.tar.gz'))), 2)
        self.assertFalse((self.home / 'calls').exists())

    def test_only_one_job_at_a_time(self):
        first = self.start('--job', 'backup')
        time.sleep(0.4)
        import fcntl
        with (self.backups / '.saves.lock').open('a') as lock, self.assertRaises(BlockingIOError):
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        first.communicate(timeout=30)
        with (self.backups / '.saves.lock').open('a') as lock:
            fcntl.flock(lock, fcntl.LOCK_EX)
            self.assertIn('正在进行', self.job('backup')[1])


if __name__ == '__main__':
    unittest.main()

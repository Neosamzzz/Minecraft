using System;
using System.Collections;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Net;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;
using System.Web.Script.Serialization;

namespace NewEarthUpdater
{
    /// <summary>消息可以直接给玩家看的错误。</summary>
    sealed class UpdateException : Exception
    {
        public UpdateException(string message, Exception cause = null) : base(message, cause) { }
    }

    interface IReport
    {
        void Stage(string text);
        void Progress(long done, long total);
    }

    /// <summary>清单里的一个文件。Path 相对实例目录，统一用 /。</summary>
    sealed class PackFile
    {
        public string Path, Key, Sha256;
        public long Size;
        public string[] Classes = new string[0], Ids = new string[0];
    }

    sealed class Note
    {
        public string Version;
        public string[] Lines;
    }

    sealed class Manifest
    {
        public string Version, Pack, UpdaterVersion;
        public List<Note> Notes = new List<Note>();
        public Dictionary<string, PackFile> Mods = Names.Map<PackFile>();
        public Dictionary<string, PackFile> Configs;
        public HashSet<string> Retired = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        public PackFile Updater;
    }

    /// <summary>更新器装过的文件。Files 为 null 表示还没有记录。</summary>
    sealed class State
    {
        public string Pack, Manifest, Skip;
        public Dictionary<string, string> Files;
    }

    /// <summary>一次替换。Writes 的键是目标路径，值是已校验的源文件及其哈希。</summary>
    sealed class Plan
    {
        public Manifest Manifest;
        public string Installed;
        public bool Newer, Skipped;
        public List<PackFile> Downloads = new List<PackFile>();
        public List<string> Removals = new List<string>();
        public List<string> Backups = new List<string>();
        public State Next;
        public bool Empty { get { return Downloads.Count == 0 && Removals.Count == 0; } }
        public long Bytes { get { return Downloads.Sum(file => file.Size); } }
    }

    static class Names
    {
        public const string PackId = "newearth";

        public static Dictionary<string, T> Map<T>() { return new Dictionary<string, T>(StringComparer.OrdinalIgnoreCase); }

        static readonly Regex Reserved = new Regex(@"^(CON|PRN|AUX|NUL|COM[1-9¹²³]|LPT[1-9¹²³])(?:\.|$)", RegexOptions.IgnoreCase);
        static readonly Regex PackJar = new Regex(@"(?:^|/)NewEarth-(\d+(?:\.\d+){1,3})\.jar$", RegexOptions.IgnoreCase);

        /// <summary>清单只能写 mods/ 和 config/ 里面，不能借路径跳到别处。</summary>
        public static string Check(string path, string root)
        {
            var parts = (path ?? "").Replace('\\', '/').Split('/');
            if (parts.Length < 2 || !parts[0].Equals(root, StringComparison.OrdinalIgnoreCase)) throw new UpdateException("清单路径不在 " + root + " 里：" + path);
            foreach (var part in parts)
                if (part.Length == 0 || part.EndsWith(".") || part.EndsWith(" ") || part.Any(c => c < 32 || "<>:\"|?*".IndexOf(c) >= 0) || Reserved.IsMatch(part))
                    throw new UpdateException("清单里的文件名无效：" + path);
            return root + "/" + string.Join("/", parts.Skip(1));
        }

        public static Version PackVersion(string path)
        {
            var match = PackJar.Match(path);
            return match.Success ? new Version(match.Groups[1].Value) : null;
        }

        public static Version Newest(IEnumerable<string> paths)
        {
            return paths.Select(PackVersion).Where(version => version != null).OrderByDescending(version => version).FirstOrDefault();
        }

        public static Version Parse(string text)
        {
            Version version;
            return Version.TryParse(text ?? "", out version) ? version : null;
        }
    }

    /// <summary>对一个游戏实例做检查、更新、修复和退回。同一时间只有一个更新器能操作同一实例。</summary>
    sealed class Engine : IDisposable
    {
        public const string DefaultUrl = "https://java-studyweb.oss-cn-beijing.aliyuncs.com/newearth";
        public const string ExeName = "NewEarthUpdater.exe";
        static readonly string[] ConfigTypes = { ".cfg", ".conf", ".json", ".toml", ".txt" };

        public readonly string Instance, StateDir;
        readonly string baseUrl, cache, pending, undo, replaced, stateFile;
        readonly IReport report;
        readonly FileStream gate;

        /// <summary>正在替换文件，此时关窗口要等一下。</summary>
        public volatile bool Applying;

        public Engine(string instance, string url, IReport report)
        {
            Instance = Path.GetFullPath(instance).TrimEnd(Path.DirectorySeparatorChar);
            baseUrl = url.TrimEnd('/');
            this.report = report;
            StateDir = Path.Combine(Instance, ".updater");
            cache = Path.Combine(StateDir, "cache");
            pending = Path.Combine(StateDir, "pending");
            undo = Path.Combine(StateDir, "undo");
            replaced = Path.Combine(StateDir, "replaced");
            stateFile = Path.Combine(StateDir, "state.json");
            RequireRealDirectory(StateDir);
            Directory.CreateDirectory(StateDir);
            var lockFile = Path.Combine(StateDir, "update.lock");
            if (IsLink(lockFile)) throw new UpdateException("更新锁指向了别的位置：" + lockFile);
            try { gate = new FileStream(lockFile, FileMode.OpenOrCreate, FileAccess.ReadWrite, FileShare.None); }
            catch (IOException error) { throw new UpdateException("另一个更新器正在处理这个游戏目录，等它结束再试。", error); }
        }

        public void Dispose() { gate.Dispose(); }

        // ---- 日志 ----

        public void Log(string message)
        {
            try
            {
                var file = Path.Combine(StateDir, "update.log");
                if (IsLink(file)) return;
                if (File.Exists(file) && new FileInfo(file).Length > 1 << 20)
                {
                    File.Delete(file + ".1");
                    File.Move(file, file + ".1");
                }
                File.AppendAllText(file, "[" + DateTime.Now.ToString("yyyy-MM-dd HH:mm:ss") + "] " + message + Environment.NewLine, new UTF8Encoding(true));
            }
            catch (IOException) { }
            catch (UnauthorizedAccessException) { }
        }

        // ---- 文件 ----

        string Full(string path) { return Path.Combine(Instance, path.Replace('/', Path.DirectorySeparatorChar)); }

        static string Under(string root, string path) { return Path.Combine(root, path.Replace('/', Path.DirectorySeparatorChar)); }

        // 系统结构里的时间按 4 字节对齐，不写 Pack 会读错后面的 Tag。
        [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode, Pack = 4)]
        struct FindData
        {
            public uint Attributes;
            public long Created, Accessed, Written;
            public uint SizeHigh, SizeLow, Tag, Reserved;
            [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 260)] public string Name;
            [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 14)] public string Short;
        }

        [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
        static extern IntPtr FindFirstFileW(string path, out FindData data);

        [DllImport("kernel32.dll")]
        static extern bool FindClose(IntPtr handle);

        /// <summary>OneDrive 同步的文件也带 ReparsePoint，只有符号链接和目录联接才算链接。</summary>
        static bool IsLink(string path)
        {
            try { if ((File.GetAttributes(path) & FileAttributes.ReparsePoint) == 0) return false; }
            catch (FileNotFoundException) { return false; }
            catch (DirectoryNotFoundException) { return false; }
            if (Environment.OSVersion.Platform != PlatformID.Win32NT) return true;
            FindData data;
            var handle = FindFirstFileW(path, out data);
            if (handle == new IntPtr(-1)) return true;
            FindClose(handle);
            return data.Tag == 0xA000000C || data.Tag == 0xA0000003;
        }

        static void RequireRealDirectory(string path)
        {
            if (Directory.Exists(path) && IsLink(path)) throw new UpdateException("这个目录是链接，更新器不会写进去：" + path);
        }

        /// <summary>写入位置本身和它的上级目录都不能是链接。</summary>
        void RequireRealTarget(string path)
        {
            for (var part = path; part.Length > 0; part = part.Contains("/") ? part.Substring(0, part.LastIndexOf('/')) : "")
                if (IsLink(Full(part))) throw new UpdateException("整合包文件的位置是链接，没有改动任何文件：" + part);
            if (Directory.Exists(Full(path))) throw new UpdateException("整合包文件的位置是文件夹，没有改动任何文件：" + path);
        }

        static bool IsCorrupt(Exception error)
        {
            for (; error != null; error = error.InnerException) if (error is InvalidDataException) return true;
            return false;
        }

        /// <summary>杀毒软件或同步工具会短暂占用文件，稍等再试，最多约 10 秒。</summary>
        static T Patiently<T>(Func<T> action)
        {
            for (var attempt = 1; ; attempt++)
            {
                try { return action(); }
                catch (Exception error)
                {
                    if (attempt >= 20 || error is FileNotFoundException || error is DirectoryNotFoundException || IsCorrupt(error) || !(error is IOException || error is UnauthorizedAccessException)) throw;
                }
                Thread.Sleep(500);
            }
        }

        static void Patiently(Action action) { Patiently(() => { action(); return true; }); }

        public static string Hash(string path)
        {
            using (var sha = SHA256.Create())
            using (var stream = new FileStream(path, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete, 1 << 18))
                return BitConverter.ToString(sha.ComputeHash(stream)).Replace("-", "").ToLowerInvariant();
        }

        static void Delete(string path)
        {
            if (!File.Exists(path)) return;
            Patiently(() => { File.SetAttributes(path, FileAttributes.Normal); File.Delete(path); });
        }

        static void Move(string source, string target)
        {
            Directory.CreateDirectory(Path.GetDirectoryName(target));
            Patiently(() => File.Move(source, target));
        }

        static void Copy(string source, string target)
        {
            Directory.CreateDirectory(Path.GetDirectoryName(target));
            Delete(target);
            Patiently(() => File.Copy(source, target, true));
            File.SetAttributes(target, FileAttributes.Normal);
        }

        /// <summary>先写临时文件再换上，断电不会留下半份内容。</summary>
        static void Write(string path, string text)
        {
            var draft = path + ".tmp";
            File.WriteAllText(draft, text, new UTF8Encoding(false));
            if (File.Exists(path)) Patiently(() => File.Replace(draft, path, null));
            else Move(draft, path);
        }

        /// <summary>列出目录下所有文件。链接只列出，不进去。</summary>
        static IEnumerable<string> Tree(string root)
        {
            if (!Directory.Exists(root)) yield break;
            foreach (var path in Directory.GetFileSystemEntries(root))
            {
                if (Directory.Exists(path) && !IsLink(path)) foreach (var inner in Tree(path)) yield return inner;
                else yield return path;
            }
        }

        void Clear(string path)
        {
            if (!Directory.Exists(path)) return;
            RequireRealDirectory(path);
            foreach (var file in Tree(path))
            {
                if (IsLink(file)) throw new UpdateException("更新目录里有链接：" + file);
                File.SetAttributes(file, FileAttributes.Normal);
            }
            Patiently(() => Directory.Delete(path, true));
        }

        void TryClear(string path)
        {
            try { Clear(path); }
            catch (Exception error) { Log("暂存目录留到下次清理：" + error.Message); }
        }

        // ---- 记录 ----

        static JavaScriptSerializer Json() { return new JavaScriptSerializer { MaxJsonLength = int.MaxValue }; }

        static string Text(IDictionary<string, object> data, string key)
        {
            object value;
            return data.TryGetValue(key, out value) && value != null ? Convert.ToString(value, System.Globalization.CultureInfo.InvariantCulture) : null;
        }

        static State ReadState(string path)
        {
            try
            {
                var data = Json().Deserialize<Dictionary<string, object>>(File.ReadAllText(path, Encoding.UTF8));
                var state = new State { Pack = Text(data, "pack"), Manifest = Text(data, "manifest"), Skip = Text(data, "skip") };
                var files = data.ContainsKey("files") ? data["files"] as Dictionary<string, object> : null;
                if (files != null)
                {
                    state.Files = Names.Map<string>();
                    foreach (var item in files) state.Files[item.Key] = Convert.ToString(item.Value);
                }
                return state;
            }
            catch (Exception error)
            {
                if (error is IOException && !(error is FileNotFoundException)) throw;
                return null;
            }
        }

        static void WriteState(string path, State state)
        {
            Write(path, Json().Serialize(new Dictionary<string, object> {
                { "pack", state.Pack }, { "manifest", state.Manifest }, { "skip", state.Skip },
                { "files", state.Files == null ? null : state.Files.ToDictionary(item => item.Key, item => (object)item.Value) } }));
        }

        public State LoadState()
        {
            var state = File.Exists(stateFile) ? ReadState(stateFile) : null;
            if (state != null) return state;
            // 接手旧版 PowerShell 更新器的安装记录。
            state = new State();
            var old = Path.Combine(StateDir, "installed.txt");
            if (!File.Exists(old)) return state;
            state.Files = Names.Map<string>();
            foreach (var line in File.ReadAllLines(old, Encoding.UTF8))
            {
                var parts = line.Split(new[] { '\t' }, 2);
                if (parts.Length == 2 && Regex.IsMatch(parts[0], "^[0-9a-f]{64}$")) state.Files["mods/" + parts[1].Replace('\\', '/')] = parts[0];
            }
            return state;
        }

        // ---- 恢复 ----

        /// <summary>上次中途断电或被关掉时，先回到完整状态。</summary>
        public void Recover()
        {
            foreach (var directory in new[] { Full("mods"), cache, pending, undo, replaced }) RequireRealDirectory(directory);
            RecoverOld();
            if (File.Exists(Path.Combine(pending, "journal.txt")))
            {
                Rollback();
                Log("已恢复上次中断前的文件。");
            }
            else if (File.Exists(Path.Combine(pending, "done.txt"))) Commit();
            TryClear(pending);
        }

        /// <summary>旧版更新器中断后留下的内容。</summary>
        void RecoverOld()
        {
            var mods = Full("mods");
            var previous = Path.Combine(StateDir, "mods-previous");
            var journal = Path.Combine(StateDir, "apply.txt");
            var rollback = Path.Combine(StateDir, "rollback");
            if (Directory.Exists(previous) && !Directory.Exists(mods)) Patiently(() => Directory.Move(previous, mods));
            if (File.Exists(journal))
            {
                foreach (var line in File.ReadAllLines(journal, Encoding.UTF8)) if (line.Length > 0) Delete(Full(Names.Check("mods/" + line, "mods")));
                foreach (var file in Tree(rollback).ToList())
                {
                    var target = Path.Combine(mods, file.Substring(rollback.Length + 1));
                    Delete(target);
                    Move(file, target);
                }
                Delete(journal);
                Log("已恢复旧版更新器中断前的模组。");
            }
            foreach (var name in new[] { "mods-next", "mods-previous", "rollback" }) TryClear(Path.Combine(StateDir, name));
        }

        // journal.txt 每行一个动作：A 是新增的文件，O 是换下的文件，旧内容在 files/ 里。
        static IEnumerable<KeyValuePair<char, string>> ReadJournal(string path)
        {
            foreach (var line in File.ReadAllLines(path, Encoding.UTF8))
            {
                if (line.Length < 3) continue;
                var target = line.Substring(2);
                yield return new KeyValuePair<char, string>(line[0], Names.Check(target, target.Split('/')[0].Equals("config", StringComparison.OrdinalIgnoreCase) ? "config" : "mods"));
            }
        }

        void Rollback()
        {
            var journal = Path.Combine(pending, "journal.txt");
            foreach (var item in ReadJournal(journal))
            {
                var saved = Under(Path.Combine(pending, "files"), item.Value);
                if (item.Key == 'A') Delete(Full(item.Value));
                else if (File.Exists(saved))
                {
                    Delete(Full(item.Value));
                    Move(saved, Full(item.Value));
                }
            }
            Delete(journal);
        }

        /// <summary>文件已经全部换好。写入记录，并把换下的文件留作“上一版”。</summary>
        void Commit()
        {
            WriteState(stateFile, ReadState(Path.Combine(pending, "next.json")) ?? new State());
            try
            {
                Clear(undo);
                Patiently(() => Directory.Move(pending, undo));
            }
            catch (Exception error) { Log("上一版的文件留到下次整理：" + error.Message); }
        }

        void Apply(Dictionary<string, KeyValuePair<string, string>> writes, List<string> removals, List<string> backups, State next)
        {
            Applying = true;
            try
            {
                Clear(pending);
                Directory.CreateDirectory(Path.Combine(pending, "files"));
                var old = writes.Keys.Concat(removals).Where(path => File.Exists(Full(path))).ToList();
                foreach (var path in old)
                {
                    try { Patiently(() => { using (new FileStream(Full(path), FileMode.Open, FileAccess.Read, FileShare.None)) { } }); }
                    catch (IOException error) { throw new UpdateException(Path.GetFileName(path) + " 正被占用。关掉游戏后再试一次。", error); }
                }
                foreach (var path in backups) Copy(Full(path), Under(replaced, path));
                WriteState(Path.Combine(pending, "previous.json"), LoadState());
                WriteState(Path.Combine(pending, "next.json"), next);
                Write(Path.Combine(pending, "journal.txt"), string.Join("\n",
                    writes.Keys.Where(path => !File.Exists(Full(path))).Select(path => "A " + path).Concat(old.Select(path => "O " + path))) + "\n");
                try
                {
                    foreach (var path in old) Move(Full(path), Under(Path.Combine(pending, "files"), path));
                    foreach (var item in writes)
                    {
                        Copy(item.Value.Key, Full(item.Key));
                        if (Patiently(() => Hash(Full(item.Key))) != item.Value.Value) throw new UpdateException("写入后校验不对：" + item.Key);
                    }
                    Move(Path.Combine(pending, "journal.txt"), Path.Combine(pending, "done.txt"));
                }
                catch
                {
                    Rollback();
                    throw;
                }
                Commit();
            }
            catch (Exception error)
            {
                if (File.Exists(Path.Combine(pending, "journal.txt")))
                    throw new UpdateException("文件没能恢复原状。关掉游戏和占用 mods 的程序，再打开更新器会接着恢复。", error);
                throw;
            }
            finally { Applying = false; }
            foreach (var path in backups) Log("已备份：" + path + " → .updater/replaced/");
        }

        // ---- 下载 ----

        /// <summary>目标已有部分内容时从断点继续。偶数次尝试绕过系统代理直连。</summary>
        void Receive(string url, string target, int attempt, int seconds, long limit, Action<long> progress)
        {
            var offset = File.Exists(target) ? new FileInfo(target).Length : 0;
            var request = (HttpWebRequest)WebRequest.Create(url);
            request.Timeout = request.ReadWriteTimeout = seconds * 1000;
            request.UserAgent = "NewEarthUpdater/" + Program.Version;
            if (attempt % 2 == 0) request.Proxy = null;
            if (offset > 0) request.AddRange(offset);
            using (var response = (HttpWebResponse)request.GetResponse())
            {
                var resumed = response.StatusCode == HttpStatusCode.PartialContent;
                var done = resumed ? offset : 0;
                using (var source = response.GetResponseStream())
                using (var output = new FileStream(target, resumed ? FileMode.Append : FileMode.Create, FileAccess.Write))
                {
                    var block = new byte[1 << 16];
                    int count;
                    while ((count = source.Read(block, 0, block.Length)) > 0)
                    {
                        done += count;
                        if (done > limit) throw new IOException("收到的内容比清单里的大");
                        output.Write(block, 0, count);
                        progress(done);
                    }
                }
            }
        }

        static string Reason(Exception error)
        {
            var web = error as WebException;
            var response = web == null ? null : web.Response as HttpWebResponse;
            return response != null ? "服务器返回 " + (int)response.StatusCode : error.GetBaseException().Message;
        }

        /// <summary>下载到以哈希命名的缓存。校验通过才去掉 .part，失败时保留已下载的部分。</summary>
        string Download(PackFile file, Action<long> progress)
        {
            Directory.CreateDirectory(cache);
            var ready = Path.Combine(cache, file.Sha256);
            var part = ready + ".part";
            if (File.Exists(ready))
            {
                if (Hash(ready) == file.Sha256) { progress(file.Size); return ready; }
                Delete(ready);
            }
            var url = baseUrl + "/" + string.Join("/", file.Key.Split('/').Select(Uri.EscapeDataString));
            for (var attempt = 1; ; attempt++)
            {
                try
                {
                    if (File.Exists(part) && new FileInfo(part).Length >= file.Size) Delete(part);
                    Receive(url, part, attempt, 30, file.Size, progress);
                    var length = new FileInfo(part).Length;
                    if (length < file.Size) throw new IOException("连接中断，已收到 " + length + " / " + file.Size + " 字节");
                    if (Patiently(() => Hash(part)) != file.Sha256)
                    {
                        Delete(part);
                        throw new IOException("校验不对");
                    }
                    Move(part, ready);
                    return ready;
                }
                catch (Exception error)
                {
                    if (!(error is WebException || error is IOException || error is UnauthorizedAccessException)) throw;
                    if (attempt >= 6) throw new UpdateException("下载没有完成，已下好的部分会保留。检查网络后再试一次。（" + Path.GetFileName(file.Path) + "：" + Reason(error) + "）", error);
                    Log("下载中断，重试 " + attempt + "/6：" + file.Path + "：" + Reason(error));
                }
                Thread.Sleep(Math.Min(8, 1 << (attempt - 1)) * 1000);
            }
        }

        public Manifest FetchManifest()
        {
            var draft = Path.Combine(StateDir, "manifest.tmp");
            for (var attempt = 1; ; attempt++)
            {
                try
                {
                    Delete(draft);
                    Receive(baseUrl + "/manifest.json", draft, attempt, 15, 16 << 20, done => { });
                    return ReadManifest(File.ReadAllText(draft, Encoding.UTF8));
                }
                catch (Exception error)
                {
                    if (error is UpdateException) throw;
                    if (attempt >= 4) throw new UpdateException("连不上更新服务器。检查网络后再试一次。（" + Reason(error) + "）", error);
                    Log("读取清单失败，重试 " + attempt + "/4：" + Reason(error));
                }
                finally { File.Delete(draft); }
                Thread.Sleep(attempt * 1000);
            }
        }

        static PackFile ReadFile(IDictionary<string, object> item, string root)
        {
            var file = new PackFile { Path = Names.Check(Text(item, "path"), root), Key = Text(item, "key"), Sha256 = (Text(item, "sha256") ?? "").ToLowerInvariant() };
            long.TryParse(Text(item, "size"), out file.Size);
            var oldKey = root == "mods" && file.Key == "files/" + file.Path;
            if (!Regex.IsMatch(file.Sha256, "^[0-9a-f]{64}$") || file.Size <= 0 || (file.Key != "files/sha256/" + file.Sha256 && !oldKey))
                throw new UpdateException("清单里的文件条目无效：" + file.Path);
            object classes;
            if (item.TryGetValue("classes", out classes) && classes is IEnumerable && !(classes is string)) file.Classes = ((IEnumerable)classes).OfType<string>().ToArray();
            object mods;
            if (item.TryGetValue("mods", out mods) && mods is IDictionary<string, object>) file.Ids = ((IDictionary<string, object>)mods).Keys.ToArray();
            return file;
        }

        static IEnumerable<T> Items<T>(IDictionary<string, object> data, string key)
        {
            object value;
            return data.TryGetValue(key, out value) && value is ArrayList ? ((ArrayList)value).OfType<T>()
                : value is object[] ? ((object[])value).OfType<T>() : Enumerable.Empty<T>();
        }

        static Manifest ReadManifest(string text)
        {
            var data = Json().Deserialize<Dictionary<string, object>>(text);
            if (data == null || !data.ContainsKey("files") || data["files"] is string || !(data["files"] is IEnumerable)) throw new InvalidDataException("清单缺少文件列表");
            var manifest = new Manifest { Version = Text(data, "version"), Pack = Text(data, "pack") };
            foreach (var item in Items<Dictionary<string, object>>(data, "files"))
            {
                // 很旧的清单里还有配置和地形，只取模组。
                if (!(Text(item, "path") ?? "").EndsWith(".jar", StringComparison.OrdinalIgnoreCase)) continue;
                var file = ReadFile(item, "mods");
                if (manifest.Mods.ContainsKey(file.Path)) throw new UpdateException("清单里有重复的文件：" + file.Path);
                manifest.Mods[file.Path] = file;
            }
            if (manifest.Mods.Count == 0) throw new UpdateException("清单里没有模组，先不更新。");
            manifest.Retired.UnionWith(Items<string>(data, "retired"));
            if (data.ContainsKey("configs"))
            {
                manifest.Configs = Names.Map<PackFile>();
                foreach (var item in Items<Dictionary<string, object>>(data, "configs"))
                {
                    var file = ReadFile(item, "config");
                    if (!ConfigTypes.Contains(Path.GetExtension(file.Path).ToLowerInvariant())) throw new UpdateException("清单里的配置类型不对：" + file.Path);
                    manifest.Configs[file.Path] = file;
                }
            }
            foreach (var item in Items<Dictionary<string, object>>(data, "notes"))
                manifest.Notes.Add(new Note { Version = Text(item, "version") ?? "", Lines = Items<string>(item, "lines").ToArray() });
            object updater;
            var entry = data.TryGetValue("updater", out updater) ? updater as Dictionary<string, object> : null;
            if (entry != null)
            {
                var file = new PackFile { Path = ExeName, Key = Text(entry, "key"), Sha256 = Text(entry, "sha256") ?? "" };
                long.TryParse(Text(entry, "size"), out file.Size);
                if (Regex.IsMatch(file.Sha256, "^[0-9a-f]{64}$") && file.Key == "files/sha256/" + file.Sha256 && file.Size > 0 && Names.Parse(Text(entry, "version")) != null)
                {
                    manifest.Updater = file;
                    manifest.UpdaterVersion = Text(entry, "version");
                }
            }
            if (manifest.Pack == null)
            {
                var newest = Names.Newest(manifest.Mods.Keys);
                manifest.Pack = newest == null ? null : newest.ToString();
            }
            return manifest;
        }

        // ---- 比对 ----

        /// <summary>清单外的 JAR。读不了的跳过，留在原处。</summary>
        Dictionary<string, ModJar> Extras(Manifest manifest, Dictionary<string, string> local)
        {
            var found = Names.Map<ModJar>();
            foreach (var item in local)
            {
                if (!item.Key.EndsWith(".jar", StringComparison.OrdinalIgnoreCase) || manifest.Mods.ContainsKey(item.Key) || IsLink(item.Value)) continue;
                try { found[item.Key] = Patiently(() => ModJar.Read(item.Value)); }
                catch (Exception error)
                {
                    if (IsCorrupt(error)) found[item.Key] = new ModJar();
                    else if (error is IOException || error is UnauthorizedAccessException) Log("跳过无法读取的模组：" + item.Key + "：" + error.Message);
                    else throw;
                }
            }
            return found;
        }

        /// <summary>已装的 NewEarth 版本。文件改过名时看里面写的版本号。</summary>
        static string Installed(IEnumerable<string> local, Dictionary<string, ModJar> extras)
        {
            var named = local.Where(path => path.EndsWith(".jar", StringComparison.OrdinalIgnoreCase)).Select(Names.PackVersion);
            var renamed = extras.Where(item => Names.PackVersion(item.Key) == null && item.Value.Mods.ContainsKey(Names.PackId)).Select(item => Names.Parse(item.Value.Mods[Names.PackId]));
            var version = named.Concat(renamed).Where(item => item != null).OrderByDescending(item => item).FirstOrDefault();
            return version == null ? null : version.ToString();
        }

        public Plan Compare(Manifest manifest, bool repair)
        {
            var state = LoadState();
            var known = state.Files;
            var root = Full("mods");
            var local = Names.Map<string>();
            foreach (var path in Tree(root)) local["mods/" + path.Substring(root.Length + 1).Replace(Path.DirectorySeparatorChar, '/')] = path;
            var extras = Extras(manifest, local);

            var plan = new Plan { Manifest = manifest, Installed = Installed(local.Keys, extras), Skipped = !repair && state.Skip != null && state.Skip == manifest.Version };
            plan.Next = new State { Pack = manifest.Pack, Manifest = manifest.Version, Files = Names.Map<string>() };

            // 手动装了比线上更新的 NewEarth 时不往回换。
            Version mine = Names.Parse(plan.Installed), online = Names.Parse(manifest.Pack);
            if (!repair && mine != null && online != null && mine > online && !manifest.Mods.Keys.Any(path => Names.PackVersion(path) != null && local.ContainsKey(path)))
            {
                plan.Newer = true;
                return plan;
            }

            foreach (var file in manifest.Mods.Values)
            {
                RequireRealTarget(file.Path);
                plan.Next.Files[file.Path] = file.Sha256;
                if (local.ContainsKey(file.Path))
                {
                    var current = Patiently(() => Hash(local[file.Path]));
                    if (current == file.Sha256) continue;
                    if (known != null && !Same(known, file.Path, current)) plan.Backups.Add(file.Path);
                }
                plan.Downloads.Add(file);
            }

            // 同一个模组只留线上那一个：模组号相同、带有它的入口类，或者就是同一个文件。
            var ids = new HashSet<string>(manifest.Mods.Values.SelectMany(file => file.Ids), StringComparer.OrdinalIgnoreCase);
            var classes = new HashSet<string>(manifest.Mods.Values.SelectMany(file => file.Classes));
            var bySize = manifest.Mods.Values.ToLookup(file => file.Size, file => file.Sha256);
            foreach (var item in extras)
            {
                var same = bySize[new FileInfo(local[item.Key]).Length].ToList();
                if (item.Value.Mods.Keys.Any(ids.Contains) || classes.Overlaps(item.Value.Entries) || (same.Count > 0 && same.Contains(Patiently(() => Hash(local[item.Key]))))) Retire(plan, item.Key, true);
            }

            // 整合包不再包含的模组。有安装记录时只删更新器自己装的，玩家自己放的同名模组不动。没有记录时按模组号找，先备份。
            foreach (var item in extras)
            {
                if (plan.Removals.Contains(item.Key, StringComparer.OrdinalIgnoreCase)) continue;
                if (known == null) { if (item.Value.Mods.Keys.Any(manifest.Retired.Contains)) Retire(plan, item.Key, true); }
                else if (known.ContainsKey(item.Key) && Same(known, item.Key, Patiently(() => Hash(local[item.Key])))) Retire(plan, item.Key, false);
            }

            if (manifest.Configs != null) CompareConfigs(plan, known, repair);
            else if (known != null) foreach (var item in known) if (item.Key.StartsWith("config/")) plan.Next.Files[item.Key] = item.Value;
            return plan;
        }

        static bool Same(Dictionary<string, string> known, string path, string sha256)
        {
            string value;
            return known.TryGetValue(path, out value) && value == sha256;
        }

        static void Retire(Plan plan, string path, bool backup)
        {
            plan.Removals.Add(path);
            if (backup) plan.Backups.Add(path);
        }

        /// <summary>游戏启动时会重写配置文件，所以只在整合包的配置有新版本时写入，平时不管玩家本地的改动。</summary>
        void CompareConfigs(Plan plan, Dictionary<string, string> known, bool repair)
        {
            foreach (var file in plan.Manifest.Configs.Values)
            {
                RequireRealTarget(file.Path);
                plan.Next.Files[file.Path] = file.Sha256;
                var exists = File.Exists(Full(file.Path));
                if (exists)
                {
                    if (!repair && known != null && Same(known, file.Path, file.Sha256)) continue;
                    if (Patiently(() => Hash(Full(file.Path))) == file.Sha256) continue;
                    plan.Backups.Add(file.Path);
                }
                plan.Downloads.Add(file);
            }
            if (known == null) return;
            foreach (var path in known.Keys.Where(path => path.StartsWith("config/") && !plan.Manifest.Configs.ContainsKey(path)))
            {
                var clean = Names.Check(path, "config");
                RequireRealTarget(clean);
                if (File.Exists(Full(clean))) Retire(plan, clean, true);
            }
        }

        // ---- 动作 ----

        public void Update(Plan plan)
        {
            if (plan.Newer) return;
            if (!plan.Empty)
            {
                Log((plan.Installed == null ? "安装 NewEarth " : "NewEarth " + plan.Installed + " → ") + plan.Manifest.Pack + "（" + plan.Manifest.Version + "）：下载 " + plan.Downloads.Count + " 个，移走 " + plan.Removals.Count + " 个");
                var drive = FreeSpace();
                if (drive >= 0 && drive < plan.Bytes * 2 + (50 << 20)) throw new UpdateException("磁盘空间不够，还需要约 " + (plan.Bytes * 2 / (1 << 20) + 50) + " MB。清理后再试一次。");
                var wanted = new HashSet<string>(plan.Downloads.Select(file => file.Sha256));
                foreach (var file in Tree(cache).ToList()) if (!wanted.Contains(Path.GetFileNameWithoutExtension(file))) Delete(file);
                var writes = Names.Map<KeyValuePair<string, string>>();
                long finished = 0;
                for (var index = 0; index < plan.Downloads.Count; index++)
                {
                    var file = plan.Downloads[index];
                    report.Stage("正在下载 " + (index + 1) + " / " + plan.Downloads.Count + "：" + Path.GetFileName(file.Path));
                    var before = finished;
                    writes[file.Path] = new KeyValuePair<string, string>(Download(file, done => report.Progress(before + done, plan.Bytes)), file.Sha256);
                    finished += file.Size;
                    report.Progress(finished, plan.Bytes);
                }
                report.Stage("正在替换文件");
                Apply(writes, plan.Removals, plan.Backups, plan.Next);
                Log("更新完成：" + plan.Manifest.Pack);
            }
            else WriteState(stateFile, plan.Next);
            TryClear(cache);
        }

        long FreeSpace()
        {
            try { return new DriveInfo(Path.GetPathRoot(Instance)).AvailableFreeSpace; }
            catch (Exception) { return -1; }
        }

        /// <summary>可以退回的版本号。没有上一版时为 null，版本号未变时为空字符串。</summary>
        public string UndoVersion()
        {
            var done = Path.Combine(undo, "done.txt");
            if (!File.Exists(done)) return null;
            var version = Names.Newest(ReadJournal(done).Where(item => item.Key == 'O').Select(item => item.Value));
            return version == null ? "" : version.ToString();
        }

        /// <summary>换回上一次更新前的文件。这个版本不再自动更新，直到有更新的版本或玩家手动更新。</summary>
        public void Undo()
        {
            var done = Path.Combine(undo, "done.txt");
            if (!File.Exists(done)) throw new UpdateException("没有可以退回的上一版。");
            var state = LoadState();
            var writes = Names.Map<KeyValuePair<string, string>>();
            var removals = new List<string>();
            var backups = new List<string>();
            foreach (var item in ReadJournal(done))
            {
                RequireRealTarget(item.Value);
                var exists = File.Exists(Full(item.Value));
                if (item.Key == 'O')
                {
                    var saved = Under(Path.Combine(undo, "files"), item.Value);
                    if (!File.Exists(saved)) throw new UpdateException("上一版的文件不完整，不能退回。");
                    writes[item.Value] = new KeyValuePair<string, string>(saved, Hash(saved));
                }
                else if (exists) removals.Add(item.Value);
                if (exists && state.Files != null && !Same(state.Files, item.Value, Patiently(() => Hash(Full(item.Value))))) backups.Add(item.Value);
            }
            var next = ReadState(Path.Combine(undo, "previous.json")) ?? new State();
            next.Skip = state.Manifest;
            report.Stage("正在换回上一版");
            Apply(writes, removals, backups, next);
            Log("已退回上一版，" + state.Manifest + " 不再自动安装");
        }

        // ---- 更新器自身 ----

        public string InstalledExe { get { return Path.Combine(StateDir, ExeName); } }

        /// <summary>有新版更新器时下载并返回文件路径。</summary>
        public string FetchUpdater(Manifest manifest)
        {
            if (manifest.Updater == null || !(Names.Parse(manifest.UpdaterVersion) > new Version(Program.Version))) return null;
            report.Stage("正在更新更新器");
            var ready = Download(manifest.Updater, done => report.Progress(done, manifest.Updater.Size));
            Log("更新器 " + Program.Version + " → " + manifest.UpdaterVersion);
            return ready;
        }

        /// <summary>在实例里留一份更新器供 PCL 调用，并接手旧的 update.ps1。</summary>
        public void InstallSelf(string running)
        {
            try
            {
                var target = InstalledExe;
                if (!Path.GetFullPath(running).Equals(target, StringComparison.OrdinalIgnoreCase) &&
                    (!File.Exists(target) || !(Names.Parse(FileVersion(target)) >= new Version(Program.Version)))) Copy(running, target);
                var script = Path.Combine(StateDir, "update.ps1");
                if (!File.Exists(script) || IsLink(script) || File.ReadAllText(script).Contains(ExeName)) return;
                Copy(script, script + ".old");
                File.WriteAllText(script, OldScript, new UTF8Encoding(true));
                Log("PCL 里原来的更新命令改为调用新更新器，旧脚本在 update.ps1.old");
            }
            catch (Exception error)
            {
                if (!(error is IOException || error is UnauthorizedAccessException)) throw;
                Log("更新器没能放进游戏目录：" + error.Message);
            }
        }

        static string FileVersion(string path)
        {
            var version = System.Diagnostics.FileVersionInfo.GetVersionInfo(path).FileVersion;
            return string.IsNullOrEmpty(version) ? null : version;
        }

        const string OldScript =
            "# 已由 " + ExeName + " 接手。PCL 里的启动命令不用改。\r\n" +
            "$exe = [IO.Path]::Combine($PSScriptRoot, '" + ExeName + "')\r\n" +
            "if (-not [IO.File]::Exists($exe)) { exit 0 }\r\n" +
            "$info = New-Object Diagnostics.ProcessStartInfo $exe, '--auto'\r\n" +
            "$info.UseShellExecute = $false\r\n" +
            "$process = [Diagnostics.Process]::Start($info)\r\n" +
            "$process.WaitForExit()\r\n" +
            "exit $process.ExitCode\r\n";
    }
}

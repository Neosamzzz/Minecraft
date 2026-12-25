using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Net;
using System.Reflection;
using System.Runtime.Versioning;
using System.Text;
using System.Threading;
using System.Windows.Forms;

[assembly: AssemblyTitle("NewEarth 更新器")]
[assembly: AssemblyProduct("NewEarth")]
[assembly: AssemblyVersion(NewEarthUpdater.Program.Version)]
[assembly: AssemblyFileVersion(NewEarthUpdater.Program.Version)]
[assembly: TargetFramework(".NETFramework,Version=v4.6.1")]

namespace NewEarthUpdater
{
    static class Program
    {
        // 发布新的更新器前改这里。玩家手上的更新器版本更低时会自动换新。
        public const string Version = "1.0.1";

        [STAThread]
        static int Main(string[] args)
        {
            ServicePointManager.SecurityProtocol |= (SecurityProtocolType)3072;
            var options = new Options(args);
            Journal.Watch();
            if (options.Pick != null) return Picker.Run(options.Pick, options.Folder);
            CleanOldSelf();
            if (options.Headless) return Headless(options);

            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);
            if (options.Auto) return Auto(options);
            Journal.Write("打开更新器 " + Version);
            Application.Run(new MainWindow(options, options.Folder ?? Locator.Known(), null));
            Journal.Write("正常关闭");
            return 0;
        }

        /// <summary>打开实例、恢复上次的中断、读清单，并在有新版更新器时换上。返回 true 表示新程序已经接手，本进程该退出。</summary>
        public static bool Prepare(string folder, Options options, IReport report, bool wait, ref Engine engine, out Manifest manifest, out int code)
        {
            code = 0;
            engine = new Engine(folder, options.Url, report);
            engine.Recover();
            manifest = engine.FetchManifest();
            string updater = null;
            // 更新器自己没更新成，不影响更新模组。
            try { if (!options.Updated && !options.Check) updater = engine.FetchUpdater(manifest); }
            catch (UpdateException error) { engine.Log("更新器没有更新：" + error.Message); }
            if (updater != null)
            {
                engine.Dispose();
                var result = SwitchTo(updater, options, wait);
                if (result != null) { code = result.Value; return true; }
                engine = new Engine(folder, options.Url, report);
                engine.Log("更新器所在位置不能写入，这次继续用旧的");
            }
            engine.InstallSelf(Application.ExecutablePath);
            return false;
        }

        /// <summary>没有要做的事时返回说明，否则返回 null。</summary>
        static string Nothing(Plan plan)
        {
            if (plan.Newer) return "本地 " + plan.Installed + " 比线上 " + plan.Manifest.Pack + " 新，不处理";
            if (plan.Skipped) return "已退回上一版，跳过 " + plan.Manifest.Pack;
            return plan.Empty ? "已是最新：" + plan.Manifest.Pack : null;
        }

        /// <summary>启动器调用：没有更新就不显示窗口，有更新才弹出进度。更新失败也让游戏继续启动。</summary>
        static int Auto(Options options)
        {
            var folder = options.Folder ?? Locator.Known();
            if (folder == null) return 0;
            Exception failure = null;
            Engine engine = null;
            try
            {
                Manifest manifest;
                int code;
                if (Prepare(folder, options, new Silent(), true, ref engine, out manifest, out code)) return code;
                var plan = engine.Compare(manifest, false);
                var nothing = Nothing(plan);
                if (nothing != null)
                {
                    engine.Log(nothing);
                    if (!plan.Newer && !plan.Skipped) engine.Update(plan);
                    return 0;
                }
            }
            catch (Exception error)
            {
                if (engine == null) return 0;
                engine.Log("本次未更新：" + error.Message);
                failure = error;
            }
            finally { if (engine != null) engine.Dispose(); }
            var window = new MainWindow(options, folder, failure);
            Application.Run(window);
            return window.ExitCode;
        }

        /// <summary>不带窗口运行，结果写进日志。用于脚本和检查。</summary>
        static int Headless(Options options)
        {
            var folder = options.Folder ?? Locator.Known();
            if (folder == null) return 2;
            Engine engine = null;
            try
            {
                if (options.Undo)
                {
                    engine = new Engine(folder, options.Url, new Silent());
                    engine.Recover();
                    engine.Undo();
                    return 0;
                }
                Manifest manifest;
                int code;
                if (Prepare(folder, options, new Silent(), true, ref engine, out manifest, out code)) return code;
                var plan = engine.Compare(manifest, options.Repair);
                engine.Log(Nothing(plan) ?? "有更新：" + manifest.Pack);
                if (options.Check) foreach (var line in Describe(plan)) engine.Log(line);
                else if (!plan.Newer && !plan.Skipped) engine.Update(plan);
                return 0;
            }
            catch (Exception error)
            {
                if (engine == null) return 1;
                engine.Log("本次未更新：" + error.Message);
                return Unfinished(engine) ? 1 : 0;
            }
            finally { if (engine != null) engine.Dispose(); }
        }

        /// <summary>替换到一半且没能恢复，这时不应启动游戏。</summary>
        public static bool Unfinished(Engine engine) { return File.Exists(Path.Combine(engine.StateDir, "pending", "journal.txt")); }

        static IEnumerable<string> Describe(Plan plan)
        {
            return plan.Downloads.Select(file => "将下载：" + file.Path).Concat(plan.Removals.Select(path => (plan.Backups.Contains(path) ? "将移到备份：" : "将移除：") + path));
        }

        // ---- 更新器自身 ----

        /// <summary>换上新的程序文件并用相同参数重新启动。换不了时返回 null。</summary>
        static int? SwitchTo(string ready, Options options, bool wait)
        {
            var self = Application.ExecutablePath;
            var old = self + ".old";
            try
            {
                if (File.Exists(old)) File.Delete(old);
                File.Move(self, old);
                try { File.Copy(ready, self); }
                catch { File.Delete(self); File.Move(old, self); throw; }
            }
            catch (Exception error)
            {
                if (error is IOException || error is UnauthorizedAccessException) return null;
                throw;
            }
            using (var process = Process.Start(new ProcessStartInfo(self, options.Restart()) { UseShellExecute = false }))
            {
                if (!wait) return 0;
                process.WaitForExit();
                return process.ExitCode;
            }
        }

        static void CleanOldSelf()
        {
            var old = Application.ExecutablePath + ".old";
            for (var attempt = 0; attempt < 10 && File.Exists(old); attempt++)
            {
                try { File.Delete(old); return; }
                catch (IOException) { }
                catch (UnauthorizedAccessException) { }
                Thread.Sleep(50);
            }
        }

        sealed class Silent : IReport
        {
            public void Stage(string text) { }
            public void Progress(long done, long total) { }
        }
    }

    /// <summary>命令行参数。日常使用不需要，PCL 用 --auto。</summary>
    sealed class Options
    {
        public readonly bool Auto, Headless, Check, Repair, Undo, Updated;
        public readonly string Folder, Pick, Url = Engine.DefaultUrl, Browser = Application.ExecutablePath;
        readonly string[] raw;

        public Options(string[] args)
        {
            raw = args;
            for (var index = 0; index < args.Length; index++)
            {
                var more = index + 1 < args.Length;
                switch (args[index].ToLowerInvariant())
                {
                    case "--auto": Auto = true; break;
                    case "--headless": Headless = true; break;
                    case "--check": Check = true; break;
                    case "--repair": Repair = true; break;
                    case "--undo": Undo = true; break;
                    case "--updated": Updated = true; break;
                    case "--instance": if (more) Folder = args[++index]; break;
                    case "--url": if (more) Url = args[++index]; break;
                    case "--pick": if (more) Pick = args[++index]; break;
                    case "--browser": if (more) Browser = args[++index]; break;
                }
            }
        }

        public string Restart()
        {
            return string.Join(" ", raw.Where(item => item != "--updated").Concat(new[] { "--updated" }).Select(Quote));
        }

        // Windows 参数规则：引号前和结尾处的反斜杠要成倍。
        public static string Quote(string value)
        {
            var text = new StringBuilder("\"");
            var slashes = 0;
            foreach (var c in value)
            {
                if (c == '\\') { slashes++; continue; }
                text.Append('\\', c == '"' ? slashes * 2 + 1 : slashes).Append(c);
                slashes = 0;
            }
            return text.Append('\\', slashes * 2).Append('"').ToString();
        }
    }
}

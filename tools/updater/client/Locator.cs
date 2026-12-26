using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Text;
using System.Text.RegularExpressions;
using System.Windows.Forms;
using Microsoft.Win32;

namespace NewEarthUpdater
{
    /// <summary>找出装了 NewEarth 的游戏目录。</summary>
    static class Locator
    {
        static string Settings
        {
            get { return Path.Combine(Journal.Folder, "instance.txt"); }
        }

        public static void Remember(string folder)
        {
            try
            {
                Directory.CreateDirectory(Path.GetDirectoryName(Settings));
                File.WriteAllText(Settings, folder, Encoding.UTF8);
            }
            catch (IOException) { }
            catch (UnauthorizedAccessException) { }
        }

        /// <summary>不用搜索就能确定的目录：更新器就放在里面，或者上次用过。</summary>
        public static string Known()
        {
            var here = Path.GetDirectoryName(Application.ExecutablePath);
            if (Path.GetFileName(here).Equals(".updater", StringComparison.OrdinalIgnoreCase)) return Path.GetDirectoryName(here);
            if (HasPack(here)) return here;
            try
            {
                var saved = File.Exists(Settings) ? File.ReadAllText(Settings, Encoding.UTF8).Trim() : "";
                if (saved.Length > 0 && Directory.Exists(Path.Combine(saved, "mods"))) return saved;
            }
            catch (IOException) { }
            catch (UnauthorizedAccessException) { }
            return null;
        }

        public static bool HasPack(string folder)
        {
            try
            {
                var mods = Path.Combine(folder, "mods");
                if (!Directory.Exists(mods)) return false;
                var jars = Directory.GetFiles(mods, "NewEarth*.jar");
                return jars.Any(path => Names.PackVersion(Path.GetFileName(path)) != null) || jars.Any(IsPack);
            }
            catch (Exception error)
            {
                if (error is IOException || error is UnauthorizedAccessException || error is ArgumentException) return false;
                throw;
            }
        }

        /// <summary>文件改过名时看里面的模组号。</summary>
        static bool IsPack(string path)
        {
            try { return ModJar.Read(path).Mods.ContainsKey(Names.PackId); }
            catch (InvalidDataException) { return false; }
        }

        /// <summary>玩家给的可能是 mods、versions、.minecraft、某个版本目录或里面的文件，都换算成实例目录。</summary>
        public static List<string> Resolve(string text)
        {
            var found = new List<string>();
            try
            {
                var folder = Environment.ExpandEnvironmentVariables(text.Trim().Trim('"').Trim());
                if (!Path.IsPathRooted(folder)) return found;
                folder = Path.GetFullPath(folder);
                if (File.Exists(folder)) folder = Path.GetDirectoryName(folder);
                if (!Directory.Exists(folder)) return found;
                if (folder.Length > Path.GetPathRoot(folder).Length) folder = folder.TrimEnd(Path.DirectorySeparatorChar);
                var name = Path.GetFileName(folder);
                if (name.Equals("mods", StringComparison.OrdinalIgnoreCase) || name.Equals("versions", StringComparison.OrdinalIgnoreCase)) folder = Path.GetDirectoryName(folder);
                found = Instances(folder).Concat(Instances(Path.Combine(folder, ".minecraft"))).Where(HasPack).Distinct(StringComparer.OrdinalIgnoreCase).ToList();
                if (found.Count > 0) return found;
                // 还没装过 NewEarth 的实例也接受，前提是它确实是一个游戏目录。
                if (Directory.Exists(Path.Combine(folder, "mods")) || File.Exists(Path.Combine(folder, Path.GetFileName(folder) + ".json"))) found.Add(folder);
            }
            catch (Exception error)
            {
                if (!(error is IOException || error is UnauthorizedAccessException || error is ArgumentException || error is NotSupportedException || error is System.Security.SecurityException)) throw;
            }
            return found;
        }

        static IEnumerable<string> Instances(string root)
        {
            yield return root;
            foreach (var folder in Children(Path.Combine(root, "versions"))) yield return folder;
        }

        static string[] Children(string folder)
        {
            try { return Directory.Exists(folder) ? Directory.GetDirectories(folder) : new string[0]; }
            catch (Exception error)
            {
                if (error is IOException || error is UnauthorizedAccessException || error is ArgumentException) return new string[0];
                throw;
            }
        }

        /// <summary>查 PCL 记录的游戏文件夹、默认位置和各磁盘的浅层目录。</summary>
        public static List<string> Search()
        {
            var roots = new List<string> { Path.GetDirectoryName(Application.ExecutablePath), Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), ".minecraft") };
            roots.AddRange(FromLauncher());
            foreach (var drive in DriveInfo.GetDrives())
            {
                try { if (drive.DriveType != DriveType.Fixed || !drive.IsReady) continue; }
                catch (IOException) { continue; }
                roots.AddRange(Shallow(drive.RootDirectory.FullName, 3));
            }
            roots.AddRange(Shallow(Environment.GetFolderPath(Environment.SpecialFolder.DesktopDirectory), 2));
            roots.AddRange(Shallow(Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile), "Downloads"), 2));
            return roots.Where(root => !string.IsNullOrEmpty(root)).SelectMany(root => Instances(root).Concat(Instances(Path.Combine(root, ".minecraft"))))
                .Where(HasPack).Distinct(StringComparer.OrdinalIgnoreCase).ToList();
        }

        static readonly string[] Skip = { "Windows", "ProgramData", "$Recycle.Bin", "System Volume Information", "Recovery", "node_modules" };

        static IEnumerable<string> Shallow(string folder, int depth)
        {
            if (string.IsNullOrEmpty(folder)) yield break;
            foreach (var child in Children(folder))
            {
                var name = Path.GetFileName(child);
                if (Skip.Contains(name, StringComparer.OrdinalIgnoreCase)) continue;
                if (name.Equals(".minecraft", StringComparison.OrdinalIgnoreCase)) yield return child;
                else if (depth > 1) foreach (var inner in Shallow(child, depth - 1)) yield return inner;
            }
        }

        /// <summary>PCL 把游戏文件夹列表存在注册表里，各版本键名不同，所以取出其中所有真实存在的路径。</summary>
        static IEnumerable<string> FromLauncher()
        {
            var found = new List<string>();
            try
            {
                using (var software = Registry.CurrentUser.OpenSubKey("Software"))
                {
                    if (software == null) return found;
                    foreach (var name in software.GetSubKeyNames().Where(name => name.StartsWith("PCL", StringComparison.OrdinalIgnoreCase)))
                        using (var key = software.OpenSubKey(name))
                            foreach (var value in key.GetValueNames().Select(item => key.GetValue(item) as string).Where(value => value != null))
                                foreach (Match match in Regex.Matches(value, @"[A-Za-z]:\\[^|<>""?*\r\n]+"))
                                {
                                    var path = match.Value.TrimEnd('\\', ' ');
                                    if (Directory.Exists(path)) found.Add(path);
                                }
                }
            }
            catch (Exception error)
            {
                if (!(error is IOException || error is UnauthorizedAccessException || error is System.Security.SecurityException)) throw;
            }
            return found;
        }
    }
}

using System;
using System.Diagnostics;
using System.IO;
using System.Runtime.InteropServices;
using System.Text;
using System.Windows.Forms;

namespace NewEarthUpdater
{
    /// <summary>
    /// 选文件夹的系统窗口会加载网盘等软件装的插件，插件卡死或崩溃会连累所在的程序。
    /// 所以把它放在单独的进程里，主窗口只等结果，等不到就关掉它。
    /// </summary>
    sealed class Picker : IDisposable
    {
        const int Patience = 15000;
        readonly Process process;
        readonly string answer;
        readonly Action<string> done;
        readonly Action<string> failed;
        readonly Timer timer = new Timer { Interval = 200 };
        int healthy = Environment.TickCount;
        bool closed;

        /// <summary>done 收到选中的目录，取消时为 null。failed 收到要显示的原因。</summary>
        public Picker(string program, string start, Action<string> done, Action<string> failed)
        {
            this.done = done;
            this.failed = failed;
            answer = Path.Combine(Path.GetTempPath(), "NewEarthUpdater-" + Guid.NewGuid().ToString("N") + ".txt");
            var arguments = "--pick " + Options.Quote(answer) + (start == null ? "" : " --instance " + Options.Quote(start));
            Journal.Write("打开浏览窗口");
            process = Process.Start(new ProcessStartInfo(program, arguments) { UseShellExecute = false });
            AllowSetForegroundWindow(process.Id);
            timer.Tick += (sender, e) => Look();
            timer.Start();
        }

        void Look()
        {
            if (closed) return;
            var exited = process.HasExited;
            if (File.Exists(answer))
            {
                string text;
                try { text = File.ReadAllText(answer, Encoding.UTF8); }
                catch (IOException) { return; }
                Dispose();
                Journal.Write(text.Length > 0 ? "选了：" + text : "没有选目录");
                done(text.Length > 0 ? text : null);
                return;
            }
            if (exited)
            {
                Journal.Write("浏览窗口意外关闭，代码 0x" + process.ExitCode.ToString("X8"));
                Dispose();
                failed("浏览窗口意外关闭了。请把路径粘贴到上面，或把文件夹拖进来。");
                return;
            }
            process.Refresh();
            var window = process.MainWindowHandle;
            if (window != IntPtr.Zero && !IsHungAppWindow(window)) healthy = Environment.TickCount;
            if (unchecked(Environment.TickCount - healthy) < Patience) return;
            Journal.Write("浏览窗口没有反应，已关闭");
            Dispose();
            failed("浏览窗口没有反应，已经关掉。请把路径粘贴到上面，或把文件夹拖进来。");
        }

        public void Dispose()
        {
            if (closed) return;
            closed = true;
            timer.Dispose();
            try { if (!process.HasExited) process.Kill(); }
            catch (InvalidOperationException) { }
            catch (System.ComponentModel.Win32Exception) { }
            process.Dispose();
            foreach (var file in new[] { answer, answer + ".part" })
            {
                try { File.Delete(file); }
                catch (IOException) { }
                catch (UnauthorizedAccessException) { }
            }
        }

        // ---- 以下在单独的进程里运行 ----

        /// <summary>显示系统的选择窗口，把结果写进文件。写完立刻结束自己，不等插件收尾。</summary>
        public static int Run(string answer, string start)
        {
            SetErrorMode(0x8003); // 崩溃时直接退出，不弹系统的错误窗口，主窗口会给出提示
            try { File.WriteAllText(answer + ".part", Ask(start) ?? "", new UTF8Encoding(false)); }
            catch (Exception error)
            {
                Journal.Write("浏览窗口出错：" + error);
                return 3;
            }
            File.Move(answer + ".part", answer);
            Process.GetCurrentProcess().Kill();
            return 0;
        }

        static string Ask(string start)
        {
            var dialog = (IFileDialog)new FileOpenDialog();
            uint options;
            dialog.GetOptions(out options);
            dialog.SetOptions(options | 0x20 | 0x40 | 0x800 | 0x2000000); // 只选文件夹、必须是真实路径、必须存在、不留最近记录
            dialog.SetTitle("选择 .minecraft，或者 versions 里的版本文件夹");
            if (start != null && Directory.Exists(start))
            {
                IShellItem folder;
                var type = typeof(IShellItem).GUID;
                if (SHCreateItemFromParsingName(start, IntPtr.Zero, ref type, out folder) == 0) dialog.SetFolder(folder);
            }
            var code = dialog.Show(IntPtr.Zero);
            if (code == unchecked((int)0x800704C7)) return null;
            Marshal.ThrowExceptionForHR(code);
            IShellItem item;
            dialog.GetResult(out item);
            IntPtr name;
            item.GetDisplayName(0x80058000, out name);
            try { return Marshal.PtrToStringUni(name); }
            finally { Marshal.FreeCoTaskMem(name); }
        }

        [DllImport("kernel32.dll")]
        static extern uint SetErrorMode(uint mode);

        [DllImport("user32.dll")]
        static extern bool IsHungAppWindow(IntPtr window);

        [DllImport("user32.dll")]
        static extern bool AllowSetForegroundWindow(int process);

        [DllImport("shell32.dll", CharSet = CharSet.Unicode)]
        static extern int SHCreateItemFromParsingName(string path, IntPtr context, ref Guid type, out IShellItem item);

        [ComImport, Guid("DC1C5A9C-E88A-4DDE-A5A1-60F82A20AEF7")]
        class FileOpenDialog { }

        // 方法顺序对应系统接口，不能调整，用不到的也要占位。
        [ComImport, Guid("42F85136-DB7E-439C-85F1-E4075D135FC8"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
        interface IFileDialog
        {
            [PreserveSig] int Show(IntPtr owner);
            void SetFileTypes(uint count, IntPtr types);
            void SetFileTypeIndex(uint index);
            void GetFileTypeIndex(out uint index);
            void Advise(IntPtr events, out uint cookie);
            void Unadvise(uint cookie);
            void SetOptions(uint options);
            void GetOptions(out uint options);
            void SetDefaultFolder(IShellItem folder);
            void SetFolder(IShellItem folder);
            void GetFolder(out IShellItem folder);
            void GetCurrentSelection(out IShellItem item);
            void SetFileName([MarshalAs(UnmanagedType.LPWStr)] string name);
            void GetFileName([MarshalAs(UnmanagedType.LPWStr)] out string name);
            void SetTitle([MarshalAs(UnmanagedType.LPWStr)] string title);
            void SetOkButtonLabel([MarshalAs(UnmanagedType.LPWStr)] string text);
            void SetFileNameLabel([MarshalAs(UnmanagedType.LPWStr)] string text);
            void GetResult(out IShellItem item);
        }

        [ComImport, Guid("43826D1E-E718-42EE-BC55-A1E261C37BFE"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
        interface IShellItem
        {
            void BindToHandler(IntPtr context, ref Guid handler, ref Guid type, out IntPtr result);
            void GetParent(out IShellItem parent);
            void GetDisplayName(uint form, out IntPtr name);
        }
    }
}

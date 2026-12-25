using System;
using System.IO;
using System.Text;
using System.Threading;
using System.Windows.Forms;

namespace NewEarthUpdater
{
    /// <summary>更新器自己的记录，还没选游戏目录时也能写。突然退出时，最后一行就是当时在做的事。</summary>
    static class Journal
    {
        static int shown;

        public static readonly string Folder = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "NewEarthUpdater");
        public static readonly string File = Path.Combine(Folder, "updater.log");

        public static void Write(string message)
        {
            try
            {
                Directory.CreateDirectory(Folder);
                if (System.IO.File.Exists(File) && new FileInfo(File).Length > 1 << 18)
                {
                    System.IO.File.Delete(File + ".1");
                    System.IO.File.Move(File, File + ".1");
                }
                System.IO.File.AppendAllText(File, "[" + DateTime.Now.ToString("yyyy-MM-dd HH:mm:ss") + "] " + message + Environment.NewLine, new UTF8Encoding(true));
            }
            catch (IOException) { }
            catch (UnauthorizedAccessException) { }
        }

        /// <summary>记下没有处理到的错误。界面上的错误只提示一次，窗口留着，后台正在做的事不受影响。</summary>
        public static void Watch()
        {
            AppDomain.CurrentDomain.UnhandledException += (sender, e) => Write("异常退出：" + e.ExceptionObject);
            Application.SetUnhandledExceptionMode(UnhandledExceptionMode.CatchException);
            Application.ThreadException += (sender, e) =>
            {
                Write("界面出错：" + e.Exception);
                if (Interlocked.Exchange(ref shown, 1) == 0)
                    MessageBox.Show("更新器出错了：" + e.Exception.Message + "\n\n详细记录在：\n" + File, "NewEarth 更新器", MessageBoxButtons.OK, MessageBoxIcon.Error);
            };
        }
    }
}

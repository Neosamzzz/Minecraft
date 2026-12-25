using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.IO;
using System.Linq;
using System.Reflection;
using System.Threading;
using System.Windows.Forms;

namespace NewEarthUpdater
{
    static class Look
    {
        // 底色取自夜空，强调色取自终末能源核心的金色，只用在“更新”和进度上。
        public static readonly Color Night = Color.FromArgb(20, 30, 48), Pale = Color.FromArgb(176, 190, 212);
        public static readonly Color Gold = Color.FromArgb(238, 184, 48), GoldDown = Color.FromArgb(214, 160, 28), Ink = Color.FromArgb(32, 36, 44);
        public static readonly Color Paper = Color.FromArgb(246, 247, 249), Quiet = Color.FromArgb(92, 99, 112), Track = Color.FromArgb(218, 222, 229), Bad = Color.FromArgb(176, 38, 30);

        public static Font Text(float size, FontStyle style = FontStyle.Regular) { return new Font("Microsoft YaHei UI", size, style); }

        public static Icon Icon(int size)
        {
            using (var stream = Assembly.GetExecutingAssembly().GetManifestResourceStream("updater.ico")) return new Icon(stream, size, size);
        }
    }

    sealed class Header : Panel
    {
        string line = "";
        readonly Bitmap art;

        public Header()
        {
            DoubleBuffered = true;
            BackColor = Look.Night;
            using (var icon = Look.Icon(64)) art = icon.ToBitmap();
        }

        public string Line { set { line = value; AccessibleName = "NewEarth，" + value; Invalidate(); } }

        protected override void OnPaint(PaintEventArgs e)
        {
            var k = e.Graphics.DpiX / 96f;
            var size = (int)(64 * k);
            e.Graphics.InterpolationMode = InterpolationMode.NearestNeighbor;
            e.Graphics.PixelOffsetMode = PixelOffsetMode.Half;
            e.Graphics.DrawImage(art, Width - size - (int)(24 * k), (Height - size) / 2, size, size);
            using (var title = Look.Text(20, FontStyle.Bold)) TextRenderer.DrawText(e.Graphics, "NewEarth", title, new Point((int)(20 * k), (int)(16 * k)), Color.White);
            using (var small = Look.Text(10.5f)) TextRenderer.DrawText(e.Graphics, line, small, new Point((int)(23 * k), (int)(60 * k)), Look.Pale);
        }
    }

    sealed class Bar : Control
    {
        double part;

        public Bar() { DoubleBuffered = true; AccessibleRole = AccessibleRole.ProgressBar; AccessibleName = "下载进度"; }

        public double Part { set { part = Math.Max(0, Math.Min(1, value)); Invalidate(); } }

        protected override void OnPaint(PaintEventArgs e)
        {
            e.Graphics.Clear(Look.Track);
            using (var brush = new SolidBrush(Look.Gold)) e.Graphics.FillRectangle(brush, 0, 0, (int)(Width * part), Height);
        }
    }

    sealed class MainWindow : Form, IReport
    {
        readonly Options options;
        readonly Header header = new Header();
        readonly RichTextBox notes = new RichTextBox();
        readonly Label status = new Label(), folderLabel = new Label();
        readonly Bar bar = new Bar();
        readonly Button main = new Button(), repair = new Button(), undo = new Button();
        readonly LinkLabel change = new LinkLabel(), launcher = new LinkLabel(), log = new LinkLabel();
        readonly Panel chooser = new Panel();
        readonly TextBox path = new TextBox();
        readonly Button browse = new Button();
        readonly System.Windows.Forms.Timer countdown = new System.Windows.Forms.Timer { Interval = 1000 };

        string folder, undoVersion;
        Exception failure;
        Manifest manifest;
        Plan plan;
        Engine engine;
        Action mainAction;
        List<string> candidates = new List<string>();
        Picker picker;
        bool busy, choosing;
        int left;

        public int ExitCode;

        public MainWindow(Options options, string folder, Exception failure)
        {
            this.options = options;
            this.folder = folder;
            this.failure = failure;
            Build();
        }

        void Build()
        {
            SuspendLayout();
            AutoScaleDimensions = new SizeF(96, 96);
            AutoScaleMode = AutoScaleMode.Dpi;
            ClientSize = new Size(560, 472);
            Text = "NewEarth 更新器";
            Font = Look.Text(9);
            Icon = Look.Icon(32);
            BackColor = Look.Paper;
            ForeColor = Look.Ink;
            FormBorderStyle = FormBorderStyle.FixedSingle;
            MaximizeBox = false;
            StartPosition = FormStartPosition.CenterScreen;

            header.SetBounds(0, 0, 560, 100);
            notes.SetBounds(20, 116, 520, 184);
            notes.ReadOnly = true;
            notes.BorderStyle = BorderStyle.None;
            notes.BackColor = Look.Paper;
            notes.ForeColor = Look.Ink;
            notes.Font = Look.Text(9.5f);
            notes.AccessibleName = "更新内容";
            notes.TabIndex = 6;

            chooser.SetBounds(20, 116, 520, 184);
            chooser.Visible = false;
            var ask = new Label { Text = "游戏目录：.minecraft，或者 versions 里的版本文件夹" };
            ask.SetBounds(0, 0, 520, 20);
            path.SetBounds(0, 27, 424, 24);
            path.AccessibleName = "游戏目录";
            path.TabIndex = 0;
            path.TextChanged += (sender, e) => { if (choosing && !busy) PathButton(); };
            path.KeyDown += (sender, e) =>
            {
                if (e.KeyCode != Keys.Enter) return;
                e.SuppressKeyPress = true;
                if (mainAction != null) mainAction();
            };
            browse.SetBounds(432, 25, 88, 28);
            browse.TabIndex = 1;
            browse.Text = "浏览…";
            browse.Click += (sender, e) => Browse();
            var hint = new Label { Text = "可以在资源管理器的地址栏复制路径，粘贴到上面。\n也可以直接把文件夹拖进这个窗口。", ForeColor = Look.Quiet };
            hint.SetBounds(0, 66, 520, 44);
            chooser.Controls.AddRange(new Control[] { ask, path, browse, hint });
            if (!options.Auto)
            {
                AllowDrop = true;
                DragEnter += (sender, e) => e.Effect = !busy && e.Data.GetDataPresent(DataFormats.FileDrop) ? DragDropEffects.Copy : DragDropEffects.None;
                DragDrop += (sender, e) =>
                {
                    var dropped = e.Data.GetData(DataFormats.FileDrop) as string[];
                    if (dropped != null && dropped.Length > 0) Post(() => TryFolder(dropped[0]));
                };
            }

            status.SetBounds(20, 312, 520, 40);
            status.TextAlign = ContentAlignment.BottomLeft;
            bar.SetBounds(20, 360, 520, 6);
            bar.TabStop = false;

            main.SetBounds(380, 382, 160, 36);
            main.TabIndex = 1;
            main.FlatStyle = FlatStyle.Flat;
            main.FlatAppearance.BorderSize = 0;
            main.FlatAppearance.MouseDownBackColor = main.FlatAppearance.MouseOverBackColor = Look.GoldDown;
            main.Font = Look.Text(10.5f, FontStyle.Bold);
            main.Click += (sender, e) => { if (mainAction != null) mainAction(); };
            repair.SetBounds(20, 382, 84, 36);
            repair.TabIndex = 2;
            repair.Text = "修复";
            repair.Click += (sender, e) => AskRepair();
            undo.SetBounds(112, 382, 136, 36);
            undo.TabIndex = 3;
            undo.Click += (sender, e) => AskUndo();

            folderLabel.SetBounds(20, 436, 288, 20);
            folderLabel.AutoEllipsis = true;
            folderLabel.ForeColor = Look.Quiet;
            Link(change, "更换目录", 316, 64, 4, ToggleChooser);
            Link(launcher, "启动前自动更新", 384, 100, 5, ShowLauncher);
            Link(log, "日志", 490, 50, 7, OpenLog);
            log.TextAlign = ContentAlignment.TopRight;

            Controls.AddRange(new Control[] { header, chooser, main, repair, undo, change, launcher, notes, log, status, bar, folderLabel });
            countdown.Tick += (sender, e) => { if (--left <= 0) Close(); else main.Text = "启动游戏（" + left + "）"; };
            ResumeLayout(false);
            Main(null, null);
            Tools(false);
        }

        static void Link(LinkLabel link, string text, int x, int width, int tab, Action action)
        {
            link.SetBounds(x, 436, width, 20);
            link.Text = text;
            link.TabIndex = tab;
            link.LinkColor = link.VisitedLinkColor = Color.FromArgb(28, 84, 160);
            link.LinkBehavior = LinkBehavior.HoverUnderline;
            link.LinkClicked += (sender, e) => action();
        }

        protected override void OnShown(EventArgs e)
        {
            base.OnShown(e);
            if (options.Auto) foreach (var control in new Control[] { repair, undo, change, launcher }) control.Visible = false;
            if (failure != null) Fail(failure);
            else if (folder == null) FindFolder();
            else CheckNow();
        }

        protected override void OnFormClosing(FormClosingEventArgs e)
        {
            // 替换只要几秒。强行关掉也能在下次打开时恢复，但等它做完更省事。
            var current = engine;
            if (current != null && current.Applying && e.CloseReason == CloseReason.UserClosing)
            {
                e.Cancel = true;
                Say("正在替换文件，几秒后就能关。");
            }
            base.OnFormClosing(e);
        }

        protected override void OnFormClosed(FormClosedEventArgs e)
        {
            StopBrowsing();
            base.OnFormClosed(e);
        }

        // ---- 显示 ----

        void Say(string text, bool bad = false)
        {
            status.ForeColor = bad ? Look.Bad : Look.Ink;
            status.Text = text;
        }

        void Main(string text, Action action)
        {
            mainAction = action;
            main.Enabled = action != null;
            main.Text = text ?? "请稍等";
            main.BackColor = action != null ? Look.Gold : Look.Track;
            main.ForeColor = action != null ? Look.Ink : Look.Quiet;
        }

        void Tools(bool enabled)
        {
            repair.Enabled = enabled && !choosing && manifest != null;
            undo.Enabled = enabled && !choosing && undoVersion != null;
            undo.Text = string.IsNullOrEmpty(undoVersion) ? "退回上一版" : "退回 " + undoVersion;
            change.Enabled = enabled && !(choosing && folder == null);
            change.Text = choosing && folder != null ? "返回" : "更换目录";
            launcher.Enabled = enabled && folder != null;
            log.Enabled = enabled;
            path.Enabled = browse.Enabled = enabled;
            folderLabel.Text = folder ?? "还没有选择游戏目录";
        }

        void ShowNotes()
        {
            notes.Clear();
            var mine = Names.Parse(plan.Installed);
            var shown = manifest.Notes.Where(note => mine == null || Names.Parse(note.Version) > mine).ToList();
            if (shown.Count == 0) shown = manifest.Notes.Take(1).ToList();
            if (shown.Count == 0) notes.Text = "这一版没有写更新说明。";
            foreach (var note in shown)
            {
                if (notes.TextLength > 0) notes.AppendText("\n");
                notes.SelectionFont = Look.Text(10.5f, FontStyle.Bold);
                notes.AppendText(note.Version + "\n");
                foreach (var line in note.Lines)
                {
                    notes.SelectionFont = notes.Font;
                    notes.SelectionIndent = notes.SelectionHangingIndent = 0;
                    notes.AppendText("· " + line + "\n");
                }
            }
            notes.Select(0, 0);
        }

        void ShowPlan(string finished)
        {
            ShowNotes();
            string mine = plan.Installed, online = manifest.Pack ?? manifest.Version;
            bar.Part = 0;
            if (plan.Newer)
            {
                header.Line = "已装 " + mine + "，线上 " + online;
                Say("你装的版本比线上的新，不需要更新。");
                Main("不用更新", null);
            }
            else if (plan.Empty)
            {
                header.Line = "已装 " + online;
                Say(finished ?? "已经是最新版。");
                Main("已是最新", null);
            }
            else
            {
                header.Line = mine == null ? "可安装 " + online : mine == online ? "已装 " + mine + "，有文件要更新" : "已装 " + mine + "，可更新到 " + online;
                var text = plan.Downloads.Count == 0 ? "" : "要下载 " + plan.Downloads.Count + " 个文件，共 " + Amount(plan.Bytes) + "。";
                if (plan.Removals.Count > 0) text += plan.Removals.Count + " 个旧文件会移走。";
                if (plan.Skipped) text = "你退回过这一版，启动游戏时不会自动装它。" + text;
                Say(finished ?? text);
                Main(mine == null ? "安装 " + online : mine == online ? "更新" : "更新到 " + online, () => Change(false));
            }
        }

        static string Amount(long bytes) { return bytes < 1 << 20 ? Math.Max(1, bytes >> 10) + " KB" : (bytes / 1048576.0).ToString("0.0") + " MB"; }

        void IReport.Stage(string text) { Post(() => Say(text)); }

        long lastDraw;

        void IReport.Progress(long done, long total)
        {
            var now = Environment.TickCount;
            if (done < total && now - lastDraw < 50 && now >= lastDraw) return;
            lastDraw = now;
            Post(() => { bar.Part = total > 0 ? (double)done / total : 0; header.Line = "已下载 " + Amount(done) + " / " + Amount(total); });
        }

        void Post(Action action)
        {
            try { if (IsHandleCreated && !IsDisposed) BeginInvoke(action); }
            catch (InvalidOperationException) { }
        }

        // ---- 后台工作 ----

        void Work(string text, Action job, Action done)
        {
            if (busy) return;
            busy = true;
            Say(text);
            Main(null, null);
            Tools(false);
            var thread = new Thread(() =>
            {
                Exception problem = null;
                try { job(); }
                catch (Exception error)
                {
                    problem = error;
                    if (!(error is UpdateException)) Journal.Write("出错：" + error);
                    if (engine != null)
                    {
                        engine.Log("本次未更新：" + error.Message);
                        if (Program.Unfinished(engine)) ExitCode = 1;
                    }
                }
                finally
                {
                    if (engine != null) engine.Dispose();
                    engine = null;
                }
                Post(() =>
                {
                    busy = false;
                    if (problem != null) Fail(problem); else done();
                    Tools(true);
                });
            });
            thread.IsBackground = true;
            thread.Start();
        }

        void Fail(Exception error)
        {
            bar.Part = 0;
            if (choosing || folder == null)
            {
                Choose("出错了：" + error.Message, true);
                return;
            }
            header.Line = plan != null && plan.Installed != null ? "已装 " + plan.Installed : "没有更新成功";
            Say(error is UpdateException ? error.Message : "出错了：" + error.Message, true);
            if (options.Auto && ExitCode == 0)
            {
                header.Line = "这次没有更新，先用现有的模组启动";
                left = 10;
                Main("启动游戏（10）", Close);
                countdown.Start();
            }
            else Main("重试", CheckNow);
        }

        /// <summary>一边找一边就能手动填，先有结果的算数。</summary>
        void FindFolder()
        {
            header.Line = "第一次使用";
            Choose("正在找装了 NewEarth 的游戏目录，也可以直接填。");
            var thread = new Thread(() =>
            {
                var found = new List<string>();
                try { found = Locator.Search(); }
                catch (Exception error) { Journal.Write("查找目录出错：" + error); }
                Journal.Write("找到 " + found.Count + " 个游戏目录");
                Post(() =>
                {
                    if (folder != null || busy) return;
                    candidates = found;
                    if (picker != null || path.TextLength > 0) return;
                    if (found.Count == 1) Use(found[0]);
                    else if (found.Count > 1) Pick(found);
                    else Say("没找到装了 NewEarth 的游戏目录，请手动选一下。");
                });
            });
            thread.IsBackground = true;
            thread.Start();
        }

        void Use(string chosen)
        {
            CloseChooser();
            folder = chosen;
            manifest = null;
            plan = null;
            undoVersion = null;
            notes.Clear();
            CheckNow();
        }

        void CheckNow()
        {
            header.Line = "正在检查更新";
            var replaced = false;
            Work("正在检查更新…", () =>
            {
                int code;
                if (Program.Prepare(folder, options, this, options.Auto, ref engine, out manifest, out code))
                {
                    replaced = true;
                    ExitCode = code;
                    return;
                }
                Compare();
            }, () =>
            {
                if (replaced) { Close(); return; }
                Locator.Remember(folder);
                ShowPlan(null);
                if (!options.Auto) return;
                if (plan.Empty || plan.Newer || plan.Skipped) Close(); else Post(() => Change(false));
            });
        }

        void Compare()
        {
            plan = engine.Compare(manifest, false);
            // 已经退回过时，换回新版就是“更新”，不再给一个相反的“退回”。
            undoVersion = plan.Skipped ? null : engine.UndoVersion();
        }

        void Change(bool full)
        {
            Work("正在准备…", () =>
            {
                engine = new Engine(folder, options.Url, this);
                engine.Recover();
                engine.Update(engine.Compare(manifest, full));
                Compare();
            }, () =>
            {
                ShowPlan(full ? "修复完成，文件都和线上一致。" : "更新完成，可以启动游戏了。");
                bar.Part = 1;
                if (options.Auto) Close();
            });
        }

        void AskRepair()
        {
            var text = plan != null && plan.Newer ? "你装的 " + plan.Installed + " 会换成线上的 " + manifest.Pack + "。\n\n" : "";
            text += "修复会重新核对全部模组，换掉损坏或缺少的文件，并把整合包配置恢复成默认。你改过的文件会先备份。\n\n现在修复吗？";
            if (Confirm(text, "修复")) Change(true);
        }

        void AskUndo()
        {
            var target = string.IsNullOrEmpty(undoVersion) ? "上一版" : " " + undoVersion;
            if (!Confirm("要退回" + target + " 吗？\n\n服务器要求 NewEarth 版本一致，退回后可能进不了服。以后想换回来，再点更新。", "退回上一版")) return;
            Work("正在换回上一版…", () =>
            {
                engine = new Engine(folder, options.Url, this);
                engine.Recover();
                engine.Undo();
                Compare();
            }, () => { ShowPlan("已经退回" + target + "，启动游戏时不会自动更新到刚才那一版。"); });
        }

        bool Confirm(string text, string title)
        {
            return MessageBox.Show(this, text, title, MessageBoxButtons.OKCancel, MessageBoxIcon.Question, MessageBoxDefaultButton.Button2) == DialogResult.OK;
        }

        // ---- 目录和启动器 ----

        void Choose(string text, bool bad = false)
        {
            choosing = true;
            notes.Visible = false;
            chooser.Visible = true;
            Say(text, bad);
            PathButton();
            Tools(true);
            path.Focus();
        }

        void CloseChooser()
        {
            StopBrowsing();
            choosing = false;
            chooser.Visible = false;
            notes.Visible = true;
            path.Clear();
        }

        void ToggleChooser()
        {
            if (busy) return;
            if (!choosing)
            {
                Choose("换到另一个游戏目录。");
                return;
            }
            CloseChooser();
            if (plan == null) CheckNow();
            else
            {
                ShowPlan(null);
                Tools(true);
            }
        }

        /// <summary>填了路径就用它。没填时，如果自动找到了几个，可以回去选。</summary>
        void PathButton()
        {
            if (path.Text.Trim().Length > 0) Main("用这个目录", () => TryFolder(path.Text));
            else if (candidates.Count > 1) Main("从找到的里选", () => Pick(candidates));
            else Main("用这个目录", null);
        }

        void TryFolder(string text)
        {
            if (busy) return;
            StopBrowsing();
            if (!choosing) Choose("");
            path.Text = text;
            List<string> found = null;
            Work("正在看这个目录…", () => found = Locator.Resolve(text), () =>
            {
                PathButton();
                if (found.Count == 1) Post(() => Use(found[0]));
                else if (found.Count > 1) Post(() => Pick(found));
                else Say("这里没有游戏版本。请选 .minecraft，或者 versions 里的版本文件夹。第一次安装时，先用 PCL 装好 Cleanroom 版本并启动一次。", true);
            });
        }

        void Browse()
        {
            if (picker != null)
            {
                StopBrowsing();
                Say("已停止浏览。");
                return;
            }
            try
            {
                picker = new Picker(options.Browser, folder, chosen =>
                {
                    StopBrowsing();
                    if (chosen == null) Say("没有选目录。");
                    else TryFolder(chosen);
                }, reason =>
                {
                    StopBrowsing();
                    Say(reason, true);
                    path.Focus();
                });
            }
            catch (System.ComponentModel.Win32Exception error)
            {
                Journal.Write("浏览窗口打不开：" + error.Message);
                Say("浏览窗口打不开。请把路径粘贴到上面，或把文件夹拖进来。", true);
                return;
            }
            browse.Text = "停止浏览";
            Say("请在弹出的窗口里选文件夹。");
        }

        void StopBrowsing()
        {
            if (picker != null) picker.Dispose();
            picker = null;
            browse.Text = "浏览…";
        }

        void Pick(List<string> found)
        {
            using (var dialog = new PickWindow(found))
            {
                if (dialog.ShowDialog(this) == DialogResult.OK) Use(dialog.Chosen);
                else if (choosing)
                {
                    Say("找到了 " + found.Count + " 个游戏目录，选一个才能继续。");
                    PathButton();
                }
            }
        }

        void ShowLauncher()
        {
            var command = "\"" + Path.Combine(folder, ".updater", Engine.ExeName) + "\" --auto";
            using (var dialog = new LauncherWindow(command)) dialog.ShowDialog(this);
        }

        void OpenLog()
        {
            var file = choosing || folder == null ? Journal.File : Path.Combine(folder, ".updater", "update.log");
            if (File.Exists(file)) Process.Start("notepad.exe", "\"" + file + "\"");
            else Say("还没有日志。");
        }
    }

    abstract class SmallWindow : Form
    {
        protected SmallWindow(string title, int height)
        {
            AutoScaleDimensions = new SizeF(96, 96);
            AutoScaleMode = AutoScaleMode.Dpi;
            ClientSize = new Size(500, height);
            Text = title;
            Font = Look.Text(9);
            BackColor = Look.Paper;
            ForeColor = Look.Ink;
            FormBorderStyle = FormBorderStyle.FixedDialog;
            MaximizeBox = MinimizeBox = ShowInTaskbar = false;
            StartPosition = FormStartPosition.CenterParent;
        }

        protected Button Put(string text, int x, int y, int width, DialogResult result)
        {
            var button = new Button { Text = text, DialogResult = result };
            button.SetBounds(x, y, width, 32);
            Controls.Add(button);
            return button;
        }

        protected void Put(string text, int y, int height)
        {
            var label = new Label { Text = text };
            label.SetBounds(16, y, 468, height);
            Controls.Add(label);
        }
    }

    sealed class PickWindow : SmallWindow
    {
        readonly ListBox list = new ListBox();

        public PickWindow(List<string> found) : base("选择游戏目录", 252)
        {
            SuspendLayout();
            Put("找到了 " + found.Count + " 个装了 NewEarth 的目录，要更新哪一个？", 14, 24);
            list.SetBounds(16, 44, 468, 150);
            list.HorizontalScrollbar = true;
            list.Items.AddRange(found.ToArray());
            list.SelectedIndex = 0;
            list.DoubleClick += (sender, e) => { if (list.SelectedItem != null) DialogResult = DialogResult.OK; };
            Controls.Add(list);
            AcceptButton = Put("用这个", 292, 206, 92, DialogResult.OK);
            CancelButton = Put("取消", 392, 206, 92, DialogResult.Cancel);
            ResumeLayout(false);
        }

        public string Chosen { get { return (string)list.SelectedItem; } }
    }

    sealed class LauncherWindow : SmallWindow
    {
        public LauncherWindow(string command) : base("启动前自动更新", 196)
        {
            SuspendLayout();
            Put("在 PCL 的“版本设置 → 启动前执行命令”里填下面这行，并勾选“等待命令执行完成”。以后启动游戏时会先检查更新，没有更新就直接进游戏。", 14, 56);
            var box = new TextBox { Text = command, ReadOnly = true, Multiline = true };
            box.SetBounds(16, 78, 468, 54);
            Controls.Add(box);
            var copy = Put("复制命令", 292, 150, 92, DialogResult.None);
            copy.Click += (sender, e) =>
            {
                try { Clipboard.SetText(command); copy.Text = "已复制"; }
                catch (System.Runtime.InteropServices.ExternalException) { box.Focus(); box.SelectAll(); }
            };
            AcceptButton = copy;
            CancelButton = Put("关闭", 392, 150, 92, DialogResult.Cancel);
            ResumeLayout(false);
        }
    }
}

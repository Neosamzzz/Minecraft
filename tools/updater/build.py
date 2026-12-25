"""用系统自带的 C# 编译器把 client/ 编译成单个 NewEarthUpdater.exe，不需要安装 Visual Studio。"""

import os
import re
import shutil
import subprocess
from pathlib import Path

CLIENT = Path(__file__).resolve().parent / "client"
EXE_NAME = "NewEarthUpdater.exe"
REFERENCES = (
    "System.dll", "System.Core.dll", "System.Drawing.dll", "System.Windows.Forms.dll",
    "System.Web.Extensions.dll", "System.IO.Compression.dll", "System.IO.Compression.FileSystem.dll",
)


def version():
    text = (CLIENT / "Program.cs").read_text(encoding="utf-8")
    return re.search(r'const string Version = "(\d+\.\d+\.\d+)"', text).group(1)


def compiler():
    if os.name == "nt":
        path = Path(os.environ.get("WINDIR", r"C:\Windows"), "Microsoft.NET", "Framework64", "v4.0.30319", "csc.exe")
        return str(path) if path.is_file() else None
    return shutil.which("mcs")


def build_updater(root, *_):
    csc = compiler()
    if not csc:
        raise ValueError("编译更新器需要 Windows 自带的 .NET Framework 4 编译器。")
    output = Path(root) / "build" / "libs" / EXE_NAME
    output.parent.mkdir(parents=True, exist_ok=True)
    command = [
        csc, "-nologo", "-target:winexe", "-optimize+", "-codepage:65001", "-langversion:5", "-warnaserror+",
        "-out:" + str(output), "-win32icon:" + str(CLIENT / "updater.ico"), "-win32manifest:" + str(CLIENT / "app.manifest"),
        "-resource:" + str(CLIENT / "updater.ico") + ",updater.ico",
    ]
    if os.name != "nt":  # mcs 不支持写入程序清单，只用于本地试编译
        command = [item for item in command if not item.startswith("-win32manifest")]
    command += ["-r:" + name for name in REFERENCES]
    subprocess.run(command + [str(path) for path in sorted(CLIENT.glob("*.cs"))], check=True)
    return output

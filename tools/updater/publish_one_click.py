#!/usr/bin/env python3
"""Double-click to publish the local NewEarth client's mod files to OSS."""

import sys
import traceback

from publish import main


def run():
    """先把失败原因打印出来再返回，否则窗口会在显示原因之前关闭。"""
    try:
        main()
        return 0
    except SystemExit as stopped:
        if not isinstance(stopped.code, str):
            return stopped.code or 0
        print("\n发布失败：" + stopped.code, file=sys.stderr, flush=True)
    except KeyboardInterrupt:
        print("\n已取消，线上版本没有改变", file=sys.stderr, flush=True)
    except (OSError, ValueError, RuntimeError) as error:
        print("\n发布失败：" + str(error), file=sys.stderr, flush=True)
    except Exception:  # noqa: BLE001 - 没料到的错误也要留在窗口里
        traceback.print_exc()
    return 1


if __name__ == "__main__":
    status = run()
    if len(sys.argv) == 1 and sys.stdin.isatty():
        try:
            input("\n按 Enter 关闭窗口…")
        except (EOFError, KeyboardInterrupt):
            pass
    sys.exit(status)

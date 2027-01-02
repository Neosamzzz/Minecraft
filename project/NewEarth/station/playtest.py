"""Drive repeatable checks inside a disposable local NewEarth station, never the source instance."""

import argparse
from datetime import datetime
import os
from pathlib import Path
import re
import shutil
import subprocess

STATION = Path(__file__).resolve().parent
ROOT = STATION.parents[2]
RENDER = ROOT / ".local/newearth-render"
GAME = RENDER / "station-check"
CHECK = ROOT / "build/checks/newearth/station/playtest"
MARKER = GAME / ".station-test"
QUEUE = GAME / "steps.txt"
PROPERTIES = (STATION.parent / "gradle.properties").read_text("utf8")
VERSION = next(line.split("=", 1)[1].strip() for line in PROPERTIES.splitlines() if line.startswith("mod_version="))
GUIDE = dict(re.findall(r'"([^"\n]+)\|(-?[\d .-]+)"', (STATION / "StationGuide.java").read_text("utf8")))


def hydraulic_route():
    # Each fixture starts in the middle of a 2x2 GC pad. Only player input moves
    # between landings. Decimal positions prevent /tp adding half a block.
    steps = []
    for settle, x, z, yaw, floors in (
        (120, -8, 6, 18, (145, 126, 93, 65)),
        (60, -9, 2, 90, (65, 55, 44)),
        (80, 13, -8, -90, (195, 177, 164)),
        (155, -1, 324, 0, (167, 146, 123)),
        (120, -7, 243, 90, (146, 126, 116, 95, 87)),
        (90, 14, 253, 180, (87, 74, 61, 57)),
        (90, -13, 253, 180, (87, 74, 61, 57)),
        (155, 184, -33, 90, (146, 126)),
        (155, -191, 31, 90, (146, 126)),
    ):
        steps.append(f"go {settle} {x}.0 {floors[0] - 1}.90 {z}.0 {yaw} 0")
        steps.append("stand")
        steps.extend(f"platform {y}" for y in floors[1:] + floors[-2::-1])
    return "\n".join(steps)


# Moves specify settle ticks, x/y/z and yaw/pitch. Screenshots use the game framebuffer.
BOARD = """
ground
walk 22.5
look 180 -12
shot island
walk 10.5
shot lobby
walk 0.8
aim
shot up-panel
depart
walk -3.45
look 166 34
ride 500
shot coast
"""
RETURN = """
walk 0.8
aim
shot down-panel
depart guide
walk -3.45
look 178 26
ride 501
shot descent
look 165 33
ride 1040
shot return-coast
walk 0.8
look 0 0
land earth
walk 11.5
shot back
walk 20.5
look 180 -18
shot outside
"""
TRANSFER = """
walk 11.5
shot causeway
walk 17.5
area 2 45 22 102  中央大厅
shot bridge-pad
padview 0 44 22
bench bridge-pad
walk 22.4
pad 103 -8.5 145 11.5 -116
shot transfer
bench transfer
exits -11 145 11
walkx -2.5
look 180 -6
shot hall-axis
look 90 0
area -13 146 11 103  太空电梯
shot hall-pad
padview -11 145 11
walkx -10.5
pad 102 0.5 44 20.5 180
exits 0 44 22
walk 14.5
shot boarding
"""
SHAFT_VIEW = """
go 115 32.5 48.0 42.5 141 16
shot coupling
look 141 48
shot shaft-earth
look 141 83
shot shaft-side
go 85 0.5 65.05 1.0 0 -9
shot lift-board
"""
# The first elevator is deliberately off the world origin, at (32, 154, -32).
# Only the check driver stages a disposable site and gives the test character supplies.
BUILD_START = """
materials
frame {body}
blocked
formed
shot construction-base
focus
shot construction-empty
openbuild
manifest
shot construction-bill
pay drag 7 0
count 64
feed
count 8745
pay pick 10 10
pay one 0 9
count 8746
pay place 0 3
count 8752
pay place 10 0
pay shift 8 0
pay shift 9 0
pay zone 1 0
pay shift 11 0
count 8752
pay zone 3 0
pay shift 11 0
count 8815
pay shift 12 0
count 8831
pay zone 1 0
hopper start
count 8832
hopper check
close
framefill
partial
shot construction-section
openbuild
manifest
shot construction-progress
close
"""
BUILD_FINISH = """
partial
finishbill
ready
focus
shot construction-final
openbuild
manifest
shot construction-ready
close
freight ground
"""
BUILD_TRAVEL = """
board
walk -31.2
walkx 33.35
aim
depart
freight locked
look 177 16
ride 600
ride 1100
shot construction-approach
ride 1410
land orbit
walk 9.5
remodel
open 4 45 9 WEST
checkhold
shot construction-hold
close
freight orbit
shot construction-dock
walk 0.8
walkx 1.35
aim
depart
look 170 25
transitfloor remove
ride 490
ride 1045
transitfloor restore
shot construction-descent
ride 1400
land surface
walk -21.5
freight return
"""
ROUTES = {
    "build-start": BUILD_START.format(body="earth"),
    "build-moon": BUILD_START.format(body="moon"),
    "build-finish": BUILD_FINISH,
    "build-ride": BUILD_TRAVEL,
    "build-route": "frame moon\nblocked\nfocus\nswitch\nprojected DEPART\nshot construction-route\nprojected CAPTURE\n"
                   "shot construction-berth\nswitched",
    "build-docked": "switched",
    "build-saved": "materials\nready\nfreight saved",
    "build-sample": BUILD_START.format(body="coast") + "sample\ncount 71620\nfocus\nopenbuild\nmanifest\nshot construction-sample\nclose",
    "build-submit": "partial\nremodel\nopenbuild\nmanifest\nshot construction-sample\npay drag 28 0\n"
                    + "".join(f"pay shift {i} 0\n" for i in range(29, 36))
                    + "ready\nshot construction-ready\npay pick 8 16\npay place 0 16\nclose\nreturned\nfreight ground",
    "transit": """
go 100 0.5 44.0 9.5 0 0
stand
luggage
""" + TRANSFER,
    "hall": """
go 200 -8.5 145.0 11.5 -116 -5
stand
bench transfer-stable
bench transfer-stable
shot hall-west
go 50 -2.5 145.0 11.5 90 0
shot hall-pad
padview -11 145 11
bench hall-pad
look 180 -6
shot hall-axis
bench hall-axis
""",
    "shaft-view": SHAFT_VIEW,
    "pad-views": """
go 100 0.5 44.0 17.5 0 0
shot bridge-pad
padview 0 44 22
padview 0 44 22 bridge-recovery
go 60 -2.5 145.0 11.5 90 0
shot hall-pad
padview -11 145 11
padview -11 145 11 hall-recovery
go 65 0.5 177.05 -2.9 180 -12
""",
    "walkway": """
go 100 0.5 44.0 10.5 90 0
stand
walkx -7.5
walk 2.0
walkx -9.0
platform 55
platform 65
walkx -8.0
walk 6.0
platform 93
platform 126
platform 145
walk 1.0
walkx 0.5
look 180 -6
shot hall-on-foot
walkx -8.0
walk 6.0
platform 126
platform 93
platform 65
walk 2.0
walkx -9.0
platform 55
platform 44
walkx -7.5
walk 10.5
walkx 0.5
look 180 0
shot berth-on-foot
""",
    "pads": """
go 120 9.5 145.0 11.5 -90 0
stand
luggage
walkx 11.5
pad 100 -5.5 65 -1.5 0
shot pad-100
walk -3.5
pad 101 9.5 145 11.5 116
shot pad-101
go 60 -8.5 145.0 -2.5 90 0
walkx -10.5
pad 111 -4.5 146 -207.5 180
shot pad-111
walk -205.5
pad 110 -8.5 145 -2.5 -60
shot pad-110
go 145 5.5 146.0 -211.5 180 0
walk -213.5
pad 113 3.5 154 -377.5 90
shot pad-113
walkx 5.5
pad 112 5.5 146 -211.5 0
shot pad-112
go 160 9.5 145.0 -2.5 -90 0
walkx 11.5
pad 121 5.5 146 208.5 0
shot pad-121
walk 206.5
pad 120 9.5 145 -2.5 60
shot pad-120
""",
    "return": "docked\n" + RETURN,
    "interrupt": BOARD,
    "recover": """
recovered
shot recovered
""",
    "elevator": BOARD + """
look 180 30
ride 820
shot clouds
ride 992
shot shutters
ride 1120
shot approach
walk 0.8
look 0 -4
ride 1410
shot berth
land orbit
shot doors
""" + TRANSFER + RETURN,
    "arrival": """
go 80 @中央大厅
shot arrival
go 68 @接驳井观察窗
shot elevator
""" + SHAFT_VIEW + """
go 90 -38.5 146 23.5 -106 1
shot junction
go 160 -260.5 155 263.5 -42 4
shot diagonal
""",
    "screens": """
go 165 3.5 177.05 5.5 159 -5
bench command
shot command
go 45 @指挥主屏
open 0 180 -11 SOUTH
shot pages
page 3
go 45 0.5 177.05 -2.9 180 -12
wall PORT
shot selected
go 60 @数据中心
shot drives
go 40 0.5 195 1 0 -9
shot capacity
go 155 @港口调度室
go 155 0.5 177.05 -2.9 180 -12
wall PORT
shot returned
go 35 @指挥主屏
open 0 180 -11 SOUTH
page 19
go 47 0.5 177.05 -2.9 180 -12
wall DECK
shot restored
""",
    "platforms": """
go 95 -8.0 144.90 6.0 18 0
stand
open -9 146 7 NORTH
area -9 146 7 中央大厅
shot lift
platform 126
area -9 127 7 货舱接收间
shot lift-cargo
platform 145
area -9 146 7 中央大厅
go 50 0.5 44 9.5 -148 1
area 2 45 6 地球地面站
shot landing-label
go 45 0.5 145 8.5 180 0
book
directory
shot directory
link
landing
""",
    "shafts": hydraulic_route(),
    "freight": """
go 155 -8.0 144.90 6.0 18 0
stand
open -9 146 7 NORTH
area -9 146 7 中央大厅
shot lift
platform 126
input
go 50 0.5 126 3 180 -7
shot cargo
go 269 @北桥中段
delivered
shot north-bridge
go 130 -36.5 146 -174.5 180 -12
shot receiving
go 70 @制造与维修间
shot workshop
go 37 41.5 146 -175.5 -90 -12
shot cpu
go 45 @合成终端
open 32 149 -180 SOUTH
shot materials
bars order
button GuiCraftAmount plus10
button GuiCraftAmount plus1
button GuiCraftAmount plus1
button GuiCraftAmount plus1
button GuiCraftAmount plus1
button GuiCraftAmount plus1
button GuiCraftAmount plus1
button GuiCraftAmount next
button GuiCraftConfirm selectCPU
shot order
button GuiCraftConfirm start
close
go 95 @仓库面板
open -45 149 -181 SOUTH
shot delivery
bars take
bars store
inventory
shot collected
close
""",
    "port": """
go 180 @港口调度室
shot vacant
go 65 45.5 147 322.5 110 -5
rocket
go 48 48 158 329 132 24
shot rocket
go 60 6.5 167 316.5 180 -14
shot telemetry
go 55 @港口调度室
bench dispatch
shot dispatch
go 159 @飞行器装卸库
bench hangar
shot hangar
go 157 @主推进器大厅
shot engine
go 45 0.5 87.05 257.5 180 -9
shot section
""",
    "rooms": """
go 159 @领航员舱
shot cabin
go 64 @观星套房
shot suite
go 68 @水培花园
shot garden
go 159 @光伏储能机房
shot energy
go 60 187.5 146 -40.5 180 -13
shot grid
go 60 @光伏观测廊
shot solar
go 164 @制氧充装间
shot oxygen
""",
    "surfaces": "".join(f"surface {key}\nshot surface-{key}\nlook 180 -18\nshot horizon-{key}\n" for key in
                        ("moon", "mars", "europa", "venus", "titan", "enceladus", "earth")),
    "planet-light": """
sky earth
arrived earth
go 180 0.5 50 24 25 -40
shot bounce-ring
go 100 1.5 44 25.5 -17 -40
shot bounce-earth
sky mars
stage DEPART 0.78
shot bounce-away
arrived mars
go 40 1.5 44 25.5 -17 -40
shot bounce-mars
go 70 0.5 50 24 25 -40
shot bounce-mars-ring
""",
    "orbit": """
sky saturn
arrived saturn
go 166 @南窗 · 行星环
shot saturn
go 162 @星图与通信厅
shot projector
sky mars
arrived mars
go 160 @西侧外景
shot mars
sky earth
arrived earth
""",
    "voyage": """
go 160 @接驳井观察窗
shift
stage RELEASE .85
shot voyage-release
stage CAPTURE .3
shot voyage-capture
stage DOCKED 0
go 160 @主推进器大厅
sky mars
stage DEPART .4
shot voyage-drive
arrived mars
go 160 -120 60 380 -128 8
sky earth
stage DEPART .4
shot voyage-plume
arrived earth
""",
    "projection": """
ground
go 60 6.5 69.0 11.3 163 -12
hologram
projected DOCKED
shot projection-docked
projected WAITING
shot projection-waiting
projected DEPART
shot projection-shift
projected CAPTURE
shot projection-capture
projected DOCKED
projected WAITING
shot projection-route
projected DEPART
projected APPROACH
shot projection-approach
projected CAPTURE
shot projection-arrival
""",
    "chart": """
go 160 0.5 177.0 8.5 180 3
shot chart-docked
bench chart-docked
chart
charted WAITING
go 40 -5.5 177.0 -4.5 -45 4
shot chart-waiting
charted DOCKED
sky moon
stage DEPART .7
shot chart-moon
arrived moon
go 60 7.7 177.0 3.1 110 3
sky saturn
stage APPROACH .3
shot chart-route
arrived saturn
shot chart-saturn
bench chart-saturn
go 60 0.5 177.0 8.5 180 3
sky kepler22b
cruising
shot chart-stars
arrived kepler22b
sky earth
arrived earth
shift
stage APPROACH .2
shot chart-shift
stage DOCKED 0
""",
    "warp": """
go 160 @北窗 · 母星
sky proxima_b
cruising
shot warp-ahead
arrived proxima_b
go 160 @南窗 · 行星环
sky kepler22b
cruising
shot warp-astern
arrived kepler22b
go 160 @西侧外景
sky earth
cruising
shot warp-abeam
arrived earth
jump 7
shot warp-7
jump 9
shot warp-9
jump 10
shot warp-10
""",
}


def init_profile(source):
    if GAME.exists():
        if GAME.resolve() != GAME or not MARKER.is_file() or not (GAME / ".isolated").is_file():
            raise SystemExit(f"Refusing to use unmarked directory {GAME}")
        return
    if not (source / ".isolated").is_file() or source == GAME:
        raise SystemExit("Provide an isolated reference instance using --source")
    args = (source / "preview.args").read_text("utf8")
    old = str(source).replace("\\", "\\\\")
    if args.count(old) != 1 or "-Dnewearth.station=true" not in args:
        raise SystemExit("Expected the standalone station preview launch arguments")
    GAME.mkdir()
    for folder in ("config", "mods", "resourcepacks", "shaderpacks"):
        if (source / folder).is_dir():
            shutil.copytree(source / folder, GAME / folder, ignore=shutil.ignore_patterns(
                "NewEarth-Station*.jar", "qa-windows.jar", "NewEarth-[0-9]*.jar"))
    shutil.copyfile(source / "options.txt", GAME / "options.txt")
    args = args.replace(old, str(GAME).replace("\\", "\\\\"))
    (GAME / "preview.args").write_text('"-Dnewearth.station.test=true"\n' + args, "utf8")
    (GAME / ".isolated").touch()
    MARKER.touch()


def launch(options):
    home = os.environ.get("NEWEARTH_JAVA_HOME") or Path(os.environ["APPDATA"]) / ".minecraft/runtime/java-runtime-epsilon"
    java = Path(home) / "bin/java.exe"
    if not java.is_file():
        raise SystemExit("Set NEWEARTH_JAVA_HOME to the Java 25 runtime")
    os.environ["NEWEARTH_JAVA_HOME"] = str(home)
    if not options.no_build:
        subprocess.run([str(ROOT / "dependencies/GalaxySpace/gradlew.bat"), "-p", "project/NewEarth",
                        "stationPlaytest", *(["stationSurvival"] if options.survival else []), "--console", "plain"], cwd=ROOT, check=True)
    init_profile(options.source.resolve())
    args = (GAME / "preview.args").read_text("utf8").splitlines()
    home_arg = args.index('"--gameDir"') + 1
    if (args[home_arg] != '"' + str(GAME).replace("\\", "\\\\") + '"'
            or '"-Dnewearth.station.test=true"' not in args or '"-Dnewearth.station=true"' not in args):
        raise SystemExit("The test profile must point to the isolated station-check directory")
    (GAME / "ready").unlink(missing_ok=True)
    if QUEUE.exists():
        raise SystemExit("Unprocessed steps in station-check. Check that instance before restarting.")
    artifact = "NewEarth" if options.survival else "NewEarth-StationPreview"
    for path, patterns in (
            (ROOT / f"build/libs/{artifact}-{VERSION}.jar",
             ("NewEarth-[0-9]*.jar", "NewEarth-StationSurvival-*.jar", "NewEarth-StationPreview-*.jar")),
            (CHECK / f"NewEarth-StationTest-{VERSION}.jar", ("NewEarth-StationTest-*.jar",))):
        # A version bump must not load both old and new copies of the test mod.
        if not path.is_file():
            raise SystemExit(f"Missing test artifact {path}")
        for prev in (p for pattern in patterns for p in (GAME / "mods").glob(pattern)):
            if prev.name != path.name and prev.is_file() and prev.resolve() == prev:
                prev.rename(prev.with_name(prev.name + ".disabled-" + datetime.now().strftime("%Y%m%d-%H%M%S")))
        shutil.copyfile(path, GAME / "mods" / path.name)
    construction = any(c.startswith("build-") for c in options.cases)
    sample = "build-submit" in options.cases
    save = GAME / "saves" / ("NE_Construction" if construction else "NE_DoubleRing")
    if sample:
        # Use a copy so the eight-item handoff can still be played after checking it.
        if not options.reopen or not (save / "data/newearth_station_project.dat").is_file():
            raise SystemExit("Run build-sample first, then --reopen build-submit")
        copy = GAME / "saves/NE_ConstructionSample"
        if copy.exists():
            if copy.resolve() != copy or not MARKER.is_file():
                raise SystemExit("Unexpected sample save location")
            copy.rename(copy.with_name("check-sample-" + datetime.now().strftime("%Y%m%d-%H%M%S")))
        shutil.copytree(save, copy, ignore=shutil.ignore_patterns("session.lock"))
        save = copy
    if save.exists() and not options.reopen:
        if save.resolve() != save or not MARKER.is_file():
            raise SystemExit("Unexpected check save location")
        save.rename(save.with_name("check-" + datetime.now().strftime("%Y%m%d-%H%M%S")))
    elif options.reopen and not (save / "level.dat").is_file():
        raise SystemExit("No previous station check save")
    submitted = run_steps(options)
    info = subprocess.STARTUPINFO()
    info.dwFlags |= subprocess.STARTF_USESHOWWINDOW
    info.wShowWindow = subprocess.SW_HIDE
    log = CHECK / "client.log"
    print(f"Running {GAME} · {log}", flush=True)
    try:
        with log.open("wb") as out, subprocess.Popen(
            [str(java), "-Dnewearth.station.construction=" + str(construction).lower(),
             "-Dnewearth.station.sample=" + str(sample).lower(), "@preview.args"], cwd=GAME, startupinfo=info,
            stdout=subprocess.PIPE, stderr=subprocess.STDOUT
        ) as client:
            for raw in client.stdout:
                out.write(raw)
                if b"[stationtest]" in raw:
                    out.flush()
                    if b"STEP " not in raw:
                        print(raw.decode("utf8", errors="replace").rstrip(), flush=True)
            rc = client.wait()
    finally:
        (GAME / "ready").unlink(missing_ok=True)
        # If the client exited before entering the world, discard only this
        # launch's own unread request, never another caller's attached route.
        if QUEUE.is_file() and QUEUE.read_bytes() == submitted:
            QUEUE.unlink()
    data = log.read_text("utf8", errors="replace")
    if rc or "STATION PASS" not in data or any(s in data for s in (
            "STATION FAIL", "[File IO Thread/ERROR]", "Game crashed!", "Exception caught during firing event",
            "Wrong gamescreen type detected", "Debug - connected right to a non-screen tile",
            "Debug - connected left to a non-screen tile")):
        raise SystemExit(f"Playtest failed. See {log}")


def run_steps(options):
    steps = []
    for case in options.cases:
        if not case.startswith("build-") and case not in ("elevator", "interrupt", "recover", "return"):
            steps.append("station")
        for line in ROUTES[case].strip().splitlines():
            if not line.strip():
                continue
            move, _, destination = line.partition("@")
            steps.append(move + GUIDE[destination] if destination else move)
    steps.append("done stay" if options.stay else "done")
    tmp = QUEUE.with_suffix(".tmp")
    with tmp.open("x", encoding="utf8") as output:
        output.write("\n".join(steps) + "\n")
    submitted = tmp.read_bytes()
    tmp.rename(QUEUE)
    return submitted


def main():
    global GAME, MARKER, QUEUE
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("cases", nargs="*", help=" ".join(ROUTES))
    parser.add_argument("--source", type=Path, default=RENDER / "station-interior")
    parser.add_argument("--survival", action="store_true", help="Run build routes on the regular NewEarth jar")
    parser.add_argument("--no-build", action="store_true", help="Use the existing stationPlaytest artifacts")
    parser.add_argument("--reopen", action="store_true", help="Use the last check save")
    parser.add_argument("--stay", action="store_true", help="Keep client open for more checks")
    parser.add_argument("--attach", action="store_true", help="Append cases to an open check instance, then quit unless --stay")
    options = parser.parse_args()
    if options.survival:
        if not options.cases or any(not c.startswith("build-") or c in ("build-sample", "build-submit")
                                    for c in options.cases):
            parser.error("The bundled mod uses ordinary survival construction routes")
        GAME = RENDER / "station-survival-check"
        MARKER = GAME / ".station-test"
        QUEUE = GAME / "steps.txt"
    if not options.cases and not options.attach:
        options.cases = ["arrival", "screens"]
    if set(options.cases) - ROUTES.keys():
        parser.error("Available cases are " + ", ".join(ROUTES))
    if any(c.startswith("build-") for c in options.cases) and any(not c.startswith("build-") for c in options.cases):
        parser.error("Construction and tour routes use separate worlds")
    if "build-submit" in options.cases and (options.attach or not options.reopen or options.cases[0] != "build-submit"):
        parser.error("Use --reopen build-submit after build-sample")
    if "build-sample" in options.cases and (options.attach or options.reopen or len(options.cases) != 1):
        parser.error("Run build-sample alone in a new test world")
    if "interrupt" in options.cases and (options.cases[-1] != "interrupt" or options.stay):
        parser.error("interrupt must be the final case and exit the game")
    if "recover" in options.cases and (not options.reopen or options.cases[0] != "recover"):
        parser.error("After interrupt, use --reopen recover to check the saved passenger")
    if "return" in options.cases and (not options.reopen or options.cases[0] != "return"):
        parser.error("Use --reopen return with a passenger saved in the orbital cabin")
    if os.name != "nt":
        parser.error("The standalone launch profile requires Windows")
    import msvcrt
    CHECK.mkdir(parents=True, exist_ok=True)
    with (CHECK / "client.lock").open("a+b") as lock:
        lock.seek(0)
        try:
            msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        except OSError:
            if not options.attach:
                parser.error("A playtest is running. Use --attach for more cases.")
            if not MARKER.is_file() or not (GAME / "ready").is_file():
                parser.error("Wait for the open playtest to finish its current route")
            run_steps(options)
            return
        if options.attach:
            parser.error("No active playtest awaiting steps")
        launch(options)


if __name__ == "__main__":
    main()

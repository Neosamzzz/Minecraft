"""Central spine, transfer decks and the suspended bridge over the arrival concourse."""

import math

from blocks import (
    AIR,
    AIR_IN,
    ALLOY,
    AMBER,
    AQUA,
    BARS,
    BLUE,
    CLEAR,
    COBALT,
    COPPER,
    CYAN,
    DARK,
    DECK,
    FLOOR,
    FROST,
    GLASS,
    GLAZE,
    GOLD,
    GRAPHITE,
    ICE,
    INDIGO,
    LAMP,
    LINING,
    LOGISTICS,
    MESH,
    NICKEL,
    PANE,
    PORCELAIN,
    SHELF,
    SIDES,
    STEEL,
    STRUT,
    TIN,
    TRIM,
    WALL,
    E,
    N,
    S,
    W,
    block,
    border,
    box,
    disk,
    display,
    network,
    bus,
    fit,
    light,
    line,
    put,
    sign,
    stair,
    strip,
)
from kit import (
    DOORS,
    console,
    cross,
    link,
    locker,
    platform,
    portal,
    shaft,
    shell,
    tube,
)


def boarding():
    """The moving car arrives on axis. Look along the causeway at the ring,
    or take the west hydraulic lift to the original GC transfer floor.
    """
    box(ALLOY, -4, 43, 6, 4, 49, 26)
    box(AIR_IN, -3, 44, 7, 3, 48, 25)
    box(FLOOR, -3, 43, 7, 3, 43, 25)
    box(GLAZE, -3, 44, 26, 3, 48, 26)
    box(CLEAR, -2, 49, 12, 2, 49, 24)
    box(CLEAR, -1, 43, 14, 1, 43, 19)
    for s in SIDES:
        box(GLAZE, s * 4, 44, 13, s * 4, 48, 25)
        box(CYAN, s * 2, 43, 7, s * 2, 43, 20)
        for z in (8, 12, 20, 25):
            box(STEEL, s * 4, 44, z, s * 4, 48, z)
            box(LAMP, s * 3, 49, z - 1, s * 3, 49, z)
            put(LAMP, s * 2, 43, z)
        box(GRAPHITE, s * 2, 44, 6, s * 2, 47, 6)
        strip(s * 2, 46, 6, WALL[S], 0x60E5E3)
    box(AIR, -1, 44, 6, 1, 47, 6)
    for x in range(-1, 2):
        for y in range(44, 48):
            DOORS.add((x, y, 6))
    sign(-2, 45, 6, S, "太空电梯")
    sign(2, 45, 6, S, "地球地面站")
    # This branch also keeps the berth reachable on foot with both pads offline.
    box(ALLOY, -9, 43, 3, -6, 48, 12)
    box(AIR_IN, -8, 44, 2, -7, 47, 11)
    box(ALLOY, -6, 43, 8, -4, 48, 12)
    box(AIR_IN, -7, 44, 9, -4, 47, 11)
    box(LAMP, -8, 48, 5, -7, 48, 5)
    box(LAMP, -6, 48, 9, -6, 48, 11)
    sign(-5, 45, 12, N, "检修通道")
    sign(4, 45, 10, W, "中央大厅")
    platform(0, 44, 22, 102, 103, "中央大厅", face=N, arrival=180)


def lower_spine():
    # Hollow 13x13 coupling aperture; nothing underneath the default GC arrival block.
    for y in range(44, 64):
        ring = 10 + (2 if y in (44, 45, 55, 56, 60, 61) else 0)
        border(STRUT if ring > 10 else STEEL, -ring, y, -ring, ring, y, ring)
        if ring > 10:
            border(ALLOY, -11, y, -11, 11, y, 11)
        for s in SIDES:
            box(STRUT, 8 * s, y, -9, 10 * s, y, 9)
            box(STRUT, -9, y, 8 * s, 9, y, 10 * s)
            cap = LAMP if y % 4 == 0 else AQUA
            for p in (-5, 5):
                put(cap, p, y, 10 * s)
                put(cap, 10 * s, y, p)
            for draw in (cross("x"), cross("z")):
                draw(STEEL, 7 * s, y, -2, 10 * s, y, 2)
                draw(GOLD if y % 6 < 2 else NICKEL, 7 * s, y, -1, 7 * s, y, 1)
                if 47 <= y <= 53:
                    draw(ALLOY, 11 * s, y, -2, 11 * s, y, 2)
                    draw(COPPER, 12 * s, y, -1, 12 * s, y, 1)
    # The hydraulic well is installed after the support bands.
    for r, y, h, m in (
        (24, 61, 2, STEEL),
        (26, 63, 2, TIN),
        (25, 65, 1, CYAN),
        (24, 66, 1, STEEL),
        (18, 74, 2, TRIM),
        (16, 76, 1, DARK),
    ):
        disk(m, 0, y, 0, r, r - 3, h)
    for i in range(12):
        a = i * math.pi / 6
        u, v = math.cos(a), math.sin(a)
        line(STRUT, round(10 * u), 60, round(10 * v), round(24 * u), 64, round(24 * v), 1)
        line(NICKEL, round(14 * u), 74, round(14 * v), round(23 * u), 66, round(23 * v), 1)
        put(LAMP, round(25 * u), 65, round(25 * v))
    # Brake bands and the four open guides. The core shaft remains visible from service level.
    for y in range(75, 124):
        r = 11 + max(0, (y - 108) // 3)
        disk(STEEL, 0, y, 0, r, r - 1, octagon=True)
        for s in SIDES:
            for draw in (cross("x"), cross("z")):
                draw(TIN, s * r, y, -3, s * (r + 1), y, 3)
                draw(GLAZE, s * r, y, -1, s * (r + 1), y, 1)
                if y % 6 < 2:
                    draw(LAMP, s * (r + 1), y, 0, s * (r + 1), y, 0)
            for t in SIDES:
                box(NICKEL, s * 8, y, t * 8, s * 9, y, t * 9)
                put(CYAN if y % 5 else LAMP, 9 * s, y, 9 * t)
    for y, r in ((78, 14), (87, 13), (105, 14), (115, 17), (122, 21)):
        disk(STRUT, 0, y, 0, r, 11, 2, True)
        disk(COPPER, 0, y + 2, 0, r - 1, 11, 1, True)
        for s in SIDES:
            for t in SIDES:
                box(STEEL, s * (r - 3), y - 1, t * 6, s * r, y + 3, t * 8)
                box(GOLD, s * r, y, t * 6, s * r, y + 1, t * 8)
    for y in range(119, 144):
        r = 17 + (y - 119) // 2
        disk(ALLOY if y % 5 == 0 else STEEL, 0, y, 0, r, r - 2, 1, True)
        if 133 <= y <= 135:
            disk(AMBER if y == 134 else STRUT, 0, y, 0, r + 1, r, 1, True)
    shell("transfer")
    # From the old GC landing, look down the clear well to the live berth.
    box(CLEAR, -4, 60, -4, 4, 64, 4)
    box(AIR, -4, 60, -4, 4, 63, 4)
    for s in SIDES:
        for t in SIDES:
            x, z = 6 * s, 6 * t
            box(STEEL, x, 31, z, x + s, 43, z + t)
            box(COPPER, x + s, 31, z, x + s, 62, z)
            box(LINING, x, 31, z + t, x, 63, z + t)
            for h in (34, 39, 45, 50, 55, 60):
                put(LAMP, x, h, z + t)
        for r in (-3, 3):
            box(ALLOY, 7 * s, 31, r, 7 * s, 63, r)
            for h in range(32, 64, 4):
                put(LAMP, 7 * s, h, r)
    # The GC base occupies its two invisible head blocks. Keep the landing
    # cell at (0,65,0) clear of both when the player transfers dimensions.
    box(CLEAR, -1, 64, -1, 1, 64, 1)
    put(block("gc:space_station_base"), 4, 64, -3)
    box(AIR_IN, 4, 65, -3, 4, 67, -3)
    platform(-6, 65, -4, 100, 101, "中央大厅")
    shaft(-10, 1, {44: "电梯接驳廊", 55: "井壁检修", 65: "稳定环"}, E, COBALT)
    # An enclosed inspection slit on the side of the coupling well.
    box(STEEL, -8, 43, 0, -7, 60, 4)
    box(FROST, -7, 45, 1, -7, 59, 3)
    for h in (44, 55):
        box(AIR_IN, -8, h, 1, -8, h + 2, 2)
        box(TIN, -8, h - 1, 1, -8, h - 1, 2)
    boarding()
    put(block("ne:safety_winch", S), -8, 65, -8)
    for i in (1, 4, 7):
        locker(i, 65, -7)
    console(7, 65, 0, W, "ne:environment_monitor", page="LIFT")
    sign(0, 67, -8, S, "稳定环")
    box(GRAPHITE, -5, 65, 7, 5, 70, 7)
    display(0, 66, 7, N, "LIFT", 7, 4)
    for s in SIDES:
        sign(s * 4, 66, 7, N, "电梯接驳区")
    shell("maint", "ew")
    box(GLASS, -13, 93, -7, -11, 101, 7)
    box(CLEAR, -20, 92, -7, -15, 92, 7)
    box(AIR_IN, -20, 91, -7, -15, 91, 7)
    box(MESH, -20, 90, -7, -15, 90, 7)
    console(-22, 93, -4, E)
    locker(-23, 93, 5, E)
    put(block("ne:safety_winch", W), -14, 94, -7)
    # The freight gallery and its underside are distinct from the public arrival floor.
    shell("freight")
    box(GRAPHITE, -10, 126, -9, 10, 131, -8)
    box(LAMP, -10, 131, -8, 10, 131, -8)
    display(0, 128, -8, S, "CARGO", 7, 4)
    # The centre unloader has its own line to the north. Mixing it with the
    # side buffers would stop both local deliveries when the bridge unloads.
    put(block("gc:cargo", 4 + S), 0, 127, -8)
    sign(-2, 127, -8, S, "北厅转运")
    sign(2, 127, -8, S, "分拣线")
    for s in SIDES:
        for i in range(5, 10):
            fit(block("sd:compdrawers"), i * s, 128, -8, "drawer", WALL[S])
            fit(block("sd:compdrawers"), i * s, 129, -8, "drawer", WALL[S])
            put(LOGISTICS, i * s, 126, -8)
        put(block("sd:controller", WALL[S]), 7 * s, 127, -8)
        fit(LOGISTICS, 7 * s, 126, -8, "pipe", 1, 3)
        put(block("gc:cargo", 4 + S), 5 * s, 127, -8)
        fit(LOGISTICS, 5 * s, 126, -8, "pipe", 1, 1)
        sign(5 * s, 130, -8, S, "西侧暂存" if s < 0 else "东侧暂存")
        bus(7 * s, 127, -9, S, "storage")
        network(8 * s, 127, -9)
        network(9 * s, 127, -9)
        bus(9 * s, 127, -8, S, "terminal")
        network(9 * s, 128, -9, S, "energy_acceptor")
        put(block("ne:power_panel", S), 9 * s, 129, -9)
    # The east ME intake buffers deliveries. Four independent 32-bucket columns.
    network(8, 127, -8, S, "interface", "intake")
    for x in (-4, -3, 3, 4):
        for y in (126, 127):
            put(block("gc:fluid_tank"), x, y, -8)
    # One intake per column. Keep the four landing buffers independent of ME writes.
    for s in SIDES:
        # GC simulates a drain against the bottom tank but validates the actual
        # typed drain against the tapped block. Never mount the bus on the top tank.
        for i in (3, 4):
            network(s * i, 126, -9, S, "cable_bus", 241)
        network(s * 4, 127, -9)
        for i in (5, 6):
            network(s * i, 127, -9)
        bus(s * 6, 127, -8, S, "fluid")
    for i in range(12, 168):
        box(STEEL, -2, 130, -i, 2, 130, -i)
        box(STRUT, -2, 132, -i, 2, 132, -i)
        for s in SIDES:
            put(COPPER, s, 131, -i)
            put(NICKEL, 2 * s, 131, -i)
            if i % 12 < 2:
                box(TIN, 2 * s, 129, -i, 2 * s, 133, -i)
                put(LAMP, 2 * s, 129, -i)
    box(ALLOY, 11, 126, -3, 11, 130, 3)
    display(11, 127, 0, W, "LIFT", 5, 3)
    box(FLOOR, -14, 92, 5, -6, 92, 9)
    box(AIR_IN, -14, 93, 5, -6, 97, 9)
    link("x", -13, -6, 93, 7, 1, GOLD)
    # Allow access to the shaft at the intermediate service landing.
    box(AIR_IN, -9, 93, 3, -6, 97, 9)
    box(FLOOR, -9, 92, 3, -6, 92, 9)


def galleries():
    for n, s in enumerate(SIDES, 1):
        shell("lookout" + str(n), "nsew", True, False)
        # Projected glass floor, chamfered window bay and reclined seating.
        box(AIR, s * 25, 139, -11, s * 34, 141, 9)
        box(CLEAR, s * 25, 142, -11, s * 34, 142, 9)
        for z in range(-11, 11, 5):
            box(ALLOY, s * 24, 142, z, s * 34, 142, z)
            put(LAMP, s * 32, 142, z)
        # Recessed observation floor stays flush with the stair landing.
        for p in (-12, 10):
            box(GLAZE, 25 * s, 143, p, 34 * s, 151, p)
        # Steps down on either side. A level bridge crosses above the middle.
        for z in (-8, 7):
            box(ALLOY, s * 20, 141, z - 2, s * 24, 142, z + 2)
            box(AIR_IN, s * 20, 143, z - 2, s * 24, 149, z + 2)
            for step in range(2):
                box(
                    stair(W if s > 0 else E),
                    s * (22 + step),
                    144 - step,
                    z - 2,
                    s * (22 + step),
                    144 - step,
                    z + 2,
                )
                box(STEEL, s * (22 + step), 143 - step, z - 2, s * (22 + step), 143 - step, z + 2)
            box(FLOOR, s * 20, 144, z - 2, s * 21, 144, z + 2)
        tube("x", s * 21, s * 43, 145, 0, 2, CYAN, 5, DECK)
        box(AIR_IN, s * 20, 145, -2, s * 43, 149, 2)
        for x in range(24, 35):
            for k in (-3, 3):
                box(AIR_IN, s * x, 145, k, s * x, 149, k)
                put(PANE, s * x, 145, k)
            put(CLEAR, s * x, 144, 0)
        # Side stair and upper gallery. Each landing is connected to the command deck.
        for i in range(19):
            z = 13 - i
            y = 145 + i
            box(AIR_IN, s * 16, y, z, s * 19, y + 4, z)
            box(stair(N), s * 16, y, z, s * 19, y, z)
            box(ALLOY, s * 16, y - 1, z, s * 19, y - 1, z)
            put(ALLOY, s * 15, y, z)
            put(PANE, s * 15, y + 1, z)
            if i % 4 == 0:
                put(COBALT, s * 15, y, z)
        box(ALLOY, s * 15, 163, -15, s * 20, 163, -6)
        box(AIR_IN, s * 15, 164, -15, s * 20, 169, -6)
        # A continuous exterior wall and ceiling above the rising stair, with a
        # supported intermediate landing at the same elevation as the upper bridge.
        for i in range(9, 19):
            z, y = 13 - i, 145 + i
            box(ALLOY, s * 20, y, z, s * 20, y + 5, z)
            box(GLAZE, s * 20, y + 1, z, s * 20, y + 3, z)
            box(LINING, s * 15, y + 5, z, s * 20, y + 5, z)
        box(ALLOY, s * 15, 155, -14, s * 20, 155, 3)
        box(AIR_IN, s * 15, 156, -14, s * 16, 159, -7)
        box(AIR_IN, s * 15, 156, -6, s * 15, 159, 2)
        box(PANE, s * 14, 156, -8, s * 14, 156, 3)
        box(LINING, s * 14, 155, -9, s * 14, 155, 3)
        for z in (-11, -4, 2):
            box(PORCELAIN, s * 14, 154, z, s * 15, 154, z)
        # Continue the flight on its outer three lanes.
        for i in range(10, 19):
            z, y = 13 - i, 145 + i
            box(AIR_IN, s * 16, y, z, s * 19, y + 4, z)
            box(stair(N), s * 16, y, z, s * 19, y, z)
            box(ALLOY, s * 16, y - 1, z, s * 19, y - 1, z)


def north_window():
    """Two panoramic windows, each seated behind an angled, three-block inner liner.
    The public path itself is solid all the way through the centre of the air bridge."""
    box(ALLOY, -20, 145, -16, 20, 161, -16)
    for s in SIDES:
        box(AIR, s * 6, 139, -24, s * 14, 143, -5)
        box(AIR, s * 6, 133, -24, s * 14, 138, -12)
        box(GRAPHITE, 5 * s, 144, -15, 15 * s, 144, -5)
        box(CLEAR, s * 7, 144, -14, s * 13, 144, -7)
        for x in (6, 14):
            box(ALLOY, s * x, 144, -14, s * x, 144, -6)
        # Corners are chamfered into the jambs rather than using horizontal floating banners.
        for h in range(9):
            cut = max(0, 2 - min(h, 8 - h))
            left, right = 6 + cut, 15 - cut
            box(PORCELAIN, 4 * s, 145 + h, -16, 17 * s, 145 + h, -15)
            box(GRAPHITE, (left - 1) * s, 145 + h, -16, (right + 1) * s, 145 + h, -15)
            if 0 < h < 8:
                box(GLAZE, left * s, 145 + h, -16, right * s, 145 + h, -16)
                box(AIR_IN, left * s, 145 + h, -15, right * s, 145 + h, -15)
        box(SHELF, 6 * s, 153, -14, 15 * s, 153, -14)
        # Low kick plates, with one exposed joint for each load-bearing buttress.
        for x in (5, 16):
            box(LINING, s * x, 145, -14, s * x, 152, -14)
            box(PORCELAIN, s * x, 145, -13, s * x, 146, -13)
            box(PORCELAIN, s * x, 151, -13, s * x, 153, -13)
            for y in range(147, 151):
                strip(x * s, y, -14, WALL[S], 0xB6F6FF, True)
        for x in range(7, 14):
            if x != 10:
                strip(s * x, 144, -6, 1, 0x7EDFEF)
        for i in range(4):
            box(ALLOY, s * (17 - i), 150 + i, -14, s * 19, 150 + i, -11)
            box(PORCELAIN, s * (17 - i), 150 + i, -10, s * 19, 150 + i, -10)
            put(stair(W if s < 0 else E, True), s * (16 - i), 150 + i, -10)
        # The stair and window belong to the same load path.
        box(ALLOY, 17 * s, 145, -15, 20 * s, 149, -11)
        box(LINING, 17 * s, 145, -10, 19 * s, 149, -10)
    # Three concentric octagonal rims, a broad clear throat and two recessed strips.
    for j, mat in enumerate((GRAPHITE, ALLOY, PORCELAIN)):
        z = -16 + j
        for h in range(9):
            w = 3 if h < 5 else max(0, 7 - h)
            box(mat, -4, 145 + h, z, 4, 145 + h, z)
            if w:
                box(AIR_IN, -w, 145 + h, z, w, 145 + h, z)
        box(FLOOR, -3, 144, z, 3, 144, z)
        for s in SIDES:
            put(ALLOY, s * 3, 144, z)
            put(stair(W if s < 0 else E, True), s * 3, 150, z)
            put(stair(W if s < 0 else E, True), s * 2, 151, z)
            if j == 1:
                for y in (146, 147, 148, 149):
                    strip(s * 4, y, z, WALL[E if s < 0 else W], 0x98F4FF)
    for x in range(-2, 3):
        strip(x, 152, -14, WALL[S], 0xB3F8FF)


def suspended_gallery():
    """A glazed, occupied bridge with a continuous belly and returns onto both stairs."""
    box(ALLOY, -15, 154, -15, 15, 155, -9)
    box(GRAPHITE, -14, 154, -15, 14, 154, -10)
    box(AIR_IN, -15, 156, -15, 15, 159, -10)
    box(ALLOY, -15, 156, -9, 15, 160, -9)
    box(GRAPHITE, -14, 156, -9, 14, 159, -9)
    box(GLAZE, -13, 156, -16, 13, 159, -16)
    for i in (-10, -5, 0, 5, 10):
        box(FROST, i - 2, 157, -9, i + 2, 159, -9)
        box(PORCELAIN, i - 2, 156, -9, i + 2, 156, -9)
        box(ALLOY, i - 2, 160, -13, i + 2, 160, -10)
        box(LINING, i - 1, 156, -12, i + 1, 156, -12)
        display(i, 157, -12, S, ("AIR", "GRID", "DECK", "ORBIT", "PORT")[i // 5 + 2], 3, 2)
        strip(i, 159, -13, 0, 0xD9F6FF)
    for i in (-12, -6, 6, 12):
        box(LINING, i, 157, -9, i, 159, -9)
    for s in SIDES:
        box(ALLOY, 15 * s, 155, -14, 17 * s, 155, -10)
        box(AIR_IN, 14 * s, 156, -14, 17 * s, 159, -10)
        box(PORCELAIN, 13 * s, 156, -9, 15 * s, 160, -9)
        box(LINING, 14 * s, 155, -9, 18 * s, 155, -9)
        box(PORCELAIN, 4 * s, 154, -8, 13 * s, 154, -8)
        box(SHELF, 4 * s, 153, -8, 13 * s, 153, -8)
        for x in range(5, 13):
            strip(x * s, 155, -9, WALL[S], 0xC2E8FA)
    for x in range(-3, 4):
        strip(x, 154, -9, WALL[S], 0x7DE6F9)
    # Continuous floor and ceiling ribs clearly mark the public northbound axis.
    box(LINING, -3, 154, -8, 3, 154, -8)
    box(ALLOY, -14, 160, -8, 14, 162, 15)
    for s in SIDES:
        for step in range(5):
            x = (10 + step) * s
            box(PORCELAIN, x, 160 - step, -8, x, 160, 15)
        box(DARK, 11 * s, 159, -8, 11 * s, 159, 15)
        box(SHELF, 9 * s, 159, -8, 9 * s, 159, 15)
        for x in (4, 8):
            for z in range(-8, 16):
                if z in (-8, 0, 8, 15):
                    put(LINING, s * x, 160, z)
                else:
                    strip(x * s, 160, z, 0, 0xDAF3FF, True)
        for z in (-7, 1, 9):
            box(LINING, s * 10, 159, z, s * 12, 159, z)
            box(PORCELAIN, s * 12, 158, z, s * 13, 158, z)
    box(FLOOR, -2, 160, -8, 2, 160, 15)
    box(LINING, -1, 160, -8, 1, 160, 15)
    box(GRAPHITE, -11, 155, -8, 11, 159, -8)
    display(0, 155, -8, S, "DECK", 9, 5)
    for s in SIDES:
        display(8 * s, 156, -8, S, "LIFT" if s < 0 else "PORT", 5, 3)


def concourse():
    shell("atrium", "nsew", False, False)
    box(FLOOR, -20, 144, -15, 20, 144, 15)
    box(ALLOY, -3, 144, -15, 3, 144, 15)
    for s in SIDES:
        box(GRAPHITE, 4 * s, 144, -15, 4 * s, 144, 15)
        box(LINING, 5 * s, 144, -15, 5 * s, 144, 14)
        box(ALLOY, 6 * s, 144, -1, 20 * s, 144, 1)
        box(ALLOY, s * 20, 145, -15, s * 20, 161, 15)
        for z in (-12, -4, 4, 12):
            box(PORCELAIN, s * 19, 145, z, s * 19, 158, z)
            box(GLAZE, s * 20, 147, z + 1, s * 20, 152, min(15, z + 6))
        # Each destination has one console and one small route plate built into
        # its back. Nothing stands in front of the doors or the common path.
        face = E if s < 0 else W
        box(GRAPHITE, 12 * s, 145, 2, 12 * s, 148, 5)
        display(12 * s, 146, 3, face, "CARGO" if s < 0 else "PORT", 3, 2)
        put(block("ne:environment_monitor" if s < 0 else "ne:dock_beacon", face), 12 * s, 145, 3)
        sign(12 * s, 146, 5, S, "北厅" if s < 0 else "航天港")
        for z in range(-14, 16):
            if z % 8 in (2, 3, 4, 5, 6):
                strip(s * 4, 144, z, 1, 0xAAE0EB, True)
    portal("z", 16, 145, 0, 3, GOLD, 6)
    galleries()
    north_window()
    suspended_gallery()
    for x in (-15, -10, -5, 0, 5, 10, 15):
        for z in (-12, -6, 0, 6, 12):
            for y in (147, 152, 157):
                light(x, y, z)
    platform(-11, 145, -3, 110, 111, "北厅", -1, E, arrival=-60, offset=-1)
    platform(11, 145, -3, 120, 121, "航天港", face=W, arrival=60, offset=-1)
    platform(11, 145, 11, 101, 100, "稳定环", face=W, arrival=116, offset=-1)
    platform(-11, 145, 11, 103, 102, "太空电梯", -1, E, arrival=-116, offset=1)
    for x in (-8, 8):
        box(ALLOY, x, 145, 15, x, 149, 15)
        display(x, 146, 15, N, "LIFT" if x < 0 else "FLEET", 3, 2)
        put(LAMP, x, 149, 15)

    # North diagonals start at the circumferential gallery, leaving the axial view clear.
    for s in SIDES:
        for t in (1,):
            link("z", t * 16, t * 31, 145, s * 12, 2, CYAN)
            link("x", s * 12, s * 34, 145, t * 29, 2, CYAN)
            box(AIR_IN, s * 10, 145, t * 27, s * 14, 149, t * 31)
            box(FLOOR, s * 10, 144, t * 27, s * 14, 144, t * 31)
            box(AIR_IN, s * 28, 145, t * 27, s * 35, 149, t * 31)
            box(FLOOR, s * 28, 144, t * 27, s * 35, 144, t * 31)
        # No opaque window mullions on the centreline. Connect a continuous forward rail.
        box(ALLOY, 5 * s, 144, -16, 18 * s, 144, -16)
        box(TIN, 5 * s, 143, -16, 18 * s, 143, -16)
    # Portico to the transit pads. Rear interfaces are kept out of the main sightline.
    shaft(-9, 5, {65: "稳定环", 93: "主轴检修舱", 126: "货舱接收间", 145: "中央大厅"}, N)
    box(AIR_IN, -9, 65, 2, -8, 68, 4)
    box(ALLOY, -9, 64, 3, -8, 64, 4)
    box(AIR_IN, -9, 126, 1, -8, 129, 4)
    box(AIR_IN, -9, 145, 1, -8, 148, 4)
    box(FLOOR, -9, 144, 1, -8, 144, 3)
    box(ALLOY, -10, 145, 3, -10, 147, 3)
    sign(-10, 146, 3, N, "主轴升降井")


def server_room():
    shell("relay", "ew", True, False)
    for s in SIDES:
        x, face = 3 * s, W if s > 0 else E
        box(ALLOY, x, 195, -5, x, 200, 5)
        box(STEEL, x + s, 195, -5, x + s, 200, 5)
        box(LAMP, x, 200, -5, x, 200, 5)
        box(GRAPHITE, x - s, 194, -6, x - s, 194, 6)
        box(LAMP, x - s, 201, -6, x - s, 201, 6)
        for k in range(-5, 6):
            network(x + s, 196, k)
        # Two separate rows of existing ME drives. Depth is for cables, never hidden drives.
        for bank in (-4, -1, 2):
            for z in (bank, bank + 1):
                for h in range(196, 200):
                    network(x, h, z, face, "drive", 2 + (h + z + s) % 7)
        for z, part in ((-5, "terminal"), (4, "craft")):
            bus(x, 196, z, face, part)
            network(x, 197, z, face, "cell_workbench")
        network(x + s, 195, 5, face, "energy_acceptor")
        put(block("ne:power_panel", face), x + s, 195, 6)
        box(GLAZE, x, 196, 5, x, 199, 5)
        strip(x, 199, -5, WALL[face], 0x80FFEA)
    box(GRAPHITE, -3, 195, 8, 3, 200, 8)
    display(0, 197, 8, N, "DATA", 7, 3)
    fit(block("ne:dock_beacon", N), 0, 196, 8, "beacon", "通信塔 Y195")
    sign(0, 196, -9, S, "数据中心")


def upper_spine():
    for y in range(163, 210):
        r = max(9, 23 - (y - 163) // 3)
        if y in (164, 174, 175, 192, 193, 205, 206, 207):
            disk(TIN, 0, y, 0, r + 2, max(1, r - 3), octagon=True)
        else:
            disk(STEEL if y % 6 else NICKEL, 0, y, 0, r, r - 1, octagon=True)
        for s in SIDES:
            if y % 7 in (0, 1):
                for k in (-4, 0, 4):
                    put(LAMP, r * s, y, k)
                    put(AMBER, k, y, r * s)
    # Remove only the sector of the outer shell between the bridge glazing and space.
    # Leave a structural sill below each opening, clear the sight line above it.
    for y, start in ((164, 10), (177, 9)):
        for j in range(8):
            width = start - max(0, abs(3 - j) - 1)
            box(AIR, -width, y + j, -28, width, y + j, -19 if y == 164 else -14)
    shell("command", "ns", False, False)
    box(GLAZE, -13, 165, -6, 13, 171, -6)
    box(ALLOY, -14, 164, -18, 14, 172, -18)
    for h in range(7):
        w = 12 - max(0, abs(h - 3) - 1)
        box(GLAZE, -w, 165 + h, -18, w, 165 + h, -18)
    for x in (-11, -4, 4, 11):
        box(FLOOR, x, 165, -18, x, 171, -18)
        box(LINING, x, 164, -17, x, 171, -17)
        box(PORCELAIN, x, 170, -16, x, 172, -16)
        put(SHELF, x, 169, -16)
    box(PORCELAIN, -13, 172, -17, 13, 172, -16)
    box(CLEAR, -12, 162, -9, 12, 163, -7)
    for s in SIDES:
        box(AIR_IN, s * 15, 164, -15, s * 20, 169, -6)
        box(ALLOY, s * 15, 163, -15, s * 20, 163, -6)
        box(GLAZE, s * 21, 164, -15, s * 21, 169, -6)
        box(STEEL, s * 16, 170, -16, s * 21, 170, -6)
        portal("x", s * 15, 164, -11, 2, GOLD)
    for x in (-8, 0, 8):
        # Consoles face the crew, who face the window. The back panel sits below eye level.
        box(FLOOR, x - 2, 163, -15, x + 2, 163, -12)
        box(ALLOY, x - 2, 164, -15, x + 2, 164, -15)
        box(SHELF, x - 2, 164, -14, x + 2, 164, -14)
        put(block("ne:dock_beacon" if x == 0 else "ne:power_panel", S), x, 164, -14)
        sign(x - 1, 165, -15, S, {-8: "生命维持", 0: "轨道调度", 8: "电力调度"}[x])
        if x == 0:
            put(block("ne:planet_projector", S), x + 1, 165, -15)
        else:
            put(block("ne:environment_monitor" if x < 0 else "ne:power_panel", S), x + 1, 165, -15)
        for s in SIDES:
            put(LINING, x + 2 * s, 164, -15)
        display(x, 165, -15, S, {-8: "AIR", 0: "ORBIT", 8: "GRID"}[x])
        light(x, 166, -12)
        for offset in (-2, -1, 0, 1, 2):
            strip(x + offset, 171, -14, 0, 0xD6F3FF)
    for x in (-12, 12):
        box(ALLOY, x, 164, -14, x, 165, -13)
        sign(x, 165, -13, S, "指挥廊")
    shell("chart", "nsew", True)
    # Recessed cartography table with an unobstructed 11×11 volume above the floor.
    disk(STEEL, 0, 176, 0, 7)
    disk(ALLOY, 0, 176, 0, 6, 6)
    for s in SIDES:
        for a in (-2, -1, 0, 1, 2):
            strip(6 * s, 176, a, 1, 0x90D9FE, True)
            strip(a, 176, 6 * s, 1, 0x90D9FE)
    disk(CLEAR, 0, 176, 0, 5)
    disk(INDIGO, 0, 175, 0, 5)
    for r in (2, 4):
        disk(ICE, 0, 175, 0, r, r)
    for x, z in ((1, 4), (3, -2), (-2, 0), (-4, -2), (0, 0)):
        put(LAMP, x, 175, z)
    put(block("ne:planet_projector"), 0, 176, 0)
    for x in (-6, 0, 6):
        for z in (-6, 0, 6):
            light(x, 179, z)
    # Mission wall. The sky remains visible to both sides of the map table.
    box(GRAPHITE, -11, 177, -11, 11, 185, -11)
    box(ALLOY, -11, 177, -11, 11, 178, -11)
    box(LAMP, -11, 185, -11, 11, 185, -11)
    display(0, 179, -11, S, "DECK", 9, 5)
    for s in SIDES:
        display(s * 8, 179, -11, S, "LIFT" if s < 0 else "GRID", 5, 3)
        display(s * 8, 183, -11, S, "ORBIT" if s < 0 else "AIR", 3, 2)
        face = W if s > 0 else E
        box(ALLOY, s * 12, 177, -5, s * 12, 178, 5)
        box(GRAPHITE, s * 12, 179, -5, s * 12, 181, 5)
        for z in (-3, 3):
            display(s * 12, 179, z, face, ("WEST" if z < 0 else "EAST") if s > 0 else
                    ("CARGO" if z < 0 else "FLEET"), 5, 3)
        put(block("gc:telemetry"), s * 12, 178, 0)
    for x, page in ((-7, "AIR"), (0, "ORBIT"), (7, "PORT")):
        box(ALLOY, x - 2, 177, -8, x + 2, 177, -8)
        box(SHELF, x - 2, 177, -7, x + 2, 177, -7)
        display(x, 178, -8, S, page)
        put(block("ne:environment_monitor" if x < 0 else "ne:dock_beacon", S), x - 1, 178, -8)
    server_room()
    tube("x", 7, 11, 195, -8, 1, CYAN)
    shaft(12, -9, {164: "指挥廊", 177: "星图与通信", 195: "数据中心"}, W, BLUE)
    box(AIR_IN, 7, 195, -9, 11, 197, -8)
    box(FLOOR, 7, 194, -9, 11, 194, -8)
    for y, r, m, h in (
        (206, 13, STRUT, 3),
        (209, 10, STEEL, 3),
        (212, 8, TRIM, 3),
        (215, 6, NICKEL, 3),
        (218, 5, ALLOY, 4),
        (222, 3, STEEL, 6),
        (228, 2, TRIM, 6),
        (234, 1, TIN, 6),
    ):
        disk(m, 0, y, 0, r, 0, h, True)
        disk(COBALT, 0, y, 0, r + 1, r, 1, True)
        for s in SIDES:
            put(LAMP, s * r, y + 1, 0)
            put(LAMP, 0, y + 1, s * r)
    box(block("gc:wall_gc"), 0, 240, 0, 0, 246, 0)
    put(LAMP, 0, 247, 0)
    for s in SIDES:
        line(STRUT, s * 7, 205, 0, s * 19, 212, 0, 1)
        disk(ALLOY, s * 19, 212, 0, 5, 0, 2, True)
        put(block("gc:dishbase"), s * 19, 214, 0)
        for z in (-8, 8):
            line(STEEL, s * 4, 201, z, s * 12, 210, z, 1)
            box(TIN, s * 12, 210, z, s * 12, 222, z)
            box(BARS, s * 12, 223, z, s * 12, 230, z)
            put(LAMP, s * 12, 231, z)
            for y in (214, 217, 220):
                box(TRIM, s * 11, y, z, s * 13, y, z)


def build():
    lower_spine()
    concourse()
    upper_spine()

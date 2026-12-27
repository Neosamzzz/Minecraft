"""North hub. Clear-span base, logistics, collection and manufacturing spaces."""

from blocks import (
    AIR_IN,
    ALLOY,
    AQUA,
    BLUE,
    BUS,
    CLEAR,
    COBALT,
    COPPER,
    CYAN,
    DARK,
    FLOOR,
    GLAZE,
    GOLD,
    GREEN,
    HYDRAULIC,
    ICE,
    LAMP,
    LINING,
    LOGISTICS,
    MESH,
    PIPE,
    PORCELAIN,
    RACK,
    SHELF,
    SIDES,
    STEEL,
    TIN,
    TRIM,
    WALL,
    WIRE,
    E,
    N,
    S,
    W,
    block,
    border,
    box,
    disk,
    fit,
    light,
    put,
    stair,
    strip,
)
from kit import (
    console,
    link,
    locker,
    portal,
    service_wall,
    shell,
)
from layout import ROOMS


def bare_bay(key, windows, doors, ports, tint=CYAN):
    room = ROOMS[key]
    a, y, c, b, t, d = room.bounds
    x = room.x
    shell(key, windows, False, False)
    box(FLOOR, a, y - 1, c, b, y - 1, d)
    for gap, mat in ((0, STEEL), (1, ALLOY), (2, DARK)):
        border(mat, a + gap, y - 1, c + gap, b - gap, y - 1, d - gap)
    # Bolt lines and service covers are flush. Roof trusses carry the load outside the bay.
    for i in range(a + 4, b - 2, 8):
        for j in range(c + 4, d - 2, 8):
            put(ALLOY, i, y - 1, j)
        for j in (c + 1, d - 1):
            box(LAMP, i - 1, y - 1, j, i + 1, y - 1, j)
        if i > b - 4:
            continue
        box(CLEAR, i - 1, t + 1, c + 3, i + 1, t + 2, d - 3)
        box(STEEL, i - 2, t + 1, c + 2, i - 2, t + 3, d - 2)
        box(TIN, i + 2, t + 2, c + 2, i + 2, t + 3, d - 2)
        for j in range(c + 4, d - 3, 10):
            box(LAMP, i - 2, t + 1, j, i - 2, t + 1, j + 3)
            box(ALLOY, i - 1, t + 3, j, i + 1, t + 3, j)
    for j in range(c + 4, d - 2, 8):
        for i in (a + 1, b - 1):
            box(LAMP, i, y - 1, j - 1, i, y - 1, j + 1)
        for i in (a - 1, b + 1):
            box(LINING, i, y, j, i, t, j)
            box(COBALT, i, y + 2, j, i, y + 3, j)
            box(LAMP, i, t - 4, j, i, t - 2, j)
        for s in (c + 1, d - 1):
            put(STEEL, x, t + 3, s)
    for j in (c + 1, d - 1):
        box(STEEL, a, t + 3, j, b, t + 3, j)
    # Flush ring of uninterrupted attachment points to build floors or partitions.
    for level in range(y + 5, t - 1, 6):
        border(ALLOY, a - 1, level, c - 1, b + 1, level, d + 1)
        border(STEEL, a - 1, level + 1, c - 1, b + 1, level + 1, d + 1)
    for face, k in doors:
        axis, u, _ = {
            "n": ("z", c - 1, S),
            "s": ("z", d + 1, N),
            "e": ("x", b + 1, W),
            "w": ("x", a - 1, E),
        }[face]
        portal(axis, u, y, k, 2, tint)
    for face, k in ports:
        axis, u, f = {
            "n": ("z", c - 1, S),
            "s": ("z", d + 1, N),
            "e": ("x", b + 1, W),
            "w": ("x", a - 1, E),
        }[face]
        service_wall(axis, u, y, k, f)
    for i in (a + 1, b - 1):
        for j in (c + 1, d - 1):
            put(tint, i, y - 1, j)


def base():
    bare_bay(
        "base",
        "nws",
        [("e", i) for i in (-229, -259, -285)],
        [("s", -63), ("s", -14), ("n", -63), ("n", -14)],
    )
    bare_bay("depot", "s", [("w", -229), ("w", -259), ("n", 19)], [("s", 15), ("s", 26)], BLUE)
    bare_bay("mill", "se", [("n", 49), ("e", -242)], [("s", 43), ("s", 64)], GOLD)
    bare_bay("hangar", "n", [("s", 19), ("s", 49), ("w", -285)], [("n", 15), ("n", 65)], GOLD)
    # A single, removable, entirely passive wall; run both trunk lines along the opposite wall.
    box(ALLOY, 32, 146, -269, 32, 163, -219)
    for j in range(-266, -219, 7):
        box(COBALT, 32, 146, j, 32, 163, j)
        put(GOLD, 32, 148, j)
    for j in (-259, -229):
        portal("x", 32, 146, j, 2, GOLD)
    for j in (-259, -229, -285):
        link("x", -6, 6, 146, j, 2, CYAN)
        box(AIR_IN, -3, 146, j - 3, 3, 151, j + 3)
        box(FLOOR, -3, 145, j - 3, 3, 145, j + 3)
        for i in (-4, 4):
            portal("x", i, 146, j, 2, CYAN)
    for i in (19, 49):
        portal("z", -270, 146, i, 2, GOLD)
    for i in (-63, -14, 15, 26, 43, 64):
        box(BUS, i - 3, 144, -218, i - 3, 146, -218)
        box(LOGISTICS, i, 144, -218, i, 146, -218)
        put(PIPE, i + 3, 145, -219)
    for x in (-62, -18):
        box(STEEL, x - 2, 137, -305, x + 2, 170, -301)
        box(AIR_IN, x - 1, 138, -304, x + 1, 169, -302)
        for h in (137, 145, 157, 168):
            box(HYDRAULIC, x - 1, h, -304, x, h, -303)
        box(GLAZE, x - 2, 141, -303, x - 2, 166, -303)
        portal("z", -300, 146, x, 1)
        box(AIR_IN, x - 1, 146, -302, x + 1, 149, -301)
        box(ALLOY, x - 1, 145, -302, x + 1, 145, -301)
        put(LAMP, x, 150, -301)
    # Closed, removable east hangar gate; the horizontal approach volume is kept clear.
    box(STEEL, 74, 146, -296, 74, 161, -274)
    for z in range(-295, -274):
        box(LINING if z % 5 else STEEL, 74, 146, z, 74, 159, z)
        box(AQUA, 74, 151, z, 74, 153, z)
        put(LAMP if z % 3 == 0 else GOLD, 74, 160, z)
    box(GOLD, 74, 146, -285, 74, 159, -285)
    for z in (-295, -275):
        box(COPPER, 74, 146, z, 74, 159, z)
        box(TRIM, 75, 146, z, 75, 161, z)
        put(LAMP, 75, 148, z)
        put(LAMP, 75, 158, z)
    box(STEEL, 75, 161, -295, 75, 162, -275)
    for x in (10, 69):
        put(PIPE, x, 145, -297)
        put(BUS, x + 1, 145, -297)
    for x in (12, 26):
        box(DARK, x, 145, -265, x, 145, -221)
        for z in range(-265, -220, 4):
            put(MESH, x, 145, z)


def receiving():
    shell("sort", "ns")
    shell("shop", "ns")
    shell("museum", "nw", True)
    shell("sleep", "ew")
    for s in SIDES:
        # Bypass the recovery room instead of routing every arrival through the infirmary.
        link("z", -159, -199, 146, 18 * s, 2)
        link("x", 4 * s, 18 * s, 146, -159, 2)
        link("x", 4 * s, 18 * s, 146, -199, 2)
        link("x", 13 * s, 23 * s, 146, -184, 2)
        for k in (-159, -184, -199):
            box(AIR_IN, 16 * s, 146, k - 2, 20 * s, 150, k + 2)
            box(FLOOR, 16 * s, 145, k - 2, 20 * s, 145, k + 2)
            put(LAMP, 18 * s, 145, k)
        portal("x", 23 * s, 146, -176, 2, COBALT)
        link("x", 21 * s, 23 * s, 146, -176, 2)
        for k in (-159, -199):
            box(AIR_IN, 0, 146, k - 2, 4 * s, 150, k + 2)
            box(FLOOR, 0, 145, k - 2, 4 * s, 145, k + 2)
    link("x", -56, -49, 146, -169, 2, CYAN)
    for z in (-193, -175):
        portal("z", z, 146, 0, 2, GREEN)
    # Three GC chambers, personal lockers and a screened treatment platform.
    for x in (-9, -5, 5):
        box(FLOOR, x - 1, 145, -191, x + 1, 145, -188)
        box(PORCELAIN, x - 1, 146, -192, x + 1, 152, -191)
        box(FLOOR, x, 146, -191, x, 150, -191)
        for s in SIDES:
            box(LINING, x + s, 146, -190, x + s, 151, -190)
            put(stair(N, True), x + s, 150, -189)
            strip(x + s, 148, -190, WALL[S], 0x92F5EB, True)
        box(ALLOY, x - 1, 151, -190, x + 1, 152, -188)
        put(block("gp:mars_machine", 4), x, 146, -190)
        strip(x, 150, -190, 0, 0xD9FEFF)
        light(x, 148, -188)
        locker(x, 146, -177, N)
    box(ALLOY, 7, 146, -191, 11, 146, -189)
    box(block("mc:carpet", 3), 7, 147, -191, 10, 147, -189)
    box(block("mc:carpet"), 11, 147, -191, 11, 147, -189)
    box(ICE, 7, 147, -192, 7, 150, -189)
    put(block("gc:emergency_box"), 11, 147, -187)
    put(block("ne:environment_monitor", W), 11, 147, -186)
    # Four buffers and two independent work orders. No automatic stock is fabricated.
    for i in (-46, -41, -31, -26):
        locker(i, 146, -164, N)
        put(LOGISTICS, i, 146, -163)
        box(LOGISTICS, i, 143, -163, i, 145, -163)
    box(LOGISTICS, -46, 143, -163, -26, 143, -163)
    for i in (-41, -31):
        put(block("ne:order_filler", N), i, 147, -165)
        put(BUS, i, 146, -165)
    put(block("sd:controller", 2), -36, 147, -164)
    box(STEEL, -38, 146, -164, -34, 146, -164)
    for x in (-45, -37, -29):
        box(RACK, x - 1, 146, -182, x + 1, 147, -181)
        box(SHELF, x - 1, 148, -182, x + 1, 148, -181)
        put(block("gc:view_screen", 3), x, 147, -180)
    for k in (-176, -172):
        box(COBALT, -46, 145, k, -24, 145, k)
    # Real orbit-crafting machines face the centre and have local cable runs.
    for x, unit in (
        (27, "gs:adv_circuit_fabricator"),
        (33, "gs:assembly_machine"),
        (39, "gc:machine4"),
        (45, "gs:universal_recycler"),
    ):
        box(STEEL, x - 2, 146, -184, x + 2, 146, -183)
        box(LINING, x - 1, 147, -185, x + 1, 149, -185)
        put(block(unit, S), x, 147, -183)
        put(BUS, x, 147, -184)
        put(LAMP, x, 149, -184)
        for u in (-2, 2):
            put(stair(W if u > 0 else E, True), x + u, 147, -183)
    box(WIRE, 27, 147, -184, 45, 147, -184)
    put(block("gc:machine_tiered", 8), 46, 147, -184)
    for x in (28, 36, 44):
        console(x, 146, -170, N, "ne:order_filler" if x == 36 else "ne:power_panel", 2, GOLD)
        put(block("gc:compact_workbench"), x + 2, 146, -170)
    # Sample collection: a distinct delivery point and twelve usable one-item cases.
    for s in SIDES:
        x = -69 + s * 9
        for z in range(-174, -148, 5):
            box(COBALT, x - 1, 146, z - 1, x + 1, 146, z + 1)
            put(block("ne:sample_case", W if s > 0 else E), x, 147, z)
            box(ALLOY, x + s, 147, z, x + s, 149, z)
            box(PORCELAIN, x + s, 149, z, x + s, 150, z)
            put(SHELF, x, 150, z)
            light(x, 149, z)
    for z, item, meta in (
        (-174, "galacticraftcore:meteoric_iron_raw", 0),
        (-169, "galacticraftcore:basic_item", 2),
        (-164, "galacticraftcore:basic_item", 12),
    ):
        fit(block("ne:sample_case", E), -78, 147, z, "sample", item, meta)
    for z in (-171, -162, -153):
        disk(STEEL, -69, 146, z, 3)
        disk(TIN, -69, 147, z, 2)
        put(block("ne:planet_projector"), -69, 147, z)
        for s in SIDES:
            put(LAMP, -69 + 2 * s, 147, z)
    locker(-58, 146, -157, W)
    box(GLAZE, -70, 149, -178, -65, 155, -178)


def build():
    receiving()
    base()

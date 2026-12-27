"""Paired open launch wells with feed gallery, control tower and west-facing flight deck."""

from blocks import (
    AIR,
    AIR_IN,
    ALLOY,
    AMBER,
    BARS,
    BLUE,
    BUS,
    COBALT,
    COPPER,
    CYAN,
    FLOOR,
    GLASS,
    GOLD,
    GRATE,
    HYDRAULIC,
    LAMP,
    LOGISTICS,
    MESH,
    NICKEL,
    PIN,
    PIPE,
    RED,
    SIDES,
    STEEL,
    STRUT,
    TIN,
    TRIM,
    E,
    N,
    W,
    block,
    border,
    box,
    disk,
    line,
    put,
)
from kit import (
    airlock,
    console,
    link,
    locker,
    shaft,
    shell,
    tank,
)
from layout import ROOMS
from traffic import berth


def launch(n):
    key = "launch" + str(n)
    room = ROOMS[key]
    x, y, z = room.x, room.y, room.z
    s = 1 if x > 0 else -1
    a, _, c, b, _, d = room.bounds
    shell(key, "ew", False, False)
    box(AIR, a, y, c, b, 193, d)
    # Clear centreline all the way to build height. Only side galleries and a narrow perimeter roof.
    for h in (146, 158, 171, 184, 188):
        border(STEEL, a, h, c, b, h + 1, d)
        border(STRUT, a - 1, h, c - 1, b + 1, h + 1, d + 1)
        border(COPPER, a - 2, h + 1, c - 2, b + 2, h + 1, d + 2)
        for i in (a + 1, b - 1):
            box(LAMP, i, h, c + 1, i, h + 1, c + 2)
            box(LAMP, i, h, d - 2, i, h + 1, d - 1)
    for u in (-16, 16):
        for v in (-18, 18):
            box(STEEL, x + u - 1, 145, z + v - 1, x + u + 1, 191, z + v + 1)
            box(STRUT, x + u, 147, z + v, x + u, 196, z + v)
            box(RED, x + u, 197, z + v, x + u, 198, z + v)
            put(PIN, x + u, 199, z + v)
            for h in (151, 163, 176, 189):
                put(LAMP, x + u - (1 if u > 0 else -1), h, z + v)
    for j in SIDES:
        # Redundant service risers along the fore and aft walls.
        box(COPPER, x - 13, 146, z + 17 * j, x - 12, 183, z + 18 * j)
        box(NICKEL, x + 12, 146, z + 17 * j, x + 13, 183, z + 18 * j)
        for h in (156, 169, 182):
            box(STEEL, x - 15, h - 1, z + j * 16, x + 15, h - 1, z + j * 19)
            box(GRATE, x - 14, h, z + j * 16, x + 14, h, z + j * 19)
            box(BARS, x - 14, h + 1, z + j * 16, x + 14, h + 1, z + j * 16)
            for u in (-12, 12):
                box(STRUT, x + u, h, z + 17 * j, x + u, h + 1, z + 10 * j)
                box(GOLD, x + u, h + 1, z + 10 * j, x + u, h + 1, z + 9 * j)
                put(LAMP, x + u, h, z + 9 * j)
        for u in (-10, 10):
            box(BLUE if s < 0 else GOLD, x + u, 145, z + 10 * j, x + u, 145, z + 15 * j)
    for j in range(-16, 17):
        k = 16 - min(4, max(0, abs(j) - 12))
        for u in (-k, k):
            put(LAMP if j % 5 == 0 else GOLD, x + u, 145, z + j)
            put(ALLOY, x + u, 187, z + j)
    for r, mat in ((11, STEEL), (10, GOLD), (9, ALLOY), (8, COBALT), (7, MESH), (4, STRUT)):
        disk(mat, x, 145, z, r, octagon=True)
    for i in (-6, 6):
        for j in (-6, 6):
            put(LAMP, x + i, 145, z + j)
    box(block("gs:advanced_landing_pad"), x - 2, 145, z - 2, x + 2, 145, z + 2)
    put(block("ep:advanced_fuel_loader", N), x, 145, z + 3)
    put(block("gp:mars_machine", 8), x, 145, z - 3)
    box(PIPE, x, 136, z + 3, x, 144, z + 3)
    box(BUS, x, 136, z - 3, x, 144, z - 3)
    # The inner access tower cantilevers above the main spoke.
    link("x", s * 4, x - 17 * s, 146, z, 2, GOLD)
    box(AIR, x - 16 * s, 146, z - 2, x - 14 * s, 150, z + 2)
    box(FLOOR, x - 16 * s, 145, z - 2, x - 14 * s, 145, z + 2)
    box(AIR, s * 20, 146, z - 2, x - 17 * s, 150, z + 2)
    airlock("x", s * 19, 146, z)
    for u in (x + 11 * s, x + 14 * s):
        box(STRUT, u, 146, 302, u, 183, 302)
        if u == x + 11 * s:
            for h in (145, 156, 169, 182):
                box(HYDRAULIC, u, h, 303, u + s, h, 304)
    # Distinguish the two shafts in game by cold / warm side stripes.
    for j in (305, 312, 326, 333):
        box(GOLD if s > 0 else BLUE, x + 16 * s, 148, j, x + 16 * s, 185, j)
        box(LAMP, x + 16 * s, 148, j + 1, x + 16 * s, 185, j + 1)
    for i in range(-15, 16, 5):
        put(LAMP, x + i, 186, 299)
        put(LAMP, x + i, 186, 339)
    put(block("ne:environment_monitor", E if s > 0 else W), x - 15 * s, 147, z + 4)


def control():
    shell("gantry", "ns")
    shell("tower", "nsew", True, False)
    for s in SIDES:
        x = 38 * s
        for i in (16, 30):
            tank(i * s, 123, 315, 6, AMBER, 2)
        box(block("gc:fluid_pipe", 1), s * 5, 129, 324, s * 39, 129, 324)
        box(PIPE, x, 129, 322, x, 135, 322)
        box(PIPE, x, 129, 322, x, 129, 324)
        box(BUS, x, 129, 316, x, 135, 316)
        console(s * 20, 123, 321, N, "ne:power_panel", 2, RED)
        put(block("gc:compact_workbench"), s * 23, 123, 321)
        put(PIPE, s * 26, 124, 322)
        box(GOLD, s * 4, 122, 319, s * 45, 122, 319)
        box(STEEL, s * 8, 154, 311, s * 9, 165, 327)
        for y in (155, 160, 165):
            box(TRIM, 7 * s, y, 311, 9 * s, y, 327)
            box(LAMP, 7 * s, y, 316, 7 * s, y, 322)
        console(5 * s, 167, 319, E if s > 0 else W, "ne:dock_beacon", 2, GOLD)
        box(GLASS, 10 * s, 167, 312, 10 * s, 175, 326)
        for u in (13, 17):
            line(STRUT, 9 * s, 166, 319, u * s, 153, 319, 1)
        box(TIN, s * 7, 179, 314, s * 7, 185, 314)
        box(BARS, s * 7, 186, 314, s * 7, 193, 314)
        put(LAMP, s * 7, 194, 314)
        # Inspection access at the feed gallery, behind the rocket pad.
        # The fuel service room is sealed. The tower provides its vertical access.
        box(STEEL, x + s * 7, 135, 323, x + s * 8, 144, 324)
        box(PIPE, x + s * 7, 134, 323, x + s * 7, 144, 323)
    shaft(-2, 323, [123, 146, 167], N, GOLD)
    for s in SIDES:
        box(AIR_IN, 0, 146, 317, s * 4, 150, 321)
        box(FLOOR, 0, 145, 317, s * 4, 145, 321)
    box(AIR_IN, -2, 146, 321, -1, 148, 322)
    box(FLOOR, -2, 145, 321, -1, 145, 322)
    put(block("gc:view_screen", 3), 0, 169, 311)
    put(block("gc:telemetry"), 1, 168, 311)


def hangar():
    shell("dock", "ns", False, False)
    # Three parallel berths in a single 37×35 deck, one unobstructed western mouth.
    box(AIR, -105, 146, 302, -68, 161, 336)
    box(STEEL, -106, 145, 302, -105, 161, 336)
    box(AIR, -106, 146, 305, -104, 158, 333)
    box(LAMP, -106, 159, 305, -105, 159, 333)
    for z in (304, 334):
        box(GOLD, -106, 146, z, -106, 158, z)
        box(LAMP, -105, 147, z, -105, 157, z)
    for i, z in enumerate((309, 319, 329)):
        berth(-83, 146, z, 1, True)
        box(CYAN, -105, 145, z, -88, 145, z)
        for x in range(-104, -89, 4):
            put(LAMP, x, 145, z)
        for j in SIDES:
            box(TIN, -100, 157, z + j * 4, -69, 157, z + j * 4)
            box(STRUT, -98, 158, z + j * 4, -69, 158, z + j * 4)
            for x in (-96, -89, -82, -75):
                put(LAMP, x, 157, z + 4 * j)
        box(STEEL, -79, 156, z - 4, -78, 156, z + 4)
        box(GOLD, -79, 155, z - 2, -78, 155, z + 2)
        box(BARS, -79, 152, z, -79, 155, z)
        put(STEEL, -79, 151, z)
        if i == 2:
            console(-73, 146, z, W, "ne:power_panel")
    for z in (306, 313, 323, 332):
        locker(-69, 146, z, W)
        put(LOGISTICS, -68, 146, z)
    # Task lighting on the back wall and at floor level in the locker aisle.
    # The crane rails are eleven blocks above the work surface.
    for a, b in ((304, 315), (323, 334)):
        box(ALLOY, -69, 150, a, -69, 150, b)
        box(LAMP, -69, 150, a + 1, -69, 150, b - 1)
        box(TRIM, -69, 151, a, -69, 151, b)
    for z in (305, 310, 315, 319, 323, 328, 333):
        put(LAMP, -71, 145, z)
    for x in (-100, -92, -76):
        put(block("ne:safety_winch", N), x, 147, 335)
    link("x", -67, -56, 146, 319, 2, GOLD)
    box(AIR, -66, 146, 317, -52, 150, 321)
    box(FLOOR, -57, 145, 317, -52, 145, 321)
    box(AIR, -69, 146, 317, -67, 150, 321)
    for x in (-102, -72):
        for z in (303, 335):
            box(STRUT, x, 146, z, x, 161, z)
            box(RED, x, 162, z, x, 164, z)
            put(PIN, x, 165, z)


def build():
    launch(1)
    launch(2)
    hangar()
    control()

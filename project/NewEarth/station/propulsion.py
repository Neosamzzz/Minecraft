"""South propulsion decks. The engine and verniers are block-built scenery."""

import math

from blocks import (
    AIR,
    AIR_IN,
    ALLOY,
    AMBER,
    AQUA,
    BARS,
    BLUE,
    COBALT,
    COPPER,
    FLOOR,
    FRAME,
    GOLD,
    GRAPHITE,
    GRATE,
    ICE,
    LAMP,
    LINING,
    NICKEL,
    PIN,
    PIPE,
    RACK,
    RED,
    SIDES,
    STEEL,
    STRUT,
    TIN,
    TRIM,
    E,
    N,
    S,
    W,
    block,
    border,
    box,
    disk,
    display,
    sign,
    light,
    line,
    put,
    strip,
)
from kit import (
    airlock,
    link,
    locker,
    shaft,
    shell,
    tank,
    tube,
)
from utilities import bank


def nozzle(x, z, y, r):
    """Outward-flared skirt with a stepped throat and copper injector vanes."""
    for j in range(r):
        u = r - round(0.53 * j)
        disk(STEEL if j % 3 else STRUT, x, y + j, z, u, max(1, u - 2))
        disk(COPPER if j % 3 else GOLD, x, y + j, z, u - 2, max(1, u - 2))
        if j in (0, 1, r - 2):
            disk(TIN, x, y + j, z, u + 1, u + 1)
    disk(FRAME, x, y + r, z, max(2, r // 2))
    disk(LAMP, x, y + r - 1, z, max(1, r // 3))
    disk(ICE, x, y + r - 2, z, max(1, r // 3))
    for k in range(12):
        theta = k * math.pi / 6
        cx, cz = math.cos(theta), math.sin(theta)
        line(
            TRIM,
            x + round(cx * r),
            y,
            z + round(cz * r),
            x + round(cx * r / 2),
            y + r - 1,
            z + round(cz * r / 2),
        )


def core():
    shell("drive", "ew", False, False)
    z = 285
    disk(GRAPHITE, 0, 55, z, 14, 0, 2)
    disk(ALLOY, 0, 56, z, 13, 11)
    nozzle(0, z, 44, 13)
    for h in range(57, 92):
        r = 6 if h < 62 else 9 if h < 69 else 7 if h < 84 else 10
        disk(STEEL, 0, h, z, r, max(1, r - 2))
        if h in (57, 60, 62, 68, 73, 79, 84, 88, 91):
            disk(ALLOY if h not in (62, 84) else STRUT, 0, h, z, r + 2, r - 1, 1, True)
            disk(COBALT, 0, h + 1, z, r + 1, r)
        if h in (58, 64, 66, 75, 77, 85, 89):
            disk(LAMP, 0, h, z, r, r)
            disk(AMBER if h < 69 else AQUA, 0, h, z, r + 1, r + 1)
    for i in range(12):
        a = i * math.pi / 6
        x = round(9 * math.cos(a))
        dz = round(9 * math.sin(a))
        box(LINING if i % 3 else STEEL, x, 69, z + dz, x, 85, z + dz)
        line(TRIM, x, 69, z + dz, round(x * 1.35), 64, z + round(dz * 1.35))
        line(STRUT, x, 84, z + dz, round(x * 1.45), 90, z + round(dz * 1.45))
        for j in (70, 74, 81, 83):
            put(COPPER if j == 74 else ALLOY, x, j, z + dz)
    # Independently coloured fuel and coolant feeds pass outside the inspection routes.
    for s in SIDES:
        for t in SIDES:
            x, k = s * 12, z + t * 7
            box(STEEL, x - 1, 63, k - 1, x + 1, 91, k + 1)
            box(RED if s < 0 else BLUE, x - s, 64, k, x - s, 89, k)
            box(COPPER if s < 0 else COBALT, x, 64, k - t, x, 89, k - t)
            for y in (64, 72, 81, 89):
                box(STRUT, x - 1, y, k - 1, x + 1, y, k + 1)
                put(LAMP, x, y, k - t)
            line(COPPER if s < 0 else COBALT, x, 80, k, 8 * s, 80, z + t * 5, 1)
            line(STRUT, x, 90, k, 18 * s, 81, k, 1)
        box(GRAPHITE, 17 * s, 57, 254, 19 * s, 91, 307)
        for j in range(256, 309, 6):
            box(LAMP, 17 * s, 58, j, 17 * s, 90, j)
            box(LINING, 16 * s, 59, j, 16 * s, 90, j)
            for y in (64, 77, 90):
                box(RED if s < 0 else BLUE, 16 * s, y, j, 17 * s, y, j)
        box(ALLOY, 15 * s, 57, 254, 15 * s, 90, 254)
    # Three offset catwalks. Upper level sees the whole assembly, bottom hugs the nozzle.
    for y, k in ((87, 262), (74, 268), (61, 271)):
        box(STEEL, -15, y - 2, 251, 15, y - 2, 256)
        box(FLOOR, -15, y - 1, 250, 15, y - 1, 256)
        for s in SIDES:
            box(STEEL, 11 * s, y - 2, 256, 15 * s, y - 2, k + 1)
            box(GRATE, 11 * s, y - 1, 256, 15 * s, y - 1, k + 1)
            box(BARS, 11 * s, y, 257, 11 * s, y, k - 2)
            for j in range(258, k, 4):
                put(LAMP, 12 * s, y - 1, j)
            put(block("ne:safety_winch", S), 13 * s, y, 251)
            put(block("ne:environment_monitor", S), 11 * s, y + 1, 250)
            line(STRUT, 16 * s, y - 6, k, 11 * s, y - 2, k)
        box(STEEL, -15, y - 2, k - 2, 15, y - 2, k + 2)
        box(GRATE, -15, y - 1, k - 2, 15, y - 1, k + 2)
        box(BARS, -15, y, k + 2, 15, y, k + 2)
        box(BARS, -10, y, k - 2, 10, y, k - 2)
        for u in (-10, -5, 0, 5, 10):
            strip(u, y - 1, k, 1, 0xFBCE83)
            put(ALLOY, u, y, k + 2)
    for s in SIDES:
        box(ALLOY, 15 * s, 57, 254, 15 * s, 90, 254)
        shaft(13 if s > 0 else -14, 252,
              {57: "推进器基座", 61: "喷口冷却", 74: "供料回路", 87: "检修栈桥"}, S, COBALT)
        for h in (57, 61, 74, 87):
            box(AIR_IN, 13 * s, h, 254, 14 * s, h + 2, 256)
            box(TIN, 13 * s, h - 1, 254, 14 * s, h - 1, 256)
        box(AIR_IN, 14 * s, 57, 255, 14 * s, 59, 255)
    for h, name in ((87, "上层检修"), (74, "供料回路"), (61, "喷口冷却")):
        box(GRAPHITE, -3, h, 251, 4, h + 4, 251)
        display(0, h + 1, 251, S, "DRIVE", 7, 4)
        sign(4, h + 1, 251, S, name)
        box(LAMP, -3, h - 1, 252, 4, h - 1, 252)
        for edge in (-12, 12):
            for z in range(258, {87: 262, 74: 268, 61: 271}[h], 3):
                light(edge, h + 2, z)
    put(block("ne:power_panel", S), 4, 89, 251)
    for x in (-12, 12):
        put(PIPE, x, 74, 253)
        put(PIPE, x, 61, 253)
    for x in (-13, 13):
        for j in (261, 304):
            disk(STEEL, x, 56, j, 5)
            nozzle(x, j, 50, 5)
    link("z", 243, 249, 87, -7, 2, RED)
    box(AIR_IN, -9, 87, 248, -5, 90, 252)
    box(FLOOR, -9, 86, 248, -5, 86, 252)
    box(STEEL, -10, 85, 239, -4, 86, 244)
    box(AIR_IN, -9, 87, 240, -5, 90, 244)
    box(FLOOR, -9, 86, 240, -5, 86, 244)


def fuels():
    shell("refinery", "ew")
    shell("attitude", "ew", True)
    for s in SIDES:
        for t in SIDES:
            tank(11 * s, 116, 243 + 9 * t, 9, AMBER if s < 0 else AQUA, 2)
        for k in (235, 251):
            x = 9 * s
            box(RACK, x - 1, 95, k - 1, x + 1, 100, k + 1)
            box(LAMP, x - s, 96, k, x - s, 99, k)
            line(STRUT, x, 101, k, x, 108, k)
            line(STRUT, x, 106, k, 20 * s, 105, k, 1)
            disk(STEEL, 20 * s, 104, k, 5, 0, 3)
            nozzle(20 * s, k, 99, 5)
    bank(
        0,
        116,
        232,
        S,
        [("ep:advanced_refinery", 0), ("gs:liquid_separator", 0), ("ep:advanced_refinery", 0)],
        COPPER,
    )
    box(block("gc:fluid_pipe", 1), -11, 126, 234, 11, 126, 234)
    box(GRAPHITE, 8, 95, 239, 8, 100, 247)
    display(8, 97, 243, W, "DRIVE", 7, 4)
    put(block("ne:environment_monitor", W), 8, 96, 241)
    put(block("ne:power_panel", W), 8, 96, 245)
    display(0, 119, 233, S, "DRIVE", 5, 2)
    for s in SIDES:
        for y in range(110, 138):
            if y in (110, 114, 131, 136):
                disk(NICKEL, 0, y, 243, 14, 12, 1, True)
        line(STRUT, 12 * s, 132, 242, 4 * s, 143, 242, 1)
    # A lift well on the west side of the radial promenade; no obstruction down the centre.
    link("x", -8, -4, 146, 243, 2, RED)
    box(AIR_IN, -7, 146, 241, -1, 150, 245)
    box(FLOOR, -7, 145, 241, -1, 145, 245)
    shaft(-8, 242, {87: "检修栈桥", 95: "姿态推进", 116: "推进剂处理",
                    126: "桁架检修", 146: "主通道"}, E, RED)
    box(AIR_IN, -6, 87, 242, -5, 90, 245)
    box(TIN, -6, 86, 242, -5, 86, 245)
    box(FLOOR, -6, 125, 241, -3, 125, 248)
    box(AIR_IN, -6, 126, 241, -3, 129, 248)
    link("z", 247, 257, 126, -4, 1, GOLD)
    tube("z", 257, 273, 126, -4, 1, GOLD)
    box(AIR_IN, -5, 126, 247, -3, 129, 258)
    box(FLOOR, -5, 125, 247, -3, 125, 258)
    for s in SIDES:
        # Cable trays to the underground fuelling room below the paired launch pads.
        box(STEEL, 8 * s, 118, 257, 12 * s, 119, 313)
        box(COPPER, 8 * s, 120, 257, 12 * s, 120, 313)
        box(block("gc:fluid_pipe", 1), 10 * s, 121, 257, 10 * s, 121, 313)
        for j in range(259, 311, 8):
            box(STRUT, 7 * s, 118, j, 13 * s, 119, j)
            put(LAMP, 10 * s, 118, j)


def truss():
    box(STEEL, -40, 124, 271, 40, 124, 275)
    box(GRATE, -40, 125, 271, 40, 125, 275)
    for s in SIDES:
        box(BARS, -39, 126, 273 + 2 * s, 39, 126, 273 + 2 * s)
        for x in range(-36, 37, 8):
            put(LAMP, x, 125, 273 + s)
    box(AIR, -5, 126, 271, -3, 130, 274)
    airlock("z", 270, 126, -4)
    for s in SIDES:
        x = 38 * s
        box(STEEL, x - 5, 124, 266, x + 5, 124, 280)
        box(GRATE, x - 5, 125, 266, x + 5, 125, 280)
        border(BARS, x - 5, 126, 266, x + 5, 126, 280)
        box(AIR, x - 5 * s, 126, 272, x - 5 * s, 127, 274)
        for j in (267, 279):
            for i in (-4, 4):
                put(LAMP, x + i, 125, j)
                put(PIN, x + i, 126, j)
        line(STRUT, 4 * s, 137, 272, x, 123, 272, 1)
        line(STRUT, 5 * s, 105, 276, x, 122, 276, 1)
        locker(x, 126, 268)
        put(block("ne:safety_winch", N), x, 126, 278)
        put(block("ne:dock_beacon", N), x + s, 126, 278)
        box(GRATE, x - 4, 125, 271, x + 4, 125, 275)


def build():
    core()
    fuels()
    truss()

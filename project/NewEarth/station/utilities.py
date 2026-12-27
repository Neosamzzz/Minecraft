"""Inner ring service decks, east-facing collector plant and western life support."""

from blocks import (
    AIR_IN,
    ALLOY,
    AQUA,
    BLUE,
    BUS,
    COBALT,
    CYAN,
    FLOOR,
    FLUID,
    FRAME,
    GREEN,
    ICE,
    LAMP,
    LINING,
    NICKEL,
    PIPE,
    PORCELAIN,
    RACK,
    SHELF,
    SIDES,
    STEEL,
    TRIM,
    VEC,
    WALL,
    WIRE,
    E,
    N,
    S,
    W,
    block,
    box,
    disk,
    light,
    put,
    strip,
)
from kit import (
    console,
    link,
    locker,
    shaft,
    shell,
    tank,
)


def bank(x, y, z, face, components, colour):
    """Tall machine cabinets with accessible lower panels, backplane and inspection aisles."""
    dx, dz = VEC[face]
    for index, (name, meta) in enumerate(components):
        delta = 5 * index - (len(components) - 1) * 5 // 2
        u, v = x + delta * dz, z - delta * dx
        box(STEEL, u - 1, y, v - 1, u + 1, y + 5, v + 1)
        for s in SIDES:
            box(ALLOY, u + s * dz, y + 1, v - s * dx, u + s * dz, y + 4, v - s * dx)
            box(PORCELAIN, u + s * dz + dx, y + 1, v - s * dx + dz, u + s * dz + dx, y + 4, v - s * dx + dz)
        put(block(name, meta + face), u + dx, y + 1, v + dz)
        put(BUS, u, y + 1, v)
        put(FLOOR, u + dx, y + 2, v + dz)
        put(LINING, u + dx, y + 3, v + dz)
        strip(u + dx, y + 4, v + dz, WALL[face], 0x9FF1DE if colour == GREEN else 0xACDEFF)
        light(u + 2 * dx, y + 2, v + 2 * dz)
        box(WIRE, u - dx, y + 1, v - dz, u - dx, y + 5, v - dz)
        box(LAMP, u + dz, y + 5, v - dx, u - dz, y + 5, v + dx)
        put(BUS, u - dx, y + 6, v - dz)
        if index:
            box(WIRE, u - dx, y + 6, v - dz, u - dx - 5 * dz, y + 6, v - dz + 5 * dx)
        box(ALLOY, u - dz + dx * 2, y - 1, v + dx + dz * 2, u + dz + dx * 2, y - 1, v - dx + dz * 2)
        # Continuous plinth, recessed utility chase and pelmet between cabinets.
        if index:
            for j in (2, 3):
                a, b = u - j * dz, v + j * dx
                box(LINING, a, y, b, a, y + 4, b)
                put(FLOOR, a, y + 1, b)
                put(SHELF, a + dx, y + 4, b + dz)
                put(STEEL, a, y + 5, b)
                put(ALLOY, a + dx, y, b + dz)


def power():
    shell("power", "ne")
    shell("coolant", "we")
    link("z", -17, -4, 146, 187, 2, BLUE)
    link("x", 200, 205, 146, -33, 2, BLUE)
    box(AIR_IN, 204, 146, -35, 208, 150, -31)
    box(ALLOY, 204, 145, -35, 208, 145, -31)
    bank(
        179,
        146,
        -33,
        E,
        [
            ("gs:modern_storage_module", 0),
            ("gs:panel_controller", 0),
            ("gs:modern_storage_module", 0),
            ("gs:panel_controller", 0),
        ],
        BLUE,
    )
    for z in (-42, -24):
        disk(TRIM, 193, 145, z, 4)
        disk(STEEL, 193, 146, z, 3)
        disk(COBALT, 193, 147, z, 2)
        for s in SIDES:
            box(BLUE, 193 + s, 148, z - 1, 193 + s, 152, z + 1)
            box(FRAME, 193 + 2 * s, 148, z, 193 + 2 * s, 152, z)
            for j in (149, 151):
                disk(ALLOY, 193, j, z, 3, 3)
        box(LAMP, 193, 148, z, 193, 153, z)
        disk(RACK, 193, 153, z, 2, 1)
        box(WIRE, 193, 154, z, 193, 157, z)
        put(block("ne:power_panel", W), 190, 147, z)
        # True EP trackers on raised plinths complement the large passive arrays.
        disk(NICKEL, 193, 160, z, 3, 0, 2, True)
        put(block("ep:solar", 4), 193, 162, z)
    box(ALLOY, 185, 145, -46, 185, 145, -19)
    box(ALLOY, 189, 145, -46, 189, 145, -19)
    for i in (183, 191):
        put(block("ne:power_panel", S), i, 147, -47)
    for s in SIDES:
        for t in SIDES:
            tank(187 + 7 * s, 126, -33 + 6 * t, 6, ICE, 2)
    bank(187, 126, -40, S, [("gc:machine_tiered", 8), ("gc:machine_tiered", 8)], CYAN)
    for x in (182, 191):
        locker(x, 126, -25, N)
        put(PIPE, x, 126, -26)
    box(FLUID, 180, 134, -27, 194, 134, -27)
    box(WIRE, 180, 134, -39, 194, 134, -39)
    shaft(183, -34, [126, 146], E, BLUE)
    box(AIR_IN, 185, 126, -34, 188, 129, -33)


def life():
    shell("oxygen", "nw")
    shell("pressure", "nw")
    shell("water", "ew")
    link("z", -19, -4, 146, -187, 2, GREEN)
    link("z", 4, 18, 146, -187, 2, GREEN)
    for z in (-30, 31):
        link("x", -206, -199, 146, z, 2, GREEN)
        box(AIR_IN, -210, 146, z - 2, -205, 150, z + 2)
        box(ALLOY, -210, 145, z - 2, -205, 145, z + 2)
    # Paired electrolysers, compressor and decompressor on the same service rail.
    bank(
        -179,
        146,
        31,
        W,
        [
            ("gp:mars_machine_t2", 8),
            ("ep:advanced_oxygen_compressor", 0),
            ("ep:advanced_oxygen_compressor", 4),
            ("gp:mars_machine_t2", 8),
        ],
        GREEN,
    )
    for z in (22, 26, 37):
        locker(-196, 146, z, E)
    for x in (-194, -187):
        tank(x, 146, 39, 7, AQUA)
    box(block("gc:fluid_pipe", 9), -194, 154, 39, -180, 154, 39)
    box(block("gc:fluid_pipe", 9), -180, 154, 22, -180, 154, 39)
    put(block("ne:environment_monitor", N), -183, 147, 42)
    put(block("gc:oxygen_detector"), -183, 148, 42)
    console(-193, 146, 24, E, "ne:order_filler")
    bank(-180, 146, -30, W, [("gs:oxygen_storage_module_1", 0), ("gs:oxygen_storage_module_1", 0)], GREEN)
    disk(STEEL, -191, 145, -35, 4)
    disk(CYAN, -191, 145, -35, 3, 3)
    put(block("gs:gravitation_module"), -191, 146, -35)
    for r in (2, 3):
        for x, z in ((-191 - r, -35), (-191 + r, -35), (-191, -35 - r), (-191, -35 + r)):
            put(LAMP, x, 145, z)
    for z in (-37, -24):
        put(block("ne:environment_monitor", W), -177, 147, z)
        put(block("gc:oxygen_detector"), -177, 148, z)
    console(-193, 146, -25, E, "ne:power_panel", 2, GREEN)
    for x in (-194, -181):
        for z in (25, 37):
            tank(x, 126, z, 6, ICE if x < -187 else AQUA, 2)
    bank(-187, 126, 24, S, [("ep:basic_purifier", 0), ("ep:basic_purifier", 0)], AQUA)
    box(block("gc:fluid_pipe", 3), -194, 134, 25, -194, 134, 37)
    box(block("gc:fluid_pipe", 9), -181, 134, 25, -181, 134, 37)
    for x in (-190, -185):
        locker(x, 126, 39, N)
    shaft(-192, 30, [126, 146], E, GREEN)


def build():
    power()
    life()

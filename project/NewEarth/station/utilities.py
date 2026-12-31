"""Inner ring service decks, east-facing collector plant and western life support."""

from blocks import (
    AIR_IN,
    ALLOY,
    AQUA,
    BLUE,
    BUS,
    GLAZE,
    GRAPHITE,
    BARS,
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
    display,
    stair,
    sign,
    light,
    put,
    strip,
)
from kit import (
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
    # Equipment along a continuous face, leaving direct access to each controller.
    for z in range(-42, -24):
        if z not in (-41, -36, -31, -26):
            put(block("gs:modern_storage_module", E), 180, 147, z)
            put(BUS, 179, 147, z)
        put(block("gc:machine_tiered", 8 + E), 180, 148, z)
        put(BUS, 179, 148, z)
    for z in (-38, -29):
        display(180, 149, z, E, "GRID" if z == -38 else "ORBIT", 5, 2)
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
    shaft(183, -34, {126: "备用电源", 146: "光伏储能"}, E, BLUE)
    # Put the eye line over the inner ring. Ascend from the south end.
    box(GLAZE, 200, 155, -46, 200, 158, -21)
    box(AIR_IN, 198, 155, -45, 199, 158, -21)
    box(ALLOY, 196, 154, -46, 199, 154, -26)
    box(BARS, 196, 155, -46, 196, 155, -31)
    for i in range(9):
        box(stair(N), 196, 146 + i, -21 - i, 197, 146 + i, -21 - i)
        box(AIR_IN, 196, 147 + i, -21 - i, 197, 149 + i, -21 - i)
        if i:
            box(ALLOY, 196, 146, -21 - i, 197, 145 + i, -21 - i)
    box(LINING, 196, 155, -46, 199, 158, -46)
    sign(198, 156, -46, S, "光伏观测廊")
    box(ALLOY, 199, 154, -44, 199, 154, -28)
    # Cross the inner-ring roof at Y155, then look along the actual array.
    box(ALLOY, 200, 154, -46, 217, 159, -37)
    box(AIR_IN, 200, 155, -45, 216, 158, -38)
    box(GLAZE, 217, 155, -45, 217, 158, -38)
    for edge in (-46, -37):
        box(GLAZE, 202, 155, edge, 216, 158, edge)
        for x in (201, 207, 213):
            box(LINING, x, 154, edge, x, 159, edge)
            put(LAMP, x, 159, edge + (1 if edge == -46 else -1))
    box(GLAZE, 216, 155, -46, 216, 158, -46)
    box(LINING, 217, 155, -46, 217, 158, -46)
    for x in range(200, 217):
        strip(x, 159, -41, 0, 0xB0EDFF)
    box(GRAPHITE, 203, 154, -42, 216, 154, -41)
    box(ALLOY, 185, 146, -47, 190, 151, -47)
    display(187, 148, -47, S, "GRID", 5, 3)
    box(ALLOY, 183, 126, -21, 191, 131, -21)
    display(187, 128, -21, N, "GRID", 7, 3)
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
    box(ALLOY, -197, 146, 20, -197, 152, 28)
    display(-197, 148, 24, E, "AIR", 7, 4)
    for z in (25, 28, 30, 32, 35, 37):
        put(block("ep:advanced_oxygen_compressor", W), -180, 147, z)
        put(BUS, -179, 147, z)
        put(PIPE, -180, 148, z)
    for z in (26, 36):
        display(-180, 149, z, W, "AIR", 5, 2)
    bank(-180, 146, -30, W, [("gs:oxygen_storage_module_1", 0), ("gs:oxygen_storage_module_1", 0)], GREEN)
    # Output faces west into the room. Leave the pipe face unobstructed.
    for z in (-34, -26):
        put(block("gs:oxygen_storage_module_1", N), -181, 147, z)
        put(block("gc:fluid_tank"), -181, 146, z)
    disk(STEEL, -191, 145, -35, 4)
    disk(CYAN, -191, 145, -35, 3, 3)
    put(block("gs:gravitation_module"), -191, 146, -35)
    for r in (2, 3):
        for x, z in ((-191 - r, -35), (-191 + r, -35), (-191, -35 - r), (-191, -35 + r)):
            put(LAMP, x, 145, z)
    for z in (-37, -24):
        put(block("ne:environment_monitor", W), -177, 147, z)
        put(block("gc:oxygen_detector"), -177, 148, z)
    box(GRAPHITE, -195, 146, -27, -195, 151, -23)
    display(-195, 148, -25, E, "AIR", 5, 3)
    for z in range(-32, -26):
        put(block("gs:oxygen_storage_module_1", W), -181, 147, z)
        put(BUS, -180, 147, z)
    put(block("ne:power_panel", E), -195, 147, -25)
    for x in (-194, -181):
        for z in (25, 37):
            tank(x, 126, z, 6, ICE if x < -187 else AQUA, 2)
    bank(-187, 126, 24, S, [("ep:basic_purifier", 0), ("ep:basic_purifier", 0)], AQUA)
    box(block("gc:fluid_pipe", 3), -194, 134, 25, -194, 134, 37)
    box(block("gc:fluid_pipe", 9), -181, 134, 25, -181, 134, 37)
    for x in (-190, -185):
        locker(x, 126, 39, N)
    shaft(-192, 30, {126: "水处理", 146: "制氧充装"}, E, GREEN)
    display(-187, 128, 40, N, "BOTANY", 5, 3)


def build():
    power()
    life()
    # Dedicated bays. Powered lever pauses new jobs. Machines remain usable by hand.
    for x, z, face, meta, label in ((180, -35, E, 1, "电池回充"), (-180, 29, W, 2, "氧瓶回充")):
        dx = VEC[face][0]
        put(block("mc:lever", meta), x + dx, 147, z)
        sign(x, 149, z, face, label)

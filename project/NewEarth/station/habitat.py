"""Outer-ring residential promenade, greenhouse, mess and three pairs of miniature cabins."""

import math

from blocks import (
    AIR,
    AIR_IN,
    ALLOY,
    AQUA,
    BARS,
    CLEAR,
    COBALT,
    COPPER,
    CYAN,
    FLOOR,
    FROST,
    GLASS,
    GLAZE,
    GRAPHITE,
    GREEN,
    LAMP,
    LINING,
    MESH,
    PANE,
    PIPE,
    PORCELAIN,
    RACK,
    SHELF,
    SIDES,
    SILVER,
    SLAB,
    SMOKE,
    STEEL,
    TIN,
    TINT,
    VEC,
    WALL,
    WHITE,
    E,
    N,
    S,
    W,
    block,
    border,
    box,
    disk,
    light,
    put,
    sign,
    stair,
    strip,
)
from industry import bare_bay
from kit import (
    link,
    locker,
    platform,
    portal,
    shell,
    tank,
    tube,
)
from layout import ROOMS

LEAF = block("mc:leaves", 4)
BIRCH = block("mc:leaves", 6)
PLANT = block("mc:grass")
NIGHT = block("mc:carpet", 7)
PADDED = block("mc:carpet", 8)
COVER = block("mc:carpet", 0)


def berth(x, y, z, side, high=False):
    """Recessed white bunk with an instrument rail, ventilation slot and storage below."""
    base = y + int(high)
    for s in (0, 1):
        u = x + side * s
        box(GRAPHITE, u, y, z - 2, u, base, z + 1)
        box(SHELF, u, base, z - 1, u, base, z + 1)
        box(PADDED, u, base + 1, z - 1, u, base + 1, z + 1)
        put(COVER, u, base + 1, z - 1)
        box(LINING, u, base + 1, z - 2, u, base + 2, z - 2)
        box(FLOOR, u, base + 3, z - 2, u, base + 3, z + 1)
        box(SLAB, u, base + 4, z - 2, u, base + 4, z + 1)
        put(COBALT, u, base + 1, z + 2)
        put(SLAB, u, base + 2, z + 2)
        put(ALLOY, u, base, z + 2)
    box(TIN, x + side, base + 1, z - 1, x + side, base + 2, z + 1)
    box(FROST, x + side, base + 2, z - 1, x + side, base + 2, z + 1)
    put(block("gc:view_screen", 3), x, base + 1, z - 2)
    strip(x, base + 3, z - 1, 0, 0xFFE4B8)
    if high:
        put(block("gc:parachest", WALL[W if side > 0 else E]), x, y, z)
        put(stair(E if side > 0 else W), x - side, y, z + 1)
        put(stair(E if side > 0 else W), x, y + 1, z + 1)


def planter(x, y, z, span, kind=0):
    box(TIN, x - 1, y, z - 1, x + span, y, z + 1)
    for i in range(span):
        put(PLANT, x + i, y, z)
        put(block("mc:red_flower", (i + kind) % 9) if i % 3 else block("mc:tallgrass", 2), x + i, y + 1, z)
        if i % 4 == 2:
            put(LAMP, x + i, y, z + 1)


def garden_column(x, y, z, h):
    """Leafy hydroponic trays around a sealed coolant riser, no wooden trunks."""
    box(COBALT, x, y, z, x, y + h, z)
    for side in SIDES:
        box(ALLOY, x + side, y, z, x + side, y + h, z)
    for j in range(2, h + 1, 3):
        r = 2 if j < h - 1 else 1
        disk(FLOOR, x, y + j - 1, z, r + 1, r)
        disk(LEAF, x, y + j, z, r + 1, 1)
        disk(BIRCH, x, y + j + 1, z, r, 1)
        for s in SIDES:
            put(LAMP, x, y + j - 1, z + s * r)
            put(LEAF, x + s * (r + 1), y + j + 1, z + s)
    put(LAMP, x, y + h + 1, z)


def bench(x, y, z, length, facing):
    dx, dz = VEC[facing]
    for k in range(length):
        u, v = x + k * abs(dz), z + k * abs(dx)
        put(stair((facing + 2) % 4), u, y, v)
    for k in (-1, length):
        put(SLAB, x + k * abs(dz), y, z + k * abs(dx))


def dome():
    shell("garden", "nsew", False, False)
    # Two pressure hulls on reinforced, canted shoulders. Fill vertical risers as
    # well as the crown so the stair-stepped glazing never leaves horizontal slits.
    box(AIR, -58, 166, -368, -18, 178, -340)
    for i in range(-20, 21):
        x = -38 + i
        local = abs(abs(i) - 10)
        ceiling = 169 + round(7 * math.sqrt(1 - (local / 10) ** 2))
        edge = 169 + round(7 * math.sqrt(max(0, 1 - ((local + 1) / 10) ** 2)))
        box(AIR_IN, x, 166, -367, x, ceiling - 1, -341)
        for z in range(-368, -339):
            rib = (z + 368) % 7 == 0 or i in (-20, 0, 20)
            box(LINING if rib else TINT, x, min(edge + 1, ceiling), z, x, ceiling, z)
            if rib:
                put(STEEL, x, ceiling + 1, z)
                if i % 5 == 0:
                    put(LAMP, x, ceiling, z)
            if z in (-368, -340):
                box(ALLOY if i % 10 == 0 else GLAZE, x, 164, z, x, ceiling - 1, z)
        if i in (-20, 20):
            box(LINING, x, 165, -368, x, 169, -340)
    for z in (-367, -360, -347, -341):
        for x in (-56, -20):
            box(LINING, x, 154, z, x, 167, z + 1)
            box(FLOOR, x, 155, z, x, 156, z + 1)
            put(LAMP, x, 165, z)
    # Four real stations on a combined feed shelf. Dark continuous vents and light hoods.
    for i in (-51, -43, -34, -26):
        box(GRAPHITE, i - 2, 154, -365, i + 2, 154, -361)
        box(ALLOY, i - 2, 155, -365, i + 2, 155, -361)
        put(block("gs:hydroponic_base"), i, 155, -361)
        for k in (-363, -364):
            put(block("gs:hydroponic_farm"), i, 156, k)
        for s in SIDES:
            box(TIN, i + 2 * s, 155, -365, i + 2 * s, 159, -365)
            box(LEAF, i + s, 156, -364, i + s, 156, -362)
            box(LAMP, i + s, 158, -364, i + s, 158, -362)
            box(SLAB, i + s, 159, -364, i + s, 159, -361)
        box(PIPE, i, 153, -365, i, 153, -360)
        box(STEEL, i - 2, 159, -366, i + 2, 159, -365)
        box(WHITE, i - 2, 159, -364, i + 2, 159, -361)
        box(SHELF, i - 2, 158, -361, i + 2, 158, -361)
        box(BARS, i, 160, -365, i, 170, -365)
    for i in (-54, -22):
        tank(i, 154, -358, 5, AQUA, 2)
    for i in (-48, -28):
        disk(GRAPHITE, i, 153, -350, 7)
        disk(ALLOY, i, 153, -350, 6)
        disk(LINING, i, 154, -350, 5)
        disk(PLANT, i, 154, -350, 4)
        disk(SLAB, i, 155, -350, 5, 5)
        for a in range(26):
            u = i + round(4 * math.cos(a * math.tau / 26))
            v = -350 + round(4 * math.sin(a * math.tau / 26))
            put(block("mc:red_flower", (a + 2) % 9) if a % 4 else LEAF, u, 155, v)
        garden_column(i, 155, -350, 8)
        bench(i - 2, 154, -343, 5, N)
        for s in SIDES:
            box(ALLOY, i + 5 * s, 154, -356, i + 5 * s, 155, -344)
            box(LEAF, i + 5 * s, 156, -356, i + 5 * s, 156, -344)
        for z in (-355, -350, -345):
            put(LAMP, i, 154, z)
    box(FLOOR, -41, 153, -365, -35, 153, -341)
    for x in (-41, -35):
        box(LINING, x, 153, -364, x, 153, -342)
        for z in range(-362, -341, 5):
            strip(x, 153, z, 1, 0xA4F4FF, True)
    box(TINT, -39, 153, -365, -37, 153, -343)
    box(block("mc:water"), -39, 152, -365, -37, 152, -343)
    box(AQUA, -39, 151, -365, -37, 151, -343)
    for z in range(-364, -342, 3):
        put(LAMP, -38, 151, z)
    for x in (-49, -27):
        put(block("ne:environment_monitor", N), x, 155, -341)
    for x in (-54, -48, -42, -37, -32, -27, -22):
        for z in (-363, -357, -351, -345):
            light(x, 156, z)
            light(x, 162, z)
    for x in (-56, -20):
        for z in range(-358, -349):
            strip(x, 166, z, 0, 0xD6FAFF, True)
    portal("z", -368, 154, -38, 2, COBALT)


def mess():
    shell("dining", "ws", False, False)
    box(FLOOR, -89, 153, -371, -63, 153, -337)
    # The pantry is the solid inner wall. Its lower plinth and overhead bins
    # run into the same ring as the window seating opposite.
    for x in (-84, -68):
        box(ALLOY, x, 153, -370, x, 153, -338)
    for z in (-368, -361, -347, -340):
        box(STEEL, -67, 154, z - 2, -63, 160, z + 2)
        box(LINING, -67, 154, z - 2, -67, 154, z + 2)
        box(SHELF, -68, 154, z - 2, -68, 154, z + 2)
        box(GRAPHITE, -67, 155, z - 1, -67, 156, z + 1)
        box(AIR_IN, -67, 155, z - 1, -67, 156, z + 1)
        box(LINING, -67, 157, z - 2, -67, 159, z + 2)
        box(SLAB, -68, 159, z - 2, -68, 159, z + 2)
        box(ALLOY, -68, 160, z - 2, -67, 162, z + 2)
        put(COBALT, -68, 154, z - 2)
        for k in range(-1, 2):
            strip(-67, 157, z + k, 0, 0xFFDBAB, True)
        put(block("gc:parachest", WALL[W]), -66, 155, z)
        put(block("ne:order_filler", W), -67, 155, z + 2)
        put(block("mc:cauldron", 3), -67, 154, z - 1)
        put(PIPE, -67, 153, z - 1)
    box(ALLOY, -89, 164, -371, -63, 164, -337)
    box(PORCELAIN, -88, 163, -371, -86, 163, -337)
    box(PORCELAIN, -66, 163, -371, -64, 163, -337)
    # Rounded commissary tables with shadow gaps, a pedestal, gimballed
    # stools and a lamp integrated in each overhead cable tray.
    for z in (-364, -354, -344):
        box(FLOOR, -80, 153, z - 3, -72, 153, z + 3)
        border(ALLOY, -80, 153, z - 3, -72, 153, z + 3)
        box(GRAPHITE, -78, 153, z - 2, -74, 153, z + 2)
        box(SHELF, -77, 154, z - 2, -75, 154, z + 2)
        box(PORCELAIN, -76, 154, z - 1, -76, 154, z + 1)
        for i in (-80, -76, -72):
            light(i, 156, z)
        for s in SIDES:
            for t in SIDES:
                put(AIR_IN, -76 + s, 154, z + 2 * t)
                put(PADDED, -76 + s, 155, z + t)
                put(stair(W if s < 0 else E), -76 + s * 3, 154, z + t)
                put(SHELF, -76 + s * 3, 154, z)
            box(GRAPHITE, -76 + 2 * s, 159, z - 3, -76 + 2 * s, 161, z + 3)
            box(WHITE, -76 + s, 160, z - 3, -76 + s, 161, z + 3)
            for j in range(-2, 3):
                strip(-76 + s, 159, z + j, 0, 0xFFF2D3, True)
            box(ALLOY, -77, 159, z + 3 * s, -75, 160, z + 3 * s)
        box(FLOOR, -78, 162, z - 3, -74, 164, z + 3)
        box(LINING, -76, 160, z - 3, -76, 161, z + 3)
        # Window bar continuous with the sill. No floating fixtures or timber.
        box(SHELF, -89, 154, z - 2, -88, 154, z + 2)
        for k in (-2, 0, 2):
            put(stair(E), -86, 154, z + k)
        box(FROST, -90, 155, z - 3, -90, 160, z + 3)
        box(LINING, -89, 160, z - 3, -88, 163, z + 3)
        box(SHELF, -88, 159, z - 3, -88, 159, z + 3)
        for k in range(-2, 3):
            strip(-89, 159, z + k, 0, 0xFFE2B9, True)
    for z in (-369, -359, -349, -339):
        for i in range(4):
            box(LINING, -89 + i, 154 if i == 0 else 158 + i, z - 1, -89 + i, 163, z)
            box(ALLOY, -63 - i, 154 if i == 0 else 158 + i, z - 1, -63 - i, 163, z)
        box(ALLOY, -86, 162, z - 1, -66, 163, z)
        box(FLOOR, -86, 161, z, -66, 161, z)
        box(COBALT, -89, 155, z, -89, 156, z)
        light(-84, 157, z)
        light(-70, 157, z)
    for x in (-83, -69):
        box(FLOOR, x, 163, -370, x, 163, -338)
        for z in range(-369, -338):
            if z % 10 not in (0, 1):
                strip(x, 163, z, 0, 0xDBF4FF, True)
    link("x", -62, -58, 154, -354, 2, COBALT)
    portal("x", -63, 154, -354, 2, COPPER)
    box(AIR_IN, -67, 154, -356, -63, 158, -352)
    box(FLOOR, -67, 153, -356, -63, 153, -352)
    for z in (-369, -339):
        planter(-81, 154, z, 8, 6)


def suite(key, kind):
    shell(key, "nw" if kind == 0 else "n", kind == 1, False)
    x, z = ROOMS[key].x, ROOMS[key].z
    tint = (COBALT, COBALT, COPPER)[kind]
    box(FLOOR, x - 9, 153, z - 11, x + 9, 153, z + 11)
    border(STEEL, x - 8, 153, z - 10, x + 8, 153, z + 10)
    border(ALLOY, x - 7, 153, z - 9, x + 7, 153, z + 9)
    box(FLOOR, x - 2, 153, z - 5, x + 2, 153, z + 10)
    for s in SIDES:
        box(ALLOY, x + s * 3, 153, z - 4, x + s * 3, 153, z + 8)
    for v in (-5, 2, 8):
        box(PORCELAIN, x - 9, 161, z + v, x + 9, 162, z + v)
        for side in SIDES:
            for j in range(3):
                box(LINING, x + (9 - j) * side, 159 + j, z + v, x + (9 - j) * side, 162, z + v)
    for s in SIDES:
        box(GRAPHITE, x + s * 3, 162, z - 10, x + s * 3, 162, z + 10)
        for t in range(-9, 10):
            if t not in (-5, 2, 8) and (kind or t > -6):
                strip(x + 3 * s, 162, z + t, 0, 0xFFEDD0 if kind != 0 else 0xDFEFFF, True)
        box(SHELF, x + s * 8, 159, z - 9, x + s * 9, 159, z + 9)
        for t in (-8, -3, 0, 4, 8):
            light(x + s * 3, 156, z + t)
            light(x + s * 6, 159, z + t)
    portal("z", -390, 154, x, 1, tint, 4)
    # The berth and storage form a single wall cassette. The inner opening
    # has a folded frame and reading light; only the pressure window faces space.
    box(STEEL, x - 9, 154, z - 5, x - 6, 160, z + 3)
    box(ALLOY, x - 5, 154, z - 5, x - 5, 160, z + 3)
    box(AIR_IN, x - 8, 155, z - 4, x - 5, 158, z + 2)
    box(SILVER, x - 8, 154, z - 4, x - 5, 154, z + 2)
    box(GRAPHITE, x - 8, 155, z - 4, x - 6, 155, z + 1)
    box(PADDED, x - 8, 156, z - 3, x - 6, 156, z + 1)
    box(COVER, x - 8, 156, z - 4, x - 6, 156, z - 4)
    box(COBALT, x - 8, 155, z + 2, x - 6, 156, z + 2)
    box(FROST, x - 9, 156, z - 4, x - 9, 158, z + 2)
    box(CLEAR, x - 10, 156, z - 4, x - 10, 158, z + 2)
    for j in range(-4, 3):
        strip(x - 6, 159, z + j, 0, 0xFFE7C7, True)
        put(SHELF, x - 5, 158, z + j)
    for j in (-4, 2):
        box(TIN, x - 5, 155, z + j, x - 5, 158, z + j)
        strip(x - 5, 156, z + j, WALL[E], 0x62DEE1, True)
    box(stair(W), x - 4, 154, z - 3, x - 4, 154, z + 1)
    put(block("gc:view_screen", WALL[E]), x - 5, 155, z + 3)
    for i in (-7, -4, 5, 8):
        locker(x + i, 154, z + 10, N)
        box(LINING, x + i - 1, 158, z + 10, x + i + 1, 160, z + 11)
    # Desk and reading light under the wraparound observation window.
    box(GRAPHITE, x + 4, 154, z - 10, x + 8, 154, z - 10)
    box(SHELF, x + 4, 154, z - 9, x + 8, 154, z - 9)
    box(ALLOY, x + 4, 154, z - 10, x + 4, 157, z - 10)
    put(stair(S), x + 6, 154, z - 7)
    put(block("gc:view_screen", 3), x + 4, 155, z - 10)
    put(block("ne:environment_monitor", S), x + 4, 156, z - 10)
    if kind == 0:
        # North looks along the inhabited band. A wraparound sky window sees
        # above it and to the west, and the recessed lower seats face Earth.
        box(GLAZE, x - 10, 154, z - 11, x - 10, 161, z - 6)
        box(GLAZE, x - 10, 154, z - 12, x + 8, 161, z - 12)
        box(LINING, x - 10, 162, z - 12, x + 9, 164, z - 6)
        box(TINT, x - 8, 162, z - 11, x + 7, 164, z - 6)
        box(LINING, x - 10, 154, z - 12, x - 10, 161, z - 12)
        for i in (-8, -1, 7):
            box(PORCELAIN, x + i, 154, z - 12, x + i, 162, z - 12)
            box(PORCELAIN, x + i, 162, z - 11, x + i, 162, z - 6)
            box(LINING, x + i, 161, z - 11, x + i, 161, z - 10)
            put(SHELF, x + i, 160, z - 11)
        for i in range(-6, 7):
            if abs(i) > 3:
                strip(x + i, 160, z - 10, 0, 0xA1DEF0)
                box(ALLOY, x + i, 161, z - 10, x + i, 161, z - 9)
        box(STEEL, x - 7, 150, z - 11, x + 3, 151, z - 6)
        border(ALLOY, x - 7, 152, z - 11, x + 3, 153, z - 6)
        box(AIR_IN, x - 6, 152, z - 10, x + 2, 153, z - 7)
        box(TINT, x - 5, 151, z - 10, x + 1, 151, z - 8)
        box(AIR, x - 5, 150, z - 10, x + 1, 150, z - 8)
        bench(x - 5, 152, z - 7, 4, N)
        box(stair(S), x, 153, z - 6, x + 2, 153, z - 6)
        box(stair(S), x, 152, z - 7, x + 2, 152, z - 7)
        put(block("ne:planet_projector"), x + 7, 155, z - 10)
        box(SMOKE, x + 9, 155, z - 8, x + 9, 156, z - 6)
        bench(x + 3, 154, z + 3, 5, N)
        box(SHELF, x + 4, 154, z + 1, x + 6, 154, z + 1)
    elif kind == 1:
        planter(x - 7, 154, z + 5, 7, 4)
        planter(x + 4, 154, z - 3, 4, 6)
        disk(ALLOY, x + 5, 154, z + 5, 3)
        disk(PLANT, x + 5, 154, z + 5, 2)
        garden_column(x + 5, 155, z + 5, 4)
        put(PIPE, x + 6, 153, z + 6)
        box(CLEAR, x + 4, 163, z - 8, x + 7, 164, z + 8)
    else:
        box(TIN, x + 2, 158, z + 3, x + 9, 158, z + 10)
        box(RACK, x + 8, 159, z + 4, x + 8, 161, z + 9)
        box(ALLOY, x + 2, 159, z + 10, x + 8, 161, z + 10)
        box(PANE, x + 2, 159, z + 3, x + 7, 159, z + 3)
        for t in (4, 6, 8):
            put(block("ne:sample_case", W), x + 8, 160, z + t)
        box(STEEL, x + 3, 154, z + 4, x + 3, 157, z + 4)
        for j in range(5):
            box(stair(E), x + 2 + j, 154 + j, z + 6, x + 2 + j, 154 + j, z + 7)
            box(AIR_IN, x + 2 + j, 155 + j, z + 6, x + 2 + j, 158 + j, z + 7)
        for i in (-5, 0):
            box(RACK, x + i - 1, 154, z - 10, x + i + 1, 154, z - 9)
            put(block("ne:sample_case"), x + i, 155, z - 9)
            strip(x + i, 161, z - 10, 0, 0xFFEDD7)
        box(GLAZE, x - 9, 155, z - 12, x + 9, 160, z - 12)


def cabins():
    for category, key in enumerate(("pilot", "mechanic", "biologist")):
        for m, s in enumerate(SIDES, 1):
            k = key + str(m)
            x, z = ROOMS[k].x, ROOMS[k].z
            shell(k, "n", False, False)
            colour = (COBALT, COPPER, COBALT)[category]
            portal("z", z + 5, 154, x, 1, colour, 4)
            box(FLOOR, x - 3, 153, z - 4, x + 3, 153, z + 4)
            box(ALLOY, x, 153, z - 4, x, 153, z + 4)
            box(GRAPHITE, x + 3 * s, 154, z - 4, x + 3 * s, 158, z + 4)
            box(ALLOY, x - 3 * s, 154, z - 4, x - 3 * s, 158, z + 4)
            for side in SIDES:
                box(LINING, x + side * 2, 158, z - 4, x + side * 3, 158, z + 4)
                for j in range(-3, 4):
                    strip(x + side, 159, z + j, 0, 0xFFECD8 if m == 1 else 0xCCE8FF, True)
                box(FLOOR, x + 3 * side, 156, z + 3, x + 3 * side, 158, z + 4)
            berth(x + s * 2, 154, z - 1, s, category == 1)
            put(block("gc:parachest", WALL[W if s > 0 else E]), x + s * 2, 154, z + 3)
            box(LINING, x + 2 * s, 156, z + 3, x + 3 * s, 158, z + 4)
            # A continuous equipment rail, recessed desk, narrow port and overhead locker.
            box(SHELF, x - s * 3, 154, z - 4, x - s, 154, z - 4)
            box(GRAPHITE, x - s * 3, 155, z - 3, x - s * 3, 156, z + 2)
            box(SHELF, x - s * 2, 157, z - 3, x - s * 3, 157, z + 2)
            put(stair(S), x - s * 2, 154, z - 2)
            box(FROST, x - 2, 155, z - 5, x + 2, 157, z - 5)
            for i in (-2, 2):
                put(ALLOY, x + i, 157, z - 5)
                put(ALLOY, x + i, 155, z - 5)
            box(colour, x - 3, 153, z + 3, x + 3, 153, z + 3)
            if category == 0:
                put(block("gc:view_screen", WALL[E if s > 0 else W]), x - s * 3, 155, z - 1)
                put(block("ne:planet_projector"), x - s * 2, 154, z + 1)
            elif category == 1:
                box(MESH, x - s * 3, 155, z - 1, x - s * 3, 156, z + 2)
                put(block("gc:compact_workbench"), x - s * 3, 154, z + 1)
                put(block("ne:power_panel", E if s > 0 else W), x - s * 3, 155, z + 2)
            else:
                planter(x - 3 if s > 0 else x + 1, 154, z + 2, 2, 1 + m)
                put(block("ne:sample_case"), x - s, 155, z - 4)
                put(block("gc:basic_block_moon", 4 if s > 0 else 6), x + s * 3, 155, z + 2)


# Two existing glazed bays, one facing the rings and one facing satellite parent planets.
# The north section follows the lowered arc outside the cabins. Both leave the public
# walkway at its original height, with the exposed truss passing under the new floor.
WINDOWS = ((-43, 154, 1), (43, 145, -1))


def observation(cx, y, side):
    def fill(material, u0, h0, d0, u1, h1, d1):
        box(material, cx + u0, y + h0, side * d0, cx + u1, y + h1, side * d1)

    def panel(u, h, depth, face, colour, rotate=False):
        strip(cx + u, y + h, side * depth, face, colour, rotate)

    inside = N if side > 0 else S
    accent = 0x82E3EC if side > 0 else 0xFFCB83
    # A wide uninterrupted central window, with two angled returns. Every pane
    # has a solid sill and header. Even the edge-on stepped joints have a seal.
    for u in range(-13, 14):
        a = abs(u)
        edge = 450 - max(0, a - 7)
        height = 8 - max(0, a - 9)
        fill(STEEL, u, -2, 436, u, -2, edge)
        fill(ALLOY if a <= 5 else FLOOR, u, -1, 436, u, -1, edge)
        fill(AIR_IN, u, 0, 436, u, height - 1, edge - 1)
        fill(LINING, u, height, 436, u, height, edge)
        fill(ALLOY, u, height + 1, 436, u, height + 1, edge)
        fill(GLAZE, u, 0, edge, u, height - 1, edge)
        fill(ALLOY, u, 0, 436, u, height - 1, 436)
        if a == 13:
            fill(STEEL, u, 0, 436, u, height, edge)
            fill(LINING, u, 1, 439, u, 3, edge - 1)
        if a in (7, 12, 13):
            fill(PORCELAIN, u, 0, edge, u, height, edge)
        if 7 < a < 12:
            fill(GLAZE, u, 0, edge - 1, u, height - 1, edge)
        # A lowered sill keeps the limb visible from the seats on the main level.
        # Take the old truss around the glass, never across the view below.
        if a <= 6:
            fill(STEEL, u, -6, 443, u, -2, 446)
            fill(AIR, u, -12, 447, u, -6, 449)
            fill(CLEAR, u, -5, 447, u, -5, 449)
            fill(AIR_IN, u, -4, 447, u, -1, 449)
            fill(ALLOY, u, -5, 450, u, -5, 450)
            fill(GLAZE, u, -4, 450, u, -1, 450)
            fill(CLEAR, u, height, 444, u, height, 449)
            fill(AIR, u, height + 1, 444, u, height + 1, 449)
        if a in (3, 7, 12):
            fill(ALLOY, u, height, 437, u, height, edge)
            fill(TIN, u, height + 1, 437, u, height + 1, edge)
        if a in (7, 12):
            fill(STEEL, u, -4, 437, u, -2, edge)
            fill(COBALT, u, -2, edge, u, height + 1, edge)
            fill(LINING, u, 0, edge - 1, u, height, edge - 1)
            fill(LAMP, u, height - 1, edge, u, height, edge)
        if a == 7:
            fill(STEEL, u, -5, 446, u, -1, 450)
            fill(LINING, u, -4, 447, u, -1, 449)
            fill(LAMP, u, -4, 448, u, -4, 448)
    # A continuous flight facing the upper gallery. Back every stair with a
    # solid block; the stair collision shape alone does not hold GC air.
    for i in range(4):
        d = 443 + i
        if i:
            fill(AIR_IN, -5, -i, d, 5, -1, d)
        fill(stair(inside), -5, -i - 1, d, 5, -i - 1, d)
        for hand in SIDES:
            fill(LINING, hand * 6, -4, d, hand * 6, -1, d)
            if i >= 2:
                panel(hand * 6, 1 - i, d, WALL[W if hand > 0 else E], accent, True)
    # Clear the mouth to the circulation ring at foot level. A deep frame
    # separates the seating from the full-width through route behind it.
    fill(AIR_IN, -5, 0, 433, 5, 4, 438)
    fill(ALLOY, -5, -1, 433, 5, -1, 438)
    fill(PORCELAIN, -5, 5, 436, 5, 5, 437)
    fill(SILVER, -2, -1, 436, 2, -1, 442)
    for hand in SIDES:
        inward = W if hand > 0 else E
        fill(PORCELAIN, hand * 6, 0, 436, hand * 6, 5, 437)
        fill(GRAPHITE, hand * 7, 0, 437, hand * 11, 4, 437)
        fill(COBALT, hand * 7, 1, 437, hand * 11, 1, 437)
        fill(ALLOY, hand * 7, 2, 437, hand * 11, 3, 437)
        fill(GRAPHITE, hand * 3, -1, 437, hand * 3, -1, 442)
        fill(LINING, hand * 6, -1, 438, hand * 6, -1, 442)
        for depth in (438, 442):
            put(LAMP, cx + hand * 3, y - 1, side * depth)
        for depth in (438, 444):
            # Suspended arch with compact, paired light bars over the seats.
            fill(LINING, hand * 11, 4, depth, hand * 12, 5, depth)
            fill(PORCELAIN, hand * 9, 5, depth, hand * 11, 6, depth)
            fill(PORCELAIN, hand * 7, 6, depth, hand * 9, 7, depth)
            fill(LINING, hand * 2, 7, depth, hand * 7, 7, depth)
            for offset in range(3, 7):
                panel(hand * offset, 6, depth, 0, 0xFFE4BB, True)
        # Recessed side lounges and low consoles do not cross the line of sight.
        fill(GRAPHITE, hand * 8, 0, 438, hand * 12, 0, 442)
        fill(SILVER, hand * 8, 1, 438, hand * 11, 1, 438)
        for offset in (8, 9, 10):
            put(stair(inside), cx + hand * offset, y + 1, side * 439)
        fill(SHELF, hand * 8, 1, 441, hand * 10, 1, 441)
        for depth in range(439, 443):
            panel(hand * 12, 3, depth, WALL[inward], accent, True)
        fill(LINING, hand * 6, 0, 443, hand * 7, 0, 444)
        fill(GRAPHITE, hand * 6, 1, 444, hand * 7, 1, 444)
        put(SLAB, cx + hand * 7, y + 1, side * 443)
        panel(hand * 7, 1, 444, WALL[inside], accent, True)
        if hand == side:
            sign(cx + hand * 6, y + 1, side * 444, inside, "观景调度")
        else:
            put(block("ne:environment_monitor", inside), cx + hand * 6, y + 1, side * 444)
        sign(cx + hand * 6, y + 2, side * 436, inside, "环廊", "南侧观景窗" if side > 0 else "北侧观景窗")
        for depth in (439, 441, 443):
            light(cx + hand * 9, y + 3, side * depth)
    for u in (-5, 0, 5):
        for depth in (440, 445, 448):
            light(cx + u, y + 2, side * depth)
        light(cx + u, y - 2, side * 448)


def promenade():
    # The common ring concourse crosses the north spine; the blank room has a second exit.
    tube("x", -90, 80, 154, -386, 3, COPPER, 5)
    box(AIR_IN, -87, 154, -388, -72, 158, -384)
    box(FLOOR, -87, 153, -388, -72, 153, -384)
    for i in (-81, -61, -41):
        portal("z", -390, 154, i, 1, COPPER, 4)
        box(AIR_IN, i - 1, 154, -389, i + 1, 157, -384)
    for x in (36, 44, 52, 60, 68, 76):
        portal("z", -390, 154, x, 1, COPPER, 4)
        box(AIR_IN, x - 1, 154, -391, x + 1, 157, -387)
        box(ALLOY, x - 1, 153, -391, x + 1, 153, -387)
    for x in (-76, -38, 40):
        new_end = {-76: -372, -38: -368, 40: -364}[x]
        link("z", -382, new_end, 154, x, 2, GREEN if x < 0 else CYAN)
    link("x", -18, -4, 154, -353, 3, GREEN)
    link("x", 4, 18, 154, -357, 3, CYAN)
    shell("lobby", "ew", True, False)
    for sign_z in (-385, -371):
        portal("z", sign_z, 154, 0, 3, COPPER)
    platform(5, 154, -378, 113, 112, "北厅 · 基地")
    locker(-6, 154, -374, E)
    put(PIPE, -7, 155, -377)
    put(block("ne:order_filler", E), -7, 155, -376)
    box(AIR_IN, -3, 154, -390, 3, 158, -385)
    box(ALLOY, -3, 153, -390, 3, 153, -385)
    for s in SIDES:
        box(AIR_IN, 4 * s, 154, -389, 10 * s, 158, -385)
        box(FLOOR, 4 * s, 153, -389, 10 * s, 153, -385)
    bare_bay("reserve", "new", [("n", 0), ("s", 0)], [("s", -17), ("s", 17)], GREEN)
    tube("z", -430, -422, 154, 0, 3, CYAN, 5)
    box(AIR_IN, -2, 154, -434, 2, 158, -422)
    box(FLOOR, -2, 153, -434, 2, 153, -422)
    box(AIR_IN, -2, 154, -390, 2, 158, -384)
    box(FLOOR, -2, 153, -390, 2, 153, -384)


def build():
    dome()
    mess()
    for n, key in enumerate(("orbit", "grove", "archive")):
        suite(key, n)
    cabins()
    shell("horizon", "sn", True, False)
    box(GLASS, 20, 154, -350, 60, 161, -350)
    box(CLEAR, 22, 153, -353, 59, 153, -351)
    box(AIR, 22, 150, -353, 59, 152, -351)
    for x in (24, 34, 44, 54):
        bench(x, 154, -354, 5, S)
        put(block("ne:planet_projector"), x + 5, 154, -352)
    promenade()
    for bay in WINDOWS:
        observation(*bay)

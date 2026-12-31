"""Interior construction details shared by adjacent modules."""

from itertools import pairwise

from blocks import (
    AIR,
    AIR_IN,
    ALLOY,
    AQUA,
    BLUE,
    BUS,
    CLEAR,
    COBALT,
    COPPER,
    CTRL,
    CYAN,
    DARK,
    FLOOR,
    GLAZE,
    GOLD,
    GRAPHITE,
    GREEN,
    HYDRAULIC,
    LAMP,
    LINING,
    LOCK,
    LOGISTICS,
    PAD,
    PIPE,
    PORCELAIN,
    RACK,
    RED,
    SHELF,
    SIDES,
    SLAB,
    STEEL,
    STRUT,
    TANK,
    TIN,
    VEC,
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
    fit,
    light,
    put,
    sign,
    stair,
    strip,
)
from layout import ROOMS

# Exact closed leaves of GC airlocks and the interlocked boarding doors.
DOORS = set()
SHAFTS = {}
LIVERY = (COBALT, COBALT, COBALT, COBALT, COBALT, COPPER, COBALT, COPPER)
DECKS = (FLOOR, FLOOR, FLOOR, FLOOR, ALLOY, FLOOR, FLOOR, DARK)


def cross(axis):
    """Local coordinates (along path, elevation, right-angle offset)."""
    if axis == "x":
        return box
    if axis == "z":
        return lambda m, u, v, w, uu, vv, ww: box(m, w, v, u, ww, vv, uu)
    raise ValueError(axis)


def shell(key, windows="nesw", skylight=False, ribs=True):
    """Continuous pressure vessel. Window bands sit inside two rings of metal,
    and a suspended headliner leaves the load-carrying top skin intact."""
    room = ROOMS[key]
    x, y, z = room.x, room.y, room.z
    a, _, c, b, t, d = room.bounds
    f, top = y - 1, t + 1
    accent, deck = LIVERY[room.zone], DECKS[room.zone]
    industrial = room.zone in (2, 5, 7)
    wall = LINING if industrial else ALLOY
    big = min(room.w, room.d) > 11
    small = room.h <= 6
    inset = ribs and big and not room.empty
    box(AIR_IN, a, y, c, b, t, d)
    box(STEEL, a - 1, f - 1, c - 1, b + 1, f - 1, d + 1)
    box(deck, a - 1, f, c - 1, b + 1, f, d + 1)
    box(STRUT, a - 1, top + 1, c - 1, b + 1, top + 1, d + 1)
    box(wall, a - 1, top, c - 1, b + 1, top, d + 1)
    border(STEEL, a - 1, y, c - 1, b + 1, t, d + 1)
    border(GRAPHITE, a, f, c, b, f, d)
    if big:
        border(ALLOY, a + 1, f, c + 1, b - 1, f, d - 1)
        border(FLOOR, a + 2, f, c + 2, b - 2, f, d - 2)
        border(STEEL, a + 1, top, c + 1, b - 1, top, d - 1)
    for side, axis, u, v, start, end, centre in (
        ("n", "z", c - 1, c, a, b, x),
        ("s", "z", d + 1, d, a, b, x),
        ("e", "x", b + 1, b, c, d, z),
        ("w", "x", a - 1, a, c, d, z),
    ):
        draw = cross(axis)
        width = end - start + 1
        draw(wall, u, y, start, u, t, end)
        draw(GRAPHITE, u, y, start, u, y, end)
        draw(FLOOR, u, t, start, u, t, end)
        if not small:
            draw(ALLOY, u, y + 1, start, u, y + 1, end)
            draw(STEEL, u, t - 2, start, u, t - 2, end)
            draw(wall, u, t - 1, start, u, t - 1, end)
        # Lower sill, real tinted glazing, dark gasket and a continuous pressure rib.
        if side in windows:
            low = y + 1
            high = min(t - 1 if small else t - 3, y + (7 if room.h >= 12 else 5))
            draw(GRAPHITE, u, low, start + 1, u, high + 1, end - 1)
            draw(GLAZE, u, low, start + 2, u, high, end - 2)
        elif not small:
            draw(STEEL, u, y + 2, start, u, y + 2, end)
            draw(ALLOY, u, y + 3, start, u, y + 3, end)
        for k in range(start, end + 1):
            off = abs(k - centre)
            post = k in (start, end) or width >= 13 and off % 10 == 5
            if post:
                draw(LINING, u, y, k, u, t, k)
                draw(wall, u, y + 1, k, u, t - 1, k)
                if inset:
                    s = v - u
                    draw(PORCELAIN, v, y + 4, k, v, t - 1, k)
                    draw(PORCELAIN, v + s, t - 2, k, v + s, t, k)
                    draw(PORCELAIN, v + 2 * s, t - 1, k, v + 2 * s, t, k)
                    draw(accent, u, y + 2, k, u, y + 2, k)
            if off % 10 == 4 and industrial:
                draw(LAMP, u, t - 2, k, u, t - 2, k)
        if inset:
            # A stepped continuous haunch on both edges reads as one octagonal section.
            step = v - u
            draw(wall, v, t - 1, start, v, t, end)
            draw(PORCELAIN, v + step, t, start, v + step, t, end)
            draw(FLOOR, v + step, top, start, v + step, top, end)
            draw(SHELF, v, t - 2, start, v, t - 2, end)
            draw(ALLOY, v, y - 1, start, v, y - 1, end)
    if skylight:
        box(CLEAR, a + 3, top, c + 2, b - 3, top + 1, d - 2)
    for i in range(a + 1, b):
        dist = abs(i - x)
        if dist % 10 == 5:
            box(STRUT, i, top + 1, c, i, top + 1, d)
            box(FLOOR, i, top, c, i, top, d)
        if dist % 10 in (4, 6) and big:
            box(ALLOY, i, top + 1, c, i, top + 1, d)
        if dist % 10 == 3 and not small:
            box(GRAPHITE, i, top, c + 1, i, top, d - 1)
            for j in range(c + 2, d - 1):
                if abs(j - z) % 10 <= 3:
                    put(LAMP, i, top, j)
            if inset:
                box(SHELF if industrial else PORCELAIN, i, t, c + 2, i, t, d - 2)
        if small and dist == 2:
            box(LAMP, i, top, c + 1, i, top, d - 1)
            box(SHELF, i, t, c + 1, i, t, d - 1)
    for i in range(x - (room.w // 2 - 1) // 7 * 7, b, 7):
        for j in range(z - (room.d // 2 - 1) // 7 * 7, d, 7):
            for level in range(y + 3, t, 6):
                light(i, level, j)


def tube(axis, start, end, y, centre, radius=3, accent=CYAN, height=5, floor=FLOOR):
    """Pressure passage with continuous service coves and inset windows."""
    draw = cross(axis)
    l, r, h = centre - radius, centre + radius, y + height
    draw(STEEL, start, y - 2, l - 1, end, y - 1, r + 1)
    draw(floor, start, y - 1, l, end, y - 1, r)
    draw(LINING, start, y, l - 1, end, h, r + 1)
    draw(AIR_IN, start, y, l, end, h - 1, r)
    for s in SIDES:
        i = centre + s * radius
        draw(GRAPHITE, start, y, i + s, end, h, i + s)
        draw(GLAZE, start, y + 1, i + s, end, h - 2, i + s)
        draw(ALLOY, start, y - 1, i, end, y - 1, i)
        draw(ALLOY, start, h - 1, i, end, h - 1, i)
        if radius >= 2:
            draw(SHELF, start, h - 2, i, end, h - 2, i)
    draw(PORCELAIN, start, h, centre, end, h, centre)
    for u in range(min(start, end), max(start, end) + 1):
        if u % 9 in (0, 1):
            draw(LINING, u, h, l - 1, u, h, r + 1)
            for s in SIDES:
                v = centre + s * (radius + 1)
                draw(LINING, u, y, v, u, h, v)
                draw(COBALT if accent in (CYAN, GREEN, BLUE) else COPPER, u, y + 1, v, u, y + 1, v)
        if u % 9 in (4, 5):
            draw(LAMP, u, h, centre, u, h, centre)
        if radius >= 2:
            light(u if axis == "x" else centre, y + 3, centre if axis == "x" else u)


def portal(axis, u, y, k, radius=2, accent=CYAN, top=5):
    """Angled gaskets, feet and lintel form a single cut-through bulkhead."""
    draw = cross(axis)
    shade = COBALT if accent in (CYAN, BLUE, GREEN) else COPPER
    draw(GRAPHITE, u, y - 1, k - radius - 1, u, y + top, k + radius + 1)
    draw(AIR_IN, u, y, k - radius, u, y + top - 1, k + radius)
    draw(FLOOR, u, y - 1, k - radius, u, y - 1, k + radius)
    draw(ALLOY, u, y + top, k - radius, u, y + top, k + radius)
    draw(LAMP, u, y + top, k, u, y + top, k)
    for s in SIDES:
        i = k + s * radius
        draw(PORCELAIN, u, y + top - 1, i, u, y + top - 1, i)
        draw(STEEL, u, y - 1, i, u, y - 1, i)
        draw(PORCELAIN, u, y, i + s, u, y + top - 1, i + s)
        draw(shade, u, y + 1, i + s, u, y + 1, i + s)
        if radius > 1:
            f = (N if s < 0 else S) if axis == "x" else (W if s < 0 else E)
            draw(stair(f, True), u, y + top - 2, i, u, y + top - 2, i)
            draw(ALLOY, u, y - 1, i, u, y - 1, i)


def link(axis, start, end, y, centre, radius=2, accent=CYAN):
    tube(axis, start, end, y, centre, radius, accent)
    portal(axis, start, y, centre, radius, accent)
    portal(axis, end, y, centre, radius, accent)


def airlock(axis, u, y, k, radius=1, height=3, paired=False):
    draw = cross(axis)
    # The whole cross-section must terminate at the jamb, also above the GC frame.
    draw(LINING, u, y - 1, k - radius - 2, u, y + height + 2, k + radius + 2)
    draw(GRAPHITE, u, y + height + 1, k - radius, u, y + height + 1, k + radius)
    draw(LOCK, u, y - 1, k - radius - 1, u, y + height, k + radius + 1)
    draw(AIR, u, y, k - radius, u, y + height - 1, k + radius)
    for j in range(y, y + height):
        for v in range(k - radius, k + radius + 1):
            DOORS.add((u, j, v) if axis == "x" else (v, j, u))
    x, z = (u, k + radius + 1) if axis == "x" else (k + radius + 1, u)
    fit(CTRL, x, y + 1, z, "door", *(["paired"] if paired else []))


def lock_pair(axis, first, last, y, k):
    draw = cross(axis)
    assert 4 <= last - first <= 10
    if last - first == 5:
        # Enclose both doors of each EVA lock, including the space between them.
        draw(LINING, first, y - 1, k - 3, last, y + 5, k + 3)
        draw(FLOOR, first, y - 1, k - 1, last, y - 1, k + 1)
        draw(AIR_IN, first, y, k - 1, last, y + 2, k + 1)
        draw(GRAPHITE, first, y + 3, k - 1, last, y + 3, k + 1)
    for u, s in ((first, 1), (last, -1)):
        airlock(axis, u, y, k, paired=True)
        v = u + s
        draw(block("ne:airlock_interlock", N if axis == "x" else W), v, y + 1, k + 2, v, y + 1, k + 2)
        draw(block("ne:environment_monitor", S if axis == "x" else E), v, y + 1, k - 2, v, y + 1, k - 2)
        draw(RED, v, y - 1, k - 1, v, y - 1, k + 1)
        draw(LAMP, v, y + 3, k - 1, v, y + 3, k + 1)


def shaft(x, z, stops, face=S, accent=GOLD):
    """Stack real 2×2 GC platforms, with no gap greater than 15 blocks."""
    dx, dz = VEC[face]
    low, high = min(stops), max(stops)
    landings = sorted(stops)
    floors = set(landings)
    for a, b in pairwise(landings):
        # GC searches strictly less than 16 blocks, so use the fewest intermediate
        # platforms possible and avoid inaccessible 2- or 3-block headrooms.
        spans = (b - a + 14) // 15
        floors.update(a + (b - a) * i // spans for i in range(1, spans))
    SHAFTS[x, z] = sorted(floors)
    box(STEEL, x - 1, low - 2, z - 1, x + 2, high + 4, z + 2)
    border(GLAZE, x - 1, low, z - 1, x + 2, high + 3, z + 2)
    box(AIR_IN, x, low, z, x + 1, high + 3, z + 1)
    box(GRAPHITE, x - 1, high + 4, z - 1, x + 2, high + 4, z + 2)
    for y in SHAFTS[x, z]:
        box(HYDRAULIC, x, y - 1, z, x + 1, y - 1, z + 1)
        for a, b in ((x - 1, z - 1), (x + 2, z + 2), (x - 1, z + 2), (x + 2, z - 1)):
            put(ALLOY, a, y - 1, b)
            box(LINING, a, y, b, a, y + 3, b)
            put(COBALT if accent in (CYAN, GREEN, BLUE) else FLOOR, a, y + 1, b)
        if y not in stops:
            continue
        a, b = x + (2 if dx > 0 else dx), z + (2 if dz > 0 else dz)
        box(AIR_IN, a, y, b, a + abs(dz), y + 2, b + abs(dx))
        box(ALLOY, a, y - 1, b, a + abs(dz), y - 1, b + abs(dx))
        box(LAMP, a, y + 3, b, a + abs(dz), y + 3, b + abs(dx))
        put(COBALT, a - abs(dz), y + 1, b - abs(dx))
        # The rear display identifies this door. GC alone moves the platform.
        rear = x + (2 if dx < 0 else -dx), z + (2 if dz < 0 else -dz)
        sign(rear[0], y + 1, rear[1], face, stops[y])


def platform(x, y, z, address, target, label, side=1, face=S, *, arrival=0, offset=0):
    """The sign faces the approach. Arrival yaw points down the outbound aisle."""
    border(ALLOY, x - 2, y - 1, z - 2, x + 2, y - 1, z + 2)
    for dx in SIDES:
        for dz in SIDES:
            put(LAMP, x + 2 * dx, y - 1, z + 2 * dz)
    box(AIR_IN, x - 1, y, z - 1, x + 1, y + 3, z + 1)
    fit(PAD, x, y, z, "pad", address, target, arrival)
    u = x + 2 * side
    # Viewed down the long axis, the GC particles obscure a centered sign.
    # Use the outer half of the original two-block pylon facing the hall.
    back = z + offset - VEC[face][1]
    box(ALLOY, u, y, back, u, y + 2, z)
    put(PORCELAIN, u, y, z + offset)
    strip(u, y + 2, z + offset, WALL[face], 0x8ADFED)
    box(SLAB, u, y + 3, back, u, y + 3, z)
    sign(u, y + 1, z + offset, face, f"{address}  {label}", old_z=z if offset else None)


def console(x, y, z, face, machine="ne:power_panel", panels=1, accent=CYAN, page="GRID"):
    """One continuous low worktop. Leave the approach and both sides of the operator clear."""
    dx, dz = VEC[face]
    for i in range(-panels, panels + 1):
        u, v = x + dz * i, z - dx * i
        put(ALLOY, u, y, v)
        put(LINING, u - dx, y, v - dz)
        put(GRAPHITE, u - dx, y + 1, v - dz)
        if abs(i) == panels:
            put(accent, u - dx, y, v - dz)
    put(block(machine, face), x, y, z)
    display(x - dx, y + 1, z - dz, face, page)


def locker(x, y, z, face=S):
    box(ALLOY, x, y, z, x, y + 2, z)
    put(block("gc:parachest", WALL[face]), x, y + 1, z)
    put(SHELF, x, y + 2, z)


def tank(x, y, z, height=7, colour=AQUA, radius=2):
    disk(STEEL, x, y, z, radius)
    disk(colour, x, y + 1, z, radius, radius, height - 1)
    box(LAMP, x, y + 1, z, x, y + height - 1, z)
    for i in (y + 1, y + height - 1):
        disk(ALLOY, x, i, z, radius, radius)
    for s in SIDES:
        box(TIN, x + s * radius, y, z, x + s * radius, y + height, z)
    disk(STEEL, x, y + height, z, radius)
    disk(LINING, x, y + height + 1, z, radius - 1)
    put(TANK, x, y + 1, z + radius)


def service_wall(axis, u, y, k, facing, liquid=True):
    """Terminals stay in the bulkhead. No block projects into a player's clear bay."""
    draw = cross(axis)
    draw(STEEL, u, y, k - 3, u, y + 3, k + 3)
    for i, mat in enumerate(
        (
            BUS,
            block("ne:power_panel", facing),
            BUS,
            LOGISTICS,
            LOGISTICS,
            LOGISTICS,
            PIPE if liquid else RACK,
        )
    ):
        v = k - 3 + i
        draw(mat, u, y + 1, v, u, y + 1, v)
        draw(LAMP if i in (1, 4) else ALLOY, u, y + 2, v, u, y + 2, v)
    x, z = (u, k) if axis == "x" else (k, u)
    # Panels output on their sides. Turn two flush outlets toward the bay.
    for v in (k - 3, k + 3):
        draw(block("ne:power_panel", (facing + 1) % 4), u, y + 2, v, u, y + 2, v)
    sign(x, y + 3, z, facing, "电力与物流")

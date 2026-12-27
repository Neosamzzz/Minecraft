"""Fixed ring trusses, continuous walkways, radial glass bridges and service arrays."""

from math import atan2, cos, hypot, pi, sin, sqrt, tau

from blocks import (
    AIR_IN,
    ALLOY,
    AMBER,
    AQUA,
    BLUE,
    CLEAR,
    COBALT,
    CYAN,
    DARK,
    FLOOR,
    GLAZE,
    GOLD,
    LAMP,
    LINING,
    LUX,
    MESH,
    NICKEL,
    PORCELAIN,
    SHELF,
    SIDES,
    SLAB,
    SOLAR,
    STEEL,
    STRUT,
    TIN,
    TRIM,
    E,
    N,
    S,
    W,
    block,
    box,
    disk,
    light,
    line,
    put,
    stair,
)


def annulus(radius, width):
    """Signed lateral distance, continuous angle and a watertight annular footprint."""
    lo, hi = radius - width - 0.5, radius + width + 0.5
    for x in range(-int(hi), int(hi) + 1):
        a = int(sqrt(max(0, lo * lo - x * x)))
        b = int(sqrt(hi * hi - x * x))
        for j in range(a, b + 1):
            d = round(hypot(x, j)) - radius
            if abs(d) <= width:
                yield x, j, d, atan2(j, x)
                if j:
                    yield x, -j, d, atan2(-j, x)


def ring_height(radius, x, z):
    """Lower just the two arcs outside the residential windows.
    The north spoke and all hub joins stay level. One riser per two blocks."""
    if radius < 300:
        return 146
    if z > -400:
        return 154
    dx = abs(x)
    return 154 - max(0, min(9, (dx - 16) // 2, (105 - dx) // 2))


def ring(radius, bays):
    outer = radius > 300
    limit = 15 if outer else 12
    for x, z, d, theta in annulus(radius, limit):
        y = ring_height(radius, x, z)
        step = next((face for dx, face in ((-1, W), (1, E)) if ring_height(radius, x + dx, z) > y), None)
        f = theta * bays / tau
        n = round(f)
        k = abs(f - n) * 2
        a = abs(d)
        station = n % (bays // 8) == 0
        # Alternate inhabited blisters and open-web trusses.
        end = 0.66 if station else 0.64 if n % 3 != 1 else 0.34
        # Taper the glazed bays by one block per step instead of leaving their end faces open.
        flare = max(0, min(5 if station else 3, round((end - k) * pi * radius / bays)))
        window = flare > 0
        width = 3 + flare
        rib = k < 0.052 or k > 0.95 or 0.465 < k < 0.53
        if a <= width:
            put(STEEL if a >= width - 1 else DARK, x, y - 2, z)
            m = FLOOR if a < 3 else ALLOY if a != width else COBALT
            if a == 2:
                m = LAMP if 0.65 < k < 0.73 else ALLOY
            put(m, x, y - 1, z)
            if a < width:
                box(AIR_IN, x, y, z, x, y + 4, z)
                if step is not None:
                    put(stair(step), x, y, z)
            else:
                box(PORCELAIN if rib else GLAZE, x, y, z, x, y + 4, z)
                put(STEEL, x, y, z)
                put(ALLOY, x, y + 4, z)
                if window and not rib:
                    put(ALLOY, x, y, z)
            roof = LAMP if rib and a == 0 else PORCELAIN if rib else CLEAR if a <= 1 else ALLOY
            put(roof, x, y + 5, z)
            if a == 0 and not rib and 0.7 < k < 0.76:
                put(LUX, x, y + 3, z)
            if station or window:
                if a > 1 or rib:
                    put(STEEL if a in (2, width) else TIN, x, y + 6, z)
                if rib:
                    put(TRIM, x, y + 7, z)
                if a == width - 1 and not rib:
                    put(SHELF, x, y + 4, z)
        elif a == width + 1 and window:
            box(STRUT if rib else STEEL, x, y - 2, z, x, y, z)
            box(STRUT if rib else ALLOY, x, y + 4, z, x, y + 6, z)
            if rib:
                box(STRUT, x, y, z, x, y + 4, z)
            elif 0.13 < k < 0.33:
                put(AMBER, x, y + 4, z)
        # Exposed full-depth Warren truss. Edge rails stay continuous at the open spans.
        if a in (2, 3):
            put(STEEL if a == 2 else ALLOY, x, y - 10, z)
            put(STRUT if rib else TIN, x, y - 9, z)
            if rib:
                box(STRUT, x, y - 9, z, x, y - 2, z)
            else:
                v = round(y - 9 + abs(k * 2 - 1) * 7)
                box(NICKEL if a == 2 else TIN, x, v, z, x, v + 1, z)
        if a == limit or d == 1 - limit:
            box(STRUT if rib else STEEL, x, y - 5, z, x, y - 4, z)
            put(LAMP if k < 0.065 else TIN, x, y - 3, z)
        elif a > 3 and (rib or abs((a - 3) / (limit - 3) - abs(k * 2 - 1)) < 0.09):
            box(NICKEL if rib else STEEL, x, y - 5, z, x, y - 4, z)
        if window and a <= width and 0.13 < k < 0.35:
            put(MESH if a < width - 1 else ALLOY, x, y - 3, z)
            put(STEEL if a < width - 1 else TIN, x, y - 4, z)
            if a == width - 1:
                put(GOLD, x, y - 5, z)


def level(k, r):
    start = 359 if k == 4 else 304
    return 145 if r < 69 else 146 + max(0, min(8, (r - start) // 4 + 1))


def span(k, i, j):
    # Angles start at north. Diagonal strips have sqrt(2) times the axial pixel width.
    if k & 1:
        x, z = i, i + j
        return ((x, -z), (x, z), (-x, z), (-x, -z))[k // 2]
    return ((j, -i), (i, j), (j, i), (-i, j))[k // 2]


def bridge(k):
    diag = k & 1
    width = 6 if diag else 4
    for i in range(24 if diag else 16, 312 if diag else 441):
        for j in range(-width - 2, width + 3):
            x, z = span(k, i, j)
            r = round(hypot(x, z)) if diag else i
            if r > 438 or r < (30 if diag else 16 if k in (0, 4) else 35):
                continue
            y = level(k, r)
            a = abs(j)
            rib = r % 16 <= 1
            front = k == 0 and r < 69
            window = 67 <= r % 96 <= 79 and r < 414
            if k in (1, 7) and r < 43:
                continue
            if a <= width:
                # Running beams stay outside the glass floor.
                put(
                    CLEAR
                    if a <= 1 and 32 < r < 140 and not rib
                    else FLOOR
                    if a < width - 1
                    else (LAMP if r % 8 <= 1 else ALLOY),
                    x,
                    y - 1,
                    z,
                )
                if not diag and y < level(k, r + 1) and a < width:
                    put(stair((N, E, S, W)[k // 2]), x, y, z)
                    box(AIR_IN, x, y + 1, z, x, y + 5, z)
                elif a < width:
                    box(AIR_IN, x, y, z, x, y + 5, z)
                if a == width:
                    box(PORCELAIN if rib else GLAZE, x, y, z, x, y + 5, z)
                    put(ALLOY, x, y, z)
                    put(ALLOY, x, y + 5, z)
                    if rib:
                        put(COBALT, x, y + 1, z)
                if a >= width - 1:
                    box(STEEL, x, y - 3, z, x, y - 2, z)
                    put(LAMP if r % 16 == 3 else ALLOY, x, y - 1, z)
                put(CLEAR if not rib and a <= 1 else ALLOY, x, y + 6, z)
                if a == width - 1:
                    put(PORCELAIN, x, y + 5, z)
                    put(SHELF, x, y + 4, z)
                    if rib:
                        box(LINING, x, y, z, x, y + 4, z)
                        put(ALLOY, x, y + 1, z)
                    elif not diag and level(k, r + 1) == y:
                        put(SLAB, x, y, z)
                if a == width - 2 and rib:
                    put(PORCELAIN, x, y + 5, z)
                    put(SHELF, x, y + 4, z)
                if a == 1 and rib:
                    put(LAMP, x, y + 6, z)
                if a == 0 and r % 8 == 4:
                    light(x, y + 3, z)
            elif not front and (rib or window):
                if a == width + 1:
                    box(TRIM if rib else TIN, x, y - 3, z, x, y + 6, z)
                    if window and not rib:
                        box(AQUA, x, y + 1, z, x, y + 4, z)
                if window:
                    put(LAMP if r % 96 in (68, 78) else NICKEL, x, y + 7, z)
                    put(STRUT if rib else STEEL, x, y - 3, z)
            if a in (width, width - 1) and not front:
                put(STEEL if a == width else TIN, x, y - 8, z)
                v = y - 8 + round(abs((r % 16) - 8) * 5 / 8)
                box(STRUT if rib else NICKEL, x, v, z, x, v + 1, z)


def junctions():
    # Cut both paths through each other after the walls have been placed.
    for radius, y in ((47, 145), (210, 146), (435, 154)):
        for x, z, d, theta in annulus(radius, 15):
            off = abs(theta - round(theta * 4 / pi) * pi / 4) * radius
            if off > 13:
                continue
            if (abs(d) <= 3 or off <= 3.25) and (radius < 435 or d <= 6):
                box(AIR_IN, x, y, z, x, y + 4, z)
                put(CLEAR if radius < 50 and z < -30 and off < 2 else FLOOR, x, y - 1, z)
                if off > 2 and abs(d) == 2 and off < 4:
                    put(LAMP, x, y - 1, z)
            if 5 < off < 7 and abs(d) in (5, 6):
                box(STEEL, x, y - 2, z, x, y + 5, z)
                box(GOLD, x, y + 1, z, x, y + 3, z)
                put(LAMP, x, y + 4, z)


def hub_rim():
    for x, z, d, theta in annulus(47, 15):
        a = abs(d)
        sector = abs(theta * 16 / pi - round(theta * 16 / pi))
        node = abs(theta * 4 / pi - round(theta * 4 / pi)) < 0.23
        view = z < 0 and abs(x) <= 26
        if a <= 5:
            put(STEEL, x, 143, z)
            put(FLOOR if a < 4 else CYAN, x, 144, z)
            box(AIR_IN, x, 145, z, x, 150, z)
            put(CLEAR if view or a < 3 else ALLOY, x, 151, z)
        if a == 5:
            box(LINING if sector < 0.08 else GLAZE, x, 145, z, x, 151, z)
            put(ALLOY, x, 145, z)
            put(ALLOY, x, 151, z)
        if a <= 7:
            box(STEEL if a > 5 else NICKEL, x, 140, z, x, 142, z)
            if not view:
                put(LAMP if sector < 0.09 else ALLOY, x, 152, z)
                if a >= 3:
                    put(TRIM, x, 153, z)
        if a <= 9 and (node or sector < 0.12):
            box(TIN if sector > 0.07 else STRUT, x, 137, z, x, 139, z)
            if not view:
                put(ALLOY, x, 154, z)
        if d in (11, 12):
            put(LAMP if sector < 0.12 else STEEL, x, 135, z)
            put(STRUT, x, 136, z)
        if node and a <= 12:
            box(STEEL, x, 135, z, x, 136, z)
    for k in range(16):
        u, v = cos(k * pi / 8), sin(k * pi / 8)
        line(STRUT, round(18 * u), 115, round(18 * v), round(49 * u), 140, round(49 * v), 1)
        line(STEEL, round(22 * u), 130, round(22 * v), round(54 * u), 138, round(54 * v), 1)


def arrays():
    # Solar ribbons follow the eastern inner ring. No panels cross a bridge.
    for x, z, d, theta in annulus(234, 17):
        if x < 0 or not 0.13 < abs(theta) < 0.675:
            continue
        k = (abs(theta) - 0.13) * 234
        rib = k % 31 < 2 or k > 125
        if d in (-17, 17, 0) or rib:
            box(STEEL, x, 151, z, x, 153, z)
            put(LAMP if rib and abs(d) >= 15 else ALLOY, x, 154, z)
        elif 1 < abs(d) < 16 and 3 < k % 31 < 30 and k < 124:
            put(BLUE if abs(d) % 7 else COBALT, x, 152, z)
            put(SOLAR if abs(d) in (3, 4) else block("gs:single_solarpanel"), x, 153, z)
        if abs(d) in (8, 9) or rib:
            put(STRUT, x, 149, z)
    # Pressure vessels and their saddles on the opposite side, with a clear EVA path.
    for s in SIDES:
        for j in range(5):
            theta = 0.18 + j * 0.11
            x, z = -round(231 * cos(theta)), s * round(231 * sin(theta))
            line(STEEL, round(x * 0.9), 141, round(z * 0.9), x, 141, z, 2)
            disk(STEEL, x, 141, z, 11, 0, 3, True)
            disk(STRUT, x, 144, z, 10, 0, 2, True)
            for h in range(-8, 10):
                r = round(sqrt(9.5**2 - h * h))
                m = COBALT if abs(h) == 1 else ALLOY if h > 0 else TIN
                disk(m, x, 154 + h, z, r, max(1, r - 1))
            disk(STEEL, x, 163, z, 3)
            disk(LAMP, x, 164, z, 1)


def build():
    for r, n in ((435, 64), (210, 32)):
        ring(r, n)
    hub_rim()
    for k in range(8):
        bridge(k)
    junctions()
    arrays()

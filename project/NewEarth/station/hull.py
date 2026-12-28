"""Stepped exterior armour, residential window bands and exposed mechanical details.

These assemblies are silhouettes and service cavities. They add no habitable
rooms, mass simulation, network consumers or spinning parts to the template.
"""

from math import cos, pi, sin, sqrt, tau

from blocks import (
    AIR,
    AIR_IN,
    ALLOY,
    AMBER,
    AQUA,
    BLUE,
    CLEAR,
    COBALT,
    COPPER,
    CYAN,
    FLOOR,
    GLAZE,
    GOLD,
    HONEY,
    ICE,
    INDIGO,
    LAMP,
    LOGISTICS,
    MESH,
    NICKEL,
    SIDES,
    STEEL,
    STRUT,
    TIN,
    TRIM,
    VEC,
    E,
    W,
    at,
    box,
    disk,
    line,
    put,
    stair,
)
from layout import ROOMS
from orbit import annulus, span


def outer_band():
    # North glazing belongs to the actual house and greenhouse below. Keep the
    # residential sky view and the three expansion envelopes independent.
    housings = {}
    for x, z, d, theta in annulus(435, 48):
        if d > 15 or d < -47:
            continue
        f = theta * 64 / tau
        bay = round(f) % 64
        local = abs(f - round(f)) * 43
        if abs(x) < 106 and z < -350:
            continue
        station = bay % 8 == 0
        habitat = bay in (27, 28, 29, 30, 34, 35, 36, 37, 42, 43, 44, 45, 51, 52, 53, 54)
        fin = bay in (2, 3, 4, 5, 11, 12, 13, 19, 20, 21, 59, 60, 61, 62)
        if not (station or habitat or fin):
            continue
        if (abs(x) > 365 and -8 < z < 82 and d < -21) or abs(f - round(f / 8) * 8) < 0.18 and d < -9:
            continue
        # Docking collars stand above the ring and are chamfered on all four corners.
        if station:
            if local > 19 or d < -19 or d > 13 or local + abs(d + 3) > 29:
                continue
            r = max(abs(d + 3), local * 0.83, (abs(d + 3) + local) * 0.57)
            if r >= 14:
                box(TRIM, x, 149, z, x, 152, z)
                box(TIN, x, 161, z, x, 164, z)
                if local > 8 and abs(d) > 4:
                    box(STEEL, x, 153, z, x, 160, z)
                    box(LAMP if local < 11 else COBALT, x, 156, z, x, 158, z)
                continue
            put(STEEL, x, 162, z)
            put(ALLOY if r > 11 else STEEL if r > 9 else COBALT, x, 163, z)
            if r < 10:
                put(ALLOY if r > 7 else ICE if r > 5 else CLEAR, x, 164, z)
                if r < 6:
                    put(TRIM if r > 4 else LAMP, x, 165, z)
            if r > 8 and local > 9:
                box(NICKEL, x, 148, z, x, 150, z)
            continue
        # Repeated exterior housings taper out of each arc, never forming a solid full torus.
        depth = (39 if bay % 4 in (0, 1) else 34) if habitat else (46 if bay % 4 == 0 else 40)
        width = 17 if habitat else 15
        bevel = max(0, -d - depth + 6, d - 7)
        if d > 12 or d < -depth or local + bevel > width:
            continue
        edge = min(depth + d, 12 - d, width - local - bevel)
        roof = 168 if habitat else 165
        shoulder = roof - (3 if edge < 2 else 1 if edge < 4 else 0)
        # Hollow rib housing with warm windows and recessed lighting, visible from below.
        if d < -9 or d > 8:
            housings[x, z] = shoulder
            put(STEEL, x, 147, z)
            put(TRIM if edge < 2 else NICKEL, x, 148, z)
            if edge < 1.45 or d in (-10, 9):
                box(STEEL, x, 149, z, x, shoulder, z)
                if edge < 1.45:
                    for h in (151, 157, 162):
                        if h + 1 < shoulder and 2 < local < width - 2 and local % 7 > 1.3:
                            box(HONEY if habitat else AQUA, x, h, z, x, h + 1, z)
                        elif local < 1.6:
                            box(STRUT, x, 149, z, x, shoulder, z)
                    put(ALLOY, x, 154, z)
                    put(COPPER if habitat else BLUE, x, 160, z)
                    if bevel and d < -10 and local > width - 6:
                        # A solid corner post with one recessed marker. Keep the
                        # glazed strips on the flat faces of each housing.
                        box(ALLOY, x, 149, z, x, 159, z)
                        if depth + d == 3:
                            box(LAMP, x, 154, z, x, 155, z)
            elif 1.45 <= edge < 2.5:
                for h in (151, 157, 162):
                    if h < shoulder:
                        put(LAMP if local % 7 > 2 else GOLD, x, h, z)
            if local < 1.45 or 11.5 < local < 13.2:
                box(STRUT, x, 145, z, x, 147, z)
            if d in (-depth + 2, -depth + 3):
                put(LAMP if local < 3 else ALLOY, x, 146, z)
        if edge < 1.45:
            box(STEEL, x, 161, z, x, shoulder, z)
        put(TRIM if edge < 3 else ALLOY, x, shoulder, z)
        if d < -10:
            if habitat:
                if local < 9 and d > -depth + 4:
                    put(STEEL if local < 7 else TIN, x, shoulder + 1, z)
                    if local < 6 and d < -13:
                        put(AMBER if local < 4 and d % 10 not in (0, 1) else COPPER, x, shoulder + 2, z)
                        if local < 4:
                            put(LAMP, x, shoulder + 1, z)
                if 11 < local < 13:
                    put(STRUT, x, shoulder + 1, z)
            else:
                if local < 11 and -depth + 5 < d < -12:
                    put(NICKEL if local < 2 or d % 11 == 0 else STEEL, x, shoulder + 1, z)
                    if 2 < local < 10 and d % 11 not in (0, 1):
                        put(INDIGO if bay % 2 == 0 else COBALT, x, shoulder + 2, z)
                if d in (-14, -depth + 3) and local < 13:
                    put(LAMP if local < 4 else CYAN, x, shoulder + 2, z)
        if d in (5, 6):
            put(STEEL, x, shoulder + 1, z)
            if local < 10:
                put(HONEY if habitat else ICE, x, shoulder + 2, z)
                put(LAMP, x, shoulder + 1, z)
    # Clipped ends and changes in roof height expose vertical faces too. Skin
    # only the exposed column, never the flying space between two housings.
    for (x, z), top in housings.items():
        neighbour = min(housings.get((x + dx, z + dz), 148) for dx, dz in VEC)
        for y in range(neighbour + 1, top):
            if at(x, y, z) == AIR:
                put(ALLOY if y == 154 else STEEL, x, y, z)
    # Clamp bridges tie the sun-facing panels to the actual ring below them.
    for s in SIDES:
        for j in range(5):
            theta = 0.132 + j * 0.132
            x, z = cos(theta), sin(theta) * s
            line(STRUT, round(x * 213), 143, round(z * 213), round(x * 247), 150, round(z * 247), 1)
            line(NICKEL, round(x * 217), 147, round(z * 217), round(x * 222), 150, round(z * 222), 1)
            for r in (220, 246):
                put(LAMP, round(x * r), 151, round(z * r))


def collars():
    for k in range(8):
        for r in (111, 210, 344):
            if k in (0, 4) and r > 135:
                continue
            if k in (2, 6) and r == 210:
                continue
            y = 154 if r >= 310 else 146
            u, v = span(k, round(r / sqrt(2)) if k % 2 else r, 0)
            for h, m, outer, inner in (
                (-10, STEEL, 12, 9),
                (-9, TRIM, 12, 8),
                (-4, STEEL, 11, 7),
                (7, STEEL, 12, 6),
                (8, ALLOY, 11, 5),
                (9, TRIM, 9, 6),
            ):
                disk(m, u, y + h, v, outer, inner, 1, True)
            for s in SIDES:
                for t in SIDES:
                    if k % 2:
                        x, z = u + 10 * s, v
                        if t > 0:
                            x, z = u, v + 10 * s
                    else:
                        x, z = u + 7 * s, v + 7 * t
                    box(STRUT, x - 1, y - 9, z - 1, x + 1, y + 7, z + 1)
                    box(COBALT, x - 1, y + 1, z - 1, x + 1, y + 3, z + 1)
                    put(LAMP, x, y + 9, z)
            if r == 210:
                box(AIR, u - 1, y + 11, v - 1, u + 1, y + 12, v + 1)


def crown():
    # Concentric terraces mediate between the rectangular hall, the hub ring and the mast.
    for r, y, h, inner, m in (
        (62, 134, 2, 59, STEEL),
        (61, 136, 1, 60, TRIM),
        (57, 139, 2, 55, ALLOY),
        (42, 154, 2, 39, STEEL),
        (40, 156, 2, 36, TRIM),
        (37, 158, 1, 34, COBALT),
        (34, 159, 2, 30, STEEL),
        (31, 161, 2, 27, ALLOY),
        (27, 163, 2, 24, NICKEL),
    ):
        for x, z, d, theta in annulus(r, r - inner):
            if d > 0 or d < inner - r:
                continue
            if (z < 0 and abs(x) <= 21) or (x > 38 and -33 <= z <= -10) or abs(x) <= 21 and abs(z) <= 19:
                continue
            box(m, x, y, z, x, y + h - 1, z)
            if abs(theta * 16 / pi - round(theta * 16 / pi)) < 0.075:
                put(LAMP, x, y + h - 1, z)
    for k in range(8):
        a = (k + 0.5) * pi / 4
        x, z = cos(a), sin(a)
        if z > -0.8:
            line(STRUT, round(23 * x), 164, round(23 * z), round(43 * x), 154, round(43 * z), 1)
        line(STEEL, round(18 * x), 141, round(18 * z), round(57 * x), 135, round(57 * z), 1)
        for h in (153, 155, 157, 159, 161):
            r = 44 - 2 * (h - 153)
            if z > -0.8 and (abs(round(z * r)) > 18 or abs(round(x * r)) > 21):
                put(LAMP, round(x * r), h + 1, round(z * r))
    for k in range(8):
        a = k * pi / 4
        for y in (175, 193, 207):
            r = 22 if y == 175 else 16 if y == 193 else 12
            x, z = round(r * cos(a)), round(r * sin(a))
            box(TRIM, x - 1, y - 1, z - 1, x + 1, y, z + 1)
            put(LAMP, x, y + 1, z)


def trims():
    # Armoured rails, contrasting lid and raised toothing break up the large private clear spans.
    for key in ("base", "mill", "depot", "hangar", "reserve", "dock"):
        r = ROOMS[key]
        a, y, c, b, t, d = r.bounds
        for x in (a + 1, b - 1):
            box(STEEL, x - 1, t + 3, c + 1, x + 1, t + 4, d - 1)
            for z in range(c + 3, d - 2):
                put(LAMP if (z - c) % 12 == 3 else TRIM, x, t + 5, z)
        for z in (c + 2, d - 2):
            box(STRUT, a + 1, t + 3, z - 1, b - 1, t + 4, z + 1)
            box(COPPER if key in ("mill", "dock", "hangar") else COBALT, a + 2, t + 5, z, b - 2, t + 5, z)
        for x in (a + 5, b - 5):
            for z in (c + 5, d - 5):
                disk(NICKEL, x, t + 3, z, 3, 0, 2, True)
                disk(ALLOY, x, t + 5, z, 2, 0, 1, True)
                put(LAMP, x, t + 6, z)
        for x in range(a + 10, b - 8, 16):
            for z in range(c + 9, d - 7, 16):
                box(STEEL, x - 2, t + 3, z - 3, x + 2, t + 3, z + 3)
                box(MESH, x - 1, t + 4, z - 2, x + 1, t + 4, z + 2)
                for s in SIDES:
                    box(TIN, x + s * 2, t + 4, z - 2, x + s * 2, t + 4, z + 2)
    # Two-tone numbers on each launch housing, read on approach from the central spoke.
    for s in SIDES:
        x = 38 * s
        for side in SIDES:
            z = 319 + 22 * side
            for u in (-14, 14):
                box(STEEL, x + u - 2, 148, z, x + u + 2, 188, z + 2 * side)
                box(TRIM, x + u - 1, 149, z + 3 * side, x + u + 1, 185, z + 3 * side)
                for h in (153, 166, 179):
                    box(LAMP, x + u, h, z + 4 * side, x + u, h + 5, z + 4 * side)
                    box(COPPER, x + u - 1, h - 2, z + 3 * side, x + u + 1, h - 1, z + 3 * side)
            for u in range(-10, 11):
                box(NICKEL, x + u, 149, z, x + u, 183, z)
                box(BLUE if s < 0 else GOLD, x + u, 157, z + side, x + u, 158, z + side)
                box(STEEL, x + u, 161, z + side, x + u, 178, z + side)
                if abs(u) in (8, 9):
                    box(TRIM, x + u, 161, z + 2 * side, x + u, 178, z + 2 * side)
            for i in (0,) if s < 0 else (-3, 3):
                box(ALLOY, x + i - 1, 165, z + 2 * side, x + i + 1, 174, z + 2 * side)
                for y in (165, 174):
                    box(LAMP, x + i - 1, y, z + 2 * side, x + i + 1, y, z + 2 * side)
        for u in (x - 10, x + 10):
            box(NICKEL, u, 188, 300, u, 190, 338)
            for z in (304, 312, 326, 334):
                put(LAMP, u, 191, z)


def rim_height(x, z):
    return 145 - max(0, min(15, 31 - abs(x))) if z < -26 else 145


def underpass():
    # Drop the front arc of the local service ring below the glass bridge. Both
    # routes remain continuous but the balcony now has a clear view of the horizon.
    for x in range(-30, 31):
        for z in range(-65, -26):
            if x * x + z * z < 32 * 32:
                continue
            box(AIR, x, 127, z, x, 141, z)
            if abs(x) > 4 and not (abs(x) >= 25 and abs(abs(x) + z) <= 6):
                box(AIR, x, 142, z, x, 154, z)
        if 5 <= abs(x) <= 16:
            box(AIR, x, 133, -35, x, 143, -12)
            box(AIR, x, 144, -33, x, 153, -17)
            box(AIR, x, 137, -11, x, 143, -8)

    # Carry the underfloor service trays below the crossing.
    previous = 131
    for i in range(24, 67):
        h = 130 - min(5, i - 24, 66 - i)
        box(STEEL, -2, h, -i, 2, h, -i)
        box(NICKEL, -2, h + 1, -i, 2, h + 2, -i)
        box(LOGISTICS, 0, previous, -i, 0, h + 1, -i)
        previous = h + 1
    for x, z, d, _ in annulus(47, 5):
        if z >= -26 or abs(x) > 30:
            continue
        y = rim_height(x, z)
        edge = abs(d)
        box(STEEL, x, y - 2, z, x, y - 1, z)
        put(FLOOR if edge < 3 else ALLOY, x, y - 1, z)
        box(AIR_IN, x, y, z, x, y + 4, z)
        if 16 <= abs(x) < 31:
            put(stair(E if x > 0 else W), x, y, z)
        if edge >= 4:
            box(GLAZE if x % 7 else STRUT, x, y, z, x, y + 4, z)
            put(COBALT, x, y, z)
        put(TRIM if edge > 2 else ALLOY, x, y + 5, z)
        if x % 6 == 0 and edge < 2:
            put(LAMP, x, y + 5, z)


def build():
    outer_band()
    collars()
    crown()
    trims()
    underpass()

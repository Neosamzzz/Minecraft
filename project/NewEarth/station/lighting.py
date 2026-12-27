"""Place real Galacticraft arc lamps on the structure, after wall openings are known."""

from math import cos, hypot, sin, sqrt, tau

from blocks import (
    AIR,
    AIR_IN,
    ALLOY,
    COBALT,
    FLOOR,
    GRAPHITE,
    LINING,
    LUX,
    PORCELAIN,
    SIDES,
    STEEL,
    TIN,
    VEC,
    WALL,
    E,
    N,
    S,
    W,
    at,
    block,
    fit,
    fittings,
    light,
    put,
)
from habitat import WINDOWS
from layout import ROOMS
from orbit import level, ring_height, span

# A lamp needs a solid face behind the bracket. No mounting on glass, slabs,
# machines, doors, rails, or a panel with its own tile. The metadata points
# back to the supporting block. Head rotation is stored separately on the tile.
BACKING = (ALLOY, COBALT, FLOOR, GRAPHITE, LINING, PORCELAIN, STEEL, TIN)
OPEN = (AIR_IN, LUX)


# Order of lamp-head positions on each mounting face in GC TileEntityArclamp.
# Direction codes here are EnumFacing ordinals. Head position 0 is the default
# (north on ceilings, down on walls). This is applied once, before the first tick.
HEADS = ((2, 3, 4, 5), (2, 3, 4, 5), (0, 1, 5, 4), (0, 1, 4, 5), (0, 1, 2, 3), (0, 1, 3, 2))


def arc(x, y, z, rear, direction):
    rotation = HEADS[rear].index(direction)
    fit(block("gc:arclamp", rear), x, y, z, "arc", rotation)


def wall(x, y, z, face, aim=None):
    dx, dz = VEC[face]
    if at(x, y, z) in OPEN and at(x - dx, y, z - dz) in BACKING and at(x + dx, y, z + dz) in OPEN:
        arc(x, y, z, WALL[face] ^ 1, 0 if aim is None else WALL[aim])
        return True
    return False


def overhead(x, y, z, aim):
    if at(x, y, z) in OPEN and at(x, y + 1, z) in BACKING and at(x, y - 1, z) in OPEN:
        arc(x, y, z, 1, WALL[aim])
        return True
    return False


def cove(x, y, z, face):
    """Flush recessed lamp with a full backing, outside a clear construction plot."""
    dx, dz = VEC[face]
    if at(x, y, z) not in BACKING or at(x + dx, y, z + dz) not in OPEN or (x, y, z) in fittings:
        return
    rear = x - dx, y, z - dz
    if at(*rear) not in (AIR, *BACKING) or rear in fittings:
        return
    put(LINING, *rear)
    arc(x, y, z, WALL[face] ^ 1, 0)


def cargo(r):
    a, y, c, b, _, d = r.bounds
    for s in SIDES:
        for i in range(-((r.w // 2 - 3) // 14) * 14, r.w // 2 - 2, 14):
            cove(r.x + i, y + 8, c - 1 if s < 0 else d + 1, S if s < 0 else N)
        for i in range(-((r.d // 2 - 3) // 14) * 14, r.d // 2 - 2, 14):
            u = a - 1 if s < 0 else b + 1
            if u != 32:
                cove(u, y + 8, r.z + i, E if s < 0 else W)
    # Light from the inlaid floor raceways reaches the centre of very high
    # clear spans where 14-block beams cannot reach from the roof or walls.
    for x in range(a + 4, b - 1, 8):
        for z in range(c + 4, d - 1, 8):
            light(x, y + 1, z)


def rooms():
    # High cove lights under both arrival balconies and the suspended gallery.
    for side in SIDES:
        inward = E if side < 0 else W
        for z in (-6, 1, 9):
            overhead(13 * side, 156, z, inward)
        for x in (3, 10):
            overhead(x * side, 153, -11, S)
        for z in (-5, 6):
            overhead(6 * side, 159, z, S if z < 0 else N)
        for z in (-4, 4, 12):
            wall(side * 18, 149, z, E if side < 0 else W)
        for x in (6, 14):
            wall(side * x, 151, 15, N)
        for z in (-8, 7):
            wall(34 * side, 148, z, E if side < 0 else W)
        for x in (3, 10):
            overhead(x * side, 171, -16, S)
        for z in (-5, 5):
            wall(side * 13, 183, z, E if side < 0 else W)
        for z in (-6, 6):
            overhead(6 * side, 189, z, inward)
        for x in (3, 9):
            wall(x * side, 184, 11, N)
        for h in (62, 74, 86):
            for z in (260, 272, 284, 296):
                wall(16 * side, h, z, inward, None if h == 62 else (S if z < 285 else N))
    # Cargo rails and the service edge of both open rocket pits face vacuum.
    # Only illuminate the work platforms, keeping all three flight lanes clear.
    for z in (305, 315, 323, 333):
        # The rail at -75 is an inset light, so use the tin bracket beside it.
        for x in (-93, -74):
            if at(x, 156, z) != AIR or at(x, 157, z) not in BACKING:
                raise ValueError(f"Missing hangar lamp bracket at {(x, 156, z)}")
            arc(x, 156, z, 1, WALL[E])
    for u in (-38, 38):
        for j in (-1, 1):
            for h in (153, 165, 178):
                for z in (302, 336):
                    x = u + j * 14
                    if at(x, h, z) == AIR and at(x + j, h, z) in BACKING:
                        arc(x, h, z, 5 if j > 0 else 4, WALL[S if z < 319 else N])
    for key, r in ROOMS.items():
        if r.empty:
            cargo(r)
            continue
        if key in (
            "atrium",
            "drive",
            "lookout1",
            "lookout2",
            "command",
            "chart",
            "throat",
            "dock",
        ) or key.startswith(("apron", "walk", "extension", "launch")):
            continue
        a, y, c, b, t, d = r.bounds
        # Small cabins each get one reading light above the doorway.
        if min(r.w, r.d) < 9:
            overhead(r.x, t, r.z + 2, N)
            continue
        count = min(3, max(1, r.d // 12))
        for s in SIDES:
            for j in range(count):
                z = round(r.z + (j - (count - 1) / 2) * min(13, (r.d - 5) / count))
                x = a if s < 0 else b
                face = E if s < 0 else W
                # Find a mounting socket on this bay's pillar or beneath the cove.
                for k in (0, -1, 1, -2, 2, -3, 3, -4, 4):
                    if not c + 1 <= z + k < d:
                        continue
                    if any(wall(x - s * i, y + min(5, r.h - 3), z + k, face) for i in (0, 1, 2)):
                        break
                    if any(overhead(x - s * i, t - h, z + k, face) for h in (0, 1, 2) for i in (2, 3, 4)):
                        break
    # Lower landings, crew routes and the work side of the charging bays.
    for x in (-11, 11):
        for z in (-8, 8):
            for h in (178, 181):
                light(x, h, z)
    for x in (-9, 0, 9):
        for z in (258, 267, 279, 294, 304):
            light(x, 58, z)
    # Dome, kitchen, three bridge stations and sheltered equipment plinths.
    for x in (-56, -20):
        for z in (-360, -347):
            wall(x + (1 if x < -38 else -1), 161, z, E if x < -38 else W)
    for z in (-364, -354, -344):
        overhead(-76, 159, z, W if z == -354 else E)
    for x in (-8, 0, 8):
        overhead(x, 172, -12, N)


def passages():
    # Repeating fixtures sit on existing structural ribs, never in the clear view
    # along the glass bridge. Do not place lamps inside player-managed rooms.
    for k in range(8):
        for r in range(32, 435, 32):
            if r == 32 and k not in (0, 4) or (k == 0 and 146 < r < 430) or (k == 4 and 210 < r < 348):
                continue
            i = round(r / sqrt(2)) if k % 2 else r
            x, z = span(k, i, 0)
            h = level(k, round(hypot(x, z)))
            # On a diagonal alternate the two components of the spoke. In every
            # case the short throw is into the passage, not towards the glazing.
            axis = (k // 2 + (k % 2 if r % 64 else 0)) % 4
            aim = (N, E, S, W)[axis]
            if r % 64 == 0:
                aim = (aim + 2) % 4
            overhead(x, h + 5, z, aim)
        for i in range(40, 431, 5):
            if (k == 0 and 146 < i < 430) or (k == 4 and 210 < i < 348):
                continue
            x, z = span(k, round(i / sqrt(2)) if k % 2 else i, 0)
            light(x, level(k, i) + 1, z)
    for r, count in ((47, 12), (210, 32), (435, 64)):
        for j in range(count):
            angle = (j + 0.5) * tau / count
            x, z = round(cos(angle) * r), round(sin(angle) * r)
            if r == 47 and z < -26:
                continue
            y = 145 if r == 47 else ring_height(r, x, z)
            # Choose the closest cardinal to the local tangent of the ring.
            aim = (S, W, N, E)[round(angle * 4 / tau) % 4]
            if j % 2:
                aim = (aim + 2) % 4
            if not overhead(x, y + (5 if r == 47 else 4), z, aim):
                for n in (-1, 1, -2, 2):
                    if overhead(round(cos(angle) * (r + n)), y + 4, round(sin(angle) * (r + n)), aim):
                        break
        for j in range(count * 7):
            a = j * tau / (count * 7)
            x, z = round(cos(a) * r), round(sin(a) * r)
            y = 145 if r == 47 else ring_height(r, x, z)
            if r != 47 or z >= -26:
                light(x, y + 1, z)


def build():
    rooms()
    passages()
    for x, y, side in WINDOWS:
        # Throw light along the two seating aisles, keeping the front glass clear.
        for hand in SIDES:
            for d in (440, 443):
                if not overhead(x + 8 * hand, y + 7, side * d, S if side > 0 else N):
                    raise ValueError(f"Missing lamp bracket at {(x, y, side, hand, d)}")

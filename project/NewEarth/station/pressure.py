"""Pressure boundaries after all intersecting station modules have been built.

Galacticraft's BlockSpaceGlass seals its four sides only. A glass floor or
a roof must use six-sided glazing. Slabs, stair backs, pipes, leaves, machines
and platforms are deliberately not trusted as part of the pressure boundary.
"""

from collections import deque

from blocks import (
    AIR,
    AIR_IN,
    ALLOY,
    CLEAR,
    FLOOR,
    GLAZE,
    LINING,
    LUX,
    VEC,
    at,
    block,
    palette,
    put,
    sections,
)
from kit import DOORS

CABIN = (AIR_IN, LUX)
VACUUM = (AIR, block("gc:bright_air"))
SIDES = ((1, 0, 0), (-1, 0, 0), (0, 0, 1), (0, 0, -1))
VERTICAL = ((0, 1, 0), (0, -1, 0))
FACES = SIDES + VERTICAL

# Only verified full-face seals can be part of the hull. New detail blocks default
# to being permeable so swapping e.g. a cable for a different type cannot hide a gap.
SOLID = {
    "futuremc:smooth_quartz",
    "minecraft:concrete",
    "minecraft:sea_lantern",
    "minecraft:glowstone",
    "minecraft:stained_glass",
    "minecraft:grass",
    "galacticraftcore:basic_block_core",
    "galacticraftcore:basic_block_moon",
    "galacticraftcore:panel_lighting",
    # BlockScreen.isSealed returns true on every face, including the recessed front.
    "galacticraftcore:view_screen",
    "galacticraftcore:air_lock_frame",
    "galacticraftcore:enclosed",
    "newearth:sealed_storage_pipe",
    "galaxyspace:machineframes",
    "galaxyspace:decoblocks",
    "galaxyspace:futureglass",
    "galaxyspace:futureglass_none",
    "extraplanets:decorative_blocks",
}


def boundaries():
    """Find the unbacked faces of thermal air, including paths through porous details.
    A closed GC airlock contributes exactly its dynamic door leaves, never its surrounds.
    """
    side_glass = {
        i for i, (name, _) in enumerate(palette) if name.startswith("galacticraftcore:space_glass")
    }
    porous = {i for i, (name, _) in enumerate(palette) if name not in SOLID} - {*VACUUM, *CABIN}
    edges = set()
    work = deque()
    visited = set()
    for (cx, cz, cy), cells in sections.items():
        # All rooms are seeded with thermal air. Treat any normal air bordering a
        # seeded volume as vacuum even when some other wall might enclose that void.
        if AIR_IN not in cells and LUX not in cells and not any(m in porous for m in cells):
            continue
        for i, m in enumerate(cells):
            if m in VACUUM:
                continue
            dx, dy, dz = i & 15, i >> 8, i >> 4 & 15
            x, y, z = 16 * cx + dx, 16 * cy + dy, 16 * cz + dz
            if m in CABIN:
                if (cells[i - 1] if dx else at(x - 1, y, z)) in VACUUM:
                    edges.add((x - 1, y, z))
                if (cells[i + 1] if dx < 15 else at(x + 1, y, z)) in VACUUM:
                    edges.add((x + 1, y, z))
                if (cells[i - 16] if dz else at(x, y, z - 1)) in VACUUM:
                    edges.add((x, y, z - 1))
                if (cells[i + 16] if dz < 15 else at(x, y, z + 1)) in VACUUM:
                    edges.add((x, y, z + 1))
                if (cells[i - 256] if dy else at(x, y - 1, z)) in VACUUM:
                    edges.add((x, y - 1, z))
                if (cells[i + 256] if dy < 15 else at(x, y + 1, z)) in VACUUM:
                    edges.add((x, y + 1, z))
            elif m in porous:
                faces = VERTICAL if m in side_glass else FACES
                if any(at(x + a, y + b, z + c) in CABIN for a, b, c in faces):
                    visited.add((x, y, z))
                    work.append((x, y, z))
    while work:
        x, y, z = work.popleft()
        for a, b, c in VERTICAL if at(x, y, z) in side_glass else FACES:
            q = x + a, y + b, z + c
            m = at(*q)
            if m in VACUUM:
                edges.add(q)
            elif m in porous and q not in visited and (b or m not in side_glass):
                visited.add(q)
                work.append(q)
    return edges - DOORS


def window_gaps(glass):
    """GC panes connect to the same glass on a shared face, never across a corner."""
    for x, y, z in glass:
        for dz in (-1, 1):
            if (x + 1, y, z + dz) not in glass:
                continue
            a, b = (x + 1, y, z), (x, y, z + dz)
            if a in glass or b in glass:
                continue
            for p in (a, b):
                if at(*p) == AIR and p not in DOORS:
                    yield p


def join_windows():
    """Complete the outside elbow, leaving the walking side, lamps and fittings intact."""
    glass = {
        (16 * cx + (i & 15), 16 * cy + (i >> 8), 16 * cz + (i >> 4 & 15))
        for (cx, cz, cy), cells in sections.items()
        if GLAZE in cells
        for i, m in enumerate(cells)
        if m == GLAZE
    }
    elbows = set(window_gaps(glass))
    for p in elbows:
        put(GLAZE, *p)
    for x, y, z in elbows:
        for h in (y - 1, y + 1):
            if at(x, h, z) == AIR and (x, h, z) not in DOORS:
                put(ALLOY, x, h, z)
    gap = next(window_gaps(glass | elbows), None)
    if gap is not None:
        raise ValueError(f"Disconnected GC glazing at {gap}")
    return glass | elbows


def window_returns(glass):
    """Turn a thin GC pane into its jamb, even if the post only touches it diagonally.

    GC joins identical neighbours only. A pressure-tight diagonal contact with a
    full block can still end the model half a block short of the structural post.
    Continue the pane on the vacuum side, wrapping the backing around its end.
    """
    panes, caps = set(), {}
    for x, y, z in sorted(glass):
        if not 140 <= y <= 159:
            continue
        for dx, dz in VEC:
            if (x - dx, y, z - dz) not in glass or at(x + dx, y, z + dz) not in CABIN:
                continue
            for a, b in ((-dz, dx), (dz, -dx)):
                outer = x + a, y, z + b
                if at(*outer) != AIR or outer in DOORS or at(x - a, y, z - b) not in CABIN:
                    continue
                post = at(x + a + dx, y, z + b + dz)
                if palette[post][0] not in SOLID:
                    continue
                back = (x + 2 * a, y, z + 2 * b)
                edge = (back[0] + dx, y, back[2] + dz)
                if any(p in DOORS or at(*p) != AIR and palette[at(*p)][0] not in SOLID for p in (back, edge)):
                    caps[outer] = CLEAR
                    continue
                panes.add(outer)
                for p in (back, edge):
                    if at(*p) == AIR:
                        caps[p] = CLEAR if post == CLEAR else LINING
    for p, m in caps.items():
        put(m, *p)
    for p in panes:
        put(GLAZE, *p)
    glass.update(panes)
    for x, y, z in panes:
        for h in (y - 1, y + 1):
            if at(x, h, z) == AIR and (x, h, z) not in DOORS:
                put(ALLOY, x, h, z)


def build():
    """Cap stair-step edges where a curved hull or different-width tunnels meet.
    Never overwrite a service, structural block, door leaf or breathable cell.
    """
    glass = join_windows()
    for pos in DOORS:
        if at(*pos) != AIR:
            raise ValueError(f"Blocked GC door leaf at {pos}")
    for x, y, z in boundaries():
        if at(x, y + 1, z) in CABIN:
            m = FLOOR
        elif at(x, y - 1, z) in CABIN:
            m = ALLOY
        elif y in (146, 147, 148, 149, 155, 156, 157):
            m = CLEAR
        else:
            m = LINING
        put(m, x, y, z)
    window_returns(glass)
    if next(window_gaps(glass), None) is not None:
        raise ValueError("Open diagonal after joining window frames")
    gaps = boundaries()
    if gaps:
        raise ValueError(f"{len(gaps)} gaps in pressure skin, first at {min(gaps)}")

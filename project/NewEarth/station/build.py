"""Assemble the orbital preview and validate foot routes, clearances and service locations."""

import argparse
import re
from collections import deque
from math import cos, floor, hypot, pi, sin
from pathlib import Path

import habitat
import hub
import hull
import industry
import lighting
import orbit
import port
import pressure
import propulsion
import traffic
import utilities
from blocks import (
    AIR, AIR_IN, CLEAR, E, N, GLAZE, HYDRAULIC, LOGISTICS, LUX, S, W, VEC, WALL, at, block, export, fittings,
    palette, sections,
)
from layout import EXPANSIONS, ROOMS, audit
from kit import SHAFTS

ROOT = Path(__file__).resolve().parents[3]
OUTPUT = ROOT / "build/checks/newearth/station/station.orb"
AIR_STATES = (AIR, AIR_IN, LUX, block("gc:bright_air"))


def clear(label, bounds):
    x0, y0, z0, x1, y1, z1 = bounds
    for x in range(x0, x1 + 1):
        for y in range(y0, y1 + 1):
            for z in range(z0, z1 + 1):
                m = at(x, y, z)
                if m not in AIR_STATES:
                    raise ValueError(f"{label} intersects {palette[m]} at {(x, y, z)}")


def check_materials():
    # The station is assembled before visiting Kepler. Check both names and the
    # metadata-only variants that share their block ID with earlier EP metals.
    for name, meta in palette:
        if (
            re.search(
                r"kepler|plank|wood|:(?:log2?|ladder|wall_sign|standing_sign|chest|bed|fence|trapdoor|bookshelf)$",
                name,
            )
            or name == "extraplanets:decorative_blocks"
            and meta in (0, 1, 6, 7)
        ):
            raise ValueError(f"Unsuitable station material {name}@{meta}")


def check_envelopes():
    for key, r in ROOMS.items():
        if r.empty:
            clear(key, r.bounds)
        if key.startswith("launch"):
            clear(key, (r.x - 8, r.y, r.z - 8, r.x + 8, 255, r.z + 8))
        if key.startswith("apron"):
            clear(key, (r.x - 2, r.y, r.z - 2, r.x + 2, 255, r.z + 2))
    for bounds in EXPANSIONS:
        clear("expansion", bounds)
    clear("legacy landing", (-1, 65, -1, 1, 67, 1))
    if at(0, 64, 0) in AIR_STATES:
        raise ValueError("Missing landing surface under the legacy GC spawn")
    clear("moving cabin", (-5, 31, -5, 5, 50, 5))
    clear("docking well", (-6, 49, -6, 6, 59, 5))
    clear("boarding doors", (-1, 44, 6, 1, 47, 6))
    clear("west approach", (-155, 146, 306, -105, 157, 332))
    clear("east approach", (76, 146, -294, 123, 159, -276))
    for y in range(146, 164):
        for z in range(-269, -218):
            name, _ = palette[at(32, y, z)]
            if name.split(":")[1] not in (
                "basic_block_core",
                "smooth_quartz",
                "tin_stairs_2",
                "decoblocks",
                "machineframes",
                "breatheable_air",
                "bright_breathable_air",
                "sea_lantern",
                "decorative_blocks",
                "concrete",
            ):
                raise ValueError(f"Service in removable partition {(32, y, z)}: {name}")
    pads = {}
    for pos, (_, spec) in fittings.items():
        args = spec.split("\t")
        if args[0] == "pad":
            if args[1] in pads:
                raise ValueError(f"Duplicate pad address {args[1]}")
            x, y, z = pos
            for h in (y, y + 2):
                for u in range(x - 1, x + 2):
                    for v in range(z - 1, z + 2):
                        if (u, h, v) != pos and at(u, h, v) not in AIR_STATES:
                            raise ValueError(f"Blocked GC pad {args[1]} at {(u, h, v)}")
            pads[args[1]] = (pos, args[2])
    for address, (pos, target) in pads.items():
        other, back = pads[target]
        if sum((a - b) ** 2 for a, b in zip(pos, other)) >= 256**2 or back != address:
            raise ValueError(f"Unreachable pad link {address} to {target}")
    return len(pads)


def walk(interior=False):
    """Conservative grid check. Open thresholds, 2 blocks headroom, 1 block step,
    and hydraulic platforms. The inter-zone telepads are intentionally excluded.
    """
    free = set(AIR_STATES) | {
        m
        for m, (key, _) in enumerate(palette)
        if key in ("minecraft:carpet", "minecraft:tallgrass", "minecraft:red_flower")
    }
    if interior:
        free.remove(AIR)
        free.remove(block("gc:bright_air"))
    unsupported = (
        free
        | set(pressure.VACUUM)
        | {
            m
            for m, (key, _) in enumerate(palette)
            if key
            in (
                "minecraft:iron_bars",
                "minecraft:stained_glass_pane",
                "galacticraftcore:wall_gc",
                "minecraft:end_rod",
            )
        }
    )

    def can_stand(x, y, z):
        if at(x, y, z) not in free or at(x, y + 1, z) not in free:
            return False
        base = at(x, y - 1, z)
        return base not in unsupported

    def moves(x, y, z):
        for dx, dz in ((1, 0), (0, 1), (-1, 0), (0, -1)):
            u, v = x + dx, z + dz
            if can_stand(u, y, v):
                yield u, y, v
            elif at(x, y + 2, z) in free and can_stand(u, y + 1, v):
                yield u, y + 1, v
            elif at(u, y + 1, v) in free and can_stand(u, y - 1, v):
                yield u, y - 1, v
        if at(x, y - 1, z) == HYDRAULIC:
            for s in (-1, 1):
                for i in range(1, 16):
                    v = y - 1 + s * i
                    m = at(x, v, z)
                    if m == HYDRAULIC and can_stand(x, v + 1, z):
                        yield x, v + 1, z
                    if m not in AIR_STATES:
                        break

    spawn = (0, 145, 9)
    if not can_stand(*spawn):
        raise ValueError("Blocked start in the arrival hall")
    seen = {spawn}
    work = deque([spawn])
    while work:
        for p in moves(*work.popleft()):
            if p not in seen and 40 < p[1] < 206:
                seen.add(p)
                work.append(p)
    return seen


def check_routes(seen, interior=False):
    for pos in ((0, 44, 7), (-8, 44, 10)):
        if pos not in seen:
            raise ValueError(f"Blocked space elevator connection at {pos}")
    # Three exits abreast, each with a walkable next step into the intended aisle.
    for (x, y, z), (_, spec) in fittings.items():
        if not spec.startswith("pad\t"):
            continue
        _, address, _, yaw = spec.split("\t")
        dx, dz = VEC[floor(int(yaw) / 90 + .5) % 4]
        for lane in (-1, 0, 1):
            for step in (2, 3):
                p = (x + step * dx - lane * dz, y, z + step * dz + lane * dx)
                if p not in seen:
                    raise ValueError(f"Blocked arrival aisle at pad {address}: {p}")
    for point in ((0, 195, -5), (-2, 195, 3), (2, 195, 3), (-45, 146, -178),
                  (32, 146, -176), (0, 146, -91), (0, 126, -5), (216, 155, -43)):
        if point not in seen:
            raise ValueError(f"Blocked workstation approach at {point}")
    for name, room in ROOMS.items():
        if name.startswith(("pilot", "mechanic", "biologist")):
            clear(name, (room.x - 1, 154, room.z - 3, room.x + 1, 155, room.z + 4))
    for x, y, side in habitat.WINDOWS:
        # Reach the viewing edge and the selector without flying or leaving the sealed route.
        for point in ((x, y, side * 442), (x, y - 4, side * 448), (x + side * 5, y, side * 442)):
            if point not in seen:
                raise ValueError(f"Blocked observation deck at {point}")
        if not interior:
            continue
        for u in range(x - 6, x + 7):
            for d in range(447, 450):
                if at(u, y - 5, side * d) != CLEAR:
                    raise ValueError(f"Obscured floor window at {(u, y - 5, side * d)}")
            for h in range(y - 4, y + 6):
                if at(u, h, side * 450) != GLAZE:
                    raise ValueError(f"Obscured forward window at {(u, h, side * 450)}")
        near, far = sorted((side * 447, side * 449))
        clear("Observation deck", (x - 6, y - 4, near, x + 6, y + 5, far))
    for key, r in ROOMS.items():
        if interior and key.startswith(("apron", "launch", "dock", "walk", "extension", "throat")):
            continue
        a, y, c, b, _, d = r.bounds
        if not any((x, y, z) in seen for x in range(a, b + 1) for z in range(c, d + 1)):
            raise ValueError(f"Unreachable: {r}")
    for k in range(8):
        for i in range(35 if k % 2 else 47, 309 if k % 2 else 436):
            x, z = orbit.span(k, i, 0)
            y = orbit.level(k, round(hypot(x, z)))
            if not any(
                (x + dx, h, z + dz) in seen for dx in (-1, 0, 1) for dz in (-1, 0, 1) for h in (y, y + 1)
            ):
                raise ValueError(f"Blocked bridge {k} at {(x, y, z)}")
    for r in (47, 210, 435):
        for j in range(720):
            x, z = round(r * cos(j * pi / 360)), round(r * sin(j * pi / 360))
            h = hull.rim_height(x, z) if r == 47 else orbit.ring_height(r, x, z)
            if not any(
                (x + dx, h + dy, z + dz) in seen
                for dx in range(-2, 3)
                for dz in range(-2, 3)
                for dy in (0, 1)
            ):
                raise ValueError(f"Blocked ring R{r} at {(x, y, z)}")


def adjacent(pos):
    x, y, z = pos
    for dx, dy, dz in pressure.FACES:
        yield x + dx, y + dy, z + dz


def connected(origin, blocks):
    """Face-connected component in the finished station, after hull and light passes."""
    if at(*origin) not in blocks:
        raise ValueError(f"Missing service origin at {origin}")
    seen = {origin}
    stack = [origin]
    while stack:
        for pos in adjacent(stack.pop()):
            if pos not in seen and at(*pos) in blocks:
                seen.add(pos)
                stack.append(pos)
    return seen


def check_services():
    """A distant branch must not suspend local pipes, and no invisible gap may split the ME bus."""
    targets = {}
    sources = []
    panels = {}
    for (a, b), floors in SHAFTS.items():
        for low, high in zip(floors, floors[1:]):
            if not 3 <= high - low <= 15:
                raise ValueError(f"GC platform out of range: {(a, b, low, high)}")
            clear("GC platform travel", (a, low, b, a + 1, high - 2, b + 1))
        for h in floors:
            if any(at(a + dx, h - 1, b + dz) != HYDRAULIC for dx in range(2) for dz in range(2)):
                raise ValueError(f"Incomplete GC platform {(a, h, b)}")
    fronts = ((0, -1, 0), (0, 1, 0), (0, 0, -1), (0, 0, 1), (-1, 0, 0), (1, 0, 0))
    for pos, (state, spec) in fittings.items():
        x, y, z = pos
        args = spec.split("\t")
        if args[0] == "pipe":
            side, port = map(int, args[1:])
            dx, dy, dz = fronts[side]
            dest = x + dx, y + dy, z + dz
            if port == 1 and side == 1 and at(*dest) in (block("gc:cargo", 4), block("gc:cargo", 6)):
                sources.append(pos)
            elif port == 3 and palette[at(*dest)][0] == "storagedrawers:controller":
                targets[pos] = dest
            else:
                raise ValueError(f"Misaligned transfer port {pos} -> {dest}")
        elif args[0] == "route":
            if len(args) not in (3, 4) or not args[1] or palette[state] != ("galacticraftcore:view_screen", int(args[2])):
                raise ValueError(f"Invalid area display at {pos}")
            if len(args) == 4 and (abs(z - int(args[3])) != 1 or (x, y, int(args[3])) in fittings):
                raise ValueError(f"Invalid legacy sign location at {pos}")
        elif args[0] == "screen":
            col, row, w, h = map(int, args[2:])
            dx, dz = VEC[(WALL.index(palette[state][1]) + 1) % 4]
            origin = x - col * dx, y - row, z - col * dz
            key = state, args[1], w, h
            if panels.setdefault(origin, key) != key or not (0 <= col < w and 0 <= row < h):
                raise ValueError(f"Misaligned panel at {pos}")
        elif args[0] == "me" and state == block("ae:energy_acceptor"):
            if not any(palette[at(*q)][0] == "newearth:power_panel" for q in adjacent(pos)):
                raise ValueError(f"Missing energy connection at {pos}")
        elif args[0] == "me" and state == block("ae:cable_bus") and args[2:3] == ["220"]:
            dx, dy, dz = fronts[int(args[1])]
            if palette[at(x + dx, y + dy, z + dz)][0] != "storagedrawers:controller":
                raise ValueError(f"ME storage bus does not face drawer controller at {pos}")
    for (x, y, z), (state, page, w, h) in panels.items():
        dx, dz = VEC[(WALL.index(palette[state][1]) + 1) % 4]
        for col in range(w):
            for row in range(h):
                pos = x + col * dx, y + row, z + col * dz
                if fittings.get(pos) != (state, f"screen\t{page}\t{col}\t{row}\t{w}\t{h}"):
                    raise ValueError(f"Missing {page} screen at {pos}")
    base, farm = block("gs:hydroponic_base"), block("gs:hydroponic_farm")
    stacks = []
    farms = 0
    for (a, c, b), cells in sections.items():
        for index, m in enumerate(cells):
            if m == base:
                x, y, z = a * 16 + (index & 15), b * 16 + (index >> 8), c * 16 + (index >> 4 & 15)
                height = 0
                while at(x, y + height + 1, z) == farm:
                    height += 1
                stacks.append(height)
            farms += m == farm
    if stacks != [2] * 4 or farms != 8:
        raise ValueError(f"Hydroponic farms must stand on their bases: {stacks}, {farms} farms")
    if len(sources) != 7 or len(targets) != 4:
        raise ValueError("Missing freight connections")
    for p in sources:
        group = connected(p, {LOGISTICS})
        ends = group.intersection(targets)
        wanted = (-36, 147, -181) if p[2] < -100 or p[0] == 0 else (7 if p[0] > 0 else -7, 127, -8)
        if len(ends) != 1 or targets[ends.pop()] != wanted:
            raise ValueError(f"Incomplete or mixed freight route {p} -> {wanted}")
    network = connected((-36, 147, -182), {block("ae:cable_bus")})
    for s in (-1, 1):
        bay = connected((s * 9, 127, -9), {block("ae:cable_bus")})
        for i in (3, 4):
            tap = (s * i, 126, -9)
            if tap not in bay or fittings[tap][1] != f"me\t{WALL[S]}\t241" or any(
                at(s * i, y, -8) != block("gc:fluid_tank") for y in (126, 127)
            ):
                raise ValueError(f"Missing freight tank or fluid import at {tap}")
        terminal = (s * 6, 127, -8)
        if terminal not in bay or fittings[terminal][1] != f"me\t{WALL[S]}\t520":
            raise ValueError(f"Missing freight liquid terminal at {terminal}")
    if (fittings[(36, 147, -165)][1] != f"me\t{WALL[W]}\t261"
            or at(35, 147, -165) != block("ne:wool_machine", N)
            or at(28, 149, -180) != block("ae:drive")):
        raise ValueError("Missing oil supply or public fluid drive")
    for x, z, machine, face, switch in ((180, -35, "gs:modern_storage_module", E, 1),
                                        (-180, 29, "ep:advanced_oxygen_compressor", W, 2)):
        if at(x, 147, z) != block(machine, face) or at(x + VEC[face][0], 147, z) != block("mc:lever", switch):
            raise ValueError(f"Missing recharge machine or control at {x}, {z}")
    # The ore planes share a single work cell but must never share an inventory.
    ore = connected((37, 148, -166), {block("ae:cable_bus"), block("ae:energy_acceptor")})
    if (ore != {(37, 148, -166), (38, 148, -166), (37, 149, -166)}
            or fittings[(38, 148, -166)][1].split("\t")[1:3] != [str(WALL[E]), "320"]
            or fittings[(39, 148, -165)][1] != f"me\t{WALL[N]}\t300"
            or (39, 148, -165) not in network or at(39, 148, -166) not in (AIR, AIR_IN)):
        raise ValueError("Unsafe ore processing cell")
    for x in (-51, -43, -34, -26):
        if (at(x, 155, -361) != block("gs:hydroponic_base")
                or fittings[(x, 155, -362)][1] != f"me\t{WALL[S]}\t240"):
            raise ValueError(f"Hydroponic output missing at {x}")
    for i, z in enumerate((-368, -361, -347, -340)):
        bank = connected((-65, 154, -361 if i < 2 else -347), {block("ae:cable_bus"), block("ae:energy_acceptor")})
        if (-65, 155, z) not in bank or fittings[(-65, 155, z)][1] != f"me\t{WALL[W]}\t260\tgalacticraftcore:food\t{i}":
            raise ValueError(f"Missing food export at {z}")
    processors = {i for i, (name, _) in enumerate(palette) if name.startswith("appliedenergistics2:crafting_")}
    monitors = []
    for p, (state, spec) in fittings.items():
        if p in ((37, 148, -166), (38, 148, -166)):
            if p in network:
                raise ValueError("Ore input must stay separate from public storage")
            continue
        if -200 < p[2] < -160 and spec.startswith("me\t") and state == block("ae:cable_bus") and p not in network:
            raise ValueError(f"Disconnected workshop bus {p}")
        if state == block("ae:crafting_monitor"):
            monitors.append(p)
    tools = {"plates": 2, "steel": 2, "chips": 2, "alloy": 2, "recycle": 2, "smelt": 4, "wool": 1}
    for (x, y, z), (state, spec) in fittings.items():
        if state != block("ae:interface") or not spec.startswith("me\t0\t"):
            continue
        tools[spec.split("\t")[2]] -= 1
        below = x, y - 2, z
        if below not in network or fittings[below][1] != "me\t1\t240":
            raise ValueError(f"Missing workshop return bus at {below}")
    if any(tools.values()) or any(at(28, 147, z) != block("ae:dense_energy_cell") for z in (-184, -164)):
        raise ValueError(f"Incomplete workshop or energy buffers: {tools}")
    for z in (306, 316, 326):
        if (fittings[(-83, 144, z)][1] != "me\t1\t240" or fittings[(-85, 145, z)][1] != f"me\t{WALL[E]}\t260"
                or at(-84, 145, z) != block("ne:order_filler", N) or at(-83, 145, z) != block("ne:vehicle_loader", N)):
            raise ValueError(f"Incomplete hangar supply at {z}")
    if len(monitors) != 6:
        raise ValueError("Expected six local crafting monitors")
    for p in monitors:
        group = connected(p, processors)
        shape = sorted(len(set(axis)) for axis in zip(*group))
        if len(group) != 12 or shape != [2, 2, 3] or len(group.intersection(monitors)) != 1:
            raise ValueError(f"Incomplete or joined CPU bank at {p}")
        if not any(q in network for v in group for q in adjacent(v)):
            raise ValueError(f"Missing CPU connection at {p}")
    chambers = {i for i, (name, meta) in enumerate(palette) if name == "galacticraftplanets:mars_machine" and 4 <= meta < 8}
    for (a, c, b), cells in sections.items():
        if not any(m in cells for m in chambers):
            continue
        for index, m in enumerate(cells):
            if m in chambers:
                x, y, z = a * 16 + (index & 15), b * 16 + (index >> 8), c * 16 + (index >> 4 & 15)
                clear("GC cryogenic chamber", (x, y + 1, z, x, y + 2, z))
    return len(panels)


def check_guide():
    """Check full player collision volumes for all destinations in the written book."""
    source = Path(__file__).with_name("StationGuide.java").read_text("utf8")
    stops = re.findall(r'"([^"\n]+)\|(-?[\d .-]+)"', source)
    if not stops:
        raise ValueError("No guide destinations")
    for title, point in stops:
        x, y, z, _, _ = map(float, point.split())
        clear(
            title,
            (
                floor(x - 0.29),
                floor(y + 0.01),
                floor(z - 0.29),
                floor(x + 0.29),
                floor(y + 1.79),
                floor(z + 0.29),
            ),
        )


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, default=OUTPUT)
    args = parser.parse_args()
    audit()
    for segment in (orbit, hub, industry, habitat, utilities, propulsion, port, traffic, hull):
        segment.build()
    lighting.build()
    pressure.build()
    check_materials()
    pads = check_envelopes()
    panels = check_services()
    check_routes(walk())
    check_routes(walk(True), True)
    check_guide()
    print(f"{len(ROOMS)} locations, 8 spokes, 3 rings, {pads} pads, {panels} screens and construction envelopes checked")
    export(args.output)
    # Projection and playable floor plan share the same room positions. The construction
    # manifest numbers the structural zone first, layout.py numbers it last.
    args.output.with_suffix(".rooms").write_text("".join(
        f"{(r.zone + 1) % 8} {r.x} {r.y} {r.z} {r.w} {r.h} {r.d}\n"
        for r in ROOMS.values()), encoding="ascii")


if __name__ == "__main__":
    main()

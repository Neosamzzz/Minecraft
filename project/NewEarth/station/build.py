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
from blocks import AIR, AIR_IN, CLEAR, GLAZE, HYDRAULIC, LUX, at, export, fittings, palette
from layout import EXPANSIONS, ROOMS, audit

ROOT = Path(__file__).resolve().parents[3]
OUTPUT = ROOT / "build/checks/newearth/station/station.orb"
AIR_STATES = (AIR, AIR_IN, LUX)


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
    clear("lower shaft", (-6, 44, -6, 6, 59, 6))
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
    unsupported = (
        free
        | {AIR}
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
    check_routes(walk())
    check_routes(walk(True), True)
    check_guide()
    print(f"{len(ROOMS)} locations, 8 spokes, 3 rings, {pads} pads and construction envelopes checked")
    export(args.output)


if __name__ == "__main__":
    main()

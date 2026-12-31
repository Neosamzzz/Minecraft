"""Block palette and sparse 16³ sections for the NewEarth orbital mock-up.

All positions are (east, up, south). Box bounds are inclusive. Metadata is
Minecraft 1.12 block state metadata, never ItemStack damage or a numeric ID.
"""

import gzip
import math
import struct
import sys
from array import array
from collections import Counter
from functools import cache
from pathlib import Path

NS = {
    "gc": "galacticraftcore",
    "gp": "galacticraftplanets",
    "gs": "galaxyspace",
    "ep": "extraplanets",
    "ne": "newearth",
    "sd": "storagedrawers",
    "ae": "appliedenergistics2",
    "mc": "minecraft",
}
palette = []
sections = {}
fittings = {}


@cache
def block(name, meta=0):
    ns, path = name.split(":")
    key = (NS.get(ns, ns) + ":" + path, meta)
    if key not in palette:
        palette.append(key)
    return palette.index(key)


AIR = block("mc:air")
AIR_IN = block("gc:breatheable_air", 1)
LUX = block("gc:bright_breathable_air", 1)
LAMP = block("mc:sea_lantern")
GLOW = block("mc:glowstone")
PIN = block("mc:end_rod", 1)
BARS = block("mc:iron_bars")
STRUT = block("gc:basic_block_core", 3)
TIN = block("gc:basic_block_core", 4)
STEEL = block("gs:machineframes")
FRAME = block("gs:machineframes", 1)
RACK = block("gs:machineframes", 2)
COBALT = block("gs:decoblocks", 4)
COPPER = block("gs:decoblocks", 7)
NICKEL = block("gs:decoblocks", 6)
ALLOY = block("gs:decoblocks", 9)
TRIM = block("gs:decoblocks", 8)
# Local colour marks use ordinary dyeable concrete. All large surfaces are mod metal.
WHITE, RED, BLUE, CYAN, GOLD, GREEN = (block("mc:concrete", i) for i in (0, 14, 11, 9, 1, 13))
MESH, DARK, FLOOR = (block("ep:decorative_blocks", i) for i in (8, 11, 13))
# Brushed tin for touched surfaces, graphite in the shadow gaps and warm white lining.
SLAB, SHELF = (block("gc:slab_gc_half", i) for i in (1, 9))
LINING = block("gc:basic_block_core", 11)
# Future MC's smooth quartz is smelted from quartz blocks. Restrict it to
# low-contrast cove panels and white arch liners. Keep GS aluminium for the deck.
PORCELAIN = block("futuremc:smooth_quartz")
GRAPHITE = block("ep:decorative_blocks", 11)
SILVER = block("gc:basic_block_core", 10)
FROST = block("gc:space_glass_strong_tin")
PANEL = block("gc:panel_lighting", 2)
GRATE = block("gc:grating")
GLASS = block("gc:space_glass_clear")
GLAZE = block("gc:space_glass_clear_tin")
CLEAR = block("gs:futureglass_none")
DECK = CLEAR
TINT = block("mc:stained_glass", 7)
AQUA, AMBER, SMOKE, INDIGO, ICE = (block("gs:futureglass", i) for i in (6, 14, 0, 4, 12))
PANE = block("mc:stained_glass_pane", 8)
HONEY = block("mc:stained_glass", 1)
WIRE = block("gc:aluminum_wire", 1)
BUS = block("gc:enclosed", 15)
PIPE = block("gc:enclosed", 1)
LOGISTICS = block("ne:sealed_storage_pipe")
WALK = block("gp:walkway")
FLUID = block("gc:fluid_pipe")
LOCK = block("gc:air_lock_frame")
CTRL = block("gc:air_lock_frame", 1)
PAD = block("gp:telepad_short")
HYDRAULIC = block("gc:platform")
SOLAR = block("gs:modern_single_solarpanel")
TANK = block("gc:fluid_tank")
SIDES = (-1, 1)
S, W, N, E = range(4)  # GC horizontal metadata
WALL = (3, 4, 2, 5)
STEP = (2, 1, 3, 0)
VEC = ((0, 1), (-1, 0), (0, -1), (1, 0))


def stair(facing, top=False):
    return block("gc:tin_stairs_2", STEP[facing] + (4 if top else 0))


def put(m, x, y, z):
    key = x >> 4, z >> 4, y >> 4
    a = sections.get(key)
    if a is None:
        if m == AIR:
            return
        a = sections[key] = array("H", [0]) * 4096
    a[(y & 15) * 256 + (z & 15) * 16 + (x & 15)] = m


def at(x, y, z):
    a = sections.get((x >> 4, z >> 4, y >> 4))
    return a[(y & 15) * 256 + (z & 15) * 16 + (x & 15)] if a is not None else AIR


def box(m, x, y, z, xx, yy, zz):
    """A span may point either way. Fill contiguous x runs within a section."""
    if x > xx:
        x, xx = xx, x
    if y > yy:
        y, yy = yy, y
    if z > zz:
        z, zz = zz, z
    if x == xx and z == zz:
        for j in range(y, yy + 1):
            put(m, x, j, z)
        return
    for cx in range(x >> 4, (xx >> 4) + 1):
        start, end = max(x, cx * 16), min(xx, cx * 16 + 15)
        row = array("H", [m]) * (end - start + 1)
        for cz in range(z >> 4, (zz >> 4) + 1):
            k1, k2 = max(z, cz * 16), min(zz, cz * 16 + 15)
            for cy in range(y >> 4, (yy >> 4) + 1):
                key = cx, cz, cy
                a = sections.get(key)
                if a is None:
                    if m == AIR:
                        continue
                    a = sections[key] = array("H", [0]) * 4096
                for j in range(max(y, cy * 16), min(yy, cy * 16 + 15) + 1):
                    offset = (j & 15) * 256 + (start & 15)
                    for k in range(k1, k2 + 1):
                        i = offset + (k & 15) * 16
                        a[i : i + len(row)] = row


def line(m, x, y, z, xx, yy, zz, radius=0):
    dx, dy, dz = xx - x, yy - y, zz - z
    n = max(abs(dx), abs(dy), abs(dz), 1)
    for i in range(n + 1):
        a, b, c = x + round(dx * i / n), y + round(dy * i / n), z + round(dz * i / n)
        if radius:
            box(m, a - radius, b - radius, c - radius, a + radius, b + radius, c + radius)
        else:
            put(m, a, b, c)


def border(m, x, y, z, xx, yy, zz):
    for k in (z, zz):
        box(m, x, y, k, xx, yy, k)
    for i in (x, xx):
        box(m, i, y, z, i, yy, zz)


def disk(m, x, y, z, outer, inner=0, depth=1, octagon=False):
    """Cylindrical or octagonal bands, centred on a block."""
    for i in range(-outer, outer + 1):
        cap = (
            min(outer, round(outer * 1.4142) - abs(i))
            if octagon
            else int(math.sqrt((outer + 0.5) ** 2 - i * i))
        )
        if inner and abs(i) < inner:
            cut = (
                min(inner - 1, round((inner - 1) * 1.4142) - abs(i))
                if octagon
                else int(math.sqrt((inner - 0.5) ** 2 - i * i))
            )
            for s in SIDES:
                box(m, x + i, y, z + s * (cut + 1), x + i, y + depth - 1, z + s * cap)
        else:
            box(m, x + i, y, z - cap, x + i, y + depth - 1, z + cap)


def fit(m, x, y, z, *payload):
    put(m, x, y, z)
    fittings[x, y, z] = m, "\t".join(map(str, payload))


def strip(x, y, z, face=0, tint=0xE6FAFF, rotate=False):
    """Actual GC linear lighting panel. The direction is the face emitting light."""
    fit(PANEL, x, y, z, "panel", face + (8 if rotate else 0), tint)


def sign(x, y, z, face, name, *, old_z=None):
    """A single native GC screen, showing only the location or destination."""
    source = () if old_z is None else (old_z,)
    fit(block("gc:view_screen", WALL[face]), x, y, z, "route", name, WALL[face], *source)


def display(x, y, z, face, page, width=1, height=1):
    """Place a GC screen around the lower centre. GC numbers columns along facing.rotateY()."""
    if not (1 <= width <= 9 and 1 <= height <= 9) or min(width, height) == 1 and max(width, height) > 2:
        raise ValueError(f"Unsupported GC panel {width}×{height}")
    dx, dz = VEC[(face + 1) % 4]
    for col in range(width):
        for row in range(height):
            u = col - width // 2
            fit(block("gc:view_screen", WALL[face]), x + u * dx, y + row, z + u * dz,
                "screen", page, col, row, width, height)


def light(x, y, z):
    if at(x, y, z) == AIR_IN:
        put(LUX, x, y, z)


def network(x, y, z, face=S, component="cable_bus", *setup):
    fit(block("ae:" + component), x, y, z, "me", WALL[face], *setup)


def cable(*points):
    """Contiguous service trunk, never replace a configured terminal or a lamp."""
    for (x, y, z), (a, b, c) in zip(points, points[1:]):
        length = abs(a - x) + abs(b - y) + abs(c - z)
        if not length or length != max(abs(a - x), abs(b - y), abs(c - z)):
            raise ValueError("Cable segments must be axial")
        for t in range(length + 1):
            p = x + (a - x) * t // length, y + (b - y) * t // length, z + (c - z) * t // length
            if p in fittings:
                if at(*p) != block("ae:cable_bus"):
                    raise ValueError(f"Overlapping service at {p}")
                continue
            network(*p)


def bus(x, y, z, face, part, *item):
    parts = {"fluid": 520, "terminal": 380, "craft": 360, "storage": 220, "monitor": 400, "convert": 420,
             "patterns": 340, "orders": 480, "import": 240}
    network(x, y, z, face, "cable_bus", parts[part], *item)


def export(path):
    """Fittings first, so saved previews can read updated names without loading any blocks."""
    chunks = {}
    counts = Counter()
    for (cx, cz, cy), values in sorted(sections.items()):
        if any(values):
            assert 0 <= cy < 16
            chunks.setdefault((cx, cz), []).append((cy, values))
            counts.update(values)
    assert not any(at(*pos) != m for pos, (m, _) in fittings.items()), [
        (pos, palette[m], palette[at(*pos)]) for pos, (m, _) in fittings.items() if at(*pos) != m
    ]
    target = Path(path)
    target.parent.mkdir(parents=True, exist_ok=True)
    with target.open("wb") as output, gzip.GzipFile(fileobj=output, mode="wb", mtime=0) as stream:

        def string(value):
            raw = value.encode("utf-8")
            stream.write(struct.pack(">H", len(raw)) + raw)

        stream.write(b"NEO2" + struct.pack(">I", len(fittings)))
        for (x, y, z), (_, payload) in sorted(fittings.items()):
            stream.write(struct.pack(">hBh", x, y, z))
            string(payload)
        stream.write(struct.pack(">H", len(palette)))
        for name, meta in palette:
            string(name)
            stream.write(bytes([meta]))
        stream.write(struct.pack(">I", len(chunks)))
        for (cx, cz), stacks in chunks.items():
            stream.write(struct.pack(">hhB", cx, cz, len(stacks)))
            for cy, values in stacks:
                stream.write(bytes([cy]))
                if sys.byteorder != "little":
                    values = values[:]
                    values.byteswap()
                stream.write(values.tobytes())
    solids = sum(v for m, v in counts.items() if m not in (AIR, AIR_IN, LUX))
    print(f"{len(chunks)} chunks, {solids:,} blocks, {len(palette)} states, {len(fittings)} fittings")
    # Only the original pressurised cells belong to public life support.
    # Reuse the chunk section order (YZX). The JVM reads BitSet little endian.
    with target.with_suffix(".air").open("wb") as stream:
        for (cx, cz), stacks in chunks.items():
            for cy, values in stacks:
                if AIR_IN not in values and LUX not in values:
                    continue
                mask = bytearray(512)
                for i, material in enumerate(values):
                    if material in (AIR_IN, LUX):
                        mask[i >> 3] |= 1 << (i & 7)
                stream.write(struct.pack(">bbb", cx, cz, cy))
                stream.write(mask)
    return counts

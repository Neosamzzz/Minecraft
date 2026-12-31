"""Commuter pads, two-door EVA preparation and protected construction plots."""

from blocks import (
    AIR,
    AIR_IN,
    ALLOY,
    BUS,
    CYAN,
    FLOOR,
    GOLD,
    GREEN,
    LAMP,
    LOGISTICS,
    network,
    bus,
    MESH,
    PIN,
    PIPE,
    RED,
    SHELF,
    SIDES,
    STEEL,
    STRUT,
    E,
    N,
    S,
    W,
    block,
    border,
    box,
    display,
    sign,
    fit,
    line,
    put,
)
from kit import (
    airlock,
    cross,
    link,
    lock_pair,
    locker,
    platform,
    portal,
    shell,
)
from layout import ROOMS


def berth(x, y, z, side=1, loading=False):
    # The EP charger and NewEarth loader both sit level with the pad edge.
    border(ALLOY, x - 4, y - 1, z - 4, x + 4, y - 1, z + 4)
    for s in SIDES:
        for t in SIDES:
            box(GOLD, x + 4 * s, y - 1, z + 4 * t, x + 3 * s, y - 1, z + 4 * t)
            box(GOLD, x + 4 * s, y - 1, z + 4 * t, x + 4 * s, y - 1, z + 3 * t)
            put(LAMP, x + 3 * s, y - 1, z + 3 * t)
    box(block("ne:scout_pad"), x - 2, y - 1, z - 2, x + 2, y - 1, z + 2)
    put(block("ep:vehicle_charger", W if side > 0 else E), x + side * 3, y - 1, z)
    put(BUS, x + side * 3, y - 2, z)
    if loading:
        put(block("ne:vehicle_loader", N), x, y - 1, z - 3)
        put(block("ne:order_filler", N), x - 1, y - 1, z - 3)
        # Two native ME buses. Import opens only in unload mode. The export bus
        # feeds the order filler until its configured batch is complete.
        fit(block("ae:cable_bus"), x, y - 2, z - 3, "me", 1, 240)
        network(x - 1, y - 2, z - 3)
        network(x - 2, y - 2, z - 3, N, "energy_acceptor")
        put(block("ne:power_panel", N), x - 2, y - 3, z - 3)
        network(x - 2, y - 1, z - 3, E, "cable_bus", 260)
        bus(x - 3, y - 1, z - 3, N, "craft")
    name = {
        (57, -21): "中央接驳坪",
        (109, -242): "北区基地坪",
        (86, -354): "观景廊外坪",
        (-83, 309): "南港 01",
        (-83, 319): "南港 02",
        (-83, 329): "南港 03 检修",
    }[x, z]
    fit(block("ne:dock_beacon", W if side > 0 else E), x + side * 3, y - 1, z + 1, "beacon", name)


def aprons():
    for n in (1, 2, 3):
        key = "apron" + str(n)
        room = ROOMS[key]
        x, y, z = room.x, room.y, room.z
        for i in range(-10, 11):
            cap = min(9, 16 - abs(i))
            box(STEEL, x + i, y - 3, z - cap, x + i, y - 2, z + cap)
            box(FLOOR if abs(i) < 6 else MESH, x + i, y - 1, z - cap, x + i, y - 1, z + cap)
            box(AIR, x + i, y, z - cap, x + i, y + room.h - 1, z + cap)
            for j in SIDES:
                put(LAMP if i % 3 == 0 else ALLOY, x + i, y - 1, z + j * cap)
                if abs(i) in (5, 9):
                    put(RED, x + i, y, z + j * cap)
                    put(PIN, x + i, y + 1, z + j * cap)
        for s in SIDES:
            box(GOLD, x + s * 8, y - 1, z - 5, x + s * 8, y - 1, z + 5)
            line(STRUT, x - 8, y - 9, z + s * 5, x + 8, y - 3, z + s * 5, 1)
        berth(x, y, z)
        box(STEEL, x - 8, y, z - 5, x - 8, y + 3, z - 3)
        sign(x - 8, y + 1, z - 4, E, f"泊位 {n:02}")
        box(LAMP, x - 8, y + 3, z - 5, x - 8, y + 3, z - 3)
        box(GOLD, x - 9, y - 1, z, x - 5, y - 1, z)
        put(block("ne:safety_winch", E), x - 8, y, z + 3)
    link("x", 44, 48, 145, -21, 2, GOLD)
    box(AIR, 48, 145, -23, 48, 149, -19)
    airlock("x", 47, 145, -21)
    link("x", 62, 76, 154, -354, 2, GOLD)
    box(AIR, 76, 154, -356, 76, 158, -352)
    airlock("x", 75, 154, -354)


def eva():
    for n in (1, 2):
        key = "eva" + str(n)
        shell(key, "ns" if n == 1 else "ew")
        room = ROOMS[key]
        x, y, z = room.x, room.y, room.z
        draw = cross("x" if n == 1 else "z")
        u, v = (x, z) if n == 1 else (z, x)
        for i in (-5, -2, 1):
            if n == 1:
                locker(u + i, y, v - 8)
                locker(u + i, y, v + 8, N)
            else:
                locker(v - 6, y, u + i, E)
                locker(v + 6, y, u + i, W)
        for side in SIDES:
            k = v + side * 4
            draw(STEEL, u - 5, y, k, u + 1, y, k)
            draw(SHELF, u - 5, y + 2, k, u + 1, y + 2, k)
            f = (S if side < 0 else N) if n == 1 else (E if side < 0 else W)
            devices = (
                ("ep:advanced_oxygen_compressor", "ne:environment_monitor")
                if side < 0
                else ("ne:power_panel", "ne:safety_winch")
            )
            for j, unit in enumerate(devices):
                draw(block(unit, f), u - 4 + 3 * j, y + 1, k, u - 4 + 3 * j, y + 1, k)
            px, pz = (u - 3, k) if n == 1 else (k, u - 3)
            display(px, y + 3, pz, f, "AIR" if side < 0 else "FLEET", 5, 2)
            draw(BUS, u - 4, y - 1, k, u - 1, y - 1, k)
            draw(PIPE, u - 4, y - 1, k + side, u - 1, y - 1, k + side)
        if n == 1:
            link("x", 74, 81, 146, -242, 2, GREEN)
            link("x", 97, 99, 146, -242, 2, GREEN)
            box(AIR, 98, 146, -244, 99, 150, -240)
            lock_pair("x", 92, 97, 146, -242)
        else:
            link("z", 296, 301, 146, -86, 2, GREEN)
            box(AIR, -88, 146, 297, -84, 150, 301)
            lock_pair("z", 291, 296, 146, -86)
            link("x", -78, -35, 146, 281, 2, GREEN)
            link("x", -35, -4, 146, 281, 2, GREEN)
            box(AIR_IN, -37, 146, 279, 0, 150, 283)
            box(FLOOR, -37, 145, 279, 0, 145, 283)


def extensions():
    for i in (1, 2, 3):
        key = "extension" + str(i)
        shell(key, "", False, False)
        x, y, z = ROOMS[key].x, ROOMS[key].y, ROOMS[key].z
        axis = "x" if i == 1 else "z"
        draw = cross(axis)
        u, k = (x, z) if i == 1 else (z, x)
        if i > 1:
            link("z", 4, 12, 154, x, 2, RED)
        for s in SIDES:
            portal(axis, u + 5 * s, y, k, 1, RED, 4)
            draw(STEEL, u + 5 * s, y, k - 4, u + 5 * s, y + 4, k - 3)
            draw(STEEL, u + 5 * s, y, k + 3, u + 5 * s, y + 4, k + 4)
        lock_pair(axis, u - 5, u + 5, y, k)
        draw(BUS, u - 2, y, k - 4, u + 2, y, k - 4)
        draw(LOGISTICS, u - 2, y, k + 4, u + 2, y, k + 4)
        draw(block("ne:power_panel", S if i == 1 else E), u, y + 1, k - 4, u, y + 1, k - 4)
        draw(block("ne:safety_winch", N if i == 1 else W), u, y + 1, k + 4, u, y + 1, k + 4)
        draw(LAMP, u, y + 6, k - 3, u, y + 6, k + 3)


def interchanges():
    for s in SIDES:
        key = "interchange1" if s < 0 else "interchange2"
        z = 210 * s
        shell(key, "nsew", True, False)
        for i in SIDES:
            portal("z", z + i * 8, 146, 0, 3, CYAN)
            portal("x", i * 8, 146, z, 2, CYAN)
            box(CYAN, i * 3, 145, z - 7, i * 3, 145, z + 7)
            box(ALLOY, i * 3, 145, z - 1, i * 3, 145, z + 1)
            box(LAMP, i * 3, 154, z - 4, i * 3, 154, z + 4)
            for j in SIDES:
                put(LAMP, i * 3, 145, z + 3 * j)
        if s < 0:
            platform(-5, 146, z + 4, 111, 110, "中央大厅", arrival=180)
            platform(5, 146, z - 4, 112, 113, "生活区", -1)
            locker(-7, 146, z - 6, E)
            locker(7, 146, z + 6, W)
        else:
            platform(5, 146, z - 4, 121, 120, "中央大厅", -1)
            locker(7, 146, z + 6, W)
            locker(-7, 146, z - 6, E)
        put(block("ne:environment_monitor", S), -4, 147, z - 7)
        display(-5, 149, z - 7, S, "CREW" if s < 0 else "DRIVE", 3, 2)
        display(5, 149, z + 7, N, "CARGO" if s < 0 else "PORT", 3, 2)
        fit(
            block("ne:dock_beacon", N), 4, 147, z + 7, "beacon", "北厅 · 共建" if s < 0 else "南厅 · 航天港"
        )


def build():
    interchanges()
    extensions()
    eva()
    aprons()

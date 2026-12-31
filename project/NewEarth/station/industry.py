"""North hub. Clear-span base, logistics, collection and manufacturing spaces."""

from blocks import (
    AIR_IN,
    ALLOY,
    AQUA,
    BLUE,
    BUS,
    CLEAR,
    COBALT,
    COPPER,
    CYAN,
    DARK,
    FLOOR,
    GLAZE,
    GOLD,
    GRAPHITE,
    GREEN,
    HYDRAULIC,
    ICE,
    LAMP,
    LINING,
    LOGISTICS,
    MESH,
    PIPE,
    PORCELAIN,
    SHELF,
    SIDES,
    STEEL,
    TIN,
    TRIM,
    WALL,
    WIRE,
    E,
    N,
    S,
    W,
    block,
    border,
    box,
    disk,
    display,
    network,
    bus,
    cable,
    sign,
    fit,
    light,
    put,
    stair,
    strip,
)
from kit import (
    link,
    locker,
    portal,
    service_wall,
    shell,
)
from layout import ROOMS


def bare_bay(key, windows, doors, ports, tint=CYAN):
    room = ROOMS[key]
    a, y, c, b, t, d = room.bounds
    x = room.x
    shell(key, windows, False, False)
    box(FLOOR, a, y - 1, c, b, y - 1, d)
    for gap, mat in ((0, STEEL), (1, ALLOY), (2, DARK)):
        border(mat, a + gap, y - 1, c + gap, b - gap, y - 1, d - gap)
    # Bolt lines and service covers are flush. Roof trusses carry the load outside the bay.
    for i in range(a + 4, b - 2, 8):
        for j in range(c + 4, d - 2, 8):
            put(ALLOY, i, y - 1, j)
        for j in (c + 1, d - 1):
            box(LAMP, i - 1, y - 1, j, i + 1, y - 1, j)
        if i > b - 4:
            continue
        box(CLEAR, i - 1, t + 1, c + 3, i + 1, t + 2, d - 3)
        box(STEEL, i - 2, t + 1, c + 2, i - 2, t + 3, d - 2)
        box(TIN, i + 2, t + 2, c + 2, i + 2, t + 3, d - 2)
        for j in range(c + 4, d - 3, 10):
            box(LAMP, i - 2, t + 1, j, i - 2, t + 1, j + 3)
            box(ALLOY, i - 1, t + 3, j, i + 1, t + 3, j)
    for j in range(c + 4, d - 2, 8):
        for i in (a + 1, b - 1):
            box(LAMP, i, y - 1, j - 1, i, y - 1, j + 1)
        for i in (a - 1, b + 1):
            box(LINING, i, y, j, i, t, j)
            box(COBALT, i, y + 2, j, i, y + 3, j)
            box(LAMP, i, t - 4, j, i, t - 2, j)
        for s in (c + 1, d - 1):
            put(STEEL, x, t + 3, s)
    for j in (c + 1, d - 1):
        box(STEEL, a, t + 3, j, b, t + 3, j)
    # Flush ring of uninterrupted attachment points to build floors or partitions.
    for level in range(y + 5, t - 1, 6):
        border(ALLOY, a - 1, level, c - 1, b + 1, level, d + 1)
        border(STEEL, a - 1, level + 1, c - 1, b + 1, level + 1, d + 1)
    for face, k in doors:
        axis, u, _ = {
            "n": ("z", c - 1, S),
            "s": ("z", d + 1, N),
            "e": ("x", b + 1, W),
            "w": ("x", a - 1, E),
        }[face]
        portal(axis, u, y, k, 2, tint)
    for face, k in ports:
        axis, u, f = {
            "n": ("z", c - 1, S),
            "s": ("z", d + 1, N),
            "e": ("x", b + 1, W),
            "w": ("x", a - 1, E),
        }[face]
        service_wall(axis, u, y, k, f)
    for i in (a + 1, b - 1):
        for j in (c + 1, d - 1):
            put(tint, i, y - 1, j)


def base():
    bare_bay(
        "base",
        "nws",
        [("e", i) for i in (-229, -259, -285)],
        [("s", -63), ("s", -40), ("s", -14), ("n", -51), ("n", -30), ("w", -275), ("w", -244)],
    )
    bare_bay("depot", "s", [("w", -229), ("w", -259), ("n", 19)], [("s", 15), ("s", 26)], BLUE)
    bare_bay("mill", "se", [("n", 49), ("e", -242)], [("s", 43), ("s", 54), ("s", 65)], GOLD)
    bare_bay("hangar", "n", [("s", 19), ("s", 49), ("w", -285)], [("n", 15), ("n", 32), ("n", 49), ("n", 65)], GOLD)
    # A single, removable, entirely passive wall; run both trunk lines along the opposite wall.
    box(ALLOY, 32, 146, -269, 32, 163, -219)
    for j in range(-266, -219, 7):
        box(COBALT, 32, 146, j, 32, 163, j)
        put(GOLD, 32, 148, j)
    for j in (-259, -229):
        portal("x", 32, 146, j, 2, GOLD)
    for j in (-259, -229, -285):
        link("x", -6, 6, 146, j, 2, CYAN)
        box(AIR_IN, -3, 146, j - 3, 3, 151, j + 3)
        box(FLOOR, -3, 145, j - 3, 3, 145, j + 3)
        for i in (-4, 4):
            portal("x", i, 146, j, 2, CYAN)
    for i in (19, 49):
        portal("z", -270, 146, i, 2, GOLD)
    for i in (10, 27, 38, 60):
        service_wall("z", -270, 146, i, S)
    for i in (-63, -40, -14, 15, 26, 43, 54, 65):
        box(BUS, i - 3, 144, -218, i - 3, 146, -218)
        box(LOGISTICS, i, 144, -218, i, 146, -218)
        put(PIPE, i + 3, 145, -219)
    for x in (-62, -18):
        box(STEEL, x - 2, 137, -305, x + 2, 170, -301)
        box(AIR_IN, x - 1, 138, -304, x + 1, 169, -302)
        for h in (137, 145, 157, 168):
            box(HYDRAULIC, x - 1, h, -304, x, h, -303)
        box(GLAZE, x - 2, 141, -303, x - 2, 166, -303)
        portal("z", -300, 146, x, 1)
        box(AIR_IN, x - 1, 146, -302, x + 1, 149, -301)
        box(ALLOY, x - 1, 145, -302, x + 1, 145, -301)
        put(LAMP, x, 150, -301)
    # Closed, removable east hangar gate; the horizontal approach volume is kept clear.
    box(STEEL, 74, 146, -296, 74, 161, -274)
    for z in range(-295, -274):
        box(LINING if z % 5 else STEEL, 74, 146, z, 74, 159, z)
        box(AQUA, 74, 151, z, 74, 153, z)
        put(LAMP if z % 3 == 0 else GOLD, 74, 160, z)
    box(GOLD, 74, 146, -285, 74, 159, -285)
    for z in (-295, -275):
        box(COPPER, 74, 146, z, 74, 159, z)
        box(TRIM, 75, 146, z, 75, 161, z)
        put(LAMP, 75, 148, z)
        put(LAMP, 75, 158, z)
    box(STEEL, 75, 161, -295, 75, 162, -275)
    for x in (10, 69):
        put(PIPE, x, 145, -297)
        put(BUS, x + 1, 145, -297)
    for x in (12, 26):
        box(DARK, x, 145, -265, x, 145, -221)
        for z in range(-265, -220, 4):
            put(MESH, x, 145, z)


def inbound():
    # Walk in from the east. The loaded drawer bank faces the cargo desk, the return
    # line sits behind the wall, and its controller is reachable from the front.
    box(GRAPHITE, -46, 146, -183, -26, 152, -181)
    box(ALLOY, -46, 146, -181, -26, 146, -181)
    for x in range(-44, -27):
        for y in (147, 148):
            if x == -36 and y == 147:
                put(block("sd:controller", WALL[S]), x, y, -181)
            elif x == -37 and y == 147:
                # Separate west inlet for the long haul. South stays accessible,
                # below is local intake and the back face is the ME storage bus.
                fit(LOGISTICS, x, y, -181, "pipe", WALL[E], 3)
            else:
                fit(block("sd:compdrawers"), x, y, -181, "drawer", WALL[S])
        network(x, 149, -181)
    for x in (-45, -27):
        put(block("ne:power_panel", S), x, 147, -181)
        network(x, 148, -181, S, "energy_acceptor")
        bus(x, 149, -181, S, "terminal" if x == -45 else "craft")
    bus(-36, 147, -182, S, "storage")
    network(-36, 148, -182)
    network(-36, 149, -182)
    for x, item in zip(range(-42, -29, 2),
                       ("iron_ingot", "gold_ingot", "diamond", "redstone", "quartz", "coal", "glowstone_dust")):
        bus(x, 149, -181, S, "convert" if x == -36 else "monitor", "minecraft:" + item, 0)
    box(LAMP, -44, 150, -181, -28, 150, -181)
    # Inputs go to the controller below the centre drawer. No stock is fabricated.
    box(LOGISTICS, -36, 144, -181, -36, 146, -181)
    fit(LOGISTICS, -36, 146, -181, "pipe", 1, 3)
    box(LOGISTICS, -36, 144, -181, -36, 144, -164)
    box(LOGISTICS, -44, 144, -164, -28, 144, -164)
    box(ALLOY, -45, 146, -164, -27, 147, -163)
    for x in (-44, -41, -31, -28):
        # Only the GC cargo unloader exposes its 14 item slots from below.
        # A parachest is suitable for personal storage but has no sided inventory.
        put(block("gc:cargo", 4 + N), x, 147, -164)
        box(LOGISTICS, x, 145, -164, x, 146, -164)
        fit(LOGISTICS, x, 146, -164, "pipe", 1, 1)
    box(GRAPHITE, -39, 147, -163, -33, 151, -163)
    display(-36, 148, -163, N, "CARGO", 7, 4)
    sign(-36, 147, -164, N, "收货分拣厅")
    for x in (-44, -28):
        sign(x, 148, -163, N, "入库口")


def computers():
    # Each 2×2×3 bank is a separate crafting CPU. A continuous return bus links all six.
    for z in (-179, -171):
        face = S if z == -179 else N
        dz = 1 if face == S else -1
        for x in range(28, 45):
            network(x, 150, z - dz)
            put(GRAPHITE, x, 151, z - dz)
            put(LINING, x, 151, z)
            strip(x, 150, z, 0, 0xC5ECFF)
        for x in (29, 35, 41):
            box(STEEL, x - 1, 146, z - dz, x + 2, 146, z)
            box(block("ae:crafting_unit"), x, 147, z, x + 1, 149, z - dz)
            for y in (147, 149):
                put(block("ae:crafting_accelerator"), x, y, z)
                put(block("ae:crafting_storage_4k"), x + 1, y, z)
            network(x, 148, z, face, "crafting_monitor")
            put(block("ae:crafting_storage_16k"), x + 1, 148, z)
            put(block("ae:crafting_accelerator"), x, 149, z - dz)
            put(block("ae:crafting_storage_1k"), x + 1, 149, z - dz)
            box(GLAZE, x - 1, 147, z - dz, x - 1, 149, z - dz)
        for x, part in ((32, "craft"), (38, "patterns"), (44, "orders")):
            put(ALLOY, x, 146, z - dz)
            put(block("ne:power_panel", face), x, 147, z - dz)
            network(x, 148, z - dz, face, "energy_acceptor")
            bus(x, 149, z - dz, face, part)
        # Store new products in ME cells first. A fresh drawer would reserve one
        # item from every batch. Direct pipe intake still goes to the drawer bank.
        network(28, 149, z - dz, face, "drive", 5, 10)
        network(28, 148, z - dz, face, "interface", "rail" if z == -179 else "spare")
        put(block("ae:molecular_assembler"), 28, 147, z - dz)
        sign(33, 148, z - dz, face, "合成终端")
        put(block("ne:power_panel", E), 46, 147, z - dz)
    box(GRAPHITE, 47, 146, -179, 47, 152, -171)
    display(47, 148, -175, W, "CPU", 7, 4)
    for z in (-180, -170):
        for x in range(45, 49):
            network(x, 150, z)
    for z in range(-179, -170):
        network(48, 150, z)
    for z in (-177, -173):
        box(ALLOY, 28, 145, z, 44, 145, z)
        for x in (29, 35, 41):
            put(LAMP, x, 145, z)
            light(x + 1, 149, z)


def production():
    # Input from above, return from below. The service cables sit behind the two counters.
    rows = [
        (-183, S, [
            ("gs:adv_circuit_fabricator", "chips"), ("gs:adv_circuit_fabricator", "chips"),
            ("gs:assembly_machine", "alloy"), ("gs:assembly_machine", "alloy"),
            ("gc:machine4", "plates"), ("gc:machine4", "plates"),
            ("gc:machine4", "steel"), ("gc:machine4", "steel"),
            ("gs:universal_recycler", "recycle"), ("gs:universal_recycler", "recycle")]),
        (-165, N, [("gc:machine_tiered", "smelt")] * 4 + [("ne:wool_machine", "wool")]),
    ]
    for z, face, units in rows:
        back = z - 1 if face == S else z + 1
        trunk = -180 if face == S else -170
        cable((27, 146, back), (45, 146, back), (45, 148, back), (27, 148, back),
              (27, 150, back), (27, 150, trunk), (28, 150, trunk))
        for i, (unit, job) in enumerate(units):
            x = 27 + 2 * i
            put(block(unit, face + (12 if job == "smelt" else 0)), x, 147, z)
            put(BUS, x, 147, back)
            fit(block("ae:cable_bus"), x, 146, z, "me", 1, 240)
            fit(block("ae:interface"), x, 148, z, "me", 0, job)
            put(LAMP, x, 149, z)
            for h in range(146, 149):
                put(STEEL if h == 146 else LINING, x - 1, h, z)
            if job == "wool":
                put(block("ne:power_panel", W), x, 147, back)
        for x in (27, 45):
            network(x, 147, back)
        put(block("ae:dense_energy_cell"), 28, 147, back)
    put(block("gs:gravitation_module"), 39, 147, -165)
    for x in (37, 40, 43):
        put(ALLOY, x, 146, -165)
        put(block("gc:compact_workbench", N), x, 147, -165)
    # Side-feed the oil intake without touching the paper interface or output bus.
    network(36, 146, -165)
    network(36, 147, -165, W, "cable_bus", 261)
    bus(36, 148, -165, N, "fluid")
    # Isolated input. The only storage on this small network is the filtered plane.
    # The public plane faces the same glass cell from the back, never the aisle.
    box(STEEL, 36, 147, -166, 40, 147, -166)
    put(block("mc:light_blue_shulker_box", 1), 36, 148, -166)
    network(37, 148, -166, W, "cable_bus", 240)
    network(37, 149, -166, N, "energy_acceptor")
    put(block("ne:power_panel", N), 37, 150, -166)
    network(38, 148, -166, E, "cable_bus", 320, "minecraft:coal_ore", 0)
    network(39, 148, -165, N, "cable_bus", 300)
    put(AIR_IN, 39, 148, -166)
    put(GLAZE, 39, 148, -167)
    put(GLAZE, 40, 148, -166)
    put(LAMP, 39, 149, -166)
    put(AIR_IN, 36, 149, -166)
    sign(36, 150, -166, N, "原矿破碎")
    # Six more assembly chambers share the existing workshop network.
    for x in (37, 40, 43):
        network(x, 147, -164, N, "interface", "craft")
        put(block("ae:molecular_assembler"), x - 1, 147, -164)
        put(block("ae:molecular_assembler"), x + 1, 147, -164)


def receiving():
    shell("sort", "ns")
    shell("shop", "ns")
    shell("museum", "nw", True)
    shell("sleep", "ew")
    for s in SIDES:
        # Bypass the recovery room instead of routing every arrival through the infirmary.
        link("z", -159, -199, 146, 18 * s, 2)
        link("x", 4 * s, 18 * s, 146, -159, 2)
        link("x", 4 * s, 18 * s, 146, -199, 2)
        link("x", 13 * s, 23 * s, 146, -184, 2)
        for k in (-159, -184, -199):
            box(AIR_IN, 16 * s, 146, k - 2, 20 * s, 150, k + 2)
            box(FLOOR, 16 * s, 145, k - 2, 20 * s, 145, k + 2)
            put(LAMP, 18 * s, 145, k)
        portal("x", 23 * s, 146, -176, 2, COBALT)
        link("x", 21 * s, 23 * s, 146, -176, 2)
        for k in (-159, -199):
            box(AIR_IN, 0, 146, k - 2, 4 * s, 150, k + 2)
            box(FLOOR, 0, 145, k - 2, 4 * s, 145, k + 2)
    link("x", -56, -49, 146, -169, 2, CYAN)
    for z in (-193, -175):
        portal("z", z, 146, 0, 2, GREEN)
    # Three GC chambers, personal lockers and a screened treatment platform.
    for x in (-9, -5, 5):
        box(FLOOR, x - 1, 145, -191, x + 1, 145, -188)
        box(PORCELAIN, x - 1, 146, -192, x + 1, 152, -191)
        box(FLOOR, x, 146, -191, x, 150, -191)
        for s in SIDES:
            box(LINING, x + s, 146, -190, x + s, 151, -190)
            put(stair(N, True), x + s, 150, -189)
            strip(x + s, 148, -190, WALL[S], 0x92F5EB, True)
        box(ALLOY, x - 1, 151, -190, x + 1, 152, -188)
        put(block("gp:mars_machine", 4), x, 146, -190)
        strip(x, 150, -190, 0, 0xD9FEFF)
        light(x, 148, -188)
        locker(x, 146, -177, N)
    box(ALLOY, 7, 146, -191, 11, 146, -189)
    box(block("mc:carpet", 3), 7, 147, -191, 10, 147, -189)
    box(block("mc:carpet"), 11, 147, -191, 11, 147, -189)
    box(ICE, 7, 147, -192, 7, 150, -189)
    put(block("gc:emergency_box"), 11, 147, -187)
    put(block("ne:environment_monitor", W), 11, 147, -186)
    inbound()
    computers()
    production()
    # Sample collection: a distinct delivery point and twelve usable one-item cases.
    for s in SIDES:
        x = -69 + s * 9
        for z in range(-174, -148, 5):
            box(COBALT, x - 1, 146, z - 1, x + 1, 146, z + 1)
            put(block("ne:sample_case", W if s > 0 else E), x, 147, z)
            box(ALLOY, x + s, 147, z, x + s, 149, z)
            box(PORCELAIN, x + s, 149, z, x + s, 150, z)
            put(SHELF, x, 150, z)
            light(x, 149, z)
    for z, item, meta in (
        (-174, "galacticraftcore:meteoric_iron_raw", 0),
        (-169, "galacticraftcore:basic_item", 2),
        (-164, "galacticraftcore:basic_item", 12),
    ):
        fit(block("ne:sample_case", E), -78, 147, z, "sample", item, meta)
    disk(STEEL, -69, 146, -162, 2)
    disk(ICE, -69, 146, -162, 2, 2)
    put(block("ne:planet_projector"), -69, 147, -162)
    box(GRAPHITE, -73, 146, -176, -65, 152, -176)
    display(-69, 148, -176, S, "ORBIT", 7, 4)
    locker(-58, 146, -157, W)
    box(GLAZE, -70, 149, -178, -65, 155, -178)


def freight_line():
    """Send directly to the drawer controller through the existing north box beam."""
    box(LOGISTICS, 0, 126, -8, 0, 126, -9)
    fit(LOGISTICS, 0, 126, -8, "pipe", 1, 1)
    box(LOGISTICS, 0, 126, -9, 0, 131, -9)
    # hull.underpass carries the line under the lowered service ring, including both elbows.
    box(LOGISTICS, 0, 131, -9, 0, 131, -23)
    box(LOGISTICS, 0, 131, -67, 0, 131, -167)
    for dy in (-1, 1):
        box(STEEL, -38, 131 + dy, -167, -3, 131 + dy, -167)
        box(STEEL, -37, 131 + dy, -168, -37, 131 + dy, -182)
        box(TIN, -37 + dy, 131, -182, -37 + dy, 140, -182)
    for x in range(-4, -37, -8):
        box(COPPER, x, 131, -168, x, 131, -166)
    box(LOGISTICS, 0, 131, -167, -37, 131, -167)
    box(LOGISTICS, -37, 131, -167, -37, 131, -182)
    box(LOGISTICS, -37, 131, -182, -37, 147, -182)


def build():
    receiving()
    base()
    freight_line()
    # The workshop and drawers stay local even when the central hub is unloaded.
    box(STEEL, -36, 141, -183, 28, 143, -181)
    cable((-36, 147, -182), (-36, 142, -182), (28, 142, -182), (28, 142, -180),
          (28, 145, -180), (27, 145, -180), (27, 150, -180), (28, 150, -180))

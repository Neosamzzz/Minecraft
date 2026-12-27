"""The three-player build. Coordinates are centre of clear footprint at foot height."""

from dataclasses import dataclass


@dataclass(frozen=True)
class Room:
    zone: int
    label: str
    x: int
    y: int
    z: int
    w: int
    d: int
    h: int
    annex: bool = False
    empty: bool = False

    @property
    def bounds(self):
        return (
            self.x - self.w // 2,
            self.y,
            self.z - self.d // 2,
            self.x + self.w // 2,
            self.y + self.h - 1,
            self.z + self.d // 2,
        )


ROOMS = {
    "throat": Room(0, "电梯对接井", 0, 44, 0, 21, 21, 16, annex=True),
    "transfer": Room(0, "稳定环接驳厅", 0, 65, 0, 23, 17, 10),
    "atrium": Room(0, "到达大厅", 0, 145, 0, 41, 31, 17),
    "lookout1": Room(0, "下沉观景台", -29, 143, -1, 11, 23, 10, annex=True),
    "lookout2": Room(0, "下沉观景台", 29, 143, -1, 11, 23, 10, annex=True),
    "freight": Room(0, "货舱接收间", 0, 126, 0, 25, 21, 12),
    "interchange1": Room(0, "内环换乘厅", 0, 146, -210, 15, 15, 9),
    "interchange2": Room(0, "内环换乘厅", 0, 146, 210, 15, 15, 9),
    "lobby": Room(0, "外环门厅", 0, 154, -378, 15, 13, 9),
    "command": Room(1, "悬挑指挥廊", 0, 164, -12, 29, 11, 9),
    "chart": Room(1, "星图与通信厅", 0, 177, 0, 29, 25, 14),
    "relay": Room(1, "服务器与航标间", 0, 195, 0, 15, 19, 9),
    "power": Room(2, "光伏与储能机房", 187, 146, -33, 25, 31, 13),
    "coolant": Room(2, "备用电源与冷却间", 187, 126, -33, 23, 21, 11),
    "eva1": Room(3, "舱外活动准备室", 89, 146, -242, 15, 19, 8),
    "eva2": Room(3, "舱外活动准备室", -86, 146, 286, 15, 19, 8),
    "oxygen": Room(3, "制氧与充装间", -187, 146, 31, 23, 25, 12),
    "pressure": Room(3, "储氧与气密间", -187, 146, -30, 23, 21, 12),
    "water": Room(3, "水处理间", -187, 126, 31, 21, 19, 11),
    "dining": Room(4, "观景餐厅", -76, 154, -354, 27, 35, 10),
    "orbit": Room(4, "观星套房", -81, 154, -402, 19, 23, 9),
    "grove": Room(4, "绿植套房", -61, 154, -402, 19, 23, 9),
    "archive": Room(4, "收藏套房", -41, 154, -402, 19, 23, 9),
    "pilot1": Room(4, "领航员小舱", 36, 154, -396, 7, 9, 5),
    "pilot2": Room(4, "领航员小舱", 44, 154, -396, 7, 9, 5),
    "mechanic1": Room(4, "机修员小舱", 52, 154, -396, 7, 9, 5),
    "mechanic2": Room(4, "机修员小舱", 60, 154, -396, 7, 9, 5),
    "biologist1": Room(4, "采样员小舱", 68, 154, -396, 7, 9, 5),
    "biologist2": Room(4, "采样员小舱", 76, 154, -396, 7, 9, 5),
    "sleep": Room(4, "三人休眠室", 0, 146, -184, 25, 17, 8),
    "garden": Room(4, "水培花园", -38, 154, -354, 39, 27, 16),
    "horizon": Room(4, "观景长廊", 40, 154, -357, 43, 13, 9),
    "reserve": Room(4, "外环空舱", 0, 154, -406, 51, 31, 12, empty=True),
    "launch1": Room(5, "星舰火箭室", -38, 146, 319, 35, 41, 42),
    "launch2": Room(5, "星舰火箭室", 38, 146, 319, 35, 41, 42),
    "gantry": Room(5, "加注与检修间", 0, 123, 319, 95, 17, 12),
    "tower": Room(5, "港口调度室", 0, 167, 319, 19, 17, 10),
    "dock": Room(5, "飞行器与装卸库", -86, 146, 319, 37, 35, 16),
    "apron1": Room(5, "通勤停机坪", 57, 145, -21, 21, 19, 12, annex=True),
    "apron2": Room(5, "通勤停机坪", 109, 146, -242, 21, 19, 12, annex=True),
    "apron3": Room(5, "通勤停机坪", 86, 154, -354, 21, 19, 12, annex=True),
    "hangar": Room(5, "共建机库", 40, 146, -285, 67, 29, 18, empty=True),
    "museum": Room(6, "行星样本馆", -69, 146, -162, 25, 31, 12),
    "sort": Room(6, "收货与分拣厅", -36, 146, -174, 25, 23, 12),
    "shop": Room(6, "制造与维修间", 36, 146, -174, 25, 23, 12),
    "base": Room(6, "共建主舱", -39, 146, -259, 65, 81, 24, empty=True),
    "depot": Room(6, "共用仓库", 19, 146, -244, 25, 51, 18, empty=True),
    "mill": Room(6, "共建厂房", 53, 146, -244, 41, 51, 18, empty=True),
    "drive": Room(7, "主推进器大厅", 0, 57, 280, 41, 61, 35),
    "maint": Room(7, "主轴检修舱", -19, 93, 0, 11, 19, 11),
    "walk1": Room(7, "桁架检修平台", -38, 126, 273, 11, 15, 8, annex=True),
    "walk2": Room(7, "桁架检修平台", 38, 126, 273, 11, 15, 8, annex=True),
    "refinery": Room(7, "推进剂处理间", 0, 116, 243, 31, 29, 15),
    "attitude": Room(7, "姿态推进机房", 0, 95, 243, 25, 27, 14),
    "extension1": Room(7, "外接气闸", -77, 146, -250, 9, 9, 9, annex=True),
    "extension2": Room(7, "外接气闸", 390, 154, 17, 9, 9, 9, annex=True),
    "extension3": Room(7, "外接气闸", -390, 154, 17, 9, 9, 9, annex=True),
}

# Horizontal and vertical buffer free of station geometry beyond each bulkhead.
EXPANSIONS = (
    (-127, 146, -265, -83, 169, -235),
    (375, 154, 23, 405, 177, 67),
    (-405, 154, 23, -375, 177, 67),
)


def audit():
    interior = [r for r in ROOMS.values() if not r.annex]
    assert len(interior) == 46 and len(ROOMS) == 57
    assert sum(r.w * r.d for r in interior) == 36584
    assert sum(r.w * r.d for r in interior if r.empty) == 12155
    for i, a in enumerate(ROOMS.values()):
        for b in list(ROOMS.values())[:i]:
            if (
                abs(a.x - b.x) * 2 < a.w + b.w
                and abs(a.z - b.z) * 2 < a.d + b.d
                and a.y < b.y + b.h
                and b.y < a.y + a.h
            ):
                raise ValueError(f"Overlapping rooms: {a} / {b}")

package newearth.preview;

import java.util.Locale;

/** The visible limb is a fraction of a quarter turn below the local horizon. */
enum OrbitSurface {
    EARTH("地球", "海洋与云带", .095, true),
    MOON("月球", "无大气月海", .20, false, EARTH, 8),
    VENUS("金星", "浓密酸云", .102, true),
    MARS("火星", "峡谷与尘霾", .151, true),
    PHOBOS("火卫一", "沟纹碎岩", .27, false, MARS, 44),
    DEIMOS("火卫二", "细尘缓丘", .29, false, MARS, 22),
    MERCURY("水星", "灼热环形山", .172, false),
    CERES("谷神星", "盐白亮斑", .25, false),
    ASTEROIDS("小行星带", "漂流碎石", .06, false),
    JUPITER("木星", "云带与风暴", .127, true),
    IO("木卫一", "硫磺火山", .19, false, JUPITER, 30),
    EUROPA("木卫二", "冰壳裂纹", .195, false, JUPITER, 22),
    GANYMEDE("木卫三", "明暗槽沟", .175, false, JUPITER, 16),
    CALLISTO("木卫四", "古老坑群", .18, false, JUPITER, 11),
    SATURN("土星", "环面与环影", .171, true),
    TITAN("土卫六", "橙色浓雾", .165, true, SATURN, 12),
    ENCELADUS("土卫二", "蓝色冰隙", .24, false, SATURN, 26),
    RHEA("土卫五", "灰白冰岩", .22, false, SATURN, 18),
    IAPETUS("土卫八", "黑白两面", .225, false, SATURN, 7),
    URANUS("天王星", "青色静云", .135, true),
    MIRANDA("天卫五", "断层与峭壁", .26, false, URANUS, 30),
    TITANIA("天卫三", "长谷冰原", .22, false, URANUS, 13),
    OBERON("天卫四", "暗底坑原", .225, false, URANUS, 10),
    NEPTUNE("海王星", "深蓝风暴", .135, true),
    TRITON("海卫一", "粉色氮冰", .20, false, NEPTUNE, 14),
    PLUTO("冥王星", "氮冰平原", .205, true),
    KUIPERBELT("柯伊伯带", "远日冰岩", .06, false),
    HAUMEA("妊神星", "晶冰与红斑", .235, false),
    ERIS("阋神星", "甲烷白霜", .21, false),
    PROXIMA_B("比邻星b", "红光荒原", .13, true),
    BARNARDA_C("巴纳德C", "碧海紫林", .12, true),
    BARNARDA_C1("巴纳德C1", "冰原缟玛瑙", .20, false, BARNARDA_C, 20),
    TAUCETI_F("鲸鱼座τ-f", "珊瑚浅海", .118, true),
    KEPLER22B("开普勒22b", "糖果大地", .112, true),
    /** Named and described no further than the star map does. */
    TRARS9("特拉尔斯-9", "蓝色大气", .100, true);

    final String title, feature;
    final double limb;
    final boolean air;
    final String key;

    /** The planet a moon goes round, and how many degrees it spans in the moon's sky. Null for the rest. */
    final OrbitSurface parent;
    final double span;

    OrbitSurface(String title, String feature, double limb, boolean air) { this(title, feature, limb, air, null, 0); }

    // Spans keep the true order. Small ones are enlarged, or the sun would dwarf them.
    OrbitSurface(String title, String feature, double limb, boolean air, OrbitSurface parent, double span) {
        this.title = title;
        this.feature = feature;
        this.limb = limb;
        this.air = air;
        this.parent = parent;
        this.span = span;
        key = name().toLowerCase(Locale.ROOT);
    }

    /** Worlds with the same number go round the same star. */
    int star() {
        switch (this) {
            case PROXIMA_B: return 1;
            case BARNARDA_C: case BARNARDA_C1: return 2;
            case TAUCETI_F: return 3;
            case KEPLER22B: return 4;
            case TRARS9: return 5;
            default: return 0;
        }
    }

    /** Loose rocks around the station instead of one body underneath. */
    boolean belt() { return this == ASTEROIDS || this == KUIPERBELT; }

    /** Half the picture of this planet as seen from a moon, in planetary radii. Saturn needs room for its rings. */
    double margin() { return this == SATURN ? 2.4 : 1.06; }

    static OrbitSurface parse(String name) {
        for (OrbitSurface b : values()) if (b.key.equalsIgnoreCase(name) || b.title.equals(name)) return b;
        return null;
    }
}

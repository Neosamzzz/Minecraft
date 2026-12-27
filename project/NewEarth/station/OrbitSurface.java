package newearth.preview;

import java.util.Locale;

/** The visible limb is a fraction of a quarter turn below the local horizon. */
enum OrbitSurface {
    EARTH("地球", "海洋与云带", .095, true),
    MOON("月球", "无大气月海", .20, false),
    VENUS("金星", "浓密酸云", .102, true),
    MARS("火星", "峡谷与尘霾", .151, true),
    PHOBOS("火卫一", "沟纹碎岩", .27, false),
    DEIMOS("火卫二", "细尘缓丘", .29, false),
    MERCURY("水星", "灼热环形山", .172, false),
    CERES("谷神星", "盐白亮斑", .25, false),
    ASTEROIDS("小行星带", "漂流碎石", .06, false),
    JUPITER("木星", "云带与风暴", .127, true),
    IO("木卫一", "硫磺火山", .19, false),
    EUROPA("木卫二", "冰壳裂纹", .195, false),
    GANYMEDE("木卫三", "明暗槽沟", .175, false),
    CALLISTO("木卫四", "古老坑群", .18, false),
    SATURN("土星", "环面与环影", .171, true),
    TITAN("土卫六", "橙色浓雾", .165, true),
    ENCELADUS("土卫二", "蓝色冰隙", .24, false),
    RHEA("土卫五", "灰白冰岩", .22, false),
    IAPETUS("土卫八", "黑白两面", .225, false),
    URANUS("天王星", "青色静云", .135, true),
    MIRANDA("天卫五", "断层与峭壁", .26, false),
    TITANIA("天卫三", "长谷冰原", .22, false),
    OBERON("天卫四", "暗底坑原", .225, false),
    NEPTUNE("海王星", "深蓝风暴", .135, true),
    TRITON("海卫一", "粉色氮冰", .20, false),
    PLUTO("冥王星", "氮冰平原", .205, true),
    KUIPERBELT("柯伊伯带", "远日冰岩", .06, false),
    HAUMEA("妊神星", "晶冰与红斑", .235, false),
    ERIS("阋神星", "甲烷白霜", .21, false),
    PROXIMA_B("比邻星b", "红光荒原", .13, true),
    BARNARDA_C("巴纳德C", "碧海紫林", .12, true),
    BARNARDA_C1("巴纳德C1", "冰原缟玛瑙", .20, false),
    TAUCETI_F("鲸鱼座τ-f", "珊瑚浅海", .118, true),
    KEPLER22B("开普勒22b", "糖果大地", .112, true),
    /** Named and described no further than the star map does. */
    TRARS9("特拉尔斯-9", "蓝色大气", .100, true);

    final String title, feature;
    final double limb;
    final boolean air;
    final String key;

    OrbitSurface(String title, String feature, double limb, boolean air) {
        this.title = title;
        this.feature = feature;
        this.limb = limb;
        this.air = air;
        key = name().toLowerCase(Locale.ROOT);
    }

    /** Loose rocks around the station instead of one body underneath. */
    boolean belt() { return this == ASTEROIDS || this == KUIPERBELT; }

    static OrbitSurface parse(String name) {
        for (OrbitSurface b : values()) if (b.key.equalsIgnoreCase(name) || b.title.equals(name)) return b;
        return null;
    }
}

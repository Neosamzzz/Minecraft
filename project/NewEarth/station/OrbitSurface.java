package newearth.preview;

import java.util.Locale;

/** The visible limb is a fraction of a quarter turn below the local horizon. */
enum OrbitSurface {
    EARTH("地球", "海洋与云带", .095),
    MOON("月球", "无大气月海", .20),
    MARS("火星", "峡谷与尘霾", .151),
    JUPITER("木星", "云带与风暴", .127),
    SATURN("土星", "环面与环影", .171);

    final String title, feature;
    final double limb;
    final String key;

    OrbitSurface(String title, String feature, double limb) {
        this.title = title;
        this.feature = feature;
        this.limb = limb;
        key = name().toLowerCase(Locale.ROOT);
    }

    static OrbitSurface parse(String name) {
        for (OrbitSurface b : values()) if (b.key.equalsIgnoreCase(name) || b.title.equals(name)) return b;
        return null;
    }
}

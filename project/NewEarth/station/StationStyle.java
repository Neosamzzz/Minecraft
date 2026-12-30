package newearth.preview;

/**
 * One palette for the station displays and menus: the bone-white hull, dark graphite frame and orange
 * fittings of the station and its rover. Orange marks a live reading, a change in progress or something
 * that needs the crew. Anything settled stays bone or grey, so one glance finds what is moving.
 */
final class StationStyle {
    static final int INK = 0x111417, PLATE = 0x1b2025, RAISED = 0x272e34, LINE = 0x3a434b,
            DUST = 0x9aa4a9, BONE = 0xece6d8, ORANGE = 0xff8a3c, EMBER = 0x5a3118;
    static final int SOLID = 0xff000000;

    private static final String[] TIERS = {"火箭", "一阶", "二阶", "三阶", "四阶", "五阶", "六阶", "七阶", "八阶", "九阶", "十阶"};

    private StationStyle() { }

    static String tier(int tier) { return TIERS[tier > 0 && tier < TIERS.length ? tier : 0]; }

    /** Thousands separators keep litres and coordinates readable from across a room. */
    static String number(int n) { return String.format(java.util.Locale.ROOT, "%,d", n).replace('-', '−'); }

    static String base(LiftSite site) { return number(site.centre.getX()) + "  /  " + number(site.centre.getZ()); }
}

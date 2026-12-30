package newearth.preview;

import newearth.client.WarpCurve;

/**
 * One move of the station, from letting go of an elevator to locking onto the next. It has no
 * Minecraft state. Windows, clamps, engines, lamps and screens only read it, and nothing here may
 * open a berth: the server decides where the station is.
 */
final class Voyage {
    enum Stage { DOCKED, RELEASE, DEPART, JUMP, APPROACH, CAPTURE }
    enum Route { SHIFT, LEG, CROSSING }

    /** Letting go and locking on, in seconds. Both are part of the 8, 24 or 34 second total. */
    private static final double BERTH = 2.5;
    private static final double JUMP = WarpCurve.READY + WarpCurve.EXIT;

    /** The world in the windows, and the one the server is heading for. */
    OrbitSurface shown, target;
    /** The world this move started from. The windows forget it halfway. */
    OrbitSurface from;
    Stage stage = Stage.DOCKED;
    Route route = Route.LEG;
    /** The fraction of this stage that has passed. A recalled station runs it backwards. */
    double part;
    private boolean recalled;
    WarpCurve jump;
    double jumping, leaving;
    /** Main engine, attitude thrusters and blue corridor strips, 0 to 1. They need time to follow a changed plan. */
    double thrust, jets, alert;

    Voyage(OrbitSurface berth) { shown = target = from = berth; }

    /** Where a station is that left this many seconds ago, for a crew member who joins on the way. */
    static Voyage resume(OrbitSurface from, OrbitSurface to, boolean jumps, double elapsed) {
        Voyage v = new Voyage(from);
        if (from == to) v.shift();
        else v.follow(to, jumps);
        for (double t = 0; t < elapsed && v.stage != Stage.DOCKED; t += .05) v.advance(Math.min(.05, elapsed - t), true);
        return v;
    }

    /** Another elevator on the same world. The planet stays where it is. */
    boolean shift() {
        if (stage != Stage.DOCKED) return false;
        route = Route.SHIFT;
        begin(Stage.RELEASE, 0);
        return true;
    }

    /** Heads for the server's choice. Going back to the last berth simply reverses the departure. */
    void follow(OrbitSurface next, boolean jumps) {
        if (next == target) return;
        target = next;
        // Before the jump ends the destination is out of sight, so it can still change unnoticed.
        if (stage == Stage.JUMP) return;
        boolean moved = route == Route.SHIFT && (stage == Stage.DEPART || stage == Stage.APPROACH);
        recalled = false;
        if (next == shown) {
            recalled = stage == Stage.RELEASE || stage == Stage.DEPART;
            return;
        }
        route = jumps && shown.star() != next.star() ? Route.CROSSING : Route.LEG;
        if (moved) begin(Stage.RELEASE, 1);
        else if (stage == Stage.DOCKED) begin(Stage.RELEASE, 0);
        else if (stage == Stage.APPROACH) begin(Stage.DEPART, 1 - part);
        else if (stage == Stage.CAPTURE) begin(Stage.RELEASE, 1 - part);
    }

    private void begin(Stage next, double at) {
        stage = next;
        part = at;
        if (next == Stage.RELEASE || next == Stage.DEPART) from = shown;
        jump = next == Stage.JUMP ? new WarpCurve() : null;
        jumping = 0;
        leaving = -1;
    }

    private double length() {
        if (stage == Stage.RELEASE || stage == Stage.CAPTURE) return BERTH;
        if (route == Route.SHIFT) return 1.5;
        double leg = route == Route.CROSSING ? (24 - JUMP) / 2 - BERTH : 12 - BERTH;
        return leg + (stage == Stage.APPROACH && shown == OrbitSurface.TRARS9 ? 10 : 0);
    }

    /** @param ready whether the picture of the destination has been loaded */
    void advance(double seconds, boolean ready) {
        if (stage == Stage.DOCKED) return;
        move(seconds, ready);
        thrust = near(thrust, wantedThrust(), seconds * 2.5);
        jets = near(jets, wantedJets(), seconds * 4);
        alert = near(alert, wantedAlert(), seconds);
    }

    private static double near(double from, double to, double limit) {
        return from + Math.max(-limit, Math.min(limit, to - from));
    }

    private void move(double seconds, boolean ready) {
        if (stage == Stage.JUMP) {
            jumping += seconds;
            if (leaving >= 0) leaving += seconds;
            else if (jumping >= WarpCurve.READY && ready) {
                shown = target;
                leaving = 0;
            }
            jump.advance(jumping, leaving, seconds);
            if (!WarpCurve.finished(leaving)) return;
            if (shown == target) begin(Stage.APPROACH, 0);
            else {
                route = shown.star() == target.star() ? Route.LEG : Route.CROSSING;
                begin(Stage.DEPART, 1);
            }
            return;
        }
        part += (recalled ? -1 : 1) * seconds / length();
        if (part <= 0 && recalled) {
            recalled = stage == Stage.DEPART;
            begin(recalled ? Stage.RELEASE : Stage.DOCKED, recalled ? 1 : 0);
        } else if (part >= 1) {
            part = 1;
            switch (stage) {
                case RELEASE: begin(Stage.DEPART, 0); break;
                case DEPART:
                    if (route == Route.CROSSING) begin(Stage.JUMP, 0);
                    else if (ready) {
                        shown = target;
                        begin(Stage.APPROACH, 0);
                    }
                    break;
                case APPROACH: begin(Stage.CAPTURE, 0); break;
                default: begin(Stage.DOCKED, 0);
            }
        }
    }

    private static double ease(double from, double to, double t) { return OrbitalLift.ease((t - from) / (to - from)); }

    boolean moving() { return stage != Stage.DOCKED; }

    /** 0 locked to the shaft, 1 clear of it. Locking on is letting go in reverse. */
    private double clear() {
        return stage == Stage.DOCKED ? 0 : stage == Stage.RELEASE ? part : stage == Stage.CAPTURE ? 1 - part : 1;
    }

    /** 0 at the berth, 1 when the planet is a distant point. */
    double away() {
        if (route == Route.SHIFT || stage == Stage.DOCKED) return 0;
        return stage == Stage.JUMP ? 1 : stage == Stage.DEPART ? part : stage == Stage.APPROACH ? 1 - part : 0;
    }

    /** The door closes first, then the clamps open, then the shaft drops away. */
    double door() { return 1 - ease(0, .28, clear()); }
    double latch() { return 1 - ease(.28, .55, clear()); }

    /** Blocks between the station and the top of the shaft. */
    double gap() {
        double r = Math.max(0, clear() - .5) * 2, d = away();
        return 26 * r * r + 390 * d + 9000 * d * d * d + (route == Route.SHIFT ? 14 * Math.sin(Math.PI * slide()) : 0);
    }

    /** Sideways progress from one shaft to another on the same world. */
    double slide() {
        if (route != Route.SHIFT) return 0;
        return OrbitalLift.ease(stage == Stage.DEPART ? part / 2 : stage == Stage.APPROACH ? .5 + part / 2
                : stage == Stage.CAPTURE ? 1 : 0);
    }

    /** The main engine cuts out before the jump and again before the final adjustment. */
    private double wantedThrust() {
        if (route == Route.SHIFT) return 0;
        switch (stage) {
            case DEPART: return ease(.02, .14, part) * (1 - ease(.80, .94, part));
            case JUMP: return jump.power * (1 - ease(.4, 1, leaving / WarpCurve.EXIT));
            case APPROACH: return .8 * ease(.10, .22, part) * (1 - ease(.70, .84, part));
            default: return 0;
        }
    }

    private double wantedJets() {
        switch (stage) {
            case RELEASE: case CAPTURE: return ease(.44, .56, clear());
            case DEPART: return route == Route.SHIFT ? 1 - .45 * ease(0, .5, part) : 1 - ease(.04, .16, part);
            case APPROACH: return route == Route.SHIFT ? .55 + .45 * ease(.5, 1, part) : ease(.86, .98, part);
            default: return 0;
        }
    }

    /** Power in the feed lines of the drive hall. The rings light up one after another. */
    double charge() {
        if (stage == Stage.DOCKED) return 0;
        return (route == Route.SHIFT ? .3 : 1) * ease(.30, 1, clear());
    }

    /** Corridor strips turn blue only for a jump. */
    private double wantedAlert() {
        if (route != Route.CROSSING) return 0;
        if (stage == Stage.DEPART) return ease(.35, .9, part);
        return stage == Stage.JUMP ? leaving < 0 ? 1 : 1 - ease(0, WarpCurve.EXIT, leaving) : 0;
    }

    /** Half a second of quiet before the light is drawn out. */
    double hush() {
        return stage == Stage.JUMP ? ease(WarpCurve.CHARGE - .8, WarpCurve.CHARGE - .5, jumping)
                * (1 - ease(WarpCurve.CHARGE, WarpCurve.CHARGE + .2, jumping)) : 0;
    }

    String status() {
        switch (stage) {
            case RELEASE: return recalled ? "返回接驳" : "脱离井体";
            case DEPART: return recalled ? "返航" : route == Route.SHIFT ? "移泊" : "离开";
            case JUMP: return "跃迁";
            case APPROACH: return route == Route.SHIFT ? "移泊" : "靠近";
            case CAPTURE: return "对接";
            default: return "已停靠";
        }
    }
}

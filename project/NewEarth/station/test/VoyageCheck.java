package newearth.preview;

/** Timing contract of a voyage: fixed totals, no jumps in the picture, and a safe way back at any moment. */
public final class VoyageCheck {
    private static final double STEP = .05;
    private static int checks;

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        checks++;
    }

    private static double[] picture(Voyage v) {
        return new double[]{v.away(), v.door(), v.latch(), v.jets, v.thrust, v.charge(), v.alert, v.slide()};
    }

    /** Runs to the berth and returns the seconds taken. Nothing visible may skip between two frames. */
    private static double run(Voyage v, String name, double[] last) {
        double time = 0;
        while (v.moving()) {
            v.advance(STEP, true);
            time += STEP;
            double[] now = picture(v);
            // Once locked on, the new shaft is the one below the station and the sideways count starts again.
            for (int i = 0; i < now.length - (v.moving() ? 0 : 1); i++) {
                if (now[i] < 0 || now[i] > 1.0001 || Math.abs(now[i] - last[i]) >= .25) throw new AssertionError(
                        name + ": channel " + i + " from " + last[i] + " to " + now[i] + " at " + time);
            }
            if (time > 60) throw new AssertionError(name + " never arrives");
            last = now;
        }
        check(v.shown == v.target && v.door() == 1 && v.latch() == 1 && v.gap() == 0 && v.thrust == 0 && v.jets == 0 && v.alert == 0,
                name + " did not lock on");
        return time;
    }

    private static void total(OrbitSurface from, OrbitSurface to, double expected) {
        Voyage v = Voyage.resume(from, to, true, 0);
        double time = run(v, from + " to " + to, picture(v));
        check(Math.abs(time - expected) < .5, from + " to " + to + " took " + time);
    }

    public static void main(String[] args) {
        OrbitSurface earth = OrbitSurface.EARTH, mars = OrbitSurface.MARS;
        total(earth, earth, 8);
        total(earth, mars, 24);
        total(earth, OrbitSurface.PROXIMA_B, 24);
        total(OrbitSurface.BARNARDA_C, OrbitSurface.BARNARDA_C1, 24);
        total(earth, OrbitSurface.TRARS9, 34);
        for (OrbitSurface to : new OrbitSurface[]{mars, OrbitSurface.PROXIMA_B}) {
            for (double t = .5; t < 24; t += .5) {
                // A cancelled voyage returns to the last berth, whichever stage it had reached.
                Voyage v = Voyage.resume(earth, to, true, t);
                double[] last;
                last = picture(v);
                v.follow(earth, true);
                run(v, "recall at " + t, last);
                check(v.shown == earth, "Recall at " + t + " ended at " + v.shown);
                // A later choice wins over the first.
                v = Voyage.resume(earth, to, true, t);
                last = picture(v);
                v.follow(OrbitSurface.KEPLER22B, true);
                run(v, "redirect at " + t, last);
                check(v.shown == OrbitSurface.KEPLER22B, "Redirect at " + t + " ended at " + v.shown);
            }
        }
        // The picture waits at the farthest point while the destination is still loading.
        Voyage slow = new Voyage(earth);
        slow.follow(mars, true);
        for (int i = 0; i < 1200; i++) slow.advance(STEP, false);
        check(slow.shown == earth && slow.away() == 1, "Did not wait for the destination");
        run(slow, "late picture", picture(slow));
        System.out.println("Station voyage: " + checks + " checks passed (isolated; no world or server route)");
    }
}

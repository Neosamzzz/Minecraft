package newearth.client;

/** One viewer's time within a jump, in seconds. A crew runs its clocks towards the start the server gave them. */
public final class WarpClock {
    public double time, leaving = -1;
    private long last, start, flight;

    public WarpClock(long now) { last = now; }

    /** Follow the common start of this flight. Repeats and other flights change nothing. */
    public void join(long flight, long start) {
        if (this.flight != 0) return;
        this.flight = flight;
        this.start = start;
    }

    public boolean follows(long flight) { return this.flight == flight; }

    /** @return seconds of the jump that this frame shows */
    public double frame(long now) {
        // Loading the destination may stall a frame. Resume from the same moment instead of skipping ahead.
        double step = Math.max(0, Math.min(.1, (now - last) / 1e9));
        last = now;
        // A crew member who falls behind plays faster until level with the others, so nobody misses a part.
        if (flight != 0 && leaving < 0)
            step *= Math.max(.5, Math.min(3, 1 + 2 * ((now - start) / 1e9 - time - step)));
        time += step;
        if (leaving >= 0) leaving += step;
        return step;
    }

    /** Begin the exit. It also ends a cancelled jump, whatever moment it has reached. */
    public void leave() { if (leaving < 0) leaving = 0; }
}

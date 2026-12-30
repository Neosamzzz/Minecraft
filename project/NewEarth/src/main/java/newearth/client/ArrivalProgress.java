package newearth.client;

import net.minecraft.util.math.BlockPos;
import newearth.dimension.ArrivalNetwork;

/** What this client has seen of its arrival. The server repeats its messages, and a stage never opens twice. */
public final class ArrivalProgress {
    public String session;
    public int stage = -1;
    public BlockPos landing;
    public boolean regionSent;

    public void reset() {
        session = null;
        stage = -1;
        landing = null;
        regionSent = false;
    }

    /** @return whether the message opened a later stage */
    public boolean accept(ArrivalNetwork.State state) {
        if (!state.session.equals(session)) {
            reset();
            session = state.session;
        }
        if (state.landing != null && !state.landing.equals(landing)) {
            landing = state.landing;
            regionSent = false;
        }
        if (state.stage <= stage) return false;
        stage = state.stage;
        return true;
    }

    /** @return whether the poem of this session has just ended, by itself or because it was skipped */
    public boolean finishPoem(String id) {
        if (!id.equals(session) || stage != ArrivalNetwork.POEM) return false;
        stage = ArrivalNetwork.WAIT;
        return true;
    }
}

package newearth.preview;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.world.WorldServer;
import net.minecraft.world.storage.MapStorage;

/** What the quest book may ask about the shared station. It only reads the engineering ledger. */
public final class StationProgress {
    private StationProgress() { }

    /**
     * Called by the quest book by name.
     * @param goal lift, lifts, built, aboard, flight, away, or zone0 to zone7 in the order of the station manifest
     * @return percent
     */
    public static int read(EntityPlayerMP player, String goal) {
        WorldServer surface = player.getServer().getWorld(0);
        MapStorage storage = surface.getPerWorldStorage();
        StationProject project = (StationProject) storage.getOrLoadData(StationProject.class, "newearth_station_project");
        if (project == null || project.sites.isEmpty()) return 0;
        if (goal.startsWith("zone")) return zone(project.bill, Integer.parseInt(goal.substring(4)));
        switch (goal) {
            case "lift": return 100;
            case "lifts": return project.sites.size() > 1 ? 100 : 50;
        }
        // The first car is connected only after every chunk of the station is safely stored.
        if (!project.bill.complete() || storage.getOrLoadData(OrbitalLift.class, "newearth_preview_lift") == null) return 0;
        boolean aboard = !player.isSpectator() && StationAir.station(player.world);
        switch (goal) {
            case "built": return 100;
            case "aboard": return aboard ? 100 : 0;
            // A craft carried up in the lift and parked in the hangar has not flown here.
            case "flight": return aboard && player.getRidingEntity() instanceof newearth.scout.Rover
                    && ((newearth.scout.Rover) player.getRidingEntity()).airborne() ? 100 : 0;
            case "away": return project.sites.get(0).dimension != 0 ? 100 : 0;
            default: throw new IllegalArgumentException(goal);
        }
    }

    /** Never says a hundred before the last piece has arrived. */
    static int zone(StationBill bill, int zone) {
        return (int) (100L * bill.delivered(zone) / StationBill.TOTAL[zone]);
    }
}

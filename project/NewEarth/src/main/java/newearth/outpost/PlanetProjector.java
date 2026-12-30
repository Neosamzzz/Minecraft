package newearth.outpost;

import java.util.Arrays;
import micdoodle8.mods.galacticraft.api.galaxies.CelestialBody;
import micdoodle8.mods.galacticraft.api.galaxies.GalaxyRegistry;
import micdoodle8.mods.galacticraft.api.world.IGalacticraftWorldProvider;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.PlayerEvent;
import newearth.NewEarth;

/** Players contribute only destinations they have reached. The displayed planet belongs to the block. */
@Mod.EventBusSubscriber(modid = NewEarth.MOD_ID)
public final class PlanetProjector extends ConsoleTile {
    private static final String VISITED = "NewEarthVisitedBodies";
    int dimension;
    boolean enabled = true;

    /** False after the crew switched it off. */
    public boolean lit() { return enabled; }

    static String key(int id) {
        if (id == 0) return "overworld";
        CelestialBody body = GalaxyRegistry.getCelestialBodyFromDimensionID(id);
        return body == null ? "" : body.getName();
    }
    static String name(int id) {
        if (id == 0) return "地球";
        CelestialBody body = GalaxyRegistry.getCelestialBodyFromDimensionID(id);
        return body == null ? "维度 " + id : body.getLocalizedName();
    }

    static int[] visited(EntityPlayer player) {
        NBTTagCompound root = player.getEntityData();
        if (!root.hasKey(EntityPlayer.PERSISTED_NBT_TAG, 10)) root.setTag(EntityPlayer.PERSISTED_NBT_TAG, new NBTTagCompound());
        NBTTagCompound kept = root.getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG);
        int[] ids = kept.getIntArray(VISITED);
        if (ids.length == 0) ids = new int[] {0};
        int id = player.dimension;
        if (id != 0 && player.world.provider instanceof IGalacticraftWorldProvider && !key(id).isEmpty() && ids.length < 256) {
            for (int old : ids) if (old == id) return ids;
            ids = Arrays.copyOf(ids, ids.length + 1);
            ids[ids.length - 1] = id;
        }
        kept.setIntArray(VISITED, ids);
        return ids;
    }
    @SubscribeEvent public static void enter(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!event.player.world.isRemote) visited(event.player);
    }
    @SubscribeEvent public static void join(PlayerEvent.PlayerLoggedInEvent event) {
        if (!event.player.world.isRemote) visited(event.player);
    }
    @Override void panel(OutpostMenu menu, NBTTagCompound data) {
        data.setIntArray("Visited", visited(menu.player));
        writeVisual(data);
    }
    @Override void press(OutpostMenu menu, int action) {
        if (action == 0) enabled = !enabled;
        else if (action == 1 || action == 2) {
            int[] ids = visited(menu.player);
            int i = 0;
            while (i < ids.length && ids[i] != dimension) i++;
            if (i == ids.length) dimension = 0;
            else dimension = ids[(i + (action == 1 ? -1 : 1) + ids.length) % ids.length];
            enabled = true;
        } else return;
        visualChanged();
    }
    @Override public AxisAlignedBB getRenderBoundingBox() { return new AxisAlignedBB(pos).grow(1.5, 2.5, 1.5); }
    @Override void writeVisual(NBTTagCompound tag) {
        tag.setInteger("Planet", dimension);
        tag.setBoolean("Dark", !enabled);
    }
    @Override void readVisual(NBTTagCompound tag) { dimension = tag.getInteger("Planet"); enabled = !tag.getBoolean("Dark"); }
    @Override public NBTTagCompound writeToNBT(NBTTagCompound tag) { writeVisual(tag); return super.writeToNBT(tag); }
    @Override public void readFromNBT(NBTTagCompound tag) { super.readFromNBT(tag); readVisual(tag); }
}

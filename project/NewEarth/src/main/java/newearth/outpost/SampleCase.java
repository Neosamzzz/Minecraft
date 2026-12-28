package newearth.outpost;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.InventoryHelper;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumHand;

/** A display is manually filled; it is deliberately not a pipe endpoint. */
public final class SampleCase extends ConsoleTile {
    ItemStack sample = ItemStack.EMPTY;
    private String discovery = "";
    private int source;

    @Override void use(EntityPlayer player) {
        ItemStack held = player.getHeldItemMainhand();
        if (sample.isEmpty()) {
            if (held.isEmpty()) return;
            sample = held.splitStack(1);
            discovery = player.getName();
            int[] visited = PlanetProjector.visited(player);
            source = 0;
            for (int id : visited) if (id == player.dimension) source = id;
            player.inventory.markDirty();
            tell(player, sample.getDisplayName() + " · " + PlanetProjector.name(source));
        } else if (held.isEmpty() && player.isSneaking()) {
            int[] visited = PlanetProjector.visited(player);
            int i = 0;
            while (i < visited.length && visited[i] != source) i++;
            source = visited[i == visited.length ? 0 : (i + 1) % visited.length];
            markDirty();
            tell(player, "来源 · " + PlanetProjector.name(source));
            return;
        } else if (held.isEmpty()) {
            player.setHeldItem(EnumHand.MAIN_HAND, sample);
            sample = ItemStack.EMPTY;
            discovery = "";
        } else {
            tell(player, sample.getDisplayName() + " · " + PlanetProjector.name(source) + " · "
                    + ("地球 · 馆藏示例".equals(discovery) ? "馆藏" : discovery));
            return;
        }
        visualChanged();
    }

    @Override void removed() {
        if (!sample.isEmpty()) InventoryHelper.spawnItemStack(world, pos.getX(), pos.getY(), pos.getZ(), sample);
        sample = ItemStack.EMPTY;
    }
    @Override void writeVisual(NBTTagCompound tag) {
        if (!sample.isEmpty()) tag.setTag("Sample", sample.writeToNBT(new NBTTagCompound()));
    }
    @Override void readVisual(NBTTagCompound tag) { sample = new ItemStack(tag.getCompoundTag("Sample")); }
    @Override public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        writeVisual(tag);
        tag.setString("DisplayBy", discovery);
        tag.setInteger("Source", source);
        return super.writeToNBT(tag);
    }
    @Override public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        readVisual(tag);
        discovery = tag.getString("DisplayBy");
        source = tag.getInteger("Source");
    }
}

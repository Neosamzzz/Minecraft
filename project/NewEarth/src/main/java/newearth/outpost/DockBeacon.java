package newearth.outpost;

import java.util.*;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.*;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.*;
import net.minecraft.util.ChatAllowedCharacters;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.storage.WorldSavedData;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import newearth.NewEarth;
import newearth.scout.ScoutPad;

/** Named destinations remain discoverable at range. Only query occupancy on already loaded pads. */
@Mod.EventBusSubscriber(modid = NewEarth.MOD_ID)
public final class DockBeacon extends ConsoleTile {
    static final int PAGE_SIZE = 4;
    private static final String TARGET = "NewEarthBeaconTarget", DIM = "NewEarthBeaconDimension";
    private String name = "";
    private UUID owner;

    public static final class Directory extends WorldSavedData {
        static final String KEY = "newearth_docks";
        final Map<BlockPos,String> entries = new LinkedHashMap<>();
        public Directory(String key) { super(key); }
        static Directory get(World world) {
            Directory index = (Directory)world.getPerWorldStorage().getOrLoadData(Directory.class, KEY);
            if (index == null) {
                index = new Directory(KEY);
                world.getPerWorldStorage().setData(KEY, index);
            }
            return index;
        }
        @Override public void readFromNBT(NBTTagCompound tag) {
            entries.clear();
            NBTTagList list = tag.getTagList("Beacons", 10);
            for (int i = 0; i < list.tagCount(); i++) {
                NBTTagCompound entry = list.getCompoundTagAt(i);
                entries.put(BlockPos.fromLong(entry.getLong("Pos")), entry.getString("Name"));
            }
        }
        @Override public NBTTagCompound writeToNBT(NBTTagCompound tag) {
            NBTTagList list = new NBTTagList();
            entries.forEach((pos, label) -> {
                NBTTagCompound entry = new NBTTagCompound();
                entry.setLong("Pos", pos.toLong());
                entry.setString("Name", label);
                list.appendTag(entry);
            });
            tag.setTag("Beacons", list);
            return tag;
        }
    }

    private String label() { return name.isEmpty() ? "泊位 " + pos.getX() + " / " + pos.getZ() : name; }
    private void publish() {
        Directory index = Directory.get(world);
        String label = label();
        if (!label.equals(index.entries.put(pos, label))) index.markDirty();
    }
    @Override public void onLoad() { if (!world.isRemote) publish(); }
    @Override void placed(EntityLivingBase placer, ItemStack stack) {
        owner = placer.getUniqueID();
        if (stack.hasDisplayName()) name = clean(stack.getDisplayName());
        markDirty();
        publish();
    }
    @Override void removed() {
        Directory index = Directory.get(world);
        if (index.entries.remove(pos) != null) index.markDirty();
    }
    private static String clean(String input) {
        String filtered = ChatAllowedCharacters.filterAllowedCharacters(input).trim();
        return filtered.substring(0, Math.min(16, filtered.length()));
    }
    private boolean editable(EntityPlayer player) {
        return owner == null || player.getUniqueID().equals(owner) || player.canUseCommand(2, "setblock");
    }
    void rename(EntityPlayer player, String input) {
        if (!editable(player)) return;
        name = clean(input);
        markDirty();
        publish();
    }

    private static String status(World w, BlockPos pos) {
        if (!w.isAreaLoaded(pos, 5)) return "远程";
        ScoutPad.Port port = ScoutPad.beside(w, pos);
        return port == null ? "独立信标" : port.berthState();
    }

    private static void select(EntityPlayerMP player, BlockPos target) {
        NBTTagCompound saved = player.getEntityData();
        if (target == null) {
            saved.removeTag(TARGET);
            saved.removeTag(DIM);
            OutpostNetwork.route(player, BlockPos.ORIGIN, new NBTTagCompound());
            return;
        }
        saved.setLong(TARGET, target.toLong());
        saved.setInteger(DIM, player.dimension);
        update(player);
    }

    public static void cycle(EntityPlayerMP player) {
        NBTTagCompound saved = player.getEntityData();
        boolean next = !saved.hasKey(TARGET) || saved.getInteger(DIM) != player.dimension;
        Map<BlockPos,String> entries = Directory.get(player.world).entries;
        for (BlockPos target : entries.keySet()) {
            if (next) { select(player, target); return; }
            next = target.toLong() == saved.getLong(TARGET);
        }
        select(player, null);
        tell(player, entries.isEmpty() ? "本维度没有已登记的导航信标" : "已关闭泊位导航");
    }
    private static void update(EntityPlayerMP player) {
        NBTTagCompound saved = player.getEntityData();
        if (!saved.hasKey(TARGET)) return;
        BlockPos p = BlockPos.fromLong(saved.getLong(TARGET));
        World w = player.world;
        if (saved.getInteger(DIM) != player.dimension) { select(player, null); return; }
        Directory index = Directory.get(w);
        String label = index.entries.get(p);
        if (label == null || (w.isBlockLoaded(p) && !(w.getTileEntity(p) instanceof DockBeacon))) {
            if (index.entries.remove(p) != null) index.markDirty();
            select(player, null);
            return;
        }
        NBTTagCompound info = new NBTTagCompound();
        info.setInteger("Dimension", player.dimension);
        info.setString("Name", label);
        info.setString("Status", status(w, p));
        OutpostNetwork.route(player, p, info);
    }
    @SubscribeEvent public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.player instanceof EntityPlayerMP
                && event.player.ticksExisted % 20 == 0) update((EntityPlayerMP)event.player);
    }

    @Override void panel(OutpostMenu menu, NBTTagCompound data) {
        Map<BlockPos,String> entries = Directory.get(world).entries;
        data.setString("Name", label());
        data.setBoolean("Editable", editable(menu.player));
        int pages = Math.max(1, (entries.size()+PAGE_SIZE-1)/PAGE_SIZE);
        menu.page = Math.min(menu.page, pages-1);
        data.setInteger("Page", menu.page);
        data.setInteger("Pages", pages);
        int i = 0;
        for (Map.Entry<BlockPos,String> entry : entries.entrySet()) {
            int row = i++ - menu.page * PAGE_SIZE;
            if (row < 0) continue;
            if (row >= PAGE_SIZE) break;
            BlockPos destination = entry.getKey();
            data.setLong("Pos"+row, destination.toLong());
            data.setString("Label"+row, entry.getValue());
            data.setString("State"+row, status(world,destination));
        }
    }
    @Override void press(OutpostMenu menu, int action) {
        if (action >= 0 && action < PAGE_SIZE && menu.data.hasKey("Pos"+action)) {
            BlockPos destination = BlockPos.fromLong(menu.data.getLong("Pos"+action));
            if (Directory.get(world).entries.containsKey(destination)) select((EntityPlayerMP)menu.player,destination);
        } else if (action == 4) menu.page = Math.max(0, menu.page - 1);
        else if (action == 5) menu.page++;
        else if (action == 6) select((EntityPlayerMP)menu.player, null);
    }
    @Override public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        tag.setString("Name", name);
        if (owner != null) tag.setUniqueId("Owner", owner);
        return super.writeToNBT(tag);
    }
    @Override public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        name = clean(tag.getString("Name"));
        owner = tag.hasUniqueId("Owner") ? tag.getUniqueId("Owner") : null;
    }
}

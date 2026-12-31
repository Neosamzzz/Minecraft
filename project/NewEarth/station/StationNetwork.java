package newearth.preview;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.ForgeChunkManager;
import net.minecraftforge.fml.common.Loader;
import newearth.NewEarth;
import org.apache.logging.log4j.LogManager;

/** Original public racks share real AE grid nodes. No mirrored inventories or private network scanning. */
final class StationNetwork {
    static final BlockPos INTAKE = new BlockPos(8, 127, -8);
    private static final String MARK = "NewEarthPublicGrid";
    private static final BlockPos WORKSHOP = new BlockPos(32, 148, -180);
    private static final BlockPos[] BRANCHES = {
        new BlockPos(-4, 195, 5), new BlockPos(4, 195, 5),
        new BlockPos(-9, 128, -9), new BlockPos(9, 128, -9),
        new BlockPos(-85, 144, 306), new BlockPos(-85, 144, 316), new BlockPos(-85, 144, 326),
        new BlockPos(-51, 155, -363), new BlockPos(-43, 155, -363),
        new BlockPos(-34, 155, -363), new BlockPos(-26, 155, -363), new BlockPos(-65, 154, -361), new BlockPos(-65, 154, -347),
        new BlockPos(38, 154, -393), new BlockPos(42, 154, -393), new BlockPos(54, 154, -393),
        new BlockPos(58, 154, -393), new BlockPos(70, 154, -393), new BlockPos(74, 154, -393)
    };
    private static ForgeChunkManager.Ticket ticket;
    private static WorldServer active;
    private static int idle;
    private static boolean warned;

    static void mark(TileEntity te) {
        if (te != null && (te.getPos().equals(INTAKE) || te.getPos().equals(WORKSHOP)
                || java.util.Arrays.asList(BRANCHES).contains(te.getPos()))) {
            te.getTileData().setLong(MARK, te.getPos().toLong());
            te.markDirty();
        }
    }

    private static TileEntity original(WorldServer w, BlockPos pos) {
        if (!w.isBlockLoaded(pos)) return null;
        TileEntity te = w.getTileEntity(pos);
        return te != null && !te.isInvalid() && te.getTileData().getLong(MARK) == pos.toLong() ? te : null;
    }

    static void close() {
        if (ticket != null && net.minecraftforge.common.DimensionManager.getWorld(active.provider.getDimension()) == active)
            ForgeChunkManager.releaseTicket(ticket);
        active = null;
        ticket = null;
        idle = 0;
    }

    // Only the public endpoints stay awake while someone is aboard or an automatic delivery is pending.
    static void tick(WorldServer w, boolean delivery) {
        if (active != w) close();
        if (delivery || !w.playerEntities.isEmpty()) idle = 20;
        else if (idle <= 0 || --idle == 0) { close(); return; }
        active = w;
        if (ticket == null) {
            ticket = ForgeChunkManager.requestTicket(NewEarth.instance, w, ForgeChunkManager.Type.NORMAL);
            if (ticket != null) {
                List<ChunkPos> chunks = new ArrayList<>();
                for (int x = -3; x <= 3; x++) {
                    chunks.add(new ChunkPos(x, -12));
                    chunks.add(new ChunkPos(x, -11));
                }
                for (int x = -1; x <= 0; x++)
                    for (int z = -1; z <= 0; z++) chunks.add(new ChunkPos(x, z));
                for (int z = 19; z <= 20; z++) chunks.add(new ChunkPos(-6, z));
                // Garden and pantry run with the workshop. Cabin terminals wake only on approach.
                for (int x = -5; x <= -2; x++) chunks.add(new ChunkPos(x, -23));
                chunks.add(new ChunkPos(-5, -22));
                for (ChunkPos chunk : chunks) {
                    if (ticket.getChunkListDepth() > 0 && ticket.getChunkList().size() >= ticket.getChunkListDepth()) break;
                    ForgeChunkManager.forceChunk(ticket, chunk);
                    w.getChunkProvider().provideChunk(chunk.x, chunk.z);
                }
            }
        }
        if (!Loader.isModLoaded("appliedenergistics2")) return;
        try {
            Object hub = node(original(w, WORKSHOP));
            if (hub == null) return;
            for (BlockPos pos : BRANCHES) {
                Object branch = node(original(w, pos));
                if (branch != null && Api.grid.invoke(branch) != Api.grid.invoke(hub))
                    Api.link.invoke(Api.helper, hub, branch);
            }
        } catch (ReflectiveOperationException | LinkageError failure) {
            warn(failure);
        }
    }

    static TileEntity intake(WorldServer w) {
        TileEntity te = original(w, INTAKE);
        if (te == null || !Loader.isModLoaded("appliedenergistics2")) return null;
        try {
            Object port = node(te), hub = node(original(w, WORKSHOP));
            if (hub != null && port != null && (Boolean)Api.online.invoke(port)
                    && Api.grid.invoke(port) == Api.grid.invoke(hub)) return te;
        } catch (ReflectiveOperationException | LinkageError failure) {
            warn(failure);
        }
        return null;
    }

    // Read the cached monitor, never enumerate every cell or request a simulated craft.
    static void sample(WorldServer w, StationReadings data) {
        if (!net.minecraftforge.fml.common.Loader.isModLoaded("appliedenergistics2")) return;
        try {
            Object root = node(original(w, WORKSHOP));
            if (root == null || !(Boolean)Api.online.invoke(root)) return;
            Object grid = Api.grid.invoke(root);
            Object crafting = Monitor.cache.invoke(grid, Monitor.crafting);
            int busy = 0;
            for (Object cpu : (Iterable<?>)Monitor.cpus.invoke(crafting))
                if ((Boolean)Monitor.busy.invoke(cpu)) busy++;
            data.busy = busy;
            Object storage = Monitor.cache.invoke(grid, Monitor.storage);
            Object inventory = Monitor.inventory.invoke(storage, Monitor.items);
            Object list = Monitor.list.invoke(inventory);
            data.iron = Monitor.count(list, new net.minecraft.item.ItemStack(net.minecraft.init.Items.IRON_INGOT));
            data.plates = Monitor.count(list, new net.minecraft.item.ItemStack(
                    micdoodle8.mods.galacticraft.core.GCItems.basicItem, 1, 11));
        } catch (ReflectiveOperationException | LinkageError failure) {
            warn(failure);
        }
    }

    // Keep display-only API lookups independent of the transport link.
    private static final class Monitor {
        static final Class<?> crafting, storage;
        static final Method cache, cpus, busy, inventory, list, find, stack, amount;
        static final Object items;
        static {
            try {
                String base = "appeng.api.";
                Class<?> channel = Class.forName(base + "storage.IStorageChannel");
                Class<?> aeStack = Class.forName(base + "storage.data.IAEStack");
                Object api = Class.forName(base + "AEApi").getMethod("instance").invoke(null);
                Object helper = Class.forName(base + "IAppEngApi").getMethod("storage").invoke(api);
                items = Class.forName(base + "storage.IStorageHelper").getMethod("getStorageChannel", Class.class)
                        .invoke(helper, Class.forName(base + "storage.channels.IItemStorageChannel"));
                cache = Class.forName(base + "networking.IGrid").getMethod("getCache", Class.class);
                crafting = Class.forName(base + "networking.crafting.ICraftingGrid");
                storage = Class.forName(base + "networking.storage.IStorageGrid");
                cpus = crafting.getMethod("getCpus");
                busy = Class.forName(base + "networking.crafting.ICraftingCPU").getMethod("isBusy");
                inventory = storage.getMethod("getInventory", channel);
                list = Class.forName(base + "storage.IMEMonitor").getMethod("getStorageList");
                find = Class.forName(base + "storage.data.IItemList").getMethod("findPrecise", aeStack);
                stack = channel.getMethod("createStack", Object.class);
                amount = aeStack.getMethod("getStackSize");
            } catch (ReflectiveOperationException e) { throw new ExceptionInInitializerError(e); }
        }

        static long count(Object list, net.minecraft.item.ItemStack item) throws ReflectiveOperationException {
            Object entry = find.invoke(list, stack.invoke(items, item));
            return entry == null ? 0L : (Long)amount.invoke(entry);
        }
    }

    private static void warn(Throwable failure) {
        if (!warned) LogManager.getLogger("NewEarth").warn("Station ME link unavailable", failure);
        warned = true;
    }

    private static Object node(TileEntity te) throws ReflectiveOperationException {
        return te == null || !Api.host.isInstance(te) ? null : Api.action.invoke(te);
    }

    // AE2 is optional. Use the same internal connection as the native quantum bridge.
    private static final class Api {
        static final Class<?> host;
        static final Method action, grid, online, link;
        static final Object helper;
        static {
            try {
                host = Class.forName("appeng.api.networking.security.IActionHost");
                Class<?> node = Class.forName("appeng.api.networking.IGridNode");
                action = host.getMethod("getActionableNode");
                grid = node.getMethod("getGrid");
                online = node.getMethod("isActive");
                Object api = Class.forName("appeng.api.AEApi").getMethod("instance").invoke(null);
                helper = Class.forName("appeng.api.IAppEngApi").getMethod("grid").invoke(api);
                link = Class.forName("appeng.api.networking.IGridHelper").getMethod("createGridConnection", node, node);
            } catch (ReflectiveOperationException e) { throw new ExceptionInInitializerError(e); }
        }
    }
}

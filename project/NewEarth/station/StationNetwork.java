package newearth.preview;

import java.lang.reflect.Method;
import java.util.Collection;
import micdoodle8.mods.galacticraft.api.item.IItemElectricBase;
import micdoodle8.mods.galacticraft.core.items.ItemOxygenTank;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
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
    private static final BlockPos BATTERY = new BlockPos(180, 147, -35);
    private static final BlockPos BOTTLE = new BlockPos(-180, 147, 29);
    private static final String JOB = "NewEarthRecharge";
    private static final java.util.Map<TileEntity, ItemStack> running = new java.util.WeakHashMap<>();

    static void mark(TileEntity te) {
        if (te != null && (te.getPos().equals(BATTERY) || te.getPos().equals(BOTTLE) || te.getPos().equals(INTAKE) || te.getPos().equals(WORKSHOP)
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
        running.clear();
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
                chunks.add(new ChunkPos(11, -3));
                chunks.add(new ChunkPos(-12, 1));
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
            if ((Boolean)Api.online.invoke(hub)) {
                Object grid = Api.grid.invoke(hub);
                Object inventory = Monitor.inventory.invoke(Monitor.cache.invoke(grid, Monitor.storage), Monitor.items);
                Object source = Charge.source.newInstance(original(w, WORKSHOP));
                service(w, BATTERY, inventory, source);
                service(w, BOTTLE, inventory, source);
            }
        } catch (ReflectiveOperationException | LinkageError failure) {
            warn(failure);
        }
    }

    // Only slot zero charges. The second battery slot would discharge into the station.
    // The station owns a job only after an actual extraction, never a player's manual insertion.
    private static void service(WorldServer w, BlockPos pos, Object inventory, Object source)
            throws ReflectiveOperationException {
        TileEntity te = original(w, pos);
        if (!(te instanceof IInventory) || !StationServices.original(te)) return;
        boolean battery = pos.equals(BATTERY);
        IInventory machine = (IInventory)te;
        ItemStack current = machine.getStackInSlot(0);
        if (te.getTileData().hasKey(JOB) && (current.isEmpty() || current.getCount() != 1
                || current.hasDisplayName() || running.getOrDefault(te, current) != current
                || !te.getTileData().getString(JOB).equals(current.getItem().getRegistryName().toString()))) {
            running.remove(te);
            te.getTileData().removeTag(JOB);
            te.markDirty();
        }
        if (!current.isEmpty()) {
            if (!te.getTileData().hasKey(JOB)) return;
            running.put(te, current);
            if (needsService(current.copy(), battery)) return;
            Object offered = Monitor.stack.invoke(Monitor.items, current.copy());
            if (offered == null || Charge.insert.invoke(inventory, offered, Charge.commit, source) != null) return;
            machine.setInventorySlotContents(0, ItemStack.EMPTY);
            running.remove(te);
            te.getTileData().removeTag(JOB);
            te.markDirty();
            return;
        }
        BlockPos control = battery ? pos.east() : pos.west();
        if (w.getBlockState(control).getBlock() != Blocks.LEVER || w.isBlockPowered(pos)) return;
        Object list = Monitor.list.invoke(inventory);
        for (Item type : battery ? Charge.batteries : Charge.bottles) {
            Object key = Monitor.stack.invoke(Monitor.items, new ItemStack(type));
            if (key == null) continue;
            Collection<?> variants = (Collection<?>)Charge.fuzzy.invoke(list, key, Charge.anyDamage);
            for (Object variant : variants) {
                if ((Long)Monitor.amount.invoke(variant) <= 0) continue;
                ItemStack wanted = ((ItemStack)Charge.definition.invoke(variant)).copy();
                wanted.setCount(1);
                if (wanted.getItem() != type || wanted.hasDisplayName() || !machine.isItemValidForSlot(0, wanted)
                        || !needsService(wanted.copy(), battery)) continue;
                Object request = Monitor.stack.invoke(Monitor.items, wanted);
                Object result = Charge.extract.invoke(inventory, request, Charge.commit, source);
                if (result == null) continue;
                ItemStack actual = (ItemStack)Charge.materialize.invoke(result);
                machine.setInventorySlotContents(0, actual);
                running.put(te, actual);
                te.getTileData().setString(JOB, actual.getItem().getRegistryName().toString());
                te.markDirty();
                return;
            }
        }
    }

    private static boolean needsService(ItemStack stack, boolean battery) {
        if (!battery) return stack.getItemDamage() > 0;
        IItemElectricBase item = (IItemElectricBase)stack.getItem();
        return item.getElectricityStored(stack) < item.getMaxElectricityStored(stack);
    }

    private static final class Charge {
        static final List<Item> batteries = new ArrayList<>(), bottles = new ArrayList<>();
        static final Method fuzzy, definition, materialize, extract, insert;
        static final java.lang.reflect.Constructor<?> source;
        static final Object commit, anyDamage;
        static {
            for (Item item : Item.REGISTRY) {
                if (item instanceof ItemOxygenTank) bottles.add(item);
                if (item instanceof IItemElectricBase && item.getRegistryName() != null
                        && java.util.Arrays.asList("galacticraftcore", "galaxyspace", "extraplanets")
                                .contains(item.getRegistryName().getNamespace())) {
                    String path = item.getRegistryName().getPath();
                    if (path.equals("battery") || path.endsWith("_battery") && !path.contains("infinite"))
                        batteries.add(item);
                }
            }
            try {
                Class<?> mode = Class.forName("appeng.api.config.FuzzyMode");
                Class<?> action = Class.forName("appeng.api.config.Actionable");
                Class<?> stack = Class.forName("appeng.api.storage.data.IAEStack");
                Class<?> item = Class.forName("appeng.api.storage.data.IAEItemStack");
                Class<?> inv = Class.forName("appeng.api.storage.IMEInventory");
                Class<?> actor = Class.forName("appeng.api.networking.security.IActionSource");
                source = Class.forName("appeng.me.helpers.MachineSource").getConstructor(Api.host);
                anyDamage = mode.getField("IGNORE_ALL").get(null);
                commit = action.getField("MODULATE").get(null);
                fuzzy = Class.forName("appeng.api.storage.data.IItemList").getMethod("findFuzzy", stack, mode);
                definition = item.getMethod("getDefinition");
                materialize = item.getMethod("createItemStack");
                extract = inv.getMethod("extractItems", stack, action, actor);
                insert = inv.getMethod("injectItems", stack, action, actor);
            } catch (ReflectiveOperationException e) { throw new ExceptionInInitializerError(e); }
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

package newearth.storage;

import java.util.*;
import java.lang.reflect.Method;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.items.IItemHandler;

/** Optional Storage Drawers bridge. Traversal follows its six-neighbour network and controller bounds. */
public final class DrawerNetwork {
    private static final String PREFIX = "com.jaquadro.minecraft.storagedrawers.";
    /** What a tile class is to Storage Drawers. Pipes ask on every pass, so each class is examined once. */
    private static final class Endpoint {
        final boolean controller;
        final Method position, target;
        Endpoint(Class<?> type) {
            controller = is(type, "block.tile.TileEntityController");
            Method position = null, target = null;
            if (!controller && is(type, "block.tile.TileEntitySlave")) try {
                position = type.getMethod("getControllerPos");
                target = type.getMethod("getController");
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException("无法读取抽屉控制器", error);
            }
            this.position = position;
            this.target = target;
        }
    }
    private static final ClassValue<Endpoint> ENDPOINT = new ClassValue<Endpoint>() {
        @Override protected Endpoint computeValue(Class<?> type) { return new Endpoint(type); }
    };
    private static final ClassValue<Method> ACCEPTS = new ClassValue<Method>() {
        @Override protected Method computeValue(Class<?> type) {
            try {
                return type.getMethod("isValidSlave", BlockPos.class);
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException("无法读取抽屉控制器", error);
            }
        }
    };
    /** The Storage Drawers classes and methods used by a scan. */
    private static final class Api {
        static Api loaded;
        final Class<?> networked, drawers, fractional;
        final Object config;
        final Method io, range, sealed, group, order, drawer, rate, access, room;
        Api() throws ReflectiveOperationException {
            config = Class.forName(PREFIX + "StorageDrawers").getField("config").get(null);
            io = config.getClass().getMethod("allowControllerIO");
            range = config.getClass().getMethod("getControllerRange");
            networked = Class.forName(PREFIX + "api.storage.INetworked");
            drawers = Class.forName(PREFIX + "block.tile.TileEntityDrawers");
            fractional = Class.forName(PREFIX + "api.storage.IFractionalDrawer");
            Class<?> groupType = Class.forName(PREFIX + "api.storage.IDrawerGroup");
            sealed = drawers.getMethod("isSealed");
            group = drawers.getMethod("getGroup");
            order = groupType.getMethod("getAccessibleDrawerSlots");
            drawer = groupType.getMethod("getDrawer", int.class);
            rate = fractional.getMethod("getConversionRate");
            room = Class.forName(PREFIX + "api.storage.IDrawer").getMethod("getRemainingCapacity");
            access = Class.forName(PREFIX + "security.SecurityManager").getMethod("hasAccess",
                    com.mojang.authlib.GameProfile.class, Class.forName(PREFIX + "api.storage.attribute.IProtectable"));
        }
        static Api get() throws ReflectiveOperationException {
            Api api = loaded;
            if (api == null) loaded = api = new Api();
            return api;
        }
    }

    public static boolean hasEndpoint(World world, BlockPos anchor) {
        try {
            return PipeNetwork.drawers(world, anchor).controller != null;
        } catch (IllegalArgumentException invalidRoute) {
            // Let the server preview report incomplete or ambiguous drawer routes to JEI.
            return true;
        }
    }

    static boolean isEndpoint(TileEntity tile) {
        if (tile == null) return false;
        Endpoint endpoint = ENDPOINT.get(tile.getClass());
        return endpoint.controller || endpoint.target != null;
    }

    static TileEntity resolveEndpoint(World world, TileEntity tile) {
        Endpoint endpoint = ENDPOINT.get(tile.getClass());
        if (endpoint.controller) return tile;
        try {
            Object linkedPos = endpoint.position.invoke(tile);
            if (!(linkedPos instanceof BlockPos) || !world.isBlockLoaded((BlockPos) linkedPos)) return null;
            Object linked = endpoint.target.invoke(tile);
            if (!(linked instanceof TileEntity)
                    || !(Boolean) ACCEPTS.get(linked.getClass()).invoke(linked, tile.getPos())) return null;
            return (TileEntity) linked;
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("无法读取抽屉控制器", error);
        }
    }
    public static List<DrawerTransfer.Source> sources(EntityPlayer player, TileEntity controller) {
        List<DrawerTransfer.Source> result = new ArrayList<>();
        if (controller == null) return result;
        try {
            Api api = Api.get();
            if (!(Boolean) api.io.invoke(api.config))
                throw new IllegalArgumentException("抽屉控制器的物品输入输出已关闭");
            int range = ((Number) api.range.invoke(api.config)).intValue();
            com.mojang.authlib.GameProfile profile = player.getGameProfile();
            World world = controller.getWorld(); BlockPos root = controller.getPos();
            Set<BlockPos> seen = new HashSet<>(); Queue<BlockPos> queue = new ArrayDeque<>();
            queue.add(root); seen.add(root);
            while (!queue.isEmpty()) {
                if (seen.size() > 65536) throw new IllegalArgumentException("抽屉网络过大");
                BlockPos pos = queue.remove();
                if (Math.abs(pos.getX()-root.getX()) > range || Math.abs(pos.getY()-root.getY()) > range
                        || Math.abs(pos.getZ()-root.getZ()) > range || !world.isBlockLoaded(pos)) continue;
                if (!api.networked.isInstance(world.getBlockState(pos).getBlock())) continue;
                TileEntity tile = world.getTileEntity(pos);
                if (api.drawers.isInstance(tile) && (Boolean) api.access.invoke(null, profile, tile)
                        && !(Boolean) api.sealed.invoke(tile)) {
                    IItemHandler handler = tile.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, null);
                    if (handler != null) {
                        // Slot zero is virtual insertion; fractional cells share one underlying stock.
                        Object group = api.group.invoke(tile);
                        int[] order = (int[]) api.order.invoke(group);
                        int[] rates=new int[handler.getSlots()-1];Arrays.fill(rates,1);
                        for(int i=0;i<rates.length&&i<order.length;i++) {
                            Object drawer = api.drawer.invoke(group, order[i]);
                            if (api.fractional.isInstance(drawer)) rates[i] = ((Number) api.rate.invoke(drawer)).intValue();
                        }
                        List<DrawerTransfer.Source> cells=DrawerTransfer.automationSources(handler,1,rates);
                        for(int i=0;i<cells.size()&&i<order.length;i++){cells.get(i).origin=tile;cells.get(i).drawerIndex=order[i];}
                        result.addAll(cells);
                    }
                }
                for (EnumFacing side : EnumFacing.VALUES) {
                    BlockPos next = pos.offset(side); if (seen.add(next)) queue.add(next);
                }
            }
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("抽屉接口不兼容", error);
        }
        return result;
    }
    /** Re-resolve the original physical drawer; a stale capability must never write into a removed tile. */
    static ItemStack returnItems(DrawerTransfer.Source source,net.minecraft.entity.player.EntityPlayer player,ItemStack stack) {
        if(source.origin==null)return source.handler.insertItem(source.slot,stack,false);
        TileEntity tile=source.origin;World world=tile.getWorld();
        if(world==null || world!=player.world || tile.isInvalid() || !world.isBlockLoaded(tile.getPos())
                || world.getTileEntity(tile.getPos())!=tile)return stack;
        try {
            Api api=Api.get();
            if(!(Boolean)api.access.invoke(null,player.getGameProfile(),tile) || (Boolean)api.sealed.invoke(tile))return stack;
            Object group=api.group.invoke(tile);
            Object drawer=api.drawer.invoke(group,source.drawerIndex);
            // getRemainingCapacity excludes void-upgrade overflow; refunds must not be discarded by a void drawer.
            int capacity=((Number)api.room.invoke(drawer)).intValue();
            int[] order=(int[])api.order.invoke(group);
            IItemHandler handler=tile.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY,null);
            if(handler==null || capacity<=0)return stack;
            for(int i=0;i<order.length;i++)if(order[i]==source.drawerIndex) {
                ItemStack offered=stack.copy();offered.setCount(Math.min(stack.getCount(),capacity));
                int offeredCount=offered.getCount();
                ItemStack rejected=handler.insertItem(i+1,offered,false);
                ItemStack remaining=stack.copy();remaining.shrink(offeredCount-rejected.getCount());return remaining;
            }
        } catch(ReflectiveOperationException error) {
            org.apache.logging.log4j.LogManager.getLogger("NewEarth").warn("Cannot resolve original drawer for leftover return",error);
        }
        return stack;
    }
    private static boolean is(Class<?> type, String suffix) {
        for (; type != null; type = type.getSuperclass())
            if (type.getName().equals(PREFIX + suffix)) return true;
        return false;
    }
}

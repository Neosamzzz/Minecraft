package newearth.storage;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import newearth.Manufacturing;
import newearth.client.PipeModel;
import newearth.storage.StoragePipe.PipeTile;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.renderer.block.model.*;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.profiler.Profiler;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityFurnace;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.RayTraceResult;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fml.common.eventhandler.Event;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.storage.WorldInfo;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.property.IExtendedBlockState;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import static net.minecraft.util.EnumFacing.*;

/** Runs under drawerTransferCheck with an in-memory world and the packaged pipe models. */
final class PipeProbe {
    private static final BlockPos C = new BlockPos(0, 64, 0);
    private static final StoragePipe PIPE = new StoragePipe(), SEALED = new StoragePipe.Sealed();
    private static int checks;
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
        checks++;
    }

    private static final class Grid extends World {
        final Map<BlockPos, TileEntity> tiles = new HashMap<>();
        final Map<BlockPos, IBlockState> states = new HashMap<>();
        final List<ItemStack> dropped = new ArrayList<>();
        BlockPos unloaded;
        boolean denied, obstructed;
        long time;
        int updates;

        Grid() {
            super(null, new WorldInfo(new NBTTagCompound()), new WorldProviderSurface(), new Profiler(), false);
        }
        @Override protected IChunkProvider createChunkProvider() { return null; }
        @Override protected boolean isChunkLoaded(int x, int z, boolean allowEmpty) { return true; }
        @Override public boolean isBlockLoaded(BlockPos pos) { return !pos.equals(unloaded); }
        @Override public IBlockState getBlockState(BlockPos pos) { return states.getOrDefault(pos, Blocks.AIR.getDefaultState()); }
        @Override public TileEntity getTileEntity(BlockPos pos) {
            if (pos.equals(unloaded)) throw new AssertionError("Unloaded position queried");
            return tiles.get(pos);
        }
        @Override public BlockPos getSpawnPoint() { return C; }
        @Override public boolean spawnEntity(Entity entity) {
            dropped.add(((EntityItem) entity).getItem().copy());
            return true;
        }
        @Override public void removeTileEntity(BlockPos pos) { tiles.remove(pos); }
        @Override public boolean isBlockModifiable(EntityPlayer player, BlockPos pos) { return !denied; }
        @Override public boolean mayPlace(net.minecraft.block.Block block, BlockPos pos, boolean skip, EnumFacing side, Entity entity) {
            return getBlockState(pos).getBlock().isReplaceable(this, pos);
        }
        @Override public boolean checkNoEntityCollision(AxisAlignedBB box) { return !obstructed; }
        @Override public boolean setBlockState(BlockPos pos, IBlockState state, int flags) {
            IBlockState old = getBlockState(pos);
            if (old == state) return false;
            states.put(pos, state);
            if (old.getBlock() != state.getBlock() && old.getBlock() instanceof StoragePipe)
                old.getBlock().breakBlock(this, pos, old);
            TileEntity tile = tiles.get(pos);
            if (tile != null && tile.shouldRefresh(this,pos,old,state)) removeTileEntity(pos);
            if (state.getBlock() instanceof StoragePipe && !tiles.containsKey(pos))
                put(pos,state.getBlock().createTileEntity(this,state));
            return true;
        }
        @Override public void markChunkDirty(BlockPos pos, TileEntity tile) {}
        @Override public void notifyBlockUpdate(BlockPos pos, IBlockState before, IBlockState after, int flags) { updates++; }
        @Override public long getTotalWorldTime() { return time; }
        void put(BlockPos pos, TileEntity tile) {
            tile.setWorld(this);
            tile.setPos(pos);
            tiles.put(pos, tile);
        }
        PipeTile pipe(BlockPos pos, StoragePipe block) {
            PipeTile tile = (PipeTile) block.createTileEntity(this, block.getDefaultState());
            states.put(pos, block.getDefaultState());
            put(pos, tile);
            return tile;
        }
        void inventory(BlockPos pos, EnumFacing openFace, IItemHandler handler) {
            put(pos, new TileEntity() {
                @Override @SuppressWarnings("unchecked") public <T> T getCapability(Capability<T> cap, EnumFacing face) {
                    check(face == openFace, "Access only the adjacent inventory face at " + pos);
                    return (T) handler;
                }
            });
        }
        /** One regular turn of every network. */
        void tick(PipeTile... pipes) {
            time += 8;
            for (PipeTile pipe : pipes) pipe.schedule = new PipeNetwork.Schedule();
            for (PipeTile pipe : pipes) pipe.update();
        }
        /** Single world ticks, as in the game. */
        void run(int ticks, PipeTile... pipes) {
            for (int i = 0; i < ticks; i++) {
                time++;
                for (PipeTile pipe : pipes) pipe.update();
            }
        }
    }

    private static ItemStackHandler stock(int count) {
        ItemStackHandler h = new ItemStackHandler(1);
        if (count > 0) h.setStackInSlot(0, new ItemStack(Items.IRON_INGOT, count));
        return h;
    }
    private static void mount(PipeTile pipe, EnumFacing side, PipePort part) {
        check(pipe.install(side, part, ItemStack.EMPTY), "Mount " + part + " on " + side);
    }

    static int run() throws Exception {
        TileEntity.register("newearth:storage_pipe", PipeTile.class);
        Item input = new PipeInteraction.PortItem().setRegistryName("newearth:pipe_import_bus");
        Item output = new PipeInteraction.PortItem().setRegistryName("newearth:pipe_export_bus");
        Manufacturing.BLOCKS.put(StoragePipe.ID,PIPE);
        Manufacturing.BLOCKS.put(StoragePipe.SEALED_ID,SEALED);
        Manufacturing.ITEMS.put(StoragePipe.ID,new ItemBlock(PIPE).setRegistryName("newearth:storage_pipe"));
        Manufacturing.ITEMS.put(StoragePipe.SEALED_ID,new ItemBlock(SEALED).setRegistryName("newearth:sealed_storage_pipe"));
        Manufacturing.ITEMS.put(PipePort.INPUT.id, input);
        Manufacturing.ITEMS.put(PipePort.OUTPUT.id, output);
        Item ae = new Item().setRegistryName("appliedenergistics2:part").setHasSubtypes(true);
        check(PipePort.of(new ItemStack(input)) == PipePort.INPUT && PipePort.of(new ItemStack(output)) == PipePort.OUTPUT,
                "The two new items select opposite directions");
        check(PipePort.of(new ItemStack(ae,1,120)) == PipePort.ANCHOR && PipePort.of(new ItemStack(ae,1,220)) == PipePort.STORAGE
                && PipePort.of(new ItemStack(ae,1,440)) == PipePort.NONE, "Only AE2 storage buses and anchors are accepted");
        topology();
        targeting();
        interactions(ae);
        storageOnly();
        drawerBoundary();
        distribution();
        schedule();
        conservation();
        machines();
        processingInputs();
        recovery();
        models();
        for (String id : new String[]{StoragePipe.ID,StoragePipe.SEALED_ID}) {
            Manufacturing.ITEMS.remove(id);
            Manufacturing.BLOCKS.remove(id);
        }
        Manufacturing.ITEMS.remove(PipePort.INPUT.id);
        Manufacturing.ITEMS.remove(PipePort.OUTPUT.id);
        System.out.println("Pipe transport and rendering: " + checks + " checks passed");
        return checks;
    }

    private static void topology() {
        check(!PIPE.isFullCube(PIPE.getDefaultState()) && !PIPE.isSealed(null, C, UP)
                && SEALED.isFullCube(SEALED.getDefaultState()) && SEALED.isSealed(null, C, UP), "Airtight casing remains solid");
        for (StoragePipe block : new StoragePipe[]{PIPE, SEALED}) {
            check(block.getBlockState().getValidStates().size() == (block == PIPE ? 2 : 1) && block.getMetaFromState(block.getDefaultState()) == 0
                    && block.getStateFromMeta(0) == block.getDefaultState(), "Existing meta 0 pipes keep their cores");
            for (EnumFacing face : VALUES) {
                Grid g = new Grid();
                PipeTile root = g.pipe(C, block);
                BlockPos other = C.offset(face);
                g.states.put(other, Blocks.FURNACE.getDefaultState());
                g.put(other, new TileEntityFurnace());
                check(StoragePipe.shape(g,C) == 0 && PipeNetwork.scan(g,C).inputs.isEmpty()
                        && !DrawerNetwork.hasEndpoint(g, other), "Bare pipe stays disconnected from furnace " + face);
                mount(root, face, PipePort.OUTPUT);
                check(!DrawerNetwork.hasEndpoint(g,other) && !root.install(face, PipePort.INPUT, ItemStack.EMPTY),
                        "One port per side and no JEI link without drawer storage");
                root.detach(face);
                PipeTile peer = g.pipe(other, block == PIPE ? SEALED : PIPE);
                check(PipeNetwork.scan(g,C).pipes.size() == 2 && PipePort.at(StoragePipe.shape(g,C),face.getIndex()) == PipePort.PIPE,
                        "Mixed connection " + face);
                mount(peer, face.getOpposite(), PipePort.ANCHOR);
                check(PipeNetwork.scan(g,C).pipes.size() == 1 && PipeNetwork.scan(g,other).pipes.size() == 1
                        && StoragePipe.shape(g,C) == 0, "One anchor cuts both directions and removes the visible arm");
                peer.detach(face.getOpposite());
                check(PipeNetwork.scan(g,C).pipes.size() == 2, "Removing an anchor reconnects both directions");
            }
        }
        check(StoragePipe.partsOnly(PIPE.getStateFromMeta(1)) && PIPE.getMetaFromState(PIPE.getStateFromMeta(1))==1
                && !StoragePipe.partsOnly(SEALED.getDefaultState()), "Part-only hosts have one distinct saved state");
        Grid g = new Grid();
        g.pipe(C.west(), PIPE);
        g.pipe(C, PIPE);
        g.pipe(C.east(), SEALED);
        check(StoragePipe.straightSide(StoragePipe.shape(g,C)).getAxis() == EnumFacing.Axis.X, "Straight mixed run");
        g.pipe(C.up(), PIPE);
        check(StoragePipe.straightSide(StoragePipe.shape(g,C)) == null, "Branch restores the core");
    }

    private static void targeting() {
        for (StoragePipe block : new StoragePipe[]{PIPE, SEALED}) for (EnumFacing side : VALUES) {
            Vec3d center = new Vec3d(C).add(.5,.5,.5);
            Vec3d axis = new Vec3d(side.getDirectionVec());
            for (PipePort port : new PipePort[]{PipePort.INPUT,PipePort.OUTPUT,PipePort.STORAGE,PipePort.ANCHOR}) {
                Grid g = new Grid();
                PipeTile pipe = g.pipe(C,block);
                mount(pipe,side,port);
                RayTraceResult ray = block.collisionRayTrace(block.getDefaultState(),g,C,center.add(axis.scale(2)),center);
                check(ray!=null && ray.sideHit==side && block.partAt(pipe,side,StoragePipe.local(C,ray.hitVec))==side,
                        "Ray selects " + port + " from " + side);
                if (port==PipePort.INPUT || port==PipePort.OUTPUT)
                    check(PipePort.of(block.getPickBlock(block.getDefaultState(),ray,g,C,null))==port,
                            "Pick block returns the targeted port");
                if (block==SEALED) {
                    Vec3d corner=StoragePipe.local(C,ray.hitVec).add(side.getAxis()==EnumFacing.Axis.X
                            ? new Vec3d(0,.44,0) : new Vec3d(.44,0,0));
                    check(block.partAt(pipe,side,corner)==null, "Casing outside the face badge selects the casing");
                } else {
                    check(PIPE.partAt(pipe,side,new Vec3d(.5,.5,.5))==null, "Ports never overlap the pipe core");
                    check(StoragePipe.partBounds(port,side,false).grow(1e-5).contains(StoragePipe.local(C,ray.hitVec)),
                            "Selection and collision agree");
                }
            }
            if (block==PIPE) {
                Grid g = new Grid();
                g.pipe(C,PIPE);
                g.pipe(C.offset(side),PIPE);
                g.pipe(C.offset(side.getOpposite()),PIPE);
                RayTraceResult ray=PIPE.collisionRayTrace(PIPE.getDefaultState(),g,C,center.add(axis.scale(2)),center);
                check(ray!=null && ray.hitVec.squareDistanceTo(center.add(axis.scale(.5)))<1e-9,
                        "Straight span reaches its neighbor on " + side);
            }
        }
    }

    private static EntityPlayer player(Grid g) {
        return new EntityPlayer(g, new com.mojang.authlib.GameProfile(UUID.randomUUID(), "builder")) {
            @Override public boolean isCreative() { return capabilities.isCreativeMode; }
            @Override public boolean isSpectator() { return false; }
        };
    }

    private static PlayerInteractEvent.RightClickBlock click(EntityPlayer player, BlockPos pos, EnumFacing side, Vec3d local) {
        PlayerInteractEvent.RightClickBlock event = new PlayerInteractEvent.RightClickBlock(player, EnumHand.MAIN_HAND,
                pos, side, local.add(pos.getX(),pos.getY(),pos.getZ())) {
            // Forge normally adds this override via its runtime event transformer.
            @Override public boolean isCancelable() { return true; }
        };
        PipeInteraction.use(event);
        return event;
    }

    private static EnumActionResult port(EntityPlayer player, BlockPos pos, EnumFacing side) {
        return player.getHeldItemMainhand().getItem().onItemUse(player,player.world,pos,EnumHand.MAIN_HAND,side,.5F,.5F,.5F);
    }

    private static void interactions(Item ae) {
        Item wrench = new Item().setRegistryName("appliedenergistics2:certus_quartz_wrench");
        for (EnumFacing side : VALUES) {
            Grid g = new Grid();
            EntityPlayer player = player(g);
            BlockPos machine = C.offset(side);
            g.states.put(machine,Blocks.FURNACE.getDefaultState());
            player.setSneaking(true);
            ItemStack stack = new ItemStack(Manufacturing.ITEMS.get(PipePort.INPUT.id),2);
            stack.setStackDisplayName("Intake");
            player.setHeldItem(EnumHand.MAIN_HAND,stack);
            check(port(player,machine,side.getOpposite())==EnumActionResult.SUCCESS && stack.getCount()==1,
                    "Machine-first port consumes exactly one item");
            PipeTile pipe = StoragePipe.tile(g,C);
            check(pipe!=null && pipe.part(side)==PipePort.INPUT && StoragePipe.partsOnly(g.getBlockState(C))
                    && PipeNetwork.scan(g,C).pipes.isEmpty(), "Machine-first port faces the machine and is passive " + side);
            check(port(player,machine,side.getOpposite())==EnumActionResult.FAIL && stack.getCount()==1,
                    "An occupied mounting face never consumes an additional port");
            check(PIPE.getItemDropped(g.getBlockState(C),g.rand,0)==Items.AIR, "A standalone port cannot drop a free pipe");
            Vec3d center = new Vec3d(.5,.5,.5);
            Vec3d offset = new Vec3d(side.getDirectionVec());
            Vec3d face = center.add(offset.scale(.3125));
            ItemStack core = Manufacturing.own(StoragePipe.ID);
            player.setHeldItem(EnumHand.MAIN_HAND,core);
            check(click(player,C,side.getOpposite(),face).getCancellationResult()==EnumActionResult.SUCCESS
                    && core.isEmpty() && !StoragePipe.partsOnly(g.getBlockState(C)) && StoragePipe.tile(g,C)==pipe,
                    "A real pipe can be added to the same block");
            check(pipe.part(side)==PipePort.INPUT && "Intake".equals(pipe.drop(side).getDisplayName()), "Filling the center preserves the mounted item");
            player.setHeldItem(EnumHand.MAIN_HAND,ItemStack.EMPTY);
            check(!click(player,C,side,face).isCanceled() && pipe.hasParts(), "Sneaking empty-handed leaves the port alone");
            player.setHeldItem(EnumHand.MAIN_HAND,new ItemStack(wrench));
            Vec3d back = center.subtract(offset.scale(.3125));
            pipe.keep(side,new ItemStack(Items.COAL));
            check(click(player,C,side.getOpposite(),back).getCancellationResult()==EnumActionResult.SUCCESS
                    && StoragePipe.partsOnly(g.getBlockState(C)) && pipe.hasParts() && pipe.pending(side).getCount()==1
                    && g.dropped.size()==1 && g.dropped.get(0).getItem()==Manufacturing.ITEMS.get(StoragePipe.ID),
                    "Removing the center leaves the port and its pending item in place");
            ItemStack sealed = Manufacturing.own(StoragePipe.SEALED_ID);
            player.setHeldItem(EnumHand.MAIN_HAND,sealed);
            click(player,machine,side.getOpposite(),center);
            check(sealed.isEmpty() && g.getBlockState(C).getBlock()==SEALED && StoragePipe.tile(g,C)==pipe
                    && pipe.part(side)==PipePort.INPUT && g.dropped.size()==1, "Sealed casing retains the same tile through a block ID change");
            player.setHeldItem(EnumHand.MAIN_HAND,new ItemStack(wrench));
            click(player,C,side.getOpposite(),center.subtract(offset.scale(.5)));
            check(StoragePipe.partsOnly(g.getBlockState(C)) && StoragePipe.tile(g,C)==pipe && g.dropped.size()==2,
                    "Removing a casing keeps the mounted part");
            check(PIPE.partAt(pipe,side.getOpposite(),face)==side,"Exact plate hit " + face + " extent=" + StoragePipe.partBounds(PipePort.INPUT,side,false));
            PlayerInteractEvent.RightClickBlock last = click(player,C,side.getOpposite(),face);
            check(last.isCanceled() && last.getCancellationResult()==EnumActionResult.SUCCESS, "Dismount the selected plate");
            check(g.getTileEntity(C)==null && g.getBlockState(C).getBlock()==Blocks.AIR && g.dropped.size()==4
                    && g.dropped.get(3).getItem()==Items.COAL && "Intake".equals(g.dropped.get(2).getDisplayName()),
                    "Removing the last part releases its contents once and clears the host " + side);
        }

        Grid g = new Grid();
        PipeTile pipe = g.pipe(C,PIPE);
        EntityPlayer player = player(g);
        ItemStack bus = new ItemStack(ae,2,220);
        player.setHeldItem(EnumHand.MAIN_HAND,bus);
        Vec3d hit = new Vec3d(.5,.8125,.2);
        check(!click(player,C.up(2),UP,hit).isCanceled(), "Native AE2 placement is unaffected away from NewEarth pipes");
        check(click(player,C,UP,hit).isCanceled() && pipe.part(UP)==PipePort.STORAGE && pipe.part(NORTH)==PipePort.NONE
                && bus.getCount()==1, "A click near an edge still mounts on the clicked face");
        check(click(player,C,UP,hit).getCancellationResult()==EnumActionResult.FAIL && bus.getCount()==1,
                "A blocked shared bus placement cannot spill over into a native host");
        check(click(player,C.east(),WEST,hit).isCanceled() && pipe.part(EAST)==PipePort.STORAGE && bus.isEmpty(),
                "A shared bus can target the machine side of an adjacent pipe");
        g.pipe(C.south(),PIPE);
        player.setHeldItem(EnumHand.MAIN_HAND,new ItemStack(ae,1,120));
        click(player,C,UP,new Vec3d(.5,.75,.9));
        check(pipe.part(SOUTH)==PipePort.ANCHOR && PipeNetwork.scan(g,C).pipes.size()==1,
                "A one-sided anchor can be placed on an existing arm");
        player.setHeldItem(EnumHand.MAIN_HAND,Manufacturing.own(PipePort.OUTPUT.id));
        g.denied=true;
        check(port(player,C,WEST)==EnumActionResult.FAIL && !player.getHeldItemMainhand().isEmpty(),"Protected pipe rejects placement");
        g.denied=false;
        g.obstructed=true;
        check(port(player,C,WEST)==EnumActionResult.FAIL && !player.getHeldItemMainhand().isEmpty(),"Placement respects entity collisions");
        g.obstructed=false;
        check(port(player,C,WEST)==EnumActionResult.SUCCESS && player.getHeldItemMainhand().isEmpty(), "An ordinary port mounts on the pipe directly");
        player.setHeldItem(EnumHand.MAIN_HAND,new ItemStack(wrench));
        check(!click(player,C,UP,hit).isCanceled(), "An unsneaking wrench does not dismantle a part");
        player.setSneaking(true);
        click(player,C,UP,new Vec3d(.15,.625,.5));
        check(pipe.part(WEST)==PipePort.NONE && pipe.part(UP)==PipePort.STORAGE && !StoragePipe.partsOnly(g.getBlockState(C))
                && g.dropped.size()==1 && PipePort.of(g.dropped.get(0))==PipePort.OUTPUT, "Wrenching the side of a port targets its actual shape");
        player.capabilities.isCreativeMode=true;
        player.setHeldItem(EnumHand.MAIN_HAND,Manufacturing.own(PipePort.INPUT.id));
        check(port(player,C,DOWN)==EnumActionResult.SUCCESS && !player.getHeldItemMainhand().isEmpty(),
                "Creative mounting leaves the held item intact");
        pipe.keep(DOWN,new ItemStack(Items.GOLD_INGOT));
        g.dropped.clear();
        PIPE.removedByPlayer(PIPE.getDefaultState(),g,C,player,false);
        check(g.getTileEntity(C)==null && g.dropped.size()==1 && g.dropped.get(0).getItem()==Items.GOLD_INGOT,
                "Creative mining preserves cargo without duplicating parts");

        g = new Grid();
        pipe = g.pipe(C,PIPE);
        mount(pipe,EAST,PipePort.OUTPUT);
        mount(pipe,WEST,PipePort.INPUT);
        pipe.keep(WEST,new ItemStack(Items.COAL));
        PIPE.removedByPlayer(PIPE.getDefaultState(),g,C,player(g),true);
        check(g.getTileEntity(C)==null && g.dropped.size()==3 && g.dropped.stream().anyMatch(s->s.getItem()==Items.COAL)
                && g.dropped.stream().anyMatch(s->PipePort.of(s)==PipePort.INPUT)
                && g.dropped.stream().anyMatch(s->PipePort.of(s)==PipePort.OUTPUT), "Survival mining returns parts and pending items once");
    }

    private static void drawerBoundary() {
        Grid g = new Grid();
        PipeTile a = g.pipe(C,PIPE), b = g.pipe(C.east(),PIPE);
        PipeTile south = g.pipe(C.south(),SEALED), corner = g.pipe(C.south().east(),PIPE);
        mount(a, WEST, PipePort.INPUT);
        mount(b, WEST, PipePort.ANCHOR);
        mount(b, EAST, PipePort.OUTPUT);
        DrawerTransferProbe.AliasDrawer drawer = new DrawerTransferProbe.AliasDrawer(19);
        ItemStackHandler out = new ItemStackHandler(2);
        g.inventory(C.west(), EAST, drawer);
        g.inventory(C.east(2), WEST, out);
        g.tick(a,b,south,corner);
        check(a.lights() == (1 << WEST.getIndex() | 1 << SOUTH.getIndex())
                && b.lights() == (1 << SOUTH.getIndex() | 1 << EAST.getIndex())
                && south.lights()!=0 && corner.lights()!=0, "The pulse goes around a one-sided anchor, never across it");
        for (int i=0; i<12; i++) g.tick(a,b,south,corner);
        check(drawer.units==9 && out.getStackInSlot(0).getCount()==1 && out.getStackInSlot(1).getCount()==1
                && a.lights()==0, "One iron block and one ingot are sent, one block is reserved exactly once");
        drawer.units = 2;
        for (int i=0; i<4; i++) g.tick(a,b,south,corner);
        check(drawer.units==1 && out.getStackInSlot(1).getCount()==2, "The last loose ingot is never extracted");
    }

    static int installedDrawer(IItemHandler handler, int[] stock) {
        int before = checks;
        Grid g = new Grid();
        PipeTile pipe = g.pipe(C, PIPE);
        mount(pipe, WEST, PipePort.INPUT);
        mount(pipe, EAST, PipePort.OUTPUT);
        ItemStackHandler target = new ItemStackHandler(1);
        g.inventory(C.west(), EAST, handler);
        g.inventory(C.east(), WEST, target);
        g.tick(pipe);
        check(stock[0]==1 && target.getStackInSlot(0).isEmpty(), "The installed single-item drawer stays untouched");
        stock[0]=4;
        for (int i=0; i<8; i++) g.tick(pipe);
        check(stock[0]==1 && target.getStackInSlot(0).getCount()==3 && pipe.lights()==0,
                "The installed handler sends exactly the surplus and stops at one");
        return checks - before;
    }

    static int drawerRoutes(TileEntity controller, TileEntity other) {
        int before = checks;
        Grid g = new Grid();
        BlockPos bench = C.west();
        PipeTile a = g.pipe(C, PIPE), b = g.pipe(C.east(), SEALED);
        g.put(C.east(2),controller);
        mount(a, WEST, PipePort.OUTPUT);
        check(!DrawerNetwork.hasEndpoint(g,bench), "An adjacent bare controller is not storage");
        mount(b, EAST, PipePort.INPUT);
        check(!DrawerNetwork.hasEndpoint(g,bench), "An active inlet cannot substitute for a JEI storage port");
        b.detach(EAST);
        mount(b, EAST, PipePort.STORAGE);
        PipeNetwork.Drawers route = PipeNetwork.drawers(g,bench);
        check(route.controller == controller && a.lights()==0 && b.lights()==0, "Preview resolves the passive bus without lighting it");
        route.pulse(5);
        check(a.lights()!=0 && b.lights()!=0, "A committed JEI withdrawal lights its route");
        mount(b, WEST, PipePort.ANCHOR);
        check(!DrawerNetwork.hasEndpoint(g,bench), "An anchor also isolates JEI");
        b.detach(WEST);
        a.detach(WEST);
        check(!DrawerNetwork.hasEndpoint(g,bench), "An unmounted table is outside the network");
        g.put(bench.down(),other);
        check(PipeNetwork.drawers(g,bench).controller == other, "Direct controller connection still works");
        mount(a, WEST, PipePort.OUTPUT);
        boolean rejected = false;
        try {
            PipeNetwork.drawers(g,bench);
        } catch (IllegalArgumentException expected) { rejected=true; }
        check(rejected, "Direct and piped access cannot combine distinct drawer networks");
        return checks - before;
    }

    private static void storageOnly() {
        Grid g = new Grid();
        PipeTile a=g.pipe(C,PIPE), b=g.pipe(C.east(),PIPE), low=g.pipe(C.east().down(),SEALED);
        ItemStackHandler in=stock(6), first=stock(63), second=stock(63), third=stock(63);
        g.inventory(C.west(),EAST,in);
        g.inventory(low.getPos().east(),WEST,first);
        g.inventory(C.down(),UP,second);
        g.inventory(C.up(),DOWN,third);
        mount(a,WEST,PipePort.INPUT);
        mount(a,UP,PipePort.STORAGE);
        mount(a,DOWN,PipePort.STORAGE);
        mount(low,EAST,PipePort.STORAGE);
        mount(a,NORTH,PipePort.OUTPUT);
        g.inventory(C.north(),SOUTH,new ItemStackHandler(1) {
            @Override public ItemStack insertItem(int slot, ItemStack item, boolean simulate) {
                throw new AssertionError("Storage networks must not even probe an ordinary output");
            }
        });
        g.tick(a,b,low);
        check(first.getStackInSlot(0).getCount()==64 && second.getStackInSlot(0).getCount()==63,
                "Lower pipe coordinates win even on a longer route");
        g.tick(a,b,low);
        check(second.getStackInSlot(0).getCount()==64 && third.getStackInSlot(0).getCount()==63,
                "Down precedes up on the same pipe regardless of installation order");
        g.tick(a,b,low);
        check(third.getStackInSlot(0).getCount()==64 && in.getStackInSlot(0).getCount()==3,
                "The first accepting storage gets the item");
        g.tick(a,b,low);
        check(in.getStackInSlot(0).getCount()==3, "No fallback to ordinary outputs after all storage fills");
        a.keep(WEST,new ItemStack(Items.IRON_INGOT));
        g.tick(a,b,low);
        check(!a.pending(WEST).isEmpty() && in.getStackInSlot(0).getCount()==3, "Pending cargo follows the same rule");
        first.setStackInSlot(0,ItemStack.EMPTY);
        g.tick(a,b,low);
        check(a.pending(WEST).isEmpty() && first.getStackInSlot(0).getCount()==1 && in.getStackInSlot(0).getCount()==3,
                "As soon as storage reopens the original pending item moves first");
        a.detach(UP);
        a.detach(DOWN);
        low.detach(EAST);
        ItemStackHandler out=stock(0);
        g.inventory(C.north(),SOUTH,out);
        g.tick(a,b,low);
        check(out.getStackInSlot(0).getCount()==1, "Removing the final storage bus restores distribution");
    }

    private static void distribution() {
        Grid g = new Grid();
        PipeTile a = g.pipe(C, PIPE), b = g.pipe(C.east(), SEALED), c = g.pipe(C.east(2), PIPE);
        PipeTile branch = g.pipe(C.south(), PIPE);
        ItemStackHandler in = stock(10), store = stock(63), out = stock(0);
        g.inventory(C.west(), EAST, in);
        g.inventory(c.getPos().east(), WEST, store);
        g.inventory(branch.getPos().south(), NORTH, out);
        mount(a,WEST,PipePort.INPUT);
        mount(c,EAST,PipePort.STORAGE);
        mount(branch,SOUTH,PipePort.OUTPUT);
        g.tick(a,b,c,branch);
        check(in.getStackInSlot(0).getCount() == 9 && store.getStackInSlot(0).getCount() == 64
                && out.getStackInSlot(0).isEmpty(), "Storage has priority regardless of distance");
        check(a.lights() != 0 && b.lights() != 0 && c.lights() != 0 && branch.lights() == 0,
                "Only the route to storage lights up");
        g.tick(branch,c,b,a);
        check(out.getStackInSlot(0).isEmpty() && branch.lights()==0 && in.getStackInSlot(0).getCount()==9,
                "Full storage never falls back to an output");
        g.tiles.remove(c.getPos().east());
        g.tick(a,b,c,branch);
        g.tick(a,b,c,branch);
        check(in.getStackInSlot(0).getCount() == 9 && out.getStackInSlot(0).isEmpty() && a.lights() == 0 && b.lights() == 0
                && branch.lights() == 0, "No extraction or residual glow while blocked");
        g.inventory(c.getPos().east(),WEST,store);
        g.unloaded = C.east();
        g.tick(a);
        check(in.getStackInSlot(0).getCount() == 9, "Partial network does not load chunks or divert to output");
        g.unloaded = null;
        a.detach(WEST);
        g.tick(a,b,c,branch);
        check(out.getStackInSlot(0).isEmpty() && store.getStackInSlot(0).getCount() == 64, "Storage never supplies a machine");
        mount(a,WEST,PipePort.INPUT);
        mount(b,EAST,PipePort.ANCHOR);
        g.tick(a,b,c,branch);
        check(out.getStackInSlot(0).getCount() == 1 && c.lights() == 0, "Disconnected storage stays dark");

        g = new Grid();
        a = g.pipe(C, PIPE);
        b = g.pipe(C.east(), PIPE);
        c = g.pipe(C.east(2), PIPE);
        g.inventory(C.west(), EAST, stock(12));
        mount(a,WEST,PipePort.INPUT);
        TileEntityFurnace[] furnaces = new TileEntityFurnace[3];
        for (int i = 0; i < furnaces.length; i++) {
            PipeTile pipe = (PipeTile) g.tiles.get(C.east(i));
            mount(pipe,DOWN,PipePort.OUTPUT);
            furnaces[i] = new TileEntityFurnace();
            g.put(pipe.getPos().down(),furnaces[i]);
        }
        for (int i = 0; i < 9; i++) g.tick(c,b,a);
        for (TileEntityFurnace furnace : furnaces)
            check(furnace.getStackInSlot(0).getCount() == 3 && furnace.getStackInSlot(1).isEmpty(), "Even top-face furnace feed");
        furnaces[0].setInventorySlotContents(0,new ItemStack(Items.IRON_INGOT,64));
        g.tick(a,b,c);
        g.tick(a,b,c);
        check(furnaces[1].getStackInSlot(0).getCount() == 4 && furnaces[2].getStackInSlot(0).getCount() == 4,
                "A full furnace is skipped fairly");
        for (TileEntityFurnace furnace : furnaces) furnace.clear();
        g.inventory(C.west(),EAST,stock(1));
        g.inventory(C.north(),SOUTH,stock(1));
        g.inventory(C.east(3),WEST,stock(1));
        mount(a,NORTH,PipePort.INPUT);
        mount(c,EAST,PipePort.INPUT);
        g.tick(c,b,a);
        for (TileEntityFurnace furnace : furnaces)
            check(furnace.getStackInSlot(0).getCount()==1, "Three simultaneous inlets serve three different furnaces");
    }

    private static void schedule() {
        Grid g = new Grid();
        PipeTile a = g.pipe(C,PIPE), b = g.pipe(C.east(),PIPE);
        int[] looks = {0};
        long[] turn = {-1};
        ItemStackHandler in = new ItemStackHandler(1) {
            @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
                if (simulate) { looks[0]++; turn[0] = g.time; }
                return super.extractItem(slot,amount,simulate);
            }
        };
        ItemStackHandler out = stock(0);
        in.setStackInSlot(0,new ItemStack(Items.IRON_INGOT,64));
        g.inventory(C.west(),EAST,in);
        g.inventory(b.getPos().east(),WEST,out);
        mount(a,WEST,PipePort.INPUT);
        mount(b,EAST,PipePort.OUTPUT);
        g.run(8,a,b);
        int early = out.getStackInSlot(0).getCount();
        g.run(160,a,b);
        check(out.getStackInSlot(0).getCount() == early + 20, "A busy inlet still moves one item every eight ticks");
        check(a.lights() != 0 && b.lights() != 0, "Continuous traffic stays lit");
        out.setStackInSlot(0,new ItemStack(Items.IRON_INGOT,64));
        g.run(64,a,b);
        looks[0] = 0;
        g.run(320,a,b);
        check(looks[0] == 10, "A blocked network looks every 32 ticks: " + looks[0]);
        // A distant part of the network frees up without a notice, then with one.
        out.setStackInSlot(0,ItemStack.EMPTY);
        g.run(32,a,b);
        check(!out.getStackInSlot(0).isEmpty(), "A resting network resumes on its own");
        out.setStackInSlot(0,new ItemStack(Items.IRON_INGOT,64));
        g.run(100,a,b);
        out.setStackInSlot(0,ItemStack.EMPTY);
        PIPE.onNeighborChange(g,b.getPos(),b.getPos().east());
        g.run(8,a,b);
        check(out.getStackInSlot(0).getCount() == 1, "An emptied chest wakes its network for the next regular turn");
        out.setStackInSlot(0,new ItemStack(Items.IRON_INGOT,64));
        g.run(100,a,b);
        looks[0] = 0;
        for (int i = 0; i < 80; i++) {
            PIPE.onNeighborChange(g,a.getPos(),a.getPos().west());
            g.run(1,a,b);
        }
        check(looks[0] <= 11, "A machine that reports every tick cannot make its network run faster: " + looks[0]);

        // Two networks near each other do not share a tick.
        long first = turn[0] & 7;
        BlockPos other = C.up(4);
        PipeTile c = g.pipe(other,PIPE);
        long[] seen = {-1};
        g.inventory(other.west(),EAST,new ItemStackHandler(1) {
            { setStackInSlot(0,new ItemStack(Items.COAL,64)); }
            @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
                if (simulate) seen[0] = g.time;
                return super.extractItem(slot,amount,simulate);
            }
        });
        g.inventory(other.east(),WEST,new ItemStackHandler(4));
        mount(c,WEST,PipePort.INPUT);
        mount(c,EAST,PipePort.OUTPUT);
        g.run(40,c);
        check((seen[0] & 7) != first, "Separate networks work on different ticks");

        // Cutting a network leaves both halves running.
        g.inventory(b.getPos().north(),SOUTH,stock(20));
        mount(b,NORTH,PipePort.INPUT);
        ItemStackHandler near = stock(0);
        g.inventory(a.getPos().north(),SOUTH,near);
        mount(a,NORTH,PipePort.OUTPUT);
        g.run(16,a,b);
        mount(a,EAST,PipePort.ANCHOR);
        near.setStackInSlot(0,ItemStack.EMPTY);
        out.setStackInSlot(0,ItemStack.EMPTY);
        g.run(80,a,b);
        check(near.getStackInSlot(0).getCount() >= 9 && out.getStackInSlot(0).getCount() >= 9, "Both halves of a cut network keep working");
    }

    /** Random sources, limits and refusals: no item may appear or vanish on any tick. */
    private static void conservation() {
        Random random = new Random(58);
        for (int round = 0; round < 60; round++) {
            Grid g = new Grid();
            PipeTile[] pipes = new PipeTile[6];
            for (int i = 0; i < pipes.length; i++) pipes[i] = g.pipe(C.east(i),PIPE);
            List<ItemStackHandler> all = new ArrayList<>();
            for (int i = 0; i < pipes.length; i++) for (EnumFacing face : new EnumFacing[]{UP,DOWN,NORTH}) {
                int kind = random.nextInt(4);
                if (kind == 0) continue;
                boolean input = kind == 1, fickle = random.nextInt(6) == 0;
                ItemStackHandler handler = new ItemStackHandler(1 + random.nextInt(5)) {
                    @Override public int getSlotLimit(int slot) { return input ? 64 : 12; }
                    @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                        return !simulate && fickle && !input ? stack : super.insertItem(slot,stack,simulate);
                    }
                };
                if (input) for (int slot = 0; slot < handler.getSlots(); slot++)
                    handler.setStackInSlot(slot,new ItemStack(random.nextBoolean() ? Items.COAL : Items.IRON_INGOT,1 + random.nextInt(30)));
                all.add(handler);
                g.inventory(pipes[i].getPos().offset(face),face.getOpposite(),handler);
                mount(pipes[i],face,input ? PipePort.INPUT : PipePort.OUTPUT);
            }
            int coal = total(all,pipes,Items.COAL), iron = total(all,pipes,Items.IRON_INGOT);
            for (int tick = 0; tick < 300; tick++) {
                if (random.nextInt(9) == 0) PIPE.onNeighborChange(g,pipes[random.nextInt(6)].getPos(),C);
                g.run(1,pipes);
                if (total(all,pipes,Items.COAL) != coal || total(all,pipes,Items.IRON_INGOT) != iron)
                    throw new AssertionError("Items changed in round " + round + " at tick " + tick);
            }
            checks++;
        }
    }
    private static int total(List<ItemStackHandler> handlers, PipeTile[] pipes, Item item) {
        int count = 0;
        for (ItemStackHandler handler : handlers) for (int i = 0; i < handler.getSlots(); i++)
            if (handler.getStackInSlot(i).getItem() == item) count += handler.getStackInSlot(i).getCount();
        for (PipeTile pipe : pipes) for (EnumFacing face : EnumFacing.VALUES)
            if (pipe.pending(face).getItem() == item) count += pipe.pending(face).getCount();
        return count;
    }

    private static void processingInputs() {
        ItemStack coal = new ItemStack(Items.COAL), iron = new ItemStack(Items.IRON_INGOT);
        Object[] plate = new Object[9];
        Arrays.fill(plate, coal);
        List<Object[]> recipes = Arrays.asList(plate, new Object[]{coal, iron, coal});
        ItemStack[] empty = new ItemStack[9];
        Arrays.fill(empty, ItemStack.EMPTY);
        ItemStack batch = new ItemStack(Items.COAL, 9);
        ProcessingPort.Plan full = ProcessingPort.arrange(recipes, empty, batch, 64);
        check(full.accepted == 9 && Arrays.stream(full.grid).allMatch(s -> s.getCount() == 1),
                "Nine coal reach nine different slots");
        Random random = new Random(7);
        Item[] kinds = {Items.COAL, Items.IRON_INGOT, Items.QUARTZ, Items.GOLD_INGOT, Items.DIAMOND};
        List<Object[]> many = new ArrayList<>();
        for (int i = 0; i < 120; i++) {
            Object[] recipe = new Object[9];
            for (int j = 0; j < 9; j++) if (random.nextInt(3) > 0) recipe[j] = random.nextInt(4) > 0 ? new ItemStack(kinds[random.nextInt(5)])
                    : Arrays.asList(new ItemStack(kinds[random.nextInt(5)]), new ItemStack(kinds[random.nextInt(5)]));
            many.add(recipe);
        }
        for (int i = 0; i < 400; i++) {
            ItemStack[] grid = empty.clone();
            for (int j = 0; j < 2; j++) if (random.nextBoolean()) grid[random.nextInt(9)] = new ItemStack(kinds[random.nextInt(5)], 1 + random.nextInt(9));
            ItemStack next = new ItemStack(kinds[random.nextInt(5)], 1 + random.nextInt(64));
            ProcessingPort.Plan all = ProcessingPort.arrange(many, grid, next, 64);
            ProcessingPort.Plan some = ProcessingPort.arrange(ProcessingPort.using(many, next), grid, next, 64);
            check((all == null) == (some == null), "The recipe index accepts the same items");
            if (all == null) continue;
            check(all.accepted == some.accepted, "The recipe index accepts the same amount");
            for (int j = 0; j < 9; j++) check(ItemStack.areItemStacksEqual(all.grid[j], some.grid[j]), "The recipe index plans the same grid");
        }
        check(batch.getCount() == 9 && Arrays.stream(empty).allMatch(ItemStack::isEmpty), "Planning has no side effects");
        ItemStack[] partial = empty.clone();
        partial[7] = new ItemStack(Items.COAL, 2);
        ProcessingPort.Plan steel = ProcessingPort.arrange(recipes, partial, iron, 64);
        check(steel.grid[0].getCount() == 1 && steel.grid[1].getItem() == Items.IRON_INGOT
                && steel.grid[2].getCount() == 1 && steel.grid[7].isEmpty(), "Reconsider compatible partial inputs");
        check(ProcessingPort.arrange(recipes, steel.grid, new ItemStack(Items.DIAMOND), 64) == null,
                "Unrelated input cannot replace an existing grid");
        check(ProcessingPort.arrange(recipes, partial, iron.copy().setStackDisplayName("reserved"), 64) == null,
                "Custom data on the input is not stripped");
        ItemStack[] almost = empty.clone();
        for (int i = 0; i < 9; i++) almost[i] = new ItemStack(Items.COAL, i == 7 ? 61 : 64);
        ProcessingPort.Plan last = ProcessingPort.arrange(recipes, almost, batch, 64);
        check(last.accepted == 3 && Arrays.stream(last.grid).allMatch(s -> s.getCount() == 64)
                && ProcessingPort.arrange(recipes, last.grid, batch, 64) == null, "Bounded top-up with exact surplus");
        ItemStack silicon = new ItemStack(Items.QUARTZ);
        List<Object[]> wafer = Collections.singletonList(new Object[]{iron, silicon, silicon, coal, iron});
        ItemStack[] circuit = new ItemStack[5];
        Arrays.fill(circuit, ItemStack.EMPTY);
        for (int i = 0; i < 2; i++) circuit = ProcessingPort.arrange(wafer, circuit, silicon, 64).grid;
        check(circuit[1].getCount() == 1 && circuit[2].getCount() == 1, "Split silicon fills both wafer slots");
    }

    private static void machines() {
        Grid g = new Grid();
        PipeTile pipe = g.pipe(C,PIPE);
        net.minecraft.inventory.ISidedInventory circuit = new micdoodle8.mods.galacticraft.core.tile.TileEntityCircuitFabricator();
        ItemStack product = new ItemStack(Items.IRON_INGOT,3);
        product.setStackDisplayName("Tagged product");
        circuit.setInventorySlotContents(1,new ItemStack(Items.DIAMOND,2));
        circuit.setInventorySlotContents(6,product);
        g.put(C.south(),(TileEntity) circuit);
        ItemStackHandler target = stock(0);
        g.inventory(C.west(),EAST,target);
        mount(pipe,WEST,PipePort.STORAGE);
        mount(pipe,SOUTH,PipePort.INPUT);
        g.tick(pipe);
        check(target.getStackInSlot(0).isEmpty() && circuit.getStackInSlot(6).getCount()==3, "Cannot extract through the wrong side");
        pipe.detach(SOUTH);
        g.tiles.remove(C.south());
        g.put(C.up(),(TileEntity) circuit);
        mount(pipe,UP,PipePort.INPUT);
        g.tick(pipe);
        check(target.getStackInSlot(0).getCount()==1 && ItemStack.areItemStackTagsEqual(product,target.getStackInSlot(0))
                && circuit.getStackInSlot(6).getCount()==2 && circuit.getStackInSlot(1).getCount()==2,
                "The actual output face transfers one finished item and keeps tags");
        g.inventory(C.west(),EAST,lateRefusal());
        g.tick(pipe);
        check(circuit.getStackInSlot(6).getCount()==2 && pipe.pending(UP).isEmpty(),
                "A late insert refusal restores the actual machine slot");
        TileEntityFurnace furnace = new TileEntityFurnace();
        furnace.setInventorySlotContents(0,new ItemStack(Items.IRON_INGOT,4));
        furnace.setInventorySlotContents(1,new ItemStack(Items.COAL,5));
        furnace.setInventorySlotContents(2,new ItemStack(Items.GOLD_INGOT,3));
        g.put(C.up(),furnace);
        ItemStackHandler drawer = stock(0);
        g.inventory(C.west(),EAST,drawer);
        g.tick(pipe);
        check(drawer.getStackInSlot(0).getItem()==Items.GOLD_INGOT && furnace.getStackInSlot(0).getCount()==4
                && furnace.getStackInSlot(1).getCount()==5, "Bottom port collects the product and leaves fuel and raw materials");
        g.put(C.west(),new newearth.DisassemblyStationTile());
        pipe.detach(WEST);
        mount(pipe,WEST,PipePort.OUTPUT);
        g.tick(pipe);
        check(furnace.getStackInSlot(2).getCount()==2 && pipe.pending(UP).isEmpty(), "The disassembly station turns away anything but its rockets");
        newearth.DisassemblyStationTile station = new newearth.DisassemblyStationTile() {
            @Override public <T> T getCapability(Capability<T> capability, EnumFacing side) { return null; }
        };
        g.put(C.west(),station);
        g.tick(pipe);
        check(station.getStackInSlot(0).getItem()==Items.GOLD_INGOT && station.getStackInSlot(1).isEmpty()
                && furnace.getStackInSlot(2).getCount()==1, "A machine with only vanilla sided slots accepts items in its input slot");
    }

    private static ItemStackHandler lateRefusal() {
        return new ItemStackHandler(1) {
            @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                return simulate ? ItemStack.EMPTY : stack;
            }
        };
    }

    private static void recovery() {
        Grid g = new Grid();
        PipeTile pipe = g.pipe(C, PIPE);
        ItemStack named = Manufacturing.own(PipePort.INPUT.id).setStackDisplayName("Inlet");
        pipe.install(UP, PipePort.INPUT, named);
        mount(pipe, EAST, PipePort.OUTPUT);
        mount(pipe, SOUTH, PipePort.ANCHOR);
        ItemStackHandler in = new ItemStackHandler(1) {
            @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) { return stack; }
        };
        in.setStackInSlot(0, new ItemStack(Items.COAL, 2));
        g.inventory(C.up(), DOWN, in);
        g.inventory(C.east(), WEST, lateRefusal());
        g.tick(pipe);
        check(pipe.pending(UP).getCount()==1 && in.getStackInSlot(0).getCount()==1 && pipe.lights()==0,
                "Only the rejected item is retained, with no success pulse");
        NBTTagCompound save = pipe.writeToNBT(new NBTTagCompound());
        PipeTile copy = new PipeTile();
        copy.readFromNBT(save);
        check(copy.part(UP)==PipePort.INPUT && copy.part(EAST)==PipePort.OUTPUT && copy.part(SOUTH)==PipePort.ANCHOR
                && copy.pending(UP).getCount()==1 && "Inlet".equals(copy.drop(UP).getDisplayName()), "Mounts, names and remainder survive reload");
        check(!pipe.getUpdateTag().hasKey("PendingItems"), "Network updates do not expose the buffer");
        g.put(C,copy);
        ItemStackHandler target = stock(0);
        g.inventory(C.east(),WEST,target);
        g.tick(copy);
        check(copy.pending(UP).isEmpty() && target.getStackInSlot(0).getCount()==1 && in.getStackInSlot(0).getCount()==1,
                "The saved item is retried before another withdrawal");
        PipeTile client = new PipeTile();
        client.handleUpdateTag(copy.getUpdatePacket().getNbtCompound());
        check(client.part(SOUTH)==PipePort.ANCHOR && client.lights()==copy.lights(), "Client receives the exact port and pulse mask");
        client.readParts(new NBTTagCompound());
        check(client.part(SOUTH)==PipePort.NONE && client.lights()==0, "2.0.19 tile with no saved ports is passive");
        NBTTagCompound legacy = new NBTTagCompound();
        legacy.setByteArray("Parts",new byte[]{1,2});
        copy.readParts(legacy);
        check(copy.part(DOWN)==PipePort.INPUT && copy.part(UP)==PipePort.OUTPUT && copy.part(SOUTH)==PipePort.NONE,
                "Original 2.0.20 face IDs load without ghost ports");
    }

    private static ModelBlock readModel(String name) throws Exception {
        String file = "/assets/newearth/models/" + name + ".json";
        try (Reader reader = new InputStreamReader(PipeProbe.class.getResourceAsStream(file), StandardCharsets.UTF_8)) {
            return ModelBlock.deserialize(reader);
        }
    }

    private static void models() throws Exception {
        Map<String,ModelBlock> models = new HashMap<>();
        Map<ResourceLocation,TextureAtlasSprite> sprites = new HashMap<>();
        for (String name : new String[]{"connection","straight","import_bus","export_bus","storage_bus","anchor","center",
                "pipe_import_bus","pipe_export_bus"}) {
            ModelBlock model = readModel((name.startsWith("pipe_") ? "item/" : "block/transfer_pipe/") + name);
            models.put(name,model);
            for (BlockPart part : model.getElements()) {
                for (BlockPartFace face : part.mapFaces.values()) {
                    ResourceLocation resource = new ResourceLocation(model.resolveTextureName(face.texture));
                    String path = "/assets/newearth/textures/" + resource.getPath() + ".png";
                    check("newearth".equals(resource.getNamespace()) && PipeProbe.class.getResource(path)!=null, "Resolved texture " + path);
                    sprites.computeIfAbsent(resource, PipeProbe::sprite);
                }
            }
            if (name.contains("import_bus") || name.contains("export_bus"))
                check(model.getElements().stream().anyMatch(p -> p.mapFaces.get(NORTH).tintIndex == 0),
                        "Copper tint on " + name);
        }
        sprites.put(new ResourceLocation("minecraft:blocks/snow"), sprite(new ResourceLocation("minecraft:blocks/snow")));
        IBakedModel empty = (IBakedModel) java.lang.reflect.Proxy.newProxyInstance(PipeProbe.class.getClassLoader(),
                new Class<?>[]{IBakedModel.class}, (proxy,method,args) -> Collections.emptyList());
        for (StoragePipe pipe : new StoragePipe[]{PIPE,SEALED}) {
            PipeModel renderer = new PipeModel(empty,pipe==SEALED,models,sprites::get);
            junction(pipe, renderer, sprites.get(new ResourceLocation("minecraft:blocks/snow")));
            if (pipe==PIPE) {
                IExtendedBlockState state = (IExtendedBlockState) PIPE.getStateFromMeta(1);
                int shape = PipePort.INPUT.on(0,DOWN.getIndex());
                List<BakedQuad> quads = renderer.getQuads(state.withProperty(StoragePipe.SHAPE,shape),null,0);
                check(!quads.isEmpty() && quads.stream().noneMatch(q->q.getSprite()==sprites.get(new ResourceLocation("minecraft:blocks/snow"))),
                        "Standalone parts have no pipe indicators");
                for (BakedQuad q : quads) for (int i=0;i<4;i++)
                    check(Float.intBitsToFloat(q.getVertexData()[i*q.getFormat().getIntegerSize()+1])<=.18751F,
                            "A standalone bottom port renders at the bottom and has no core");
            }
            for (EnumFacing dir : VALUES) {
                for (PipePort port : new PipePort[]{PipePort.INPUT,PipePort.OUTPUT,PipePort.STORAGE,PipePort.ANCHOR}) {
                    int mask = port.on(0,dir.getIndex());
                    IExtendedBlockState state=(IExtendedBlockState)pipe.getDefaultState();
                    List<BakedQuad> quads=renderer.getQuads(state.withProperty(StoragePipe.SHAPE,mask),null,0);
                    check(quads.stream().anyMatch(q->q.getFace()==dir), "Baked face " + port + " " + dir);
                    check(quads.stream().noneMatch(PipeProbe::lit), "Idle ports do not glow");
                    if (port!=PipePort.ANCHOR) {
                        int active=mask | (1 << (StoragePipe.LIGHT_SHIFT+dir.getIndex()));
                        check(renderer.getQuads(state.withProperty(StoragePipe.SHAPE,active),null,0).stream().anyMatch(PipeProbe::lit),
                                "Active signal survives baking " + dir);
                    }
                }
            }
        }
    }

    private static void junction(StoragePipe block, PipeModel renderer, TextureAtlasSprite strip) {
        int model = PipePort.INPUT.on(0,WEST.getIndex()) | PipePort.OUTPUT.on(0,EAST.getIndex())
                | PipePort.STORAGE.on(0,SOUTH.getIndex());
        int lights = 1 << WEST.getIndex() | 1 << EAST.getIndex();
        IExtendedBlockState state = (IExtendedBlockState) block.getDefaultState();
        List<float[]> areas = new ArrayList<>();
        int glowing = 0;
        for (BakedQuad quad : renderer.getQuads(state.withProperty(StoragePipe.SHAPE,
                model | (lights << StoragePipe.LIGHT_SHIFT)),null,0)) {
            if (quad.getFace()!=UP || quad.getSprite()!=strip) continue;
            if (lit(quad)) glowing++;
            float[] area = {1,1,0,0};
            for (int vertex=0;vertex<4;vertex++) {
                int i=vertex*quad.getFormat().getIntegerSize();
                float x=Float.intBitsToFloat(quad.getVertexData()[i]);
                float z=Float.intBitsToFloat(quad.getVertexData()[i+2]);
                area[0]=Math.min(area[0],x);
                area[1]=Math.min(area[1],z);
                area[2]=Math.max(area[2],x);
                area[3]=Math.max(area[3],z);
            }
            for (float[] prev : areas) {
                // FaceBakery's 90-degree rotations introduce float rounding at shared edges.
                float overlapX = Math.min(prev[2],area[2]) - Math.max(prev[0],area[0]);
                float overlapZ = Math.min(prev[3],area[3]) - Math.max(prev[1],area[1]);
                check(Math.min(overlapX,overlapZ) < 1e-6F, "No overlapping indicator faces at a junction");
            }
            areas.add(area);
        }
        check(areas.size()==4 && glowing==3, "Only the active arms and center are bright on a three-way junction");
    }

    private static TextureAtlasSprite sprite(ResourceLocation location) {
        TextureAtlasSprite sprite = new TextureAtlasSprite(location.toString()) {};
        sprite.setIconWidth(16);
        sprite.setIconHeight(16);
        sprite.initSprite(16,16,0,0,false);
        return sprite;
    }

    private static boolean lit(BakedQuad quad) {
        if (!quad.getFormat().hasUvOffset(1)) return false;
        int offset = quad.getFormat().getUvOffsetById(1) / 4;
        return quad.getVertexData()[offset] == 0x00F000F0;
    }
}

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
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.profiler.Profiler;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityFurnace;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.Vec3d;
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
        @Override public boolean isBlockModifiable(EntityPlayer player, BlockPos pos) { return true; }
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
        void tick(PipeTile... pipes) {
            time += 8;
            for (PipeTile pipe : pipes) pipe.update();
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
        Item input = new Item().setRegistryName("newearth:pipe_import_bus");
        Item output = new Item().setRegistryName("newearth:pipe_export_bus");
        Manufacturing.ITEMS.put(PipePort.INPUT.id, input);
        Manufacturing.ITEMS.put(PipePort.OUTPUT.id, output);
        Item ae = new Item().setRegistryName("appliedenergistics2:part").setHasSubtypes(true);
        check(PipePort.of(new ItemStack(input)) == PipePort.INPUT && PipePort.of(new ItemStack(output)) == PipePort.OUTPUT,
                "The two new items select opposite directions");
        check(PipePort.of(new ItemStack(ae,1,120)) == PipePort.ANCHOR && PipePort.of(new ItemStack(ae,1,220)) == PipePort.STORAGE
                && PipePort.of(new ItemStack(ae,1,440)) == PipePort.NONE, "Only AE2 storage buses and anchors are accepted");
        topology();
        interactions(ae);
        drawerBoundary();
        distribution();
        machines();
        recovery();
        models();
        Manufacturing.ITEMS.remove(PipePort.INPUT.id);
        Manufacturing.ITEMS.remove(PipePort.OUTPUT.id);
        System.out.println("Pipe transport and rendering: " + checks + " checks passed");
        return checks;
    }

    private static void topology() {
        check(!PIPE.isFullCube(PIPE.getDefaultState()) && !PIPE.isSealed(null, C, UP)
                && SEALED.isFullCube(SEALED.getDefaultState()) && SEALED.isSealed(null, C, UP), "Airtight casing remains solid");
        for (StoragePipe block : new StoragePipe[]{PIPE, SEALED}) {
            check(block.getBlockState().getValidStates().size() == 1 && block.getMetaFromState(block.getDefaultState()) == 0
                    && block.getStateFromMeta(0) == block.getDefaultState(), "One persistent block state per pipe");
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
        check(StoragePipe.selectedFace(UP, .5, .8, .05, false) == NORTH
                && StoragePipe.selectedFace(UP, .98, 1, .5, true) == EAST
                && StoragePipe.selectedFace(UP, .5, 1, .5, true) == UP, "Hidden side and center targeting");
        Grid g = new Grid();
        g.pipe(C.west(), PIPE);
        g.pipe(C, PIPE);
        g.pipe(C.east(), SEALED);
        check(StoragePipe.straightSide(StoragePipe.shape(g,C)).getAxis() == EnumFacing.Axis.X, "Straight mixed run");
        g.pipe(C.up(), PIPE);
        check(StoragePipe.straightSide(StoragePipe.shape(g,C)) == null, "Branch restores the core");
    }

    private static void interactions(Item ae) {
        Grid g = new Grid();
        PipeTile pipe = g.pipe(C, PIPE);
        EntityPlayer player = new EntityPlayer(g, new com.mojang.authlib.GameProfile(UUID.randomUUID(), "builder")) {
            @Override public boolean isCreative() { return false; }
            @Override public boolean isSpectator() { return false; }
        };
        ItemStack bus = new ItemStack(ae, 2, 220);
        player.setHeldItem(EnumHand.MAIN_HAND, bus);
        PlayerInteractEvent.RightClickBlock event = new PlayerInteractEvent.RightClickBlock(player, EnumHand.MAIN_HAND, C, UP, Vec3d.ZERO);
        StoragePipe.usePart(event);
        check(event.getUseBlock() == Event.Result.ALLOW && event.getUseItem() == Event.Result.DENY,
                "Storage bus placement goes to the pipe before AE2 item placement");
        event = new PlayerInteractEvent.RightClickBlock(player, EnumHand.MAIN_HAND, C.up(), UP, Vec3d.ZERO);
        StoragePipe.usePart(event);
        check(event.getUseBlock() == Event.Result.DEFAULT && event.getUseItem() == Event.Result.DEFAULT,
                "Normal AE2 item interaction is untouched away from pipes");
        for (int i = 0; i < 2; i++)
            PIPE.onBlockActivated(g,C,PIPE.getDefaultState(),player,EnumHand.MAIN_HAND,UP,.5F,.8F,.2F);
        check(pipe.part(NORTH) == PipePort.STORAGE && bus.getCount() == 1, "Installing twice on a hidden face costs one part");
        pipe.detach(NORTH);
        player.setHeldItem(EnumHand.MAIN_HAND, Manufacturing.own(PipePort.INPUT.id));
        PIPE.onBlockActivated(g,C,PIPE.getDefaultState(),player,EnumHand.MAIN_HAND,UP,.5F,.8F,.5F);
        check(player.getHeldItemMainhand().isEmpty() && pipe.part(UP) == PipePort.INPUT, "A survival mount consumes one item");
        pipe.keep(UP,new ItemStack(Items.COAL));
        player.setSneaking(true);
        player.setHeldItem(EnumHand.OFF_HAND, new ItemStack(Items.SHIELD));
        event = new PlayerInteractEvent.RightClickBlock(player, EnumHand.MAIN_HAND, C, UP, Vec3d.ZERO);
        StoragePipe.usePart(event);
        check(event.getUseBlock() == Event.Result.ALLOW, "Off-hand tools cannot block empty-hand removal");
        PIPE.onBlockActivated(g,C,PIPE.getDefaultState(),player,EnumHand.MAIN_HAND,UP,.5F,.8F,.5F);
        check(pipe.part(UP) == PipePort.NONE && pipe.pending(UP).isEmpty() && player.inventory.hasItemStack(Manufacturing.own(PipePort.INPUT.id))
                && g.dropped.size()==1 && g.dropped.get(0).getItem()==Items.COAL, "Dismount returns the port and releases a pending item once");
        g.dropped.clear();
        mount(pipe, EAST, PipePort.OUTPUT);
        mount(pipe, WEST, PipePort.INPUT);
        pipe.keep(WEST, new ItemStack(Items.GOLD_INGOT));
        PIPE.breakBlock(g,C,PIPE.getDefaultState());
        check(g.getTileEntity(C) == null && g.dropped.size() == 3 && g.dropped.stream().anyMatch(s->s.getItem()==Items.GOLD_INGOT)
                && g.dropped.stream().anyMatch(s->PipePort.of(s)==PipePort.INPUT)
                && g.dropped.stream().anyMatch(s->PipePort.of(s)==PipePort.OUTPUT), "Breaking a pipe returns its parts and pending item once");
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
        check(out.getStackInSlot(0).getCount() == 1 && branch.lights() != 0, "Full storage falls back to normal output");
        out.setStackInSlot(0,new ItemStack(Items.GOLD_INGOT,64));
        g.tick(a,b,c,branch);
        g.tick(a,b,c,branch);
        check(in.getStackInSlot(0).getCount() == 8 && a.lights() == 0 && b.lights() == 0
                && branch.lights() == 0, "No extraction or residual glow while blocked");
        g.unloaded = C.east();
        out.setStackInSlot(0,ItemStack.EMPTY);
        g.tick(a);
        check(in.getStackInSlot(0).getCount() == 8, "Partial network does not load chunks or divert to output");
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
        newearth.DisassemblyStationTile station = new newearth.DisassemblyStationTile();
        g.put(C.west(),station);
        pipe.detach(WEST);
        mount(pipe,WEST,PipePort.OUTPUT);
        g.tick(pipe);
        check(station.getStackInSlot(0).getItem()==Items.GOLD_INGOT && station.getStackInSlot(1).isEmpty()
                && furnace.getStackInSlot(2).getCount()==1, "A sided-only NewEarth station accepts items in its input slot");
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

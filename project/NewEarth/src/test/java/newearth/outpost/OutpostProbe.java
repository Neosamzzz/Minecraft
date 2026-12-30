package newearth.outpost;

import com.mojang.authlib.GameProfile;
import java.util.UUID;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.ClickType;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.items.*;

/** Runs in the existing manufacturing check, without a live player or a production save. */
public final class OutpostProbe {
    private static int checks;
    static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
        checks++;
    }
    public static int run() {
        TileEntity.register("newearth:order_filler", OrderFiller.class);
        TileEntity.register("newearth:vehicle_loader", VehicleLoader.class);
        TileEntity.register("newearth:power_panel", PowerPanel.class);
        TileEntity.register("newearth:sample_case", SampleCase.class);
        TileEntity.register("newearth:planet_projector", PlanetProjector.class);
        TileEntity.register("newearth:chunk_loader", ChunkLoader.class);
        batch();
        loader();
        power();
        display();
        chunks();
        handling();
        partialTransfer();
        fullOrder();
        return checks;
    }
    private static void partialTransfer() {
        class Dock extends newearth.scout.ScoutProbe.EmptyWorld {
            TileEntity installed;
            boolean dirty;
            @Override public boolean isBlockLoaded(BlockPos pos) { return true; }
            @Override public IBlockState getBlockState(BlockPos pos) { return Blocks.AIR.getDefaultState(); }
            @Override public TileEntity getTileEntity(BlockPos pos) { return installed; }
            @Override public void markChunkDirty(BlockPos pos, TileEntity te) { if (te == installed) dirty = true; }
        }
        Dock world = new Dock();
        EntityPlayer player = new EntityPlayer(world, new GameProfile(new UUID(5, 6), "dock")) {
            @Override public boolean isSpectator() { return false; }
            @Override public boolean isCreative() { return false; }
        };
        player.setPosition(.5, .5, .5);
        VehicleLoader machine = new VehicleLoader();
        world.installed = machine;
        machine.setWorld(world);
        machine.setPos(BlockPos.ORIGIN);
        machine.stock.setStackInSlot(0, new ItemStack(Items.DIAMOND, 40));
        OutpostMenu menu = new OutpostMenu(player, machine);
        for (int i = 0; i < 36; ++i) player.inventory.setInventorySlotContents(i, new ItemStack(Items.PAPER, 64));
        player.inventory.setInventorySlotContents(8, new ItemStack(Items.DIAMOND, 60));
        world.dirty = false;
        menu.slotClick(0, 0, ClickType.QUICK_MOVE, player);
        check(player.inventory.getStackInSlot(8).getCount() == 64 && machine.stock.getStackInSlot(0).getCount() == 36,
                "Only four diamonds fit");
        check(world.dirty, "A partial shift-click marks the machine for saving");
        VehicleLoader after = new VehicleLoader();
        after.readFromNBT(machine.writeToNBT(new NBTTagCompound()));
        check(after.stock.getStackInSlot(0).getCount() == 36, "Reload sees the remainder");
        world.installed = after;
        player.inventory.setItemStack(new ItemStack(Items.EMERALD, 10));
        menu.slotClick(1, 0, ClickType.PICKUP, player);
        check(player.inventory.getItemStack().getCount() == 10 && machine.stock.getStackInSlot(1).isEmpty(),
                "A replaced loader cannot take the cursor stack");
        player.inventory.setItemStack(ItemStack.EMPTY);
        menu.slotClick(0, 0, ClickType.PICKUP, player);
        check(player.inventory.getItemStack().isEmpty() && machine.stock.getStackInSlot(0).getCount() == 36,
                "A stale screen cannot take the old contents");
    }

    private static void fullOrder() {
        OrderFiller order = new OrderFiller();
        ItemStack iron = new ItemStack(Items.IRON_INGOT, 64);
        ItemStack gold = new ItemStack(Items.GOLD_INGOT, 64);
        check(order.configure(0, iron, 26 * 64) && order.configure(1, gold, 64), "A 27-slot order fits");
        for (int i = 0; i < 26; ++i) order.stock.setStackInSlot(i, iron.copy());
        order.stock.setStackInSlot(26, new ItemStack(Items.GOLD_INGOT, 32));
        order.stock.extractItem(0, 64, false);
        check(order.port.insertItem(0, gold, true).getCount() == 64, "Keep an empty slot for the missing iron");
        check(ItemHandlerHelper.insertItem(order.port, gold, false).getCount() == 32, "Top up the partial stack");
        check(ItemHandlerHelper.insertItem(order.port, iron, false).isEmpty() && order.ready
                && order.count(0) == 1664 && order.count(1) == 64, "All 27 slots can complete after manual removal");
    }

    private static void batch() {
        OrderFiller batch = new OrderFiller();
        ItemStack gold = new ItemStack(Items.GOLD_INGOT, 64);
        ItemStack tagged = new ItemStack(Items.GOLD_INGOT, 5).setStackDisplayName("Venus");
        check(!batch.configure(0,new ItemStack(Items.DIAMOND_SWORD),28),"unstackable batch capacity");
        check(batch.configure(0,gold,81) && batch.configure(1,tagged,2),"two variants");
        check(!batch.configure(2,gold,1),"duplicate filter");
        check(batch.port.insertItem(0,new ItemStack(Items.APPLE),false).getCount()==1,"reject wrong cargo");
        check(batch.port.insertItem(0,gold,true).isEmpty() && batch.empty(),"simulate without debit");
        check(batch.port.insertItem(0,gold,false).isEmpty() && !batch.ready,"incomplete");
        check(batch.port.extractItem(0,1,false).isEmpty(),"no premature extraction");
        check(!batch.configure(0,ItemStack.EMPTY,0),"protect in-flight order");
        check(ItemHandlerHelper.insertItemStacked(batch.port,gold,false).getCount()==47,"stop at quota");
        check(batch.count(0)==81 && batch.count(1)==0,"count exact item and NBT");
        OrderFiller next = new OrderFiller();
        next.readFromNBT(batch.writeToNBT(new NBTTagCompound()));
        check(next.count(0)==81 && !next.ready && next.wanted[1]==2,"resume partial order");
        check(next.port.insertItem(2,tagged,false).getCount()==3 && next.ready && next.power(EnumFacing.NORTH)==15,"ready signal");
        check(next.power(EnumFacing.DOWN)==0 && next.power(EnumFacing.UP)==0,"do not lock adjacent hoppers");
        check(!next.getUpdateTag().hasKey("Stock") && !next.getUpdateTag().hasKey("Filters"),"private inventories");
        check(next.port.extractItem(0,64,false).getCount()==64 && next.port.insertItem(0,gold,false).getCount()==64,"no refilling after unload");
        next.port.extractItem(1,64,false);
        next.port.extractItem(2,64,false);
        check(next.empty() && next.power(EnumFacing.DOWN)==0 && next.ready,"one order stays closed");
        batch.readFromNBT(next.writeToNBT(new NBTTagCompound()));
        check(batch.ready && batch.port.insertItem(0,gold,false).getCount()==64,"latch survives reload");
        OrderFiller tools = new OrderFiller();
        check(tools.configure(0,new ItemStack(Items.IRON_PICKAXE),2),"non-stackable batch");
        for (int i=0;i<2;i++) {
            check(ItemHandlerHelper.insertItemStacked(tools.port,new ItemStack(Items.IRON_PICKAXE),false).isEmpty(),"separate tool slot");
        }
        check(tools.ready && tools.count(0)==2,"tool order complete");
    }
    private static void loader() {
        VehicleLoader machine = new VehicleLoader();
        ItemStackHandler car = new ItemStackHandler(1);
        ItemStack stack = new ItemStack(Items.EMERALD,31).setStackDisplayName("cargo");
        check(machine.port.insertItem(0,stack,false).getCount()==31,"suspended input");
        machine.mode=VehicleLoader.LOAD;
        machine.port.insertItem(0,stack,false);
        check(machine.port.extractItem(0,1,false).isEmpty(),"load direction");
        car.setStackInSlot(0,new ItemStack(Items.PAPER));
        check(!machine.move(machine.stock,car) && machine.stock.getStackInSlot(0).getCount()==31,"full destination");
        car.setStackInSlot(0,ItemHandlerHelper.copyStackWithSize(stack,60));
        check(machine.move(machine.stock,car) && car.getStackInSlot(0).getCount()==64
                && machine.stock.getStackInSlot(0).getCount()==27,"partial destination");
        machine.mode=VehicleLoader.UNLOAD;
        VehicleLoader saved=new VehicleLoader();
        saved.readFromNBT(machine.writeToNBT(new NBTTagCompound()));
        check(saved.mode==VehicleLoader.UNLOAD && saved.move(car,saved.stock),"resume reverse transfer");
        check(saved.port.extractItem(0,64,false).getCount()==43 && car.getStackInSlot(0).getCount()==48,"item conservation");
    }
    private static void power() {
        PowerPanel panel=new PowerPanel();
        IEnergyStorage back=panel.socket(EnumFacing.SOUTH), out=panel.socket(EnumFacing.EAST);
        check(panel.socket(null)==null && panel.socket(EnumFacing.NORTH)==null,"no bypass");
        check(back.receiveEnergy(1000,true)==800 && back.getEnergyStored()==0,"simulated FE input");
        check(back.receiveEnergy(900,false)==800 && back.receiveEnergy(25,false)==0,"bounded input");
        check(out.receiveEnergy(1,false)==0 && back.extractEnergy(1,false)==0,"directional ports");
        check(out.extractEnergy(350,true)==350 && out.getEnergyStored()==800,"simulated output");
        panel.press(null,0);
        check(!out.canExtract() && out.extractEnergy(40,false)==0,"cached endpoint respects switch");
        panel.press(null,7);
        panel.press(null,0);
        check(out.extractEnergy(326,false)==326 && panel.socket(EnumFacing.DOWN).extractEnergy(89,false)==89,"two branches");
        PowerPanel loaded=new PowerPanel();
        loaded.readFromNBT(panel.writeToNBT(new NBTTagCompound()));
        NBTTagCompound screen=new NBTTagCompound();
        loaded.panel(null,screen);
        check(screen.getInteger("First")==3 && screen.getInteger("Stored")==385,"stored energy and priority");
    }
    private static void handling() {
        net.minecraft.block.state.IBlockState north = net.minecraft.init.Blocks.FURNACE.getDefaultState();
        net.minecraft.block.state.IBlockState east = north.withProperty(net.minecraft.block.BlockHorizontal.FACING, EnumFacing.EAST);
        net.minecraft.block.state.IBlockState air = net.minecraft.init.Blocks.AIR.getDefaultState();
        for (TileEntity tile : new TileEntity[] {new OrderFiller(), new VehicleLoader(), new PowerPanel(), new SampleCase(), new newearth.ManufacturingTile()}) {
            check(!tile.shouldRefresh(null, BlockPos.ORIGIN, north, east), "a wrench keeps the contents");
            check(tile.shouldRefresh(null, BlockPos.ORIGIN, north, air), "a removed machine is discarded");
        }
        net.minecraft.entity.player.EntityPlayer player = new net.minecraft.entity.player.EntityPlayer(newearth.scout.ScoutProbe.WORLD,
                new com.mojang.authlib.GameProfile(new java.util.UUID(1, 3), "probe")) {
            @Override public boolean isSpectator() { return false; }
            @Override public boolean isCreative() { return false; }
        };
        OrderFiller order = new OrderFiller();
        order.configure(0, new ItemStack(Items.GOLD_INGOT), 2);
        order.stock.setStackInSlot(0, new ItemStack(Items.GOLD_INGOT));
        order.stock.getStackInSlot(0).grow(1);
        new OutpostMenu(player, order).getSlot(0).onSlotChanged();
        check(order.ready, "a stack changed in place reaches the machine");
        VehicleLoader gone = new VehicleLoader();
        OutpostMenu open = new OutpostMenu(player, gone);
        player.inventory.setItemStack(new ItemStack(Items.EMERALD, 10));
        gone.invalidate();
        open.slotClick(0, 0, net.minecraft.inventory.ClickType.PICKUP, player);
        check(gone.empty() && player.inventory.getItemStack().getCount() == 10, "a removed machine takes no items");
    }
    private static void chunks() {
        ChunkLoader loader=new ChunkLoader();
        loader.setPos(new BlockPos(-1,70,33));
        check(loader.chunks().size()==9 && loader.chunks().iterator().next().equals(new net.minecraft.util.math.ChunkPos(-1,2)),
                "a new loader keeps 3x3 and its own chunk comes first");
        loader.radius=2;
        ChunkLoader copy=new ChunkLoader();
        copy.readFromNBT(loader.writeToNBT(new NBTTagCompound()));
        check(copy.radius==2 && copy.chunks().equals(loader.chunks()) && copy.chunks().size()==25,"loader range survives a restart");
        ChunkLoader.Directory index=new ChunkLoader.Directory("qa"), reloaded=new ChunkLoader.Directory("qa");
        index.add(-29,new BlockPos(5,70,5));
        index.add(-29,new BlockPos(900,70,5));
        index.add(0,BlockPos.ORIGIN);
        index.remove(0,BlockPos.ORIGIN);
        reloaded.readFromNBT(index.writeToNBT(new NBTTagCompound()));
        check(reloaded.entries.equals(index.entries) && reloaded.entries.keySet().equals(java.util.Collections.singleton(-29))
                && reloaded.entries.get(-29).size()==2,"planets to load after a restart");
    }
    private static void display() {
        SampleCase c=new SampleCase();
        c.sample=new ItemStack(Items.DYE,1,4).setStackDisplayName("sample");
        SampleCase copy=new SampleCase();
        copy.readFromNBT(c.writeToNBT(new NBTTagCompound()));
        check(ItemStack.areItemStacksEqual(c.sample,copy.sample),"specimen NBT");
        PlanetProjector planet=new PlanetProjector();
        planet.dimension=-28;
        planet.enabled=false;
        PlanetProjector replica=new PlanetProjector();
        replica.handleUpdateTag(planet.getUpdateTag());
        check(!replica.enabled && replica.dimension==-28,"projector visual sync");
        DockBeacon.Directory index=new DockBeacon.Directory("qa");
        index.entries.put(new BlockPos(160,145,-415),"Outer ring");
        DockBeacon.Directory reloaded=new DockBeacon.Directory("qa");
        reloaded.readFromNBT(index.writeToNBT(new NBTTagCompound()));
        check(index.entries.equals(reloaded.entries),"beacons beyond loaded chunks");
    }
}

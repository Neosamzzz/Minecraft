package newearth.outpost;

import net.minecraft.init.Items;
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
        batch();
        loader();
        power();
        display();
        handling();
        return checks;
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

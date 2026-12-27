package newearth.scout;

import java.util.*;
import com.mojang.authlib.GameProfile;
import net.minecraft.entity.player.*;
import net.minecraft.init.Items;
import net.minecraft.inventory.*;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.AxisAlignedBB;

/** The explorer car's stored state, trunk rule, hull collision and unfolding data. */
public final class ScoutProbe {
    public static final net.minecraft.world.World WORLD = new EmptyWorld();
    private static int checks;
    private static void check(boolean value, String label) { if (!value) throw new AssertionError(label); checks++; }

    public static net.minecraft.item.Item packedCar() { return PackedScout.ITEM; }

    public static int run() {
        state();
        trunk();
        olderTrunk();
        packing();
        hull();
        unfolding();
        return checks;
    }

    private static void state() {
        Rover car = new Rover(WORLD);
        check(car.energy() == Rover.CAPACITY && car.folded() && !car.expanded(), "A new car is charged and in its road form");
        car.charge(1234.5);
        car.odometer = 987.25;
        car.trunk.setInventorySlotContents(5, new ItemStack(Items.DIAMOND, 7));
        NBTTagCompound saved = new NBTTagCompound();
        car.writeEntityToNBT(saved);
        saved.setBoolean("FlightUpgrade", true);
        Rover again = new Rover(WORLD);
        again.readEntityFromNBT(saved);
        NBTTagCompound copy = new NBTTagCompound();
        again.writeEntityToNBT(copy);
        check(again.storedEnergy() == 1234.5 && again.odometer == 987.25 && copy.getBoolean("FlightUpgrade"),
                "Packing keeps charge, distance and the flight upgrade");
        ItemStack kept = again.trunk.getStackInSlot(5);
        check(kept.getItem() == Items.DIAMOND && kept.getCount() == 7, "Packing keeps the trunk");
        car.charge(-5);
        check(car.storedEnergy() == 0 && car.percent() == 0, "Charge never drops below zero");
        car.charge(1e9);
        check(car.storedEnergy() == Rover.CAPACITY && car.acceptCharge(100, true) == 0, "A full car takes no more power");
        saved.setInteger("PivotTick", 1 << 20);
        again.readEntityFromNBT(saved);
        check(again.expanded(), "A damaged unfolding value is limited to the flight form");
    }

    private static void olderTrunk() {
        NBTTagCompound saved = new NBTTagCompound(), cargo = new NBTTagCompound();
        net.minecraft.util.NonNullList<ItemStack> eighteen = net.minecraft.util.NonNullList.withSize(18, ItemStack.EMPTY);
        for (int i = 0; i < 18; i++) eighteen.set(i, new ItemStack(Items.COAL, i + 1));
        saved.setTag("Cargo", ItemStackHelper.saveAllItems(cargo, eighteen));
        Rover car = new Rover(WORLD);
        car.readEntityFromNBT(saved);
        check(car.trunk.getSizeInventory() == 54, "An older car opens the larger trunk");
        for (int i = 0; i < 18; i++) check(car.trunk.getStackInSlot(i).getCount() == i + 1, "Older cargo stays in slot " + i);
        car.trunk.setInventorySlotContents(53, new ItemStack(Items.DIAMOND, 3));
        NBTTagCompound again = new NBTTagCompound();
        car.writeEntityToNBT(again);
        Rover copy = new Rover(WORLD);
        copy.readEntityFromNBT(again);
        check(copy.trunk.getStackInSlot(53).getCount() == 3 && copy.trunk.getStackInSlot(17).getCount() == 18, "The last slot is packed with the car");
    }

    private static void packing() {
        Rover car = new Rover(WORLD);
        car.onGround = true;
        car.trunk.setInventorySlotContents(53, new ItemStack(Items.DIAMOND, 7));
        EntityPlayer player = new EntityPlayer(WORLD, new GameProfile(new UUID(1, 4), "probe")) {
            @Override public boolean isSpectator() { return false; }
            @Override public boolean isCreative() { return false; }
        };
        Container open = ((net.minecraft.world.IInteractionObject) car.trunk).createContainer(player.inventory, player);
        PackedScout.pack(car, player);
        Rover copy = new Rover(WORLD);
        copy.readEntityFromNBT(player.getHeldItemMainhand().getSubCompound("Scout"));
        check(car.isDead && copy.trunk.getStackInSlot(53).getCount() == 7, "The packed car holds the cargo");
        open.slotClick(53, 0, ClickType.PICKUP, player);
        check(player.inventory.getItemStack().isEmpty(), "A window left open cannot take the cargo twice");
        player.inventory.setItemStack(new ItemStack(Items.EMERALD, 5));
        open.slotClick(0, 0, ClickType.PICKUP, player);
        check(player.inventory.getItemStack().getCount() == 5 && car.trunk.isEmpty(), "A packed car takes no more cargo");
    }

    private static void trunk() {
        Rover car = new Rover(WORLD);
        check(car.trunk instanceof net.minecraft.world.IInteractionObject
                && ((net.minecraft.world.IInteractionObject) car.trunk).getGuiID().equals("minecraft:container"), "The trunk opens the ordinary chest screen");
        EntityPlayer player = new EntityPlayer(WORLD, new GameProfile(new UUID(1, 2), "probe")) {
            @Override public boolean isSpectator() { return false; }
            @Override public boolean isCreative() { return false; }
        };
        Container chest = ((net.minecraft.world.IInteractionObject) car.trunk).createContainer(player.inventory, player);
        check(chest.inventorySlots.size() == Cargo.SIZE + 36, "Trunk and player slots are all present");
        ItemStack packed = new ItemStack(PackedScout.ITEM), diamonds = new ItemStack(Items.DIAMOND, 3);
        for (int i = 0; i < Cargo.SIZE; i++) {
            Slot slot = chest.getSlot(i);
            check(slot.slotNumber == i && slot.getSlotIndex() == i && !slot.isItemValid(packed) && slot.isItemValid(diamonds),
                    "Trunk slot " + i + " refuses a packed car and takes cargo");
        }
        player.inventory.setItemStack(packed.copy());
        chest.slotClick(0, 0, ClickType.PICKUP, player);
        check(car.trunk.getStackInSlot(0).isEmpty() && player.inventory.getItemStack().getItem() == PackedScout.ITEM, "Clicking keeps the packed car in hand");
        player.inventory.setItemStack(ItemStack.EMPTY);
        player.inventory.setInventorySlotContents(0, packed.copy());
        chest.slotClick(3, 0, ClickType.SWAP, player);
        check(car.trunk.getStackInSlot(3).isEmpty() && player.inventory.getStackInSlot(0).getItem() == PackedScout.ITEM, "The number keys cannot swap one in");
        int hotbar = Cargo.SIZE + 27;
        chest.slotClick(hotbar, 0, ClickType.QUICK_MOVE, player);
        for (int i = 0; i < Cargo.SIZE; i++) check(car.trunk.getStackInSlot(i).isEmpty(), "Shift-click leaves trunk slot " + i + " empty");
        car.trunk.setInventorySlotContents(4, packed.copy());
        chest.slotClick(4, 0, ClickType.PICKUP, player);
        check(player.inventory.getItemStack().getItem() == PackedScout.ITEM && car.trunk.getStackInSlot(4).isEmpty(), "A car stored by an older version can still be taken out");
    }

    private static void hull() {
        List<AxisAlignedBB> ground = new ArrayList<>();
        for (int x = -8; x < 8; x++) for (int z = -8; z < 8; z++) ground.add(new AxisAlignedBB(x, 63, z, x + 1, 64, z + 1));
        Hull open = new Hull(ground, 0, 64, 0);
        for (int yaw = 0; yaw < 360; yaw += 15) check(!open.blocked(yaw), "Flat ground is clear at yaw " + yaw);
        open.move(0, -.5, .4, true, 1);
        check(open.grounded && Math.abs(open.dy) < 1e-6 && Math.abs(open.dz - .4) < 1e-6, "The car rolls on the ground without sinking");
        List<AxisAlignedBB> wall = new ArrayList<>(ground);
        for (int x = -8; x < 8; x++) for (int y = 64; y < 68; y++) wall.add(new AxisAlignedBB(x, y, 5, x + 1, y + 1, 6));
        Hull stopped = new Hull(wall, 0, 64, 0);
        check(!stopped.blocked(0), "The car starts clear of the wall");
        stopped.move(0, -.1, 4, true, 1);
        check(stopped.dz > 1 && stopped.dz < 1.6, "A wall stops the nose, not the middle of the car: " + stopped.dz);
        List<AxisAlignedBB> step = new ArrayList<>(ground);
        for (int x = -8; x < 8; x++) for (int z = 4; z < 8; z++) step.add(new AxisAlignedBB(x, 64, z, x + 1, 65, z + 1));
        Hull climb = new Hull(step, 0, 64, 0);
        check(!climb.blocked(0), "The car starts clear of the step");
        climb.move(0, -.1, 1.4, true, 1);
        check(climb.dy > .9 && climb.dz > 1.3, "One block is climbed: " + climb.dy);
        Hull inside = new Hull(Collections.singletonList(new AxisAlignedBB(-.5, 64.5, -.5, .5, 65.5, .5)), 0, 64, 0);
        check(inside.blocked(0) && inside.turn(0, 90) == 0, "A block in the cabin blocks placing and turning");
    }

    private static void unfolding() {
        check(Pivot.LAST > 0 && Pivot.forward.length == Pivot.envelope.length && Pivot.lift.length == Pivot.envelope.length, "Seat track and collision frames match");
        for (double[][] frame : Pivot.envelope) for (double[] part : frame)
            check(part[1] > 0 && part[3] > part[2] && part[5] > part[4], "Every collision box has a volume");
        for (int seat = 0; seat < 4; seat++) for (int tick = 1; tick <= Pivot.LAST; tick++)
            check(Math.abs(Pivot.height(seat, tick) - Pivot.height(seat, tick - 1)) < .2 && Math.abs(Pivot.offset(seat, tick) - Pivot.offset(seat, tick - 1)) < .2,
                    "Seat " + seat + " moves smoothly at tick " + tick);
        net.minecraft.util.math.Vec3d level = Atmosphere.pose(.4, 2, 1, 0, 0);
        check(Math.abs(level.x - .4) < 1e-9 && Math.abs(level.y - 2) < 1e-9 && Math.abs(level.z - 1) < 1e-9, "Level flight leaves the seats in place");
    }

    /** Just enough of a world to own a player. */
    public static class EmptyWorld extends net.minecraft.world.World {
        public EmptyWorld() {
            super(null, new net.minecraft.world.storage.WorldInfo(new net.minecraft.world.WorldSettings(0, net.minecraft.world.GameType.SURVIVAL, false, false,
                    net.minecraft.world.WorldType.FLAT), "probe"), new net.minecraft.world.WorldProviderSurface(), new net.minecraft.profiler.Profiler(), false);
        }
        @Override protected net.minecraft.world.chunk.IChunkProvider createChunkProvider() { return null; }
        @Override protected boolean isChunkLoaded(int x, int z, boolean empty) { return false; }
        @Override public net.minecraft.util.math.BlockPos getSpawnPoint() { return net.minecraft.util.math.BlockPos.ORIGIN; }
    }
}

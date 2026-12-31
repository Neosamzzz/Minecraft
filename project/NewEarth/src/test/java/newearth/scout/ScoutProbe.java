package newearth.scout;

import java.lang.reflect.Field;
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
        recovery();
        leavingOrbit();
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
        check(car.trunk.getSizeInventory() == 90, "An older car opens the larger trunk");
        for (int i = 0; i < 18; i++) check(car.trunk.getStackInSlot(i).getCount() == i + 1, "Older cargo stays in slot " + i);
        car.trunk.setInventorySlotContents(89, new ItemStack(Items.DIAMOND, 3));
        NBTTagCompound again = new NBTTagCompound();
        car.writeEntityToNBT(again);
        Rover copy = new Rover(WORLD);
        copy.readEntityFromNBT(again);
        check(copy.trunk.getStackInSlot(89).getCount() == 3 && copy.trunk.getStackInSlot(17).getCount() == 18, "The last slot is packed with the car");
    }

    private static void recovery() {
        EmptyWorld world = new EmptyWorld() {
            @Override public boolean spawnEntity(net.minecraft.entity.Entity entity) {
                return loadedEntityList.add(entity);
            }
        };
        EntityPlayer player = new EntityPlayer(world, new GameProfile(new UUID(3, 4), "recovery")) {
            @Override public boolean isSpectator() { return false; }
            @Override public boolean isCreative() { return false; }
        };
        Rover craft = new Rover(world);
        NBTTagCompound state = new NBTTagCompound();
        state.setBoolean("FlightUpgrade", true);
        state.setInteger("PivotTick", Pivot.LAST);
        state.setDouble("Energy", 0);
        state.setDouble("Meters", 125.5);
        craft.readEntityFromNBT(state);
        craft.trunk.setInventorySlotContents(89, new ItemStack(Items.DIAMOND, 7));
        player.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, new ItemStack(Items.IRON_SWORD));
        net.minecraft.util.DamageSource hit = net.minecraft.util.DamageSource.causePlayerDamage(player);
        check(craft.airborne() && !craft.attackEntityFrom(net.minecraft.util.DamageSource.FALL, 20), "Fall cannot dismantle");
        EntityPlayer rider = new EntityPlayer(world, new GameProfile(new UUID(5, 6), "rider")) {
            @Override public boolean isSpectator() { return false; }
            @Override public boolean isCreative() { return false; }
        };
        Rover occupied = new Rover(world);
        occupied.readEntityFromNBT(state);
        check(rider.startRiding(occupied, true), "Board aircraft");
        check(!occupied.attackEntityFrom(hit, 30) && !occupied.isDead, "Occupied craft protected");
        check(craft.attackEntityFrom(hit, 6) && !craft.isDead, "First strike");
        craft.ticksExisted += 12;
        check(craft.attackEntityFrom(hit, 6) && craft.isDead, "Second strike");
        check(!craft.attackEntityFrom(hit, 6) && world.loadedEntityList.size() == 1 && craft.trunk.isEmpty(), "One drop only");
        ItemStack item = ((net.minecraft.entity.item.EntityItem)world.loadedEntityList.get(0)).getItem();
        NBTTagCompound packed = item.getSubCompound("Scout");
        check(packed.getUniqueId("Vehicle").equals(craft.getUniqueID()) && packed.getBoolean("FlightUpgrade"), "Identity and upgrade");
        Rover copy = new Rover(world);
        copy.readEntityFromNBT(packed);
        check(copy.folded() && copy.energy() == 0 && copy.odometer == 125.5 && copy.trunk.getStackInSlot(89).getCount() == 7, "Road deploy and cargo");
        player.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, ItemStack.EMPTY);
        Rover direct = new Rover(world);
        direct.readEntityFromNBT(state);
        PackedScout.pack(direct, player);
        check(direct.isDead && player.getHeldItemMainhand().getItem() == PackedScout.ITEM, "Recover in midair");
    }

    private static void packing() {
        Rover car = new Rover(WORLD);
        car.onGround = true;
        car.trunk.setInventorySlotContents(53, new ItemStack(Items.DIAMOND, 7));
        EntityPlayer player = new EntityPlayer(WORLD, new GameProfile(new UUID(1, 4), "probe")) {
            @Override public boolean isSpectator() { return false; }
            @Override public boolean isCreative() { return false; }
        };
        Container open = new TrunkMenu(player, car.trunk);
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

    private static void leavingOrbit() {
        Rover car = new Rover(WORLD);
        car.setPosition(400, 30.5, -200);
        car.motionY = -3;
        car.fallDistance = 90;
        car.charge(4321);
        car.trunk.setInventorySlotContents(53, new ItemStack(Items.DIAMOND, 7));
        check(!OrbitReturn.below(car, 30), "A car above the line stays in orbit");
        car.setPosition(400, 29.5, -200);
        check(OrbitReturn.below(car, 30), "A car below the line is brought down");
        Rover down = OrbitReturn.copy(car, WORLD, 12.5, 71, 8.5);
        check(down.posX == 12.5 && down.posY == 71 && down.posZ == 8.5, "The car arrives at the chosen place");
        check(down.motionY == 0 && down.fallDistance == 0 && !down.flight.grounded == down.expanded(), "The car arrives at rest");
        check(down.storedEnergy() == 4321 && down.trunk.getStackInSlot(53).getCount() == 7 && down.getUniqueID().equals(car.getUniqueID()),
                "Charge, cargo and identity come down with the car");

        ServerWorld orbit = ServerWorld.create(0), planet = ServerWorld.create(90);
        Rover falling = new Rover(orbit);
        falling.setPosition(400, 29.5, -200);
        falling.trunk.setInventorySlotContents(53, new ItemStack(Items.DIAMOND, 7));
        orbit.loadedEntityList.add(falling);
        OrbitReturn.land(falling, orbit, planet);
        check(orbit.loadedEntityList.isEmpty() && falling.isDead, "Nothing is left in orbit for GC to send again");
        check(planet.loadedEntityList.size() == 1, "Exactly one car arrives");
        Rover landed = (Rover) planet.loadedEntityList.get(0);
        check(landed != falling && landed.world == planet && landed.posX == 400 && landed.posY == 91 && landed.posZ == -200,
                "An empty car lands on the surface below, not inside the rock");
        check(landed.trunk.getStackInSlot(53).getCount() == 7, "The cargo lands once, with the car");
        Rover twin = new Rover(orbit);
        twin.setUniqueId(landed.getUniqueID());
        orbit.loadedEntityList.add(twin);
        OrbitReturn.land(twin, orbit, planet);
        check(planet.loadedEntityList.size() == 2 && !planet.loadedEntityList.get(1).getUniqueID().equals(landed.getUniqueID()),
                "A car whose identity is already taken below still arrives");
    }

    /** Two server worlds without a server: only the entity list and a flat surface. */
    private static final class ServerWorld extends net.minecraft.world.WorldServer {
        private int surface;
        private ServerWorld() { super(null, null, null, 0, null); }
        static ServerWorld create(int surface) {
            try {
                Field access = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
                access.setAccessible(true);
                sun.misc.Unsafe unsafe = (sun.misc.Unsafe) access.get(null);
                ServerWorld world = (ServerWorld) unsafe.allocateInstance(ServerWorld.class);
                Class<?> base = net.minecraft.world.World.class;
                unsafe.putObject(world, unsafe.objectFieldOffset(base.getDeclaredField("loadedEntityList")), new ArrayList<>());
                unsafe.putObject(world, unsafe.objectFieldOffset(base.getDeclaredField("provider")), new net.minecraft.world.WorldProviderSurface());
                unsafe.putObject(world, unsafe.objectFieldOffset(base.getDeclaredField("rand")), new Random(1));
                world.surface = surface;
                return world;
            } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        }
        @Override public net.minecraft.world.chunk.Chunk getChunk(int x, int z) { return null; }
        @Override public int getHeight(int x, int z) { return surface; }
        @Override public int getHeight() { return 256; }
        @Override public void onEntityRemoved(net.minecraft.entity.Entity e) { }
        @Override public net.minecraft.entity.Entity getEntityFromUuid(UUID id) {
            for (net.minecraft.entity.Entity e : loadedEntityList) if (e.getUniqueID().equals(id)) return e;
            return null;
        }
        @Override public boolean spawnEntity(net.minecraft.entity.Entity e) { return getEntityFromUuid(e.getUniqueID()) == null && loadedEntityList.add(e); }
    }

    private static void trunk() {
        Rover car = new Rover(WORLD);
        EntityPlayer player = new EntityPlayer(WORLD, new GameProfile(new UUID(1, 2), "probe")) {
            @Override public boolean isSpectator() { return false; }
            @Override public boolean isCreative() { return false; }
        };
        Container chest = new TrunkMenu(player, car.trunk);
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
        player.inventory.setItemStack(ItemStack.EMPTY);
        Set<Long> places = new HashSet<>();
        for (Slot slot : chest.inventorySlots) {
            check(slot.xPos >= 8 && slot.xPos + 16 <= TrunkMenu.WIDTH - 8 && slot.yPos >= 18 && slot.yPos + 16 <= 214, "Slot " + slot.slotNumber + " is inside the window");
            check(places.add(slot.xPos * 1000L + slot.yPos), "Slot " + slot.slotNumber + " has its own place");
        }
        for (int i = 0; i < Cargo.SIZE - 1; i++) car.trunk.setInventorySlotContents(i, new ItemStack(Items.IRON_SWORD));
        player.inventory.setInventorySlotContents(0, diamonds.copy());
        chest.slotClick(hotbar, 0, ClickType.QUICK_MOVE, player);
        check(car.trunk.getStackInSlot(Cargo.SIZE - 1).getCount() == 3 && player.inventory.getStackInSlot(0).isEmpty(), "Shift-click reaches the last trunk slot");
        chest.slotClick(Cargo.SIZE - 1, 0, ClickType.QUICK_MOVE, player);
        check(car.trunk.getStackInSlot(Cargo.SIZE - 1).isEmpty() && player.inventory.getStackInSlot(8).getCount() == 3, "Shift-click takes it back");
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

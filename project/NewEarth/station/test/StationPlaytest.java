package newearth.preview;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;
import javax.imageio.ImageIO;
import micdoodle8.mods.galacticraft.api.GalacticraftRegistry;
import micdoodle8.mods.galacticraft.core.dimension.WorldProviderOverworldOrbit;
import micdoodle8.mods.galacticraft.core.tile.TileEntityScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.ClickType;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.Slot;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.ScreenShotHelper;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.WorldServer;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** Only loaded in the disposable, offline station test profile. No desktop input or window capture. */
@Mod(modid = "stationtest", name = "NewEarth Station Playtest", version = "1.0",
        clientSideOnly = true, dependencies = "required-after:stationvisit")
@Mod.EventBusSubscriber(modid = "stationtest")
public final class StationPlaytest {
    private static final Logger LOG = LogManager.getLogger("stationtest");
    private static final Path PROFILE = new java.io.File(".").toPath().toAbsolutePath().normalize();
    private static final Path OUTPUT = PROFILE.resolve("../../../build/checks/newearth/station/playtest").normalize();
    private static final Deque<String> queue = new ArrayDeque<>();
    private static final double[] times = new double[12000];
    private static int wait, attempts, frames;
    private static long last;
    private static String bench;
    private static volatile String fault;
    private static boolean entered;

    private static boolean allowed(Minecraft mc) {
        return Boolean.getBoolean("newearth.station.test") && StationPreview.running()
                && mc.world != null && mc.player != null && mc.world.provider instanceof WorldProviderOverworldOrbit
                && mc.isIntegratedServerRunning() && mc.getIntegratedServer() != null
                && StationPreview.SAVE.equals(mc.getIntegratedServer().getFolderName())
                && mc.gameDir.toPath().toAbsolutePath().normalize().equals(PROFILE)
                && PROFILE.endsWith("station-check") && Files.isRegularFile(PROFILE.resolve(".station-test"))
                && Files.isRegularFile(PROFILE.resolve(".isolated"));
    }

    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || wait-- > 0) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (!allowed(mc)) return;
        try {
            if (!entered) {
                entered = true;
                mc.gameSettings.pauseOnLostFocus = false;
                mc.gameSettings.hideGUI = true;
                wait = 210;
                return;
            }
            if (fault != null) throw new IllegalStateException(fault);
            if (bench != null) {
                Arrays.sort(times, 0, frames);
                double ms = Arrays.stream(times, 0, frames).sum();
                require(frames > 0, "No frames for " + bench);
                LOG.info(String.format(Locale.ROOT, "BENCH %s frames=%d fps=%.1f p95=%.1fms",
                        bench, frames, frames * 1000 / ms, times[frames * 95 / 100]));
                bench = null;
            }
            if (queue.isEmpty()) {
                Path jobs = PROFILE.resolve("steps.txt");
                if (!Files.isRegularFile(jobs)) {
                    wait = 8;
                    return;
                }
                queue.addAll(Files.readAllLines(jobs, StandardCharsets.UTF_8));
                Files.delete(jobs);
                Files.deleteIfExists(PROFILE.resolve("ready"));
                mc.player.inventory.currentItem = 8;
                mc.gameSettings.hideGUI = true;
            }
            String line = queue.getFirst();
            wait = 5;
            if (attempts == 0) LOG.info("STEP {}", line);
            if (step(mc, line.split(" "))) {
                attempts = 0;
                queue.removeFirst();
            } else if (++attempts > 140) {
                throw new IllegalStateException("Timeout at " + line + ", screen=" + mc.currentScreen);
            }
        } catch (Exception | LinkageError e) {
            LOG.error("STATION FAIL at " + queue.peekFirst(), e);
            queue.clear();
            fault = null;
            mc.shutdown();
        }
    }

    @SubscribeEvent public static void frame(TickEvent.RenderTickEvent event) {
        if (bench == null || event.phase != TickEvent.Phase.END) return;
        long now = System.nanoTime();
        if (last != 0 && frames < times.length) times[frames++] = (now - last) / 1e6;
        last = now;
    }

    private static void require(boolean ok, String what) {
        if (!ok) throw new IllegalStateException(what);
    }

    private static void server(Minecraft mc, Consumer<EntityPlayerMP> test) {
        IntegratedServer server = mc.getIntegratedServer();
        UUID id = mc.player.getUniqueID();
        server.addScheduledTask(() -> {
            try {
                EntityPlayerMP player = server.getPlayerList().getPlayerByUUID(id);
                require(StationPreview.running() && server.isSinglePlayer() && player != null
                        && player.world.provider instanceof WorldProviderOverworldOrbit
                        && StationPreview.SAVE.equals(server.getFolderName()), "Left isolated station");
                test.accept(player);
            } catch (RuntimeException | LinkageError e) {
                fault = e.toString();
            }
        });
        wait = 20;
    }

    private static BlockPos pos(String[] args) {
        return new BlockPos(Integer.parseInt(args[1]), Integer.parseInt(args[2]), Integer.parseInt(args[3]));
    }

    private static boolean step(Minecraft mc, String[] a) throws Exception {
        switch (a[0]) {
            case "go":
                mc.player.sendChatMessage("/tp @s " + String.join(" ", Arrays.copyOfRange(a, 2, 7)));
                wait = Integer.parseInt(a[1]);
                break;
            case "sky":
                mc.player.sendChatMessage("/neorbit " + a[1]);
                wait = 30;
                break;
            case "arrived":
                return !StationSky.travelling() && StationOrbit.view == OrbitSurface.parse(a[1]);
            case "bench":
                bench = a[1];
                frames = 0;
                last = 0;
                wait = 110;
                break;
            case "shot":
                require(a[1].matches("[a-z0-9_-]+"), "Unsafe screenshot name");
                ImageIO.write(ScreenShotHelper.createScreenshot(mc.displayWidth, mc.displayHeight, mc.getFramebuffer()),
                        "png", OUTPUT.resolve(a[1] + ".png").toFile());
                break;
            case "open":
                BlockPos p = pos(a);
                if (!mc.world.isBlockLoaded(p) || mc.world.getTileEntity(p) == null) return false;
                EnumFacing face = EnumFacing.valueOf(a[4]);
                mc.playerController.processRightClickBlock(mc.player, mc.world, p, face,
                        new Vec3d(p).add(.5, .5, .5).add(new Vec3d(face.getDirectionVec()).scale(.5)), EnumHand.MAIN_HAND);
                wait = 25;
                break;
            case "close":
                mc.player.closeScreen();
                break;
            case "page":
                if (!(mc.currentScreen instanceof StationDisplays.Pages)) return false;
                GuiScreen menu = mc.currentScreen;
                int n = Integer.parseInt(a[1]);
                click(menu, (menu.width - 288) / 2 + 15 + n % 3 * 90, (menu.height - 212) / 2 + 39 + n / 3 * 23);
                wait = 15;
                break;
            case "wall":
                return wall(mc, StationDisplays.valueOf(a[1]));
            case "lift":
                if (!(mc.currentScreen instanceof LiftScreen)) return false;
                GuiScreen lift = mc.currentScreen;
                click(lift, lift.width / 2, lift.height / 2 - 6);
                wait = 25;
                break;
            case "input":
                server(mc, player -> {
                    require(player.getPosition().getY() == 126, "Lift did not stop at Y126");
                    WorldServer world = player.getServerWorld();
                    BlockPos input = new BlockPos(0, 127, -8);
                    require(world.isBlockLoaded(input), "Freight intake unavailable");
                    IInventory inv = (IInventory) world.getTileEntity(input);
                    require(inv != null && inv.getStackInSlot(1).isEmpty(), "Intake occupied");
                    inv.setInventorySlotContents(1, new ItemStack(Items.IRON_INGOT, 18));
                    inv.markDirty();
                });
                break;
            case "delivered":
                server(mc, player -> {
                    WorldServer w = player.getServerWorld();
                    BlockPos input = new BlockPos(0, 127, -8);
                    require(w.isBlockLoaded(input) && ((IInventory) w.getTileEntity(input)).getStackInSlot(1).isEmpty(),
                            "Line did not drain");
                });
                break;
            case "bars":
                return bars(mc, a[1]);
            case "button":
                if (mc.currentScreen == null || !mc.currentScreen.getClass().getSimpleName().equals(a[1])) return false;
                GuiButton b = (GuiButton) field(mc.currentScreen, a[2]);
                if (!b.enabled || !b.visible) return false;
                click(mc.currentScreen, b.x + 4, b.y + 4);
                wait = 24;
                break;
            case "inventory":
                server(mc, player -> {
                    int total = player.inventory.mainInventory.stream().filter(StationPlaytest::isRailing)
                            .mapToInt(ItemStack::getCount).sum();
                    require(total == 16 && player.inventory.getItemStack().isEmpty(), "Expected 16 bars in inventory, got " + total);
                    LOG.info("FREIGHT 16 iron bars in player inventory, cursor empty");
                });
                break;
            case "rocket":
                server(mc, StationPlaytest::rocket);
                wait = 55;
                break;
            case "done":
                require(queue.size() == 1, "Unexpected commands after done");
                if (mc.currentScreen != null) mc.player.closeScreen();
                LOG.info("STATION PASS");
                if (a.length == 1) {
                    mc.gameSettings.hideGUI = false;
                    mc.shutdown();
                } else Files.createFile(PROFILE.resolve("ready"));
                break;
            default: throw new IllegalArgumentException(a[0]);
        }
        return true;
    }

    // UEL's search, ordering and GUI height may change. Resolve real slots and named
    // buttons after the monitor has synced, instead of replaying desktop coordinates.
    private static boolean isRailing(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() == Item.getItemFromBlock(Blocks.IRON_BARS);
    }

    private static boolean wall(Minecraft mc, StationDisplays page) {
        Object driver = null;
        for (int x = -4; x <= 4; ++x) for (int y = 179; y <= 183; ++y) {
            BlockPos p = new BlockPos(x, y, -11);
            if (!mc.world.isBlockLoaded(p)) return false;
            TileEntity cell = mc.world.getTileEntity(p);
            if (!(cell instanceof TileEntityScreen)) return false;
            TileEntityScreen screen = (TileEntityScreen) cell;
            if (driver == null) driver = screen.screen;
            if (driver == null || driver != screen.screen || !screen.isMultiscreen
                    || screen.screenOffsetx != 4 - x || screen.screenOffsetz != 183 - y
                    || GalacticraftRegistry.getGameScreen(screen.imageType) != page) return false;
        }
        TileEntity side = mc.world.getTileEntity(new BlockPos(-8, 180, -11));
        return side instanceof TileEntityScreen &&
                GalacticraftRegistry.getGameScreen(((TileEntityScreen) side).imageType) == StationDisplays.LIFT;
    }

    private static boolean bars(Minecraft mc, String mode) throws Exception {
        if (!(mc.currentScreen instanceof GuiContainer)) return false;
        GuiContainer gui = (GuiContainer) mc.currentScreen;
        ItemStack carried = mc.player.inventory.getItemStack();
        if (mode.equals("store")) {
            if (!isRailing(carried)) return false;
            require(carried.getCount() == 16, "Only " + carried.getCount() + " bars were extractable");
            for (Slot slot : gui.inventorySlots.inventorySlots) {
                if (slot.getClass().getSimpleName().equals("SlotPlayerInv") && !slot.getHasStack()) {
                    mc.playerController.windowClick(gui.inventorySlots.windowId, slot.slotNumber, 0, ClickType.PICKUP, mc.player);
                    wait = 16;
                    return true;
                }
            }
            throw new IllegalStateException("Player inventory full");
        }
        require(carried.isEmpty(), "Cursor occupied");
        for (Slot slot : gui.inventorySlots.inventorySlots) {
            if (!slot.getClass().getName().equals("appeng.client.me.SlotME") || !isRailing(slot.getStack())) continue;
            Object ae = slot.getClass().getMethod("getAEStack").invoke(slot);
            long count = (Long) ae.getClass().getMethod("getStackSize").invoke(ae);
            if (mode.equals("take") && count < 16) return false;
            if (mode.equals("order")) require(count == 0, "Use a fresh station for the freight case");
            click(gui, gui.getGuiLeft() + slot.xPos + 7, gui.getGuiTop() + slot.yPos + 7);
            wait = 22;
            return true;
        }
        return false;
    }

    private static Object field(Object target, String name) throws ReflectiveOperationException {
        java.lang.reflect.Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }

    private static void click(GuiScreen menu, int x, int y) throws ReflectiveOperationException {
        Method click = GuiScreen.class.getDeclaredMethod("func_73864_a", int.class, int.class, int.class);
        click.setAccessible(true);
        click.invoke(menu, x, y, 0);
    }

    private static void rocket(EntityPlayerMP player) {
        WorldServer world = player.getServerWorld();
        BlockPos pad = new BlockPos(38, 145, 319);
        require(world.isBlockLoaded(pad), "East pad unavailable");
        ItemStack old = player.getHeldItemMainhand();
        try {
            ItemStack rocket = new ItemStack(Item.REGISTRY.getObject(new ResourceLocation("newearth:tier10_rocket")));
            player.setHeldItem(EnumHand.MAIN_HAND, rocket);
            require(rocket.getItem().onItemUse(player, world, pad, EnumHand.MAIN_HAND, EnumFacing.UP, .5F, 1, .5F)
                    == net.minecraft.util.EnumActionResult.SUCCESS, "Could not place T10");
        } finally {
            player.setHeldItem(EnumHand.MAIN_HAND, old);
        }
    }
}

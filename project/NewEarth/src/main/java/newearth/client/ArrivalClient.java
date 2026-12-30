package newearth.client;

import java.io.IOException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.Side;
import newearth.dimension.ArrivalNetwork;
import newearth.dimension.EndDimension;

@Mod.EventBusSubscriber(modid = "newearth", value = Side.CLIENT)
public final class ArrivalClient extends ArrivalNetwork.ClientBridge {
    private static ArrivalNetwork.State pending;
    private static final ArrivalProgress progress = new ArrivalProgress();
    private static GuiScreen screen;
    private static int serverLevel, syncTicks;
    private static final GuiScreen CURTAIN = new Cover();

    @SubscribeEvent public static void travelSound(PlaySoundEvent event) {
        Minecraft mc = Minecraft.getMinecraft();
        // OTG emits effect 1032 after transfer, which vanilla maps to block.portal.travel.
        if (mc.world != null && EndDimension.isDestination(mc.world)
                && "minecraft:block.portal.travel".equals(event.getSound().getSoundLocation().toString()))
            event.setResultSound(null);
    }

    @Override public void receive(ArrivalNetwork.State state) {
        Minecraft.getMinecraft().addScheduledTask(() -> pending = state);
    }

    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.getConnection() == null || (mc.world != null && !EndDimension.isDestination(mc.world))) {
            pending = null; progress.reset(); serverLevel = 0; syncTicks = 0;
            // The curtain ignores the keyboard, so it must not stay behind outside the destination.
            if (screen != null && mc.currentScreen == screen || mc.currentScreen instanceof Cover) mc.displayGuiScreen(null);
            screen = null;
            ArrivalDistantLoading.stop();
            ArrivalMusic.leave();
            return;
        }
        if (mc.world != null && EndDimension.isDestination(mc.world)) {
            // GC waits for downward motion to close this screen, while arrival holds the player aloft.
            net.minecraft.client.gui.GuiScreen legacy = micdoodle8.mods.galacticraft.core.tick.TickHandlerClient.teleportingGui;
            micdoodle8.mods.galacticraft.core.tick.TickHandlerClient.teleportingGui = null;
            if (legacy != null && mc.currentScreen == legacy) mc.displayGuiScreen(null);
        }
        if (pending != null && mc.world != null && mc.player != null && mc.player.dimension == pending.dimension) {
            ArrivalNetwork.State state = pending;
            pending = null;
            serverLevel = state.loadLevel;
            if (progress.accept(state)) {
                ArrivalMusic.stage(progress.stage);
                if (progress.stage == ArrivalNetwork.POEM) {
                    final String id = progress.session;
                    screen = new ArrivalPoem(() -> {
                        // Vanilla invokes this callback and closes the GUI; no vanilla respawn packet is sent.
                        if (progress.finishPoem(id)) {
                            ArrivalNetwork.ready(id, false);
                            screen = new Waiting();
                        }
                    });
                } else if (progress.stage == ArrivalNetwork.WAIT) screen = new Waiting();
                else {
                    if (mc.currentScreen == screen || mc.currentScreen instanceof Cover) mc.displayGuiScreen(null);
                    screen = null;
                    if (progress.stage == ArrivalNetwork.LANDED) ArrivalDistantLoading.stop();
                }
            }
        }
        if (mc.world != null && mc.player != null && mc.player.dimension == mc.world.provider.getDimension()
                && (progress.stage < ArrivalNetwork.POEM || progress.stage == ArrivalNetwork.RELEASE)) {
            if (syncTicks++ % 40 == 0) ArrivalNetwork.requestSync();
        } else syncTicks = 0;
        if (progress.stage == ArrivalNetwork.WAIT && !progress.regionSent && progress.landing != null && mc.world != null
                && mc.world.isBlockLoaded(progress.landing) && !mc.world.isAirBlock(progress.landing.down())) {
            ArrivalNetwork.ready(progress.session, true);
            progress.regionSent = true;
        }
        if (progress.stage >= ArrivalNetwork.POEM && progress.stage < ArrivalNetwork.LANDED && mc.world != null) ArrivalDistantLoading.tick(serverLevel);
        if (progress.stage < ArrivalNetwork.POEM && mc.world != null && screen == null) screen = new Cover();
        if (screen != null && mc.world != null) {
            // The poem starts scrolling when it is first drawn, so it waits for the jump to end.
            GuiScreen shown = WarpTravel.covering() && screen instanceof ArrivalPoem ? CURTAIN : screen;
            if (mc.currentScreen != shown) mc.displayGuiScreen(shown);
        }
    }

    @SubscribeEvent public static void frame(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.END && progress.stage >= ArrivalNetwork.POEM && progress.stage < ArrivalNetwork.LANDED)
            ArrivalDistantLoading.frame();
    }

    private static class Cover extends GuiScreen {
        @Override public boolean doesGuiPauseGame() { return false; }
        @Override protected void keyTyped(char c, int key) throws IOException { }
        @Override public void drawScreen(int x, int y, float partial) {
            drawRect(0, 0, width, height, 0xFF000000);
        }
    }

    private static final class Waiting extends Cover {
        @Override public void drawScreen(int x, int y, float partial) {
            super.drawScreen(x, y, partial);
            drawCenteredString(fontRenderer, I18n.format("newearth.arrival.wait"), width / 2, height / 2 - 5, 0xFFFFFF);
        }
    }
}

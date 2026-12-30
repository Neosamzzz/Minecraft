package newearth.client;

import java.lang.reflect.Field;
import micdoodle8.mods.galacticraft.api.galaxies.CelestialBody;
import micdoodle8.mods.galacticraft.api.galaxies.GalaxyRegistry;
import micdoodle8.mods.galacticraft.api.galaxies.Moon;
import micdoodle8.mods.galacticraft.api.galaxies.Planet;
import micdoodle8.mods.galacticraft.api.galaxies.Satellite;
import micdoodle8.mods.galacticraft.api.galaxies.SolarSystem;
import micdoodle8.mods.galacticraft.api.prefab.entity.EntityAutoRocket;
import micdoodle8.mods.galacticraft.api.prefab.entity.EntitySpaceshipBase;
import micdoodle8.mods.galacticraft.api.world.IGalacticraftWorldProvider;
import micdoodle8.mods.galacticraft.core.GCFluids;
import micdoodle8.mods.galacticraft.core.GalacticraftCore;
import micdoodle8.mods.galacticraft.core.client.gui.screen.GuiCelestialSelection;
import micdoodle8.mods.galacticraft.core.client.gui.screen.GuiTeleporting;
import micdoodle8.mods.galacticraft.core.util.ConfigManagerCore;
import micdoodle8.mods.galacticraft.core.util.WorldUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiDownloadTerrain;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.Entity;
import net.minecraft.world.WorldProvider;
import net.minecraftforge.client.event.GuiOpenEvent;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.Side;
import newearth.EntityTier10Rocket;
import newearth.EntityTier7Rocket;
import newearth.EntityTier9Rocket;
import org.lwjgl.opengl.GL11;
import org.lwjgl.util.glu.Project;

/**
 * The outside view of a tier 7, 9 or 10 ship between two star systems. It only covers
 * the picture. The server transfers the crew at its usual time, whatever is on screen.
 */
@Mod.EventBusSubscriber(modid = "newearth", value = Side.CLIENT)
public final class WarpTravel extends newearth.JumpNetwork.ClientBridge {
    /** Show the destination even if its screen never reports that it is ready. */
    private static final double LIMIT = 25;
    private static final Field TARGET;
    static {
        try {
            TARGET = GuiTeleporting.class.getDeclaredField("targetDimensionID");
            TARGET.setAccessible(true);
        } catch (ReflectiveOperationException e) { throw new ExceptionInInitializerError(e); }
    }

    /** GC removes the ship when the star map opens. Keep the hull of the last ascent for the picture. */
    private static EntityAutoRocket ship;
    private static SolarSystem origin;
    private static int departed;
    private static long seen;
    private static Jump jump;
    /** The last flight the server announced, so a repeated message does not play it again. */
    private static long flight;

    private static final class Jump {
        final EntityAutoRocket hull;
        final WarpField field;
        final int target;
        final WarpCurve curve = new WarpCurve();
        final WarpClock clock = new WarpClock(System.nanoTime());
        Jump(EntityAutoRocket hull, int target) {
            this.hull = hull;
            this.target = target;
            field = hull instanceof EntityTier10Rocket ? WarpField.SINGULARITY
                    : hull instanceof EntityTier9Rocket ? WarpField.PLASMA : WarpField.STARSHIP;
        }
    }

    /** True while the jump hides the world completely. */
    static boolean covering() { return jump != null && jump.clock.leaving < 0; }

    /** Plays the jump of a tier 7, 9 or 10 ship on the spot. No ship, world or progress is involved. */
    public static boolean preview(int tier) {
        Minecraft mc = Minecraft.getMinecraft();
        if (jump != null || mc.world == null || !WarpField.ready()) return false;
        jump = new Jump(launched(mc.world, tier), mc.world.provider.getDimension());
        return true;
    }

    private static EntityAutoRocket launched(net.minecraft.world.World world, int tier) {
        EntityAutoRocket hull = tier == 10 ? new EntityTier10Rocket(world)
                : tier == 9 ? new EntityTier9Rocket(world) : new EntityTier7Rocket(world);
        hull.launchPhase = EntitySpaceshipBase.EnumLaunchPhase.LAUNCHED.ordinal();
        hull.fuelTank.setFluid(new FluidStack(GCFluids.fluidFuel, hull.fuelTank.getCapacity()));
        return hull;
    }

    @Override public void receive(newearth.JumpNetwork.Jump message, long received) {
        Minecraft.getMinecraft().addScheduledTask(() -> crew(message, received));
    }

    @Override public void seats(newearth.CrewSeats.Crew crew) {
        Minecraft.getMinecraft().addScheduledTask(() -> CrewView.seats(crew));
    }

    /** The pilot already watches the jump and only takes over the common start. The passengers begin here. */
    private static void crew(newearth.JumpNetwork.Jump message, long received) {
        Minecraft mc = Minecraft.getMinecraft();
        if (message.tier == 0) {
            if (jump != null && jump.clock.follows(message.id)) jump.clock.leave();
            return;
        }
        if (message.id == flight || mc.world == null) return;
        flight = message.id;
        if (jump == null) {
            if (ship == null) ship = launched(mc.world, message.tier);
            boolean here = mc.world.provider.getDimension() == message.origin;
            origin = system(message.origin, here ? mc.world.provider : null);
            depart(message.target, null);
        }
        if (jump != null && jump.target == message.target) jump.clock.join(message.id, received - message.late * 1_000_000L);
    }

    static SolarSystem system(CelestialBody body) {
        if (body instanceof Moon) body = ((Moon) body).getParentPlanet();
        if (body instanceof Satellite) body = ((Satellite) body).getParentPlanet();
        return body instanceof Planet ? ((Planet) body).getParentSolarSystem() : null;
    }

    private static SolarSystem system(int dimension, WorldProvider provider) {
        if (dimension == ConfigManagerCore.idDimensionOverworld) return system(GalacticraftCore.planetOverworld);
        CelestialBody body = GalaxyRegistry.getCelestialBodyFromDimensionID(dimension);
        // Station dimensions are created at run time and only their provider knows the body below.
        if (body == null) {
            if (provider == null) provider = WorldUtil.getProviderForDimensionClient(dimension);
            if (provider instanceof IGalacticraftWorldProvider) body = ((IGalacticraftWorldProvider) provider).getCelestialBody();
        }
        return system(body);
    }

    private static void depart(int target, WorldProvider provider) {
        EntityAutoRocket hull = ship;
        ship = null;
        SolarSystem destination = system(target, provider);
        if (jump != null || origin == null || destination == null || origin == destination || !WarpField.ready()) return;
        jump = new Jump(hull, target);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST) public static void chosen(GuiOpenEvent event) {
        if (ship == null || !(event.getGui() instanceof GuiTeleporting)) return;
        try {
            int target = TARGET.getInt(event.getGui());
            // GS shows the passengers this screen without a destination while their pilot is still choosing.
            if (target != Integer.MAX_VALUE) depart(target, null);
        } catch (IllegalAccessException e) { throw new IllegalStateException(e); }
    }

    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.getConnection() == null) {
            ship = null;
            jump = null;
            flight = 0;
            return;
        }
        if (mc.world == null || mc.player == null) return;
        int here = mc.world.provider.getDimension();
        Entity ridden = mc.player.getRidingEntity();
        if ((ridden instanceof EntityTier7Rocket || ridden instanceof EntityTier9Rocket) && ((EntityAutoRocket) ridden).getLaunched()) {
            ship = (EntityAutoRocket) ridden;
            departed = here;
            origin = system(here, mc.world.provider);
            seen = System.nanoTime();
        } else if (ship != null) {
            // A launch controller moves the whole crew without opening the star map.
            boolean recent = System.nanoTime() - seen < 5_000_000_000L;
            if (here != departed) {
                if (recent && !newearth.dimension.EndDimension.isDestinationId(here)) depart(here, mc.world.provider);
                ship = null;
            } else if (!recent && !(mc.currentScreen instanceof GuiCelestialSelection)) ship = null;
        }
        if (jump != null && jump.clock.leaving < 0 && (jump.clock.time >= LIMIT || jump.clock.time >= WarpCurve.READY && here == jump.target
                && !(mc.currentScreen instanceof GuiTeleporting) && !(mc.currentScreen instanceof GuiDownloadTerrain)))
            jump.clock.leave();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST) public static void frame(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.END || jump == null) return;
        Minecraft mc = Minecraft.getMinecraft();
        WarpClock clock = jump.clock;
        double step = clock.frame(System.nanoTime());
        if (WarpCurve.finished(clock.leaving)) {
            jump = null;
            return;
        }
        jump.curve.advance(clock.time, clock.leaving, step);
        draw(mc, jump);
    }

    private static void draw(Minecraft mc, Jump j) {
        WarpCurve c = j.curve;
        GlStateManager.matrixMode(GL11.GL_PROJECTION);
        GlStateManager.pushMatrix();
        GlStateManager.loadIdentity();
        Project.gluPerspective(62, (float) mc.displayWidth / Math.max(1, mc.displayHeight), .05F, 400);
        GlStateManager.matrixMode(GL11.GL_MODELVIEW);
        GlStateManager.pushMatrix();
        GlStateManager.loadIdentity();
        try {
            // Look a little past the hull, so the engines, the flank and the way ahead share the frame.
            GlStateManager.rotate(9, 1, 0, 0);
            GlStateManager.rotate(-15, 0, 1, 0);
            GlStateManager.disableDepth();
            j.field.draw(c, j.clock.time, c.opacity);
            hull(j, c);
        } finally {
            GlStateManager.matrixMode(GL11.GL_PROJECTION);
            GlStateManager.popMatrix();
            GlStateManager.matrixMode(GL11.GL_MODELVIEW);
            GlStateManager.popMatrix();
            GlStateManager.color(1, 1, 1, 1);
        }
    }

    private static void hull(Jump j, WarpCurve c) {
        if (c.size <= 0) return;
        RocketModel model = RocketModel.current(j.hull);
        double x = 4.2, y = -3.2, z = -19;
        if (j.field == WarpField.PLASMA) { x = 4.4; y = -3.9; z = -23; }
        if (j.field == WarpField.SINGULARITY) { x = 4.8; y = -4.3; z = -28; }
        float ticks = (float) (20 * j.clock.time + 6 * c.travel);
        double tremor = .05 * c.shake;
        GlStateManager.clear(GL11.GL_DEPTH_BUFFER_BIT);
        GlStateManager.enableDepth();
        GlStateManager.depthFunc(GL11.GL_LEQUAL);
        GlStateManager.depthMask(true);
        GlStateManager.disableBlend();
        GlStateManager.enableAlpha();
        GlStateManager.enableTexture2D();
        GlStateManager.color(1, 1, 1, 1);
        RenderHelper.enableStandardItemLighting();
        GlStateManager.enableRescaleNormal();
        GlStateManager.shadeModel(GL11.GL_SMOOTH);
        GlStateManager.pushMatrix();
        try {
            GlStateManager.translate(x + tremor * Math.sin(j.clock.time * 71), y + tremor * Math.sin(j.clock.time * 89 + 1), z - 14 * c.lead);
            // Models stand on their engines with the canopy towards +Z.
            GlStateManager.rotate(-90, 1, 0, 0);
            float scale = (float) (model.worldScale * c.size);
            GlStateManager.scale(scale, scale, scale);
            GlStateManager.translate(0, -model.length() / 2, 0);
            Minecraft.getMinecraft().getTextureManager().bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
            // Short jets while the drive charges, longer ones than in any ascent at the break-through.
            model.render(j.hull, ticks, .25F + 1.35F * (float) c.power);
            if (j.field == WarpField.STARSHIP && !ConfigManagerCore.disableSpaceshipParticles) plumes((float) c.power, ticks);
        } finally {
            GlStateManager.popMatrix();
            GlStateManager.shadeModel(GL11.GL_FLAT);
            GlStateManager.disableRescaleNormal();
            RenderHelper.disableStandardItemLighting();
        }
    }

    private static void plumes(float power, float ticks) {
        GlStateManager.disableLighting();
        GlStateManager.disableTexture2D();
        GlStateManager.disableAlpha();
        GlStateManager.disableCull();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE, GL11.GL_ZERO);
        GlStateManager.depthMask(false);
        Tessellator tessellator = Tessellator.getInstance();
        tessellator.getBuffer().begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        ShuttleExhaust.starship(tessellator.getBuffer(), power, ticks);
        tessellator.draw();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        GlStateManager.disableBlend();
        GlStateManager.depthMask(true);
        GlStateManager.enableCull();
        GlStateManager.enableAlpha();
        GlStateManager.enableTexture2D();
    }
}

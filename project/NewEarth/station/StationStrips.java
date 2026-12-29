package newearth.preview;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import newearth.outpost.PlanetProjector;
import micdoodle8.mods.galacticraft.core.blocks.BlockPanelLighting;
import micdoodle8.mods.galacticraft.core.client.render.tile.TileEntityArclampRenderer;
import micdoodle8.mods.galacticraft.core.client.render.tile.TileEntityPanelLightRenderer;
import micdoodle8.mods.galacticraft.core.dimension.WorldProviderOverworldOrbit;
import micdoodle8.mods.galacticraft.core.tile.TileEntityArclamp;
import micdoodle8.mods.galacticraft.core.tile.TileEntityPanelLight;
import micdoodle8.mods.galacticraft.planets.asteroids.client.render.tile.TileEntityShortRangeTelepadRenderer;
import micdoodle8.mods.galacticraft.planets.asteroids.tile.TileEntityShortRangeTelepad;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3i;
import net.minecraft.world.World;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import org.lwjgl.opengl.GL11;

/** GC's four quadrants touch on linear lights. Draw the same rectangle once,
 * without making the shader pipeline switch out of textured mode and back. */
public final class StationStrips extends TileEntityPanelLightRenderer {
    private static final StationStrips STRIPS = new StationStrips();
    private static TileEntitySpecialRenderer<TileEntityPanelLight> original;
    private static TileEntitySpecialRenderer<TileEntityArclamp> originalArc;
    private static final Map<TileEntityArclamp, Boolean> lampPower = new IdentityHashMap<>();
    private static boolean lampPass;
    private static final TileEntityArclampRenderer ARC = new TileEntityArclampRenderer() {
        @Override
        public void render(TileEntityArclamp tile, double x, double y, double z, float partial, int damage, float alpha) {
            if (damage >= 0 || StationSky.shadowPass()) {
                super.render(tile, x, y, z, partial, damage, alpha);
                return;
            }
            if (hidden(tile, partial)) return;
            lampPass = true;
            try {
                super.render(tile, x, y, z, partial, damage, alpha);
            } finally {
                lampPass = false;
            }
        }
    };

    // Only GC's lamp renderer calls these hooks. It still owns orientation,
    // model, switch brightness and geometry. A solid white texel makes the
    // glow the same colour without toggling the shader pipeline twice.
    public static void lampFace() {
        if (lampPass) STRIPS.bindWhite();
        else GlStateManager.disableTexture2D();
    }

    public static boolean lampEnabled(TileEntityArclamp lamp) {
        return lampPass ? lampPower.computeIfAbsent(lamp, TileEntityArclamp::getEnabled) : lamp.getEnabled();
    }

    private void bindWhite() {
        if (white == null) {
            white = new DynamicTexture(1, 1);
            white.getTextureData()[0] = 0xffffffff;
            white.updateDynamicTexture();
        }
        GlStateManager.bindTexture(white.getGlTextureId());
    }
    // GC lights the entire two-storey model from one point under its floor.
    // Lift only the block-light component for the installed pads, including
    // existing saves. No invisible light blocks or per-tick chunk updates.
    private static TileEntitySpecialRenderer<TileEntityShortRangeTelepad> originalPad;
    private static final Set<BlockPos> drawnPads = new HashSet<>();
    private static final TileEntityShortRangeTelepadRenderer PAD = new TileEntityShortRangeTelepadRenderer() {
        @Override public void render(TileEntityShortRangeTelepad tile, double x, double y, double z,
                                     float partial, int damage, float alpha) {
            float u = OpenGlHelper.lastBrightnessX, v = OpenGlHelper.lastBrightnessY;
            boolean visiblePass = damage < 0 && !StationSky.shadowPass();
            boolean fill = visiblePass && u < 208 && StationServices.original(tile);
            if (fill) OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 208, v);
            try {
                super.render(tile, x, y, z, partial, damage, alpha);
                if (visiblePass) drawnPads.add(tile.getPos());
            } finally {
                if (fill) OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, u, v);
            }
        }
    };

    static void beginFrame() {
        drawnPads.clear();
        projections.clear();
        camera = null;
    }

    // The tile can already be ticking (and emitting particles) while a
    // section's render list still omits it. Keep GC in charge of the model.
    // No second pass for a pad drawn normally, no chunk loads or light edits.
    static void missingPads(World world, float partial, double x, double y, double z) {
        if (originalPad == null || StationSky.shadowPass()) return;
        for (BlockPos p : StationPlan.Directory.arrivals.keySet()) {
            if (p.distanceSqToCenter(x, y, z) > 32 * 32 || drawnPads.contains(p)
                    || !world.isBlockLoaded(p)) continue;
            TileEntity te = world.getTileEntity(p);
            if (!(te instanceof TileEntityShortRangeTelepad) || te.isInvalid() || !StationServices.original(te)) continue;
            if (!camera().isBoundingBoxInFrustum(te.getRenderBoundingBox()) || hidden(te, partial, 1.5, 1.65)) continue;
            float u = OpenGlHelper.lastBrightnessX, v = OpenGlHelper.lastBrightnessY;
            GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
            try {
                GlStateManager.enableDepth();
                GlStateManager.depthFunc(GL11.GL_LEQUAL);
                GlStateManager.enableTexture2D();
                GlStateManager.color(1, 1, 1, 1);
                TileEntityRendererDispatcher.instance.render(te, partial, -1);
            } finally {
                OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, u, v);
                GL11.glPopAttrib();
            }
        }
    }
    private final Map<TileEntityPanelLight, Boolean> enabled = new IdentityHashMap<>();
    private static final Map<TileEntity, Boolean> occlusion = new IdentityHashMap<>();
    private static double eyeX, eyeY, eyeZ;
    private static Frustum camera;
    private DynamicTexture white;
    static final List<PlanetProjector> projections = new ArrayList<>();
    private static TileEntitySpecialRenderer<PlanetProjector> projector;
    private static final TileEntitySpecialRenderer<PlanetProjector> TABLE =
            new TileEntitySpecialRenderer<PlanetProjector>() {
        @Override public void render(PlanetProjector te, double x, double y, double z, float partial, int damage, float alpha) {
            TileEntity tile = te;
            boolean chart = StationOrbit.CHART.equals(tile.getPos()) && StationOrbit.chartInstalled;
            // A projection cannot cast a shadow. Test the entire rotating globe and its
            // orbit, not the projector block hidden under the glass table.
            if (damage >= 0 || StationSky.shadowPass()
                    || hidden(te, partial, chart ? 2.55 : 1.56, chart ? 2.3 : 1.2)) return;
            if (!projections.contains(te)) projections.add(te);
            if (!chart) {
                projector.render(te, x, y, z, partial, damage, alpha);
                return;
            }
            GlStateManager.pushMatrix();
            try {
                GlStateManager.translate(x + .5, y + .52, z + .5);
                GlStateManager.scale(1.95, 1.95, 1.95);
                projector.render(te, -.5, -.52, -.5, partial, damage, alpha);
            } finally {
                GlStateManager.popMatrix();
            }
        }
    };

    static void install(boolean orbit) {
        // Called at the end of the client tick. Redstone advances per tick,
        // whereas each shadow and colour pass used to probe up to 30 neighbours.
        STRIPS.enabled.clear();
        lampPower.clear();
        occlusion.clear();
        if (orbit == (original != null)) return;
        TileEntitySpecialRenderer<TileEntityPanelLight> current =
                TileEntityRendererDispatcher.instance.getRenderer(TileEntityPanelLight.class);
        TileEntitySpecialRenderer<TileEntityArclamp> arc =
                TileEntityRendererDispatcher.instance.getRenderer(TileEntityArclamp.class);
        TileEntitySpecialRenderer<TileEntityShortRangeTelepad> pad =
                TileEntityRendererDispatcher.instance.getRenderer(TileEntityShortRangeTelepad.class);
        if (orbit) {
            if (current == null || current.getClass() != TileEntityPanelLightRenderer.class) return;
            original = current;
            projector = TileEntityRendererDispatcher.instance.getRenderer(PlanetProjector.class);
            if (projector != null) ClientRegistry.bindTileEntitySpecialRenderer(PlanetProjector.class, TABLE);
            ClientRegistry.bindTileEntitySpecialRenderer(TileEntityPanelLight.class, STRIPS);
            if (arc != null && arc.getClass() == TileEntityArclampRenderer.class) {
                originalArc = arc;
                ClientRegistry.bindTileEntitySpecialRenderer(TileEntityArclamp.class, ARC);
            }
            if (pad != null && pad.getClass() == TileEntityShortRangeTelepadRenderer.class) {
                originalPad = pad;
                ClientRegistry.bindTileEntitySpecialRenderer(TileEntityShortRangeTelepad.class, PAD);
            }
        } else {
            if (projector != null && TileEntityRendererDispatcher.instance.<PlanetProjector>getRenderer(PlanetProjector.class) == TABLE)
                ClientRegistry.bindTileEntitySpecialRenderer(PlanetProjector.class, projector);
            projector = null;
            if (arc == ARC && originalArc != null)
                ClientRegistry.bindTileEntitySpecialRenderer(TileEntityArclamp.class, originalArc);
            originalArc = null;
            if (pad == PAD && originalPad != null)
                ClientRegistry.bindTileEntitySpecialRenderer(TileEntityShortRangeTelepad.class, originalPad);
            originalPad = null;
            if (current == STRIPS) ClientRegistry.bindTileEntitySpecialRenderer(TileEntityPanelLight.class, original);
            if (STRIPS.white != null) {
                STRIPS.white.deleteGlTexture();
                STRIPS.white = null;
            }
            original = null;
        }
    }

    private static Frustum camera() {
        if (camera == null) {
            camera = new Frustum();
            camera.setPosition(TileEntityRendererDispatcher.staticPlayerX,
                    TileEntityRendererDispatcher.staticPlayerY, TileEntityRendererDispatcher.staticPlayerZ);
        }
        return camera;
    }

    // Require a solid floor or wall across the entire projected fixture.
    // A view through a cutout, a window or a gap remains visible.
    static boolean hidden(TileEntity tile, float partial) {
        return hidden(tile, partial, .5, .55);
    }

    private static boolean hidden(TileEntity tile, float partial, double height, double radius) {
        Minecraft mc = Minecraft.getMinecraft();
        World world = tile.getWorld();
        if (!StationPreview.running() || world == null || world != mc.world || mc.player == null
                || !(world.provider instanceof WorldProviderOverworldOrbit)
                || mc.getRenderViewEntity() != mc.player || mc.gameSettings.thirdPersonView != 0
                || mc.player.isRiding() || mc.player.isPlayerSleeping() || StationSky.shadowPass()) return false;
        BlockPos pos = tile.getPos();
        // Actinium can submit a whole 16-block section for one visible corner.
        // Check the complete fixture before a wall trace. The camera changes
        // with yaw even when the player's feet have not moved.
        double cx = pos.getX() + .5, cy = pos.getY() + height, cz = pos.getZ() + .5;
        double r = radius + .25;
        if (!camera().isBoxInFrustum(cx - r, cy - r, cz - r, cx + r, cy + r, cz + r)) return true;
        double x = mc.player.lastTickPosX + (mc.player.posX - mc.player.lastTickPosX) * partial;
        double y = mc.player.lastTickPosY + (mc.player.posY - mc.player.lastTickPosY) * partial + mc.player.getEyeHeight();
        double z = mc.player.lastTickPosZ + (mc.player.posZ - mc.player.lastTickPosZ) * partial;
        // A wall test covers the entire fixture, independent of camera yaw.
        // Reuse it within this tick only while the eye stays in the same place.
        if (x != eyeX || y != eyeY || z != eyeZ) {
            occlusion.clear();
            eyeX = x;
            eyeY = y;
            eyeZ = z;
        }
        Boolean previous = occlusion.get(tile);
        if (previous != null) return previous;
        double dx = cx - x, dy = cy - y, dz = cz - z;
        double d = Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz)));
        if (!(d >= 5 && d <= 512)) return false;
        boolean blocked = d == Math.abs(dx) ? covered(world, 0, x, y, z, dx, dy, dz, radius)
                : d == Math.abs(dy) ? covered(world, 1, y, z, x, dy, dz, dx, radius)
                : covered(world, 2, z, x, y, dz, dx, dy, radius);
        occlusion.put(tile, blocked);
        return blocked;
    }

    // Intersect the sight cone with block-centre planes along its longest
    // axis. Allow for the full fixture and 0.25 blocks for camera bob.
    private static boolean covered(World world, int axis, double eye, double u, double v,
                                   double delta, double du, double dv, double radius) {
        int step = delta > 0 ? 1 : -1;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int plane = (int) Math.floor(eye) + step; ; plane += step) {
            double t = (plane + .5 - eye) / delta;
            if (t >= 1 - Math.max(1, radius + .25) / Math.abs(delta)) return false;
            double a = u + du * t, b = v + dv * t;
            int midA = (int) Math.floor(a), midB = (int) Math.floor(b);
            if (!solid(world, at, axis, plane, midA, midB)) continue;
            double padding = (.25 + (radius - .25) * t) / (1 - (radius + .25) / Math.abs(delta));
            double ra = padding * (1 + Math.abs(du / delta));
            double rb = padding * (1 + Math.abs(dv / delta));
            boolean blocked = true;
            for (int i = (int) Math.floor(a - ra); blocked && i <= a + ra; i++) {
                for (int j = (int) Math.floor(b - rb); j <= b + rb; j++) {
                    if (i == midA && j == midB) continue;
                    if (!solid(world, at, axis, plane, i, j)) {
                        blocked = false;
                        break;
                    }
                }
            }
            if (blocked) return true;
        }
    }

    private static boolean solid(World world, BlockPos.MutableBlockPos pos, int axis, int plane, int a, int b) {
        if (axis == 0) pos.setPos(plane, a, b);
        else if (axis == 1) pos.setPos(b, plane, a);
        else pos.setPos(a, b, plane);
        if (!world.isBlockLoaded(pos, false)) return false;
        IBlockState state = world.getBlockState(pos);
        return state.isOpaqueCube() && state.isFullCube();
    }

    private static int blend(int from, int to, double t) {
        int rgb = 0;
        for (int shift = 0; shift <= 16; shift += 8) {
            int a = from >> shift & 255, b = to >> shift & 255;
            rgb |= (int) (a + (b - a) * t) << shift;
        }
        return rgb;
    }

    @Override
    public void render(TileEntityPanelLight tile, double x, double y, double z, float partial, int damage, float alpha) {
        if (!StationPreview.running() || damage >= 0 || tile.getClass() != TileEntityPanelLight.class
                || !tile.hasWorld() || !(tile.getWorld().provider instanceof WorldProviderOverworldOrbit)) {
            super.render(tile, x, y, z, partial, damage, alpha);
            return;
        }
        BlockPanelLighting.PanelType type = tile.getType();
        // Old pylons used the unlit back of a diagonal light as their screen.
        // The name card is drawn in StationPreview. Keep GC's solid casing and
        // light level, but do not draw four decorative quads inside the wall.
        if (type == BlockPanelLighting.PanelType.SFDIAG && StationDisplays.named(tile)) return;
        if (type != BlockPanelLighting.PanelType.LINEAR || (tile.meta & 7) >= 6) {
            super.render(tile, x, y, z, partial, damage, alpha);
            return;
        }
        EnumFacing face = EnumFacing.byIndex(tile.meta & 7);
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.player != null && mc.getRenderViewEntity() == mc.player && mc.gameSettings.thirdPersonView == 0
                && !mc.player.isRiding() && !mc.player.isPlayerSleeping() && !StationSky.shadowPass()
                && (x + .5) * face.getXOffset() + (y + .5 - mc.player.getEyeHeight()) * face.getYOffset()
                + (z + .5) * face.getZOffset() > 1) return;
        if (hidden(tile, partial)) return;
        Vec3i n = face.getDirectionVec();
        Vec3i u = (face.getAxis() == EnumFacing.Axis.X ? EnumFacing.SOUTH : EnumFacing.EAST).getDirectionVec();
        Vec3i v = n.crossProduct(u);
        boolean rotated = (tile.meta & 8) != 0;
        double a = rotated ? .14 : .42, b = rotated ? .42 : .14;
        x += .5 + .51 * n.getX();
        y += .5 + .51 * n.getY();
        z += .5 + .51 * n.getZ();
        int color = enabled.computeIfAbsent(tile, TileEntityPanelLight::getEnabled) ? tile.color : 0x181818;
        // Before a jump the white corridor strips turn blue. Coloured ones keep their meaning.
        double alert = StationSky.voyage == null ? 0 : StationSky.voyage.alert;
        if (alert > 0 && Math.min(color >> 16 & 255, Math.min(color >> 8 & 255, color & 255)) > 0x80)
            color = blend(color, 0x3f8cff, alert);
        GlStateManager.disableLighting();
        bindWhite();
        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();
        buf.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX_LMAP_COLOR);
        for (int i = 0; i < 4; i++) {
            double du = i == 1 || i == 2 ? a : -a, dv = i < 2 ? -b : b;
            buf.pos(x + du * u.getX() + dv * v.getX(), y + du * u.getY() + dv * v.getY(),
                    z + du * u.getZ() + dv * v.getZ())
                    .tex(.5, .5).lightmap(240, 240)
                    .color(color >> 16 & 255, color >> 8 & 255, color & 255, 255).endVertex();
        }
        tess.draw();
        GlStateManager.enableLighting();
    }
}

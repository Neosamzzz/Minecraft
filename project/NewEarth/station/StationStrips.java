package newearth.preview;

import java.util.IdentityHashMap;
import java.util.Map;
import micdoodle8.mods.galacticraft.core.blocks.BlockPanelLighting;
import micdoodle8.mods.galacticraft.core.client.render.tile.TileEntityPanelLightRenderer;
import micdoodle8.mods.galacticraft.core.dimension.WorldProviderOverworldOrbit;
import micdoodle8.mods.galacticraft.core.tile.TileEntityPanelLight;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.Vec3i;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import org.lwjgl.opengl.GL11;

/** GC's four quadrants touch on linear lights. Draw the same rectangle once,
 * without making the shader pipeline switch out of textured mode and back. */
final class StationStrips extends TileEntityPanelLightRenderer {
    private static final StationStrips STRIPS = new StationStrips();
    private static TileEntitySpecialRenderer<TileEntityPanelLight> original;
    private final Map<TileEntityPanelLight, Boolean> enabled = new IdentityHashMap<>();
    private DynamicTexture white;

    static void install(boolean orbit) {
        // Called at the end of the client tick. Redstone advances per tick,
        // whereas each shadow and colour pass used to probe up to 30 neighbours.
        STRIPS.enabled.clear();
        if (orbit == (original != null)) return;
        TileEntitySpecialRenderer<TileEntityPanelLight> current =
                TileEntityRendererDispatcher.instance.getRenderer(TileEntityPanelLight.class);
        if (orbit) {
            if (current == null || current.getClass() != TileEntityPanelLightRenderer.class) return;
            original = current;
            ClientRegistry.bindTileEntitySpecialRenderer(TileEntityPanelLight.class, STRIPS);
        } else {
            if (current == STRIPS) ClientRegistry.bindTileEntitySpecialRenderer(TileEntityPanelLight.class, original);
            if (STRIPS.white != null) {
                STRIPS.white.deleteGlTexture();
                STRIPS.white = null;
            }
            original = null;
        }
    }

    @Override
    public void render(TileEntityPanelLight tile, double x, double y, double z, float partial, int damage, float alpha) {
        if (!StationPreview.running() || damage >= 0 || tile.getClass() != TileEntityPanelLight.class
                || !tile.hasWorld() || !(tile.getWorld().provider instanceof WorldProviderOverworldOrbit)
                || tile.getType() != BlockPanelLighting.PanelType.LINEAR || (tile.meta & 7) >= 6) {
            super.render(tile, x, y, z, partial, damage, alpha);
            return;
        }
        if (white == null) {
            white = new DynamicTexture(1, 1);
            white.getTextureData()[0] = 0xffffffff;
            white.updateDynamicTexture();
        }
        EnumFacing face = EnumFacing.byIndex(tile.meta & 7);
        Vec3i n = face.getDirectionVec();
        Vec3i u = (face.getAxis() == EnumFacing.Axis.X ? EnumFacing.SOUTH : EnumFacing.EAST).getDirectionVec();
        Vec3i v = n.crossProduct(u);
        boolean rotated = (tile.meta & 8) != 0;
        double a = rotated ? .14 : .42, b = rotated ? .42 : .14;
        x += .5 + .51 * n.getX();
        y += .5 + .51 * n.getY();
        z += .5 + .51 * n.getZ();
        int color = enabled.computeIfAbsent(tile, TileEntityPanelLight::getEnabled) ? tile.color : 0x181818;
        GlStateManager.disableLighting();
        GlStateManager.bindTexture(white.getGlTextureId());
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

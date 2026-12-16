package newearth.client;

import newearth.EntityTier10Rocket;
import newearth.EntityTier9Rocket;
import newearth.EntityTier7Rocket;
import micdoodle8.mods.galacticraft.api.prefab.entity.EntityAutoRocket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.culling.ICamera;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.fml.client.registry.RenderingRegistry;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.lwjgl.opengl.GL11;

/** Shared flight attitude for Discovery and the two ExtraPlanets hulls. */
@SideOnly(Side.CLIENT)
public final class RocketRenderer extends Render<EntityAutoRocket> {
    private final String registryName;
    private final boolean tier10;
    private Object model;

    public static void register() {
        RenderingRegistry.registerEntityRenderingHandler(EntityTier9Rocket.class, manager -> new RocketRenderer(manager, "rocket_t9_new", false));
        RenderingRegistry.registerEntityRenderingHandler(EntityTier10Rocket.class, manager -> new RocketRenderer(manager, "rocket_t10_new", true));
        RenderingRegistry.registerEntityRenderingHandler(EntityTier7Rocket.class, manager -> new RocketRenderer(manager, null, false));
    }

    private RocketRenderer(RenderManager manager, String registryName, boolean tier10) {
        super(manager);
        this.registryName = registryName;
        this.tier10 = tier10;
        shadowSize = 2F;
    }

    private void updateModel() throws ReflectiveOperationException {
        if (model != null) return;
        Class<?> utilities = Class.forName("com.mjr.mjrlegendslib.util.ModelUtilities");
        model = utilities.getMethod("getModelFromRegistry", String.class, String.class)
                .invoke(null, "extraplanets:", registryName);
    }

    private void drawModel() throws ReflectiveOperationException {
        Class<?> utilities = Class.forName("com.mjr.mjrlegendslib.util.ModelUtilities");
        utilities.getMethod("drawBakedModel", net.minecraft.client.renderer.block.model.IBakedModel.class)
                .invoke(null, model);
    }

    @Override protected ResourceLocation getEntityTexture(EntityAutoRocket entity) {
        return TextureMap.LOCATION_BLOCKS_TEXTURE;
    }

    @Override public void doRender(EntityAutoRocket entity, double x, double y, double z, float entityYaw, float partialTicks) {
        GlStateManager.disableRescaleNormal();
        GlStateManager.pushMatrix();
        float pitch = entity.prevRotationPitch + (entity.rotationPitch - entity.prevRotationPitch) * partialTicks;
        boolean tier7 = entity instanceof EntityTier7Rocket;
        double hullY = y + (tier7 ? 0D : ((EntityTier9Rocket) entity).getHullYOffset());
        GlStateManager.translate((float) x, (float) hullY - (tier10 ? 0.2F : 0F), (float) z);
        GlStateManager.rotate(180.0F - entityYaw, 0.0F, 1.0F, 0.0F);
        GlStateManager.rotate(tier7 ? -pitch : -pitch - 180F, 0.0F, 0.0F, 1.0F);
        GlStateManager.translate(0.0F, entity.getRenderOffsetY(), 0.0F);
        float roll = entity.rollAmplitude / 3 - partialTicks;
        if (roll > 0.0F) {
            float wobble = entity.getLaunched() ? (5 - MathHelper.floor(entity.timeUntilLaunch / 85)) / 10F : 0.3F;
            GlStateManager.rotate(MathHelper.sin(roll) * roll * wobble * partialTicks, 1.0F, 0.0F, 0.0F);
            GlStateManager.rotate(MathHelper.sin(roll) * roll * wobble * partialTicks, 1.0F, 0.0F, 1.0F);
        }
        try {
            bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
            GlStateManager.shadeModel(Minecraft.isAmbientOcclusionEnabled() ? GL11.GL_SMOOTH : GL11.GL_FLAT);
            if (tier7) {
                DiscoveryModel.render(entity, partialTicks);
            } else {
                updateModel();
                GlStateManager.scale(-0.7F, -0.7F, 0.7F);
                drawModel();
            }
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Missing ExtraPlanets rocket model " + registryName, error);
        } finally {
            GlStateManager.popMatrix();
            RenderHelper.enableStandardItemLighting();
        }
    }

    @Override public boolean shouldRender(EntityAutoRocket rocket, ICamera camera, double camX, double camY, double camZ) {
        // The collision box stays upright. The drawn hull rotates with pitch, so the cull box has to cover that swing.
        double reach = rocket instanceof EntityTier7Rocket ? rocket.height + 1.0D : rocket.height * 0.5D + 1.0D;
        AxisAlignedBB box = rocket.getEntityBoundingBox().grow(reach, reach, reach);
        return rocket.isInRangeToRender3d(camX, camY, camZ) && camera.isBoundingBoxInFrustum(box);
    }
}

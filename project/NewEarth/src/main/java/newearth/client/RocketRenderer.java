package newearth.client;

import micdoodle8.mods.galacticraft.api.prefab.entity.EntityAutoRocket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.culling.ICamera;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.fml.client.registry.RenderingRegistry;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import newearth.EntityTier7Rocket;
import newearth.EntityTier9Rocket;
import newearth.EntityTier10Rocket;
import org.lwjgl.opengl.GL11;

@SideOnly(Side.CLIENT)
public final class RocketRenderer extends Render<EntityAutoRocket> {
    public static void register() {
        RenderingRegistry.registerEntityRenderingHandler(EntityTier7Rocket.class, RocketRenderer::new);
        RenderingRegistry.registerEntityRenderingHandler(EntityTier9Rocket.class, RocketRenderer::new);
        RenderingRegistry.registerEntityRenderingHandler(EntityTier10Rocket.class, RocketRenderer::new);
    }

    private RocketRenderer(RenderManager manager) {
        super(manager);
        shadowSize = 2F;
    }

    @Override protected ResourceLocation getEntityTexture(EntityAutoRocket entity) {
        return TextureMap.LOCATION_BLOCKS_TEXTURE;
    }

    @Override public void doRender(EntityAutoRocket entity, double x, double y, double z, float yaw, float ticks) {
        RocketModel model = RocketModel.current(entity);
        GlStateManager.pushMatrix();
        try {
            GlStateManager.translate(x, y, z);
            GlStateManager.rotate(180F - yaw, 0, 1, 0);
            float pitch = entity.prevRotationPitch + (entity.rotationPitch - entity.prevRotationPitch) * ticks;
            GlStateManager.rotate(-pitch, 0, 0, 1);
            float roll = entity.rollAmplitude / 3F - ticks;
            if (roll > 0) {
                float wobble = entity.getLaunched() ? (5 - MathHelper.floor(entity.timeUntilLaunch / 85F)) / 10F : .3F;
                GlStateManager.rotate(MathHelper.sin(roll) * roll * wobble * ticks, 1, 0, 0);
                GlStateManager.rotate(MathHelper.sin(roll) * roll * wobble * ticks, 1, 0, 1);
            }
            bindEntityTexture(entity);
            GlStateManager.shadeModel(Minecraft.isAmbientOcclusionEnabled() ? GL11.GL_SMOOTH : GL11.GL_FLAT);
            GlStateManager.enableRescaleNormal();
            GlStateManager.scale(model.worldScale, model.worldScale, model.worldScale);
            model.render(entity, ticks);
        } finally {
            GlStateManager.disableRescaleNormal();
            GlStateManager.popMatrix();
            RenderHelper.enableStandardItemLighting();
        }
    }

    @Override public boolean shouldRender(EntityAutoRocket rocket, ICamera camera, double x, double y, double z) {
        // The visual hull tilts about the pad, independently of the upright gameplay box.
        double reach = RocketModel.current(rocket).worldReach();
        return rocket.isInRangeToRender3d(x, y, z) && camera.isBoundingBoxInFrustum(rocket.getEntityBoundingBox().grow(reach));
    }
}

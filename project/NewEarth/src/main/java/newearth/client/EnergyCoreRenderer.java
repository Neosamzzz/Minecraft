package newearth.client;

import javax.vecmath.Matrix4f;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.block.model.IBakedModel;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms.TransformType;
import net.minecraft.client.renderer.block.model.ModelResourceLocation;
import net.minecraft.client.renderer.tileentity.TileEntityItemStackRenderer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraftforge.client.event.ModelBakeEvent;
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.Side;
import newearth.Manufacturing;
import newearth.NewEarth;
import org.apache.commons.lang3.tuple.Pair;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** A transparent, two-sided vortex recessed in a solid frame. No per-stack state. */
@Mod.EventBusSubscriber(modid = NewEarth.MOD_ID, value = Side.CLIENT)
public final class EnergyCoreRenderer extends TileEntityItemStackRenderer {
    private static final Logger LOG = LogManager.getLogger("NewEarth/EnergyCore");
    private static final EnergyCoreRenderer INSTANCE = new EnergyCoreRenderer();
    private static final long CYCLE_NS = 8_000_000_000L;
    private final long epoch = System.nanoTime();
    private TransformType mode = TransformType.NONE;
    private CoreParticles particles;
    private int frame;
    private boolean failed;

    private EnergyCoreRenderer() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void bake(ModelBakeEvent event) {
        Item item = Manufacturing.ITEMS.get("final_energy_core");
        if (item == null) return;
        ModelResourceLocation key = new ModelResourceLocation(item.getRegistryName(), "inventory");
        IBakedModel original = event.getModelRegistry().getObject(key);
        if (original == null) return;
        INSTANCE.reset();
        item.setTileEntityItemStackRenderer(INSTANCE);
        event.getModelRegistry().putObject(key, new BakedModelWrapper<IBakedModel>(original) {
            @Override public boolean isBuiltInRenderer() { return !INSTANCE.failed; }
            // RenderEntityItem applies its native Y rotation to 3D models.
            @Override public boolean isGui3d() { return !INSTANCE.failed || original.isGui3d(); }
            @Override public Pair<? extends IBakedModel, Matrix4f> handlePerspective(TransformType type) {
                if (INSTANCE.failed) return original.handlePerspective(type);
                INSTANCE.mode = type;
                return Pair.of(this, null);
            }
        });
    }

    @SubscribeEvent
    public static void tick(TickEvent.RenderTickEvent e) {
        if (e.phase == TickEvent.Phase.START) INSTANCE.prepare();
    }

    private void prepare() {
        frame++;
        if (particles == null || failed) return;
        float t = (float) ((System.nanoTime() - epoch) % CYCLE_NS) / CYCLE_NS;
        try {
            particles.prepare(frame, t);
        } catch (Exception | LinkageError ex) {
            fallBack(ex);
        }
    }

    private void reset() {
        if (particles != null) particles.dispose();
        particles = null;
        mode = TransformType.NONE;
        failed = false;
    }

    private void fallBack(Throwable error) {
        failed = true;
        LOG.warn("Using the standard final energy core model until resources reload", error);
    }

    @Override
    public void renderByItem(ItemStack stack, float partialTicks) {
        TransformType type = mode;
        mode = TransformType.NONE;
        if (failed) return;
        float u = OpenGlHelper.lastBrightnessX, v = OpenGlHelper.lastBrightnessY;
        GlStateManager.pushMatrix();
        try {
            GlStateManager.translate(.5f, .5f, .5f);
            float size = transform(type);
            if (particles == null) particles = new CoreParticles();
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240, 240);
            particles.draw(frame, size, type == TransformType.GUI);
        } catch (Exception | LinkageError ex) {
            fallBack(ex);
        } finally {
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, u, v);
            GlStateManager.popMatrix();
        }
    }

    private static float transform(TransformType type) {
        switch (type) {
            case GUI:
                return .995f;
            case GROUND:
                GlStateManager.translate(0, .115f, 0);
                return .676f;
            case FIXED:
                // Frame-local -Z faces out. Clear the back plate while retaining its rotation.
                GlStateManager.translate(0, 0, -.128f);
                GlStateManager.rotate(180f, 0, 1, 0);
                return 1.164f;
            case FIRST_PERSON_LEFT_HAND:
            case FIRST_PERSON_RIGHT_HAND:
                boolean left = type == TransformType.FIRST_PERSON_LEFT_HAND;
                GlStateManager.translate(left ? .088f : -.088f, .283f, -.076f);
                GlStateManager.rotate(left ? -2.5f : 2.5f, 0, 1, 0);
                GlStateManager.rotate(-10f, 1, 0, 0);
                return .395f;
            case THIRD_PERSON_LEFT_HAND:
            case THIRD_PERSON_RIGHT_HAND:
                GlStateManager.translate(0, .07f, -.025f);
                GlStateManager.rotate(-68f, 1, 0, 0);
                GlStateManager.rotate(180f, 0, 0, 1);
                return .483f;
            default:
                return .64f;
        }
    }
}

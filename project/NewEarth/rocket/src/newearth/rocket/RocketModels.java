package newearth.rocket;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.List;

import micdoodle8.mods.galacticraft.api.prefab.entity.EntityAutoRocket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.culling.ICamera;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.resources.IReloadableResourceManager;
import net.minecraft.client.resources.IResource;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.client.model.ModelLoader;
import net.minecraftforge.client.model.obj.OBJModel;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLLoadCompleteEvent;
import newearth.EntityTier7Rocket;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.opengl.GL11;

@Mod(modid = "newearthrocketmodels", name = "NewEarth Rocket Models", version = "1.0.0",
        clientSideOnly = true, acceptableRemoteVersions = "*", dependencies = "required-after:newearth")
public final class RocketModels {
    private static final Logger LOG = LogManager.getLogger("NewEarth Rocket Models");
    static final ResourceLocation MODEL = new ResourceLocation("newearth", "models/rocket/tier7.obj");

    @Mod.EventHandler
    public void load(FMLLoadCompleteEvent event) {
        Minecraft client = Minecraft.getMinecraft();
        RenderManager manager = client.getRenderManager();
        Render<EntityTier7Rocket> original = manager.getEntityClassRenderObject(EntityTier7Rocket.class);
        // Registration triggers the initial load, then each pack change or F3+T rebuilds the mesh.
        ((IReloadableResourceManager) client.getResourceManager()).registerReloadListener(resources -> {
            Mesh mesh = loadMesh(resources);
            manager.entityRenderMap.put(EntityTier7Rocket.class,
                    mesh == null ? original : new HullRenderer(manager, mesh));
        });
    }

    static Mesh loadMesh(IResourceManager resources) {
        IResource obj;
        try {
            obj = resources.getResource(MODEL);
        } catch (FileNotFoundException absent) {
            return null;
        } catch (IOException error) {
            LOG.warn("Cannot read {}, using the original tier 7 model", MODEL, error);
            return null;
        }
        try (IResource source = obj) {
            // Parse afresh to pick up a changed MTL even when the OBJ path stays the same.
            OBJModel model = new OBJModel.Parser(source, resources).parse();
            if (!model.getTextures().isEmpty()) {
                throw new IOException("Use solid Kd colors in the MTL, without texture maps");
            }
            List<BakedQuad> quads = model.bake(model.getDefaultState(), DefaultVertexFormats.ITEM,
                    texture -> ModelLoader.White.INSTANCE).getQuads(null, null, 0);
            Mesh mesh = new Mesh(quads);
            LOG.info("Loaded {} from {} ({} faces)", MODEL, source.getResourcePackName(), quads.size());
            return mesh;
        } catch (IOException | RuntimeException error) {
            LOG.warn("Cannot load {}, using the original tier 7 model", MODEL, error);
            return null;
        }
    }

    static final class Mesh {
        final List<BakedQuad> quads;
        final double radius;

        Mesh(List<BakedQuad> quads) throws IOException {
            this.quads = quads;
            double maxSquared = 0;
            for (BakedQuad quad : quads) {
                int[] data = quad.getVertexData();
                for (int i = 0; i < data.length; i += data.length / 4) {
                    double x = Float.intBitsToFloat(data[i]);
                    double y = Float.intBitsToFloat(data[i + 1]);
                    double z = Float.intBitsToFloat(data[i + 2]);
                    maxSquared = Math.max(maxSquared, x*x + y*y + z*z);
                }
            }
            if (!Double.isFinite(maxSquared) || maxSquared == 0) throw new IOException("Invalid or empty OBJ");
            radius = Math.sqrt(maxSquared);
        }
    }

    private static final class HullRenderer extends Render<EntityAutoRocket> {
        private final Mesh mesh;

        HullRenderer(RenderManager manager, Mesh mesh) {
            super(manager);
            this.mesh = mesh;
            shadowSize = 2F;
        }

        @Override protected ResourceLocation getEntityTexture(EntityAutoRocket rocket) {
            return TextureMap.LOCATION_BLOCKS_TEXTURE;
        }

        @Override public boolean shouldRender(EntityAutoRocket rocket, ICamera camera, double x, double y, double z) {
            // The ship can tilt about its base. Keep the gameplay hitbox unchanged.
            return rocket.isInRangeToRender3d(x, y, z)
                    && camera.isBoundingBoxInFrustum(rocket.getEntityBoundingBox().grow(mesh.radius + 1));
        }

        @Override public void doRender(EntityAutoRocket rocket, double x, double y, double z, float yaw, float ticks) {
            GlStateManager.pushMatrix();
            try {
                GlStateManager.translate(x, y, z);
                GlStateManager.rotate(180F - yaw, 0, 1, 0);
                float pitch = rocket.prevRotationPitch + (rocket.rotationPitch - rocket.prevRotationPitch) * ticks;
                GlStateManager.rotate(-pitch, 0, 0, 1);
                float roll = rocket.rollAmplitude / 3F - ticks;
                if (roll > 0) {
                    float wobble = rocket.getLaunched() ? (5 - MathHelper.floor(rocket.timeUntilLaunch / 85F)) / 10F : .3F;
                    GlStateManager.rotate(MathHelper.sin(roll) * roll * wobble * ticks, 1, 0, 0);
                    GlStateManager.rotate(MathHelper.sin(roll) * roll * wobble * ticks, 1, 0, 1);
                }
                bindEntityTexture(rocket);
                Tessellator tessellator = Tessellator.getInstance();
                BufferBuilder buffer = tessellator.getBuffer();
                buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.ITEM);
                for (BakedQuad quad : mesh.quads) buffer.addVertexData(quad.getVertexData());
                tessellator.draw();
            } finally {
                GlStateManager.popMatrix();
            }
        }
    }
}

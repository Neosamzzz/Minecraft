package newearth.client;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import javax.vecmath.Matrix4f;
import javax.vecmath.Vector3f;

import com.google.common.collect.ImmutableMap;
import micdoodle8.mods.galacticraft.api.prefab.entity.EntityAutoRocket;
import micdoodle8.mods.galacticraft.core.client.render.item.ItemModelRocket;
import micdoodle8.mods.galacticraft.core.util.ConfigManagerCore;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.IBakedModel;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms.TransformType;
import net.minecraft.client.renderer.block.model.ModelResourceLocation;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.resources.IResource;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.client.event.ModelBakeEvent;
import net.minecraftforge.client.model.IModel;
import net.minecraftforge.client.model.ModelLoader;
import net.minecraftforge.client.model.obj.OBJModel;
import newearth.EntityTier9Rocket;
import newearth.NewEarth;
import org.lwjgl.opengl.GL11;

/** The same resource bake supplies each tier's item and its full-size world hull. */
public class RocketModel extends ItemModelRocket {
    private static Map<Integer, RocketModel> fleet;
    private final TextureAtlasSprite particle;
    private final float height;
    public final float worldScale;
    private final int[] hull;

    static void bake(ModelBakeEvent event) {
        Minecraft mc = Minecraft.getMinecraft();
        try {
            fleet = load(mc.getResourceManager(), id -> mc.getTextureMapBlocks().getAtlasSprite(id.toString()),
                    ModelLoader.White.INSTANCE);
            fleet.forEach((tier, model) -> event.getModelRegistry().putObject(new ModelResourceLocation(
                    NewEarth.MOD_ID + ":tier" + tier + "_rocket", "inventory"), model));
        } catch (IOException e) {
            throw new IllegalStateException("Cannot load NewEarth rocket models", e);
        }
    }

    static RocketModel current(EntityAutoRocket rocket) {
        return fleet.get(rocket instanceof EntityTier9Rocket ? ((EntityTier9Rocket) rocket).getRocketTier() : 7);
    }

    public static Map<Integer, RocketModel> load(IResourceManager resources,
            Function<ResourceLocation, TextureAtlasSprite> sprites, TextureAtlasSprite white) throws IOException {
        IModel starship = parse(resources, "tier7");
        IModel shuttle = parse(resources, "discovery").process(ImmutableMap.of("flip-v", "true"));
        return ImmutableMap.of(
                7, new RocketModel(starship.bake(starship.getDefaultState(), DefaultVertexFormats.ITEM, id -> white),
                        sprites.apply(new ResourceLocation("minecraft", "blocks/iron_block")), 30, 15),
                9, new DiscoveryModel(shuttle, sprites.apply(new ResourceLocation(NewEarth.MOD_ID, "items/tier9_rocket")), false),
                10, new DiscoveryModel(shuttle, sprites.apply(new ResourceLocation(NewEarth.MOD_ID, "items/tier10_rocket")), true));
    }

    private static IModel parse(IResourceManager resources, String name) throws IOException {
        try (IResource source = resources.getResource(new ResourceLocation(NewEarth.MOD_ID, "models/" + name + ".obj"))) {
            return new OBJModel.Parser(source, resources).parse();
        }
    }

    RocketModel(IBakedModel body, TextureAtlasSprite particle, float height, float worldHeight) {
        super(body);
        this.particle = particle;
        this.height = height;
        worldScale = worldHeight / height;
        hull = pack(body.getQuads(null, null, 0));
    }

    @Override public TextureAtlasSprite getParticleTexture() { return particle; }

    float worldReach() { return height * worldScale + 1; }
    float length() { return height; }

    @Override protected Matrix4f getTransformForPerspective(TransformType type) {
        switch (type) {
            case GUI:
                float yaw = ConfigManagerCore.disableRocketIconRotation ? 0 : (Minecraft.getSystemTime() % 9000L) * .04F;
                return pose(.98F, 18, yaw, -32, .04F, .04F);
            case FIRST_PERSON_LEFT_HAND:
            case FIRST_PERSON_RIGHT_HAND:
            case THIRD_PERSON_LEFT_HAND:
            case THIRD_PERSON_RIGHT_HAND:
                // Fit both ends to GC rocket_t1.obj [-0.025, 7.756774] before its hand transform.
                float scale = 7.781774F / height;
                float offset = (scale - 1) * .5F;
                Matrix4f fit = new Matrix4f();
                fit.set(scale);
                fit.setTranslation(new Vector3f(offset, offset - .025F, offset));
                Matrix4f held = super.getTransformForPerspective(type);
                held.mul(fit);
                return held;
            case GROUND:
                return pose(.94F, 0, 0, 0, 0, .37F);
            default:
                return pose(.95F, 0, 0, -32, 0, 0);
        }
    }

    private Matrix4f pose(float size, float pitch, float yaw, float roll, float x, float y) {
        Matrix4f m = new Matrix4f();
        m.rotZ((float) Math.toRadians(roll));
        Matrix4f r = new Matrix4f();
        r.rotX((float) Math.toRadians(pitch));
        m.mul(r);
        r.rotY((float) Math.toRadians(yaw));
        m.mul(r);
        m.setScale(size / height);
        m.setTranslation(new Vector3f(x, y, 0));
        // RenderItem already subtracts half a block. Rotate about the hull's midline.
        r.set(new Vector3f(.5F, .5F - height * .5F, .5F));
        m.mul(r);
        return m;
    }

    final void render(EntityAutoRocket rocket, float partialTicks) { render(rocket, partialTicks, 1); }

    /** @param thrust length of the jets, 1 for an ordinary ascent */
    void render(EntityAutoRocket rocket, float partialTicks, float thrust) {
        draw(hull);
    }

    // Pack once on reload so each moving part needs only one buffer copy per frame.
    static int[] pack(List<BakedQuad> quads) {
        if (quads.isEmpty()) throw new IllegalArgumentException("Missing rocket model part");
        int stride = DefaultVertexFormats.ITEM.getIntegerSize() * 4;
        int[] data = new int[quads.size() * stride];
        for (int i = 0; i < quads.size(); i++)
            System.arraycopy(quads.get(i).getVertexData(), 0, data, i * stride, stride);
        return data;
    }

    static void draw(int[] data) {
        Tessellator tessellator = Tessellator.getInstance();
        BufferBuilder buffer = tessellator.getBuffer();
        buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.ITEM);
        buffer.addVertexData(data);
        tessellator.draw();
    }
}

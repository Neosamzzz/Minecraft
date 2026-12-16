package newearth.client;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;
import javax.vecmath.Matrix4f;
import javax.vecmath.Vector3f;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import micdoodle8.mods.galacticraft.api.prefab.entity.EntityAutoRocket;
import micdoodle8.mods.galacticraft.api.prefab.entity.EntitySpaceshipBase.EnumLaunchPhase;
import micdoodle8.mods.galacticraft.core.client.render.item.ItemModelRocket;
import micdoodle8.mods.galacticraft.core.util.ConfigManagerCore;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.IBakedModel;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms.TransformType;
import net.minecraft.client.renderer.block.model.ModelResourceLocation;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.resources.IResource;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.client.event.ModelBakeEvent;
import net.minecraftforge.client.model.IModel;
import net.minecraftforge.client.model.obj.OBJModel;
import newearth.NewEarth;
import org.lwjgl.opengl.GL11;

/** One resource bake for the folded inventory model and the animated world model. */
public final class DiscoveryModel extends ItemModelRocket {
    static final ModelResourceLocation ITEM = new ModelResourceLocation(NewEarth.MOD_ID + ":tier7_rocket", "inventory");
    private static final ResourceLocation OBJ = new ResourceLocation(NewEarth.MOD_ID, "models/tier7_rocket.obj");
    private static DiscoveryModel current;

    private final List<BakedQuad> folded;
    private final int[] hull, noseGear, mainGear, noseDoor, portDoor, starboardDoor, exhaust;

    static void bake(ModelBakeEvent event) {
        Minecraft client = Minecraft.getMinecraft();
        try {
            current = load(client.getResourceManager(), id -> client.getTextureMapBlocks().getAtlasSprite(id.toString()));
            event.getModelRegistry().putObject(ITEM, current);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot load " + OBJ, e);
        }
    }

    public static DiscoveryModel load(IResourceManager resources, Function<ResourceLocation, TextureAtlasSprite> sprites)
            throws IOException {
        try (IResource source = resources.getResource(OBJ)) {
            IModel model = new OBJModel.Parser(source, resources).parse().process(ImmutableMap.of("flip-v", "true"));
            return new DiscoveryModel(parts -> model.bake(new OBJModel.OBJState(parts, true),
                    DefaultVertexFormats.ITEM, sprites));
        }
    }

    private DiscoveryModel(Function<List<String>, IBakedModel> bake) {
        super(bake.apply(ImmutableList.of("Hull", "Nozzles")));
        List<BakedQuad> body = super.getQuads(null, null, 0);
        List<BakedQuad> nose = bake.apply(ImmutableList.of("NoseDoor")).getQuads(null, null, 0);
        List<BakedQuad> port = bake.apply(ImmutableList.of("PortDoor")).getQuads(null, null, 0);
        List<BakedQuad> starboard = bake.apply(ImmutableList.of("StarboardDoor")).getQuads(null, null, 0);
        folded = ImmutableList.<BakedQuad>builder().addAll(body).addAll(nose).addAll(port).addAll(starboard).build();
        hull = pack(body);
        noseDoor = pack(nose);
        portDoor = pack(port);
        starboardDoor = pack(starboard);
        noseGear = pack(bake.apply(ImmutableList.of("NoseGear")).getQuads(null, null, 0));
        mainGear = pack(bake.apply(ImmutableList.of("MainGear")).getQuads(null, null, 0));
        exhaust = pack(bake.apply(ImmutableList.of("Exhaust")).getQuads(null, null, 0));
    }

    // Submit each moving part in one buffer copy, without unpacking the OBJ on every frame.
    private static int[] pack(List<BakedQuad> quads) {
        if (quads.isEmpty()) throw new IllegalArgumentException("Missing Discovery model part");
        int stride = DefaultVertexFormats.ITEM.getIntegerSize() * 4;
        int[] data = new int[quads.size() * stride];
        for (int i = 0; i < quads.size(); i++)
            System.arraycopy(quads.get(i).getVertexData(), 0, data, i * stride, stride);
        return data;
    }

    @Override public List<BakedQuad> getQuads(IBlockState state, EnumFacing side, long seed) {
        return side == null ? folded : Collections.emptyList();
    }

    @Override protected Matrix4f getTransformForPerspective(TransformType type) {
        switch (type) {
            case GUI:
                float yaw = ConfigManagerCore.disableRocketIconRotation ? 0 : (Minecraft.getSystemTime() % 9000L) * .04F;
                return pose(.066F, 18, yaw, -32, .075F, .065F, 0);
            case FIRST_PERSON_LEFT_HAND:
            case FIRST_PERSON_RIGHT_HAND:
            case THIRD_PERSON_LEFT_HAND:
            case THIRD_PERSON_RIGHT_HAND:
                // Map the nozzle and nose onto GC's rocket_t1.obj before its native hand transform.
                // RenderItem has already moved the model origin by half a block.
                float scale = 7.781774F / 14.02555F;
                float offset = (scale - 1) * .5F;
                Matrix4f fit = new Matrix4f();
                fit.set(scale);
                fit.setTranslation(new Vector3f(offset, offset - .025F, offset));
                Matrix4f held = super.getTransformForPerspective(type);
                held.mul(fit);
                return held;
            case GROUND:
                return pose(.067F, 0, 0, 0, 0, .37F, 0);
            default:
                return pose(.068F, 0, 0, -32, 0, 0, 0);
        }
    }

    private static Matrix4f pose(float scale, float pitch, float yaw, float roll, float x, float y, float z) {
        // RenderItem already subtracts the half-block origin. Rotate around the ship's midline.
        Matrix4f m = new Matrix4f();
        m.rotZ((float) Math.toRadians(roll));
        Matrix4f r = new Matrix4f();
        r.rotX((float) Math.toRadians(pitch));
        m.mul(r);
        r.rotY((float) Math.toRadians(yaw));
        m.mul(r);
        m.setScale(scale);
        m.setTranslation(new Vector3f(x, y, z));
        r.set(new Vector3f(.5F, -6.5F, .5F));
        m.mul(r);
        return m;
    }

    public static float deployment(EntityAutoRocket rocket, float partialTicks) {
        if (rocket.launchPhase == EnumLaunchPhase.UNIGNITED.ordinal()) return 1;
        if (rocket.launchPhase == EnumLaunchPhase.IGNITED.ordinal()) {
            float elapsed = rocket.getPreLaunchWait() - rocket.timeUntilLaunch + partialTicks;
            return MathHelper.clamp(1 - elapsed / 60, 0, 1);
        }
        if (rocket.launchPhase == EnumLaunchPhase.LANDING.ordinal() && rocket.targetVec != null) {
            double altitude = rocket.prevPosY + (rocket.posY - rocket.prevPosY) * partialTicks - rocket.targetVec.getY();
            return MathHelper.clamp((24 - (float) altitude) / 20, 0, 1);
        }
        return 0;
    }

    private static float smooth(float t) {
        t = MathHelper.clamp(t, 0, 1);
        return t * t * (3 - 2 * t);
    }

    static void render(EntityAutoRocket rocket, float partialTicks) {
        DiscoveryModel model = current;
        draw(model.hull);
        // The three bay doors must be open before the wheels swing out.
        float deployed = deployment(rocket, partialTicks);
        float door = 87 * smooth(deployed * 3);
        hinge(model.portDoor, 1.761F, 0, -1.201F, -door, false);
        hinge(model.starboardDoor, -1.761F, 0, -1.201F, door, false);
        hinge(model.noseDoor, .277F, 0, -.971F, -door, false);
        if (deployed > 1F / 3F) {
            float fold = 108 * (1 - smooth((deployed * 3 - 1) / 2));
            hinge(model.mainGear, 0, 4.817F, -1.100F, fold, true);
            hinge(model.noseGear, 0, 12.671F, -.874F, fold, true);
        }
        if (rocket.launchPhase != EnumLaunchPhase.UNIGNITED.ordinal() && rocket.hasValidFuel()) {
            float pulse = MathHelper.sin((rocket.ticksExisted + partialTicks) * 1.8F);
            model.flame(rocket.getLaunched() ? 1 + pulse * .09F : .22F + pulse * .04F);
        }
    }

    private static void hinge(int[] part, float x, float y, float z, float angle, boolean gear) {
        GlStateManager.pushMatrix();
        try {
            GlStateManager.translate(x, y, z);
            GlStateManager.rotate(angle, gear ? 1 : 0, gear ? 0 : 1, 0);
            GlStateManager.translate(-x, -y, -z);
            draw(part);
        } finally {
            GlStateManager.popMatrix();
        }
    }

    private void flame(float length) {
        float u = OpenGlHelper.lastBrightnessX, v = OpenGlHelper.lastBrightnessY;
        GlStateManager.pushMatrix();
        try {
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240, 240);
            GlStateManager.disableLighting();
            GlStateManager.scale(1, length, 1);
            draw(exhaust);
        } finally {
            GlStateManager.enableLighting();
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, u, v);
            GlStateManager.popMatrix();
        }
    }

    private static void draw(int[] data) {
        Tessellator tessellator = Tessellator.getInstance();
        BufferBuilder buffer = tessellator.getBuffer();
        buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.ITEM);
        buffer.addVertexData(data);
        tessellator.draw();
    }
}

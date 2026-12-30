package newearth.client;

import java.util.Collections;
import java.util.List;
import com.google.common.collect.ImmutableList;
import micdoodle8.mods.galacticraft.api.prefab.entity.EntityAutoRocket;
import micdoodle8.mods.galacticraft.api.prefab.entity.EntitySpaceshipBase.EnumLaunchPhase;
import micdoodle8.mods.galacticraft.core.util.ConfigManagerCore;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.IBakedModel;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.client.model.IModel;
import net.minecraftforge.client.model.obj.OBJModel;

/** Both shuttles use the same airframe and door hinges, with independent drives and liveries. */
public final class DiscoveryModel extends RocketModel {
    private final boolean singularity;
    private final List<BakedQuad> folded;
    private final int[] noseGear, mainGear, noseDoor, portDoor, starboardDoor, lights, halo, haloLights;

    DiscoveryModel(IModel mesh, TextureAtlasSprite skin, boolean singularity) {
        super(bake(mesh, skin, "Hull", singularity ? "Singularity" : "Plasma"), skin, 14.02555F, singularity ? 21 : 18);
        this.singularity = singularity;
        ImmutableList.Builder<BakedQuad> item = ImmutableList.<BakedQuad>builder().addAll(super.getQuads(null, null, 0));
        noseDoor = part(mesh, skin, "NoseDoor", item);
        portDoor = part(mesh, skin, "PortDoor", item);
        starboardDoor = part(mesh, skin, "StarboardDoor", item);
        lights = part(mesh, skin, singularity ? "SingularityLight" : "PlasmaLight", item);
        halo = singularity ? part(mesh, skin, "Halo", item) : null;
        haloLights = singularity ? part(mesh, skin, "HaloLight", item) : null;
        folded = item.build();
        noseGear = part(mesh, skin, "NoseGear", null);
        mainGear = part(mesh, skin, "MainGear", null);
    }

    private static IBakedModel bake(IModel mesh, TextureAtlasSprite skin, String... groups) {
        return mesh.bake(new OBJModel.OBJState(ImmutableList.copyOf(groups), true), DefaultVertexFormats.ITEM, id -> skin);
    }

    private static int[] part(IModel mesh, TextureAtlasSprite skin, String name, ImmutableList.Builder<BakedQuad> item) {
        List<BakedQuad> quads = bake(mesh, skin, name).getQuads(null, null, 0);
        if (item != null) item.addAll(quads);
        return pack(quads);
    }

    @Override public List<BakedQuad> getQuads(IBlockState state, EnumFacing side, long seed) {
        return side == null ? folded : Collections.emptyList();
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

    @Override void render(EntityAutoRocket rocket, float partialTicks, float thrust) {
        super.render(rocket, partialTicks, thrust);
        // Open all three doors before swinging the two sets of wheels out.
        float deployed = deployment(rocket, partialTicks);
        float door = 87 * smooth(deployed * 3);
        hinge(portDoor, 1.761F, 0, -1.201F, -door, false);
        hinge(starboardDoor, -1.761F, 0, -1.201F, door, false);
        hinge(noseDoor, .277F, 0, -.971F, -door, false);
        if (deployed > 1F / 3F) {
            float fold = 108 * (1 - smooth((deployed * 3 - 1) / 2));
            hinge(mainGear, 0, 4.817F, -1.100F, fold, true);
            hinge(noseGear, 0, 12.671F, -.874F, fold, true);
        }
        float time = rocket.ticksExisted + partialTicks;
        boolean running = rocket.launchPhase != EnumLaunchPhase.UNIGNITED.ordinal() && rocket.hasValidFuel();
        float angle = time * .45F;
        if (running) angle += (rocket.getPreLaunchWait() - rocket.timeUntilLaunch + rocket.timeSinceLaunch + partialTicks) * 3;
        if (singularity) hinge(halo, 0, 0, 0, angle, false);
        float u = OpenGlHelper.lastBrightnessX, v = OpenGlHelper.lastBrightnessY;
        try {
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240, 240);
            GlStateManager.disableLighting();
            draw(lights);
            if (singularity) hinge(haloLights, 0, 0, 0, angle, false);
            if (!ConfigManagerCore.disableSpaceshipParticles) {
                ShuttleExhaust.render(singularity, running, rocket.getLaunched(), time, angle, thrust);
            }
        } finally {
            GlStateManager.enableLighting();
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, u, v);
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
}

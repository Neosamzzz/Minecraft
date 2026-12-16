package newearth.client;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import javax.annotation.Nullable;
import newearth.Manufacturing;
import newearth.NewEarth;
import newearth.storage.PipePort;
import newearth.storage.StoragePipe;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.*;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.renderer.vertex.VertexFormat;
import net.minecraft.client.renderer.vertex.VertexFormatElement;
import net.minecraft.client.resources.IResource;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.client.event.ColorHandlerEvent;
import net.minecraftforge.client.event.ModelBakeEvent;
import net.minecraftforge.client.event.TextureStitchEvent;
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.client.model.pipeline.LightUtil;
import net.minecraftforge.common.property.IExtendedBlockState;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.Side;
import org.lwjgl.util.vector.Vector3f;

/** Compose pre-baked pieces at chunk build time. No per-frame pipe renderer or world light updates. */
@Mod.EventBusSubscriber(modid = NewEarth.MOD_ID, value = Side.CLIENT)
public final class PipeModel extends BakedModelWrapper<IBakedModel> {
    private static final int COPPER = 0xFF9D52;
    private static final ResourceLocation WHITE = new ResourceLocation("minecraft", "blocks/snow");
    private static final String[] PIECES = {"connection", "straight", "import_bus", "export_bus", "storage_bus", "anchor"};
    private static final Map<String, ModelBlock> MODELS = new HashMap<>();
    private static final FaceBakery BAKERY = new FaceBakery();
    private final boolean sealed;
    private final Map<EnumFacing, Arm> arms = new EnumMap<>(EnumFacing.class);

    @SubscribeEvent public static void blockColors(ColorHandlerEvent.Block event) {
        event.getBlockColors().registerBlockColorHandler((state, world, pos, tint) -> COPPER,
                Manufacturing.BLOCKS.get(StoragePipe.ID), Manufacturing.BLOCKS.get(StoragePipe.SEALED_ID));
    }

    @SubscribeEvent public static void itemColors(ColorHandlerEvent.Item event) {
        event.getItemColors().registerItemColorHandler((stack, tint) -> COPPER,
                Manufacturing.ITEMS.get(PipePort.INPUT.id), Manufacturing.ITEMS.get(PipePort.OUTPUT.id));
    }

    @SubscribeEvent public static void stitch(TextureStitchEvent.Pre event) {
        MODELS.clear();
        event.getMap().registerSprite(WHITE);
        for (String name : PIECES) {
            ResourceLocation file = new ResourceLocation(NewEarth.MOD_ID, "models/block/transfer_pipe/" + name + ".json");
            try (IResource resource = Minecraft.getMinecraft().getResourceManager().getResource(file);
                 Reader reader = new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8)) {
                ModelBlock model = ModelBlock.deserialize(reader);
                for (BlockPart part : model.getElements()) for (BlockPartFace face : part.mapFaces.values())
                    event.getMap().registerSprite(new ResourceLocation(model.resolveTextureName(face.texture)));
                MODELS.put(name, model);
            } catch (IOException error) {
                throw new IllegalStateException("Cannot load pipe piece " + file, error);
            }
        }
    }

    @SubscribeEvent public static void bake(ModelBakeEvent event) {
        TextureMap atlas = Minecraft.getMinecraft().getTextureMapBlocks();
        for (String id : new String[]{StoragePipe.ID, StoragePipe.SEALED_ID}) {
            ModelResourceLocation location = new ModelResourceLocation(NewEarth.MOD_ID + ":" + id, "normal");
            IBakedModel base = event.getModelRegistry().getObject(location);
            if (base == null || base instanceof PipeModel) continue;
            event.getModelRegistry().putObject(location, new PipeModel(base, id.equals(StoragePipe.SEALED_ID), MODELS,
                    texture -> atlas.getAtlasSprite(texture.toString())));
        }
    }

    public PipeModel(IBakedModel base, boolean sealed, Map<String, ModelBlock> models,
                     Function<ResourceLocation, TextureAtlasSprite> sprites) {
        super(base);
        this.sealed = sealed;
        for (ModelRotation rotation : new ModelRotation[]{ModelRotation.X0_Y0, ModelRotation.X0_Y90,
                ModelRotation.X0_Y180, ModelRotation.X0_Y270, ModelRotation.X90_Y0, ModelRotation.X270_Y0})
            arms.put(rotation.rotateFace(EnumFacing.NORTH), new Arm(models, sprites, rotation, sealed));
    }

    @Override public List<BakedQuad> getQuads(@Nullable IBlockState state, @Nullable EnumFacing side, long random) {
        if (!(state instanceof IExtendedBlockState)) return originalModel.getQuads(state, side, random);
        Integer shape = ((IExtendedBlockState) state).getValue(StoragePipe.SHAPE);
        if (StoragePipe.partsOnly(state)) {
            if (side != null || shape == null) return java.util.Collections.emptyList();
            List<BakedQuad> parts = new ArrayList<>();
            for (EnumFacing face : EnumFacing.VALUES) {
                PipePort part = PipePort.at(shape, face.getIndex());
                if (part != PipePort.NONE) parts.addAll(arms.get(face).parts.get(part));
            }
            return parts;
        }
        if (side != null) return originalModel.getQuads(state, side, random);
        if (shape == null || shape == 0) return originalModel.getQuads(state, null, random);
        EnumFacing straight = sealed ? null : StoragePipe.straightSide(shape);
        List<BakedQuad> quads = new ArrayList<>(straight == null ? originalModel.getQuads(state, null, random)
                : arms.get(straight).straight);
        int lights = shape >>> StoragePipe.LIGHT_SHIFT;
        int connected = 0;
        for (EnumFacing face : EnumFacing.VALUES) {
            PipePort part = PipePort.at(shape, face.getIndex());
            if (part == PipePort.NONE) continue;
            Arm arm = arms.get(face);
            if (straight == null && !(sealed && part == PipePort.PIPE)) quads.addAll(arm.parts.get(part));
            if (part == PipePort.ANCHOR) continue;
            connected |= 1 << face.getIndex();
            boolean lit = (lights & (1 << face.getIndex())) != 0;
            if (straight != null) quads.addAll(lit ? arm.straightOn : arm.straightOff);
            else {
                quads.addAll(lit ? arm.nodeOn : arm.nodeOff);
                if (!sealed && part == PipePort.PIPE) quads.addAll(lit ? arm.branchOn : arm.branchOff);
            }
        }
        // Each exposed surface owns one central pixel. Perpendicular stripes meet at its
        // edges, so a dark branch cannot overlap or flicker over a lit one at a junction.
        if (straight == null) for (EnumFacing face : EnumFacing.VALUES) {
            if (PipePort.at(shape, face.getIndex()) != PipePort.NONE) continue;
            int visible = connected & ~(1 << face.getIndex() | 1 << face.getOpposite().getIndex());
            if (visible == 0) continue;
            Arm arm = arms.get(face);
            quads.add((visible & lights) != 0 ? arm.centerOn : arm.centerOff);
        }
        return quads;
    }

    private static final class Arm {
        final Map<PipePort, List<BakedQuad>> parts = new EnumMap<>(PipePort.class);
        final BakedQuad centerOn, centerOff;
        final List<BakedQuad> straight, straightOn, straightOff, nodeOn, nodeOff, branchOn, branchOff;

        Arm(Map<String, ModelBlock> models, Function<ResourceLocation, TextureAtlasSprite> sprites,
            ModelRotation rotation, boolean sealed) {
            straight = bakePart(models.get("straight"), sprites, rotation);
            parts.put(PipePort.PIPE, bakePart(models.get("connection"), sprites, rotation));
            mount(PipePort.INPUT, models.get("import_bus"), sprites, rotation, sealed);
            mount(PipePort.OUTPUT, models.get("export_bus"), sprites, rotation, sealed);
            mount(PipePort.STORAGE, models.get("storage_bus"), sprites, rotation, sealed);
            mount(PipePort.ANCHOR, models.get("anchor"), sprites, rotation, sealed);
            TextureAtlasSprite white = sprites.apply(WHITE);
            straightOn = stripe(rotation, white, 3, 0, 8, true);
            straightOff = stripe(rotation, white, 3, 0, 8, false);
            float inset = sealed ? 0 : 3;
            nodeOn = stripe(rotation, white, inset, inset, 7.5F, true);
            nodeOff = stripe(rotation, white, inset, inset, 7.5F, false);
            BakedQuad center = BAKERY.makeBakedQuad(new Vector3f(7.5F, 7.5F, inset - .02F),
                    new Vector3f(8.5F, 8.5F, inset), whiteFace(), white, EnumFacing.NORTH, rotation, null, false, false);
            centerOn = colorStrip(center, true);
            centerOff = colorStrip(center, false);
            branchOn = stripe(rotation, white, 4, 0, 3, true);
            branchOff = stripe(rotation, white, 4, 0, 3, false);
        }

        private void mount(PipePort type, ModelBlock model, Function<ResourceLocation, TextureAtlasSprite> sprites,
                           ModelRotation rotation, boolean sealed) {
            if (!sealed) {
                parts.put(type, bakePart(model, sprites, rotation));
                return;
            }
            // Flush face badge on the airtight casing. Never cut holes in the sealed block.
            BlockPart plate = model.getElements().get(0);
            BlockPartFace front = plate.mapFaces.get(EnumFacing.NORTH);
            float i = plate.positionFrom.x;
            TextureAtlasSprite texture = sprites.apply(new ResourceLocation(model.resolveTextureName(front.texture)));
            BakedQuad badge = BAKERY.makeBakedQuad(new Vector3f(i, i, -0.04F), new Vector3f(16-i, 16-i, 0),
                    front, texture, EnumFacing.NORTH, rotation, null, false, true);
            parts.put(type, java.util.Collections.singletonList(badge));
        }
    }

    private static List<BakedQuad> bakePart(ModelBlock model, Function<ResourceLocation, TextureAtlasSprite> sprites,
                                             ModelRotation rotation) {
        List<BakedQuad> quads = new ArrayList<>();
        for (BlockPart part : model.getElements()) {
            for (Map.Entry<EnumFacing, BlockPartFace> entry : part.mapFaces.entrySet()) {
                BlockPartFace face = entry.getValue();
                TextureAtlasSprite sprite = sprites.apply(new ResourceLocation(model.resolveTextureName(face.texture)));
                quads.add(BAKERY.makeBakedQuad(part.positionFrom, part.positionTo, face, sprite, entry.getKey(),
                        rotation, part.partRotation, false, part.shade));
            }
        }
        return quads;
    }

    private static BlockPartFace whiteFace() {
        return new BlockPartFace(null, -1, "white", new BlockFaceUV(new float[]{6,6,10,10}, 0));
    }

    private static List<BakedQuad> stripe(ModelRotation rotation, TextureAtlasSprite sprite,
                                         float inset, float z1, float z2, boolean on) {
        List<BakedQuad> quads = new ArrayList<>(4);
        BlockPartFace face = whiteFace();
        for (EnumFacing normal : EnumFacing.VALUES) {
            if (normal.getAxis() == EnumFacing.Axis.Z) continue;
            boolean horizontal = normal.getAxis() == EnumFacing.Axis.Y;
            float x = horizontal ? 7.5F : inset - 0.02F;
            float y = horizontal ? inset - 0.02F : 7.5F;
            BakedQuad quad = BAKERY.makeBakedQuad(new Vector3f(x,y,z1), new Vector3f(16-x,16-y,z2), face,
                    sprite, normal, rotation, null, false, false);
            quads.add(colorStrip(quad, on));
        }
        return quads;
    }

    // Keep the signal in the baked vertex lightmap. The surrounding metal retains world shading.
    private static BakedQuad colorStrip(BakedQuad quad, boolean on) {
        VertexFormat source = quad.getFormat(), target = DefaultVertexFormats.BLOCK;
        int[] vertices = new int[4 * target.getIntegerSize()];
        float[] color = on ? new float[]{1, .56F, .14F, 1} : new float[]{.18F, .15F, .14F, 1};
        float level = on ? 240F / 32767F : 0;
        float[] light = {level, level, 0, 0};
        float[] data = new float[4];
        for (int i = 0; i < target.getElementCount(); i++) {
            VertexFormatElement element = target.getElement(i);
            for (int vertex = 0; vertex < 4; vertex++) {
                if (element.getUsage() == VertexFormatElement.EnumUsage.COLOR) {
                    LightUtil.pack(color, vertices, target, vertex, i);
                } else if (element.getUsage() == VertexFormatElement.EnumUsage.UV && element.getIndex() == 1) {
                    LightUtil.pack(light, vertices, target, vertex, i);
                } else for (int j = 0; j < source.getElementCount(); j++) {
                    VertexFormatElement src = source.getElement(j);
                    if (src.getUsage() == element.getUsage() && src.getIndex() == element.getIndex()) {
                        LightUtil.unpack(quad.getVertexData(), data, source, vertex, j);
                        LightUtil.pack(data, vertices, target, vertex, i);
                        break;
                    }
                }
            }
        }
        return new BakedQuad(vertices, -1, quad.getFace(), quad.getSprite(), false, target);
    }
}

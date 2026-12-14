package newearth.rocket;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.FileResourcePack;
import net.minecraft.client.resources.FolderResourcePack;
import net.minecraft.client.resources.SimpleReloadableResourceManager;
import net.minecraft.client.resources.data.MetadataSerializer;
import net.minecraftforge.client.model.ModelLoader;

public final class RocketModelsProbe {
    private static Set<Integer> inspect(RocketModels.Mesh mesh) {
        if (mesh == null || Math.abs(mesh.radius - 30) > .01) throw new AssertionError("Unexpected reach");
        Set<Integer> colors = new HashSet<>();
        float bottom = Float.POSITIVE_INFINITY, top = Float.NEGATIVE_INFINITY;
        for (BakedQuad quad : mesh.quads) {
            int[] data = quad.getVertexData();
            for (int i = 0; i < data.length; i += data.length / 4) {
                float y = Float.intBitsToFloat(data[i+1]);
                bottom = Math.min(bottom, y);
                top = Math.max(top, y);
                colors.add(data[i+3]);
            }
        }
        if (bottom != 0 || top != 30 || colors.size() != 5) throw new AssertionError("Wrong size or palette");
        return colors;
    }

    public static void main(String[] args) throws IOException {
        TextureAtlasSprite white = ModelLoader.White.INSTANCE;
        white.setIconWidth(16);
        white.setIconHeight(16);
        white.initSprite(16,16,0,0,false);
        File folder = new File(args[0]);
        SimpleReloadableResourceManager resources = new SimpleReloadableResourceManager(new MetadataSerializer());
        FolderResourcePack sample = new FolderResourcePack(folder);
        resources.reloadResourcePack(sample);
        RocketModels.Mesh[] current = new RocketModels.Mesh[1];
        resources.registerReloadListener(manager -> current[0] = RocketModels.loadMesh(manager));
        Set<Integer> original = inspect(current[0]);
        try (FileResourcePack zip = new FileResourcePack(new File(args[1]))) {
            resources.reloadResources(Collections.singletonList(zip));
            if (!original.equals(inspect(current[0]))) throw new AssertionError("ZIP differs from folder pack");
        }
        FolderResourcePack changed = new FolderResourcePack(folder) {
            @Override protected InputStream getInputStreamByName(String name) throws IOException {
                if (!name.endsWith("tier7.mtl")) return super.getInputStreamByName(name);
                try (InputStream input = super.getInputStreamByName(name)) {
                    String text = new String(com.google.common.io.ByteStreams.toByteArray(input), StandardCharsets.UTF_8);
                    return new ByteArrayInputStream(text.replaceFirst("Kd .*", "Kd 1 0 0").getBytes(StandardCharsets.UTF_8));
                }
            }
        };
        resources.reloadResources(Collections.singletonList(changed));
        if (original.equals(inspect(current[0]))) throw new AssertionError("Reload must replace cached colors");
        resources.reloadResources(Collections.emptyList());
        if (current[0] != null) throw new AssertionError("Expected original renderer");
        resources.reloadResources(Collections.singletonList(sample));
        if (!original.equals(inspect(current[0]))) throw new AssertionError("Re-enabling the pack failed");
        System.out.println("Tier 7: folder, ZIP, MTL reload, fallback, size and colors passed.");
    }
}

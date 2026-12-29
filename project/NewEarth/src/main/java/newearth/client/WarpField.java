package newearth.client;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.resources.IResource;
import net.minecraft.util.ResourceLocation;
import org.apache.logging.log4j.LogManager;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL20.*;

/** The sky of an interstellar jump, drawn around the camera with the heading at -Z of the current model view. */
public enum WarpField {
    /** Ice-blue starship: starlight drawn out by speed alone. */
    STARSHIP(0x6bbdff, 0xccebff, false, false),
    /** Plasma drive: a cyan sheath closing around the hull. */
    PLASMA(0x1fc7ff, 0x8cfff2, true, false),
    /** Singularity drive: space bends into a well ahead of the bow. */
    SINGULARITY(0x8c42ff, 0xffb34d, false, true),
    /** The station keeps its windows readable and its light neutral. */
    STATION(0x8cc2ff, 0xffe0b8, false, false);

    private static int program, motion, field, coolAt, warmAt;
    private static boolean failed;
    private final int cool, warm;
    private final boolean sheath, well;

    WarpField(int cool, int warm, boolean sheath, boolean well) {
        this.cool = cool;
        this.warm = warm;
        this.sheath = sheath;
        this.well = well;
    }

    /** False when the driver rejects the shader. Travel then looks as it did before. */
    public static boolean ready() {
        if (program != 0) return true;
        if (failed) return false;
        try {
            program = link();
            motion = glGetUniformLocation(program, "motion");
            field = glGetUniformLocation(program, "field");
            coolAt = glGetUniformLocation(program, "cool");
            warmAt = glGetUniformLocation(program, "warm");
        } catch (IOException | RuntimeException e) {
            failed = true;
            LogManager.getLogger("NewEarth/Warp").warn("Interstellar jump effect disabled", e);
        }
        return program != 0;
    }

    private static int link() throws IOException {
        int v = shader(GL_VERTEX_SHADER, "warp.vert"), f = 0;
        try {
            f = shader(GL_FRAGMENT_SHADER, "warp.frag");
            int p = glCreateProgram();
            glAttachShader(p, v);
            glAttachShader(p, f);
            glLinkProgram(p);
            if (glGetProgrami(p, GL_LINK_STATUS) != 0) return p;
            String error = glGetProgramInfoLog(p, 2048);
            glDeleteProgram(p);
            throw new IOException(error);
        } finally {
            glDeleteShader(v);
            if (f != 0) glDeleteShader(f);
        }
    }

    private static int shader(int type, String name) throws IOException {
        ByteArrayOutputStream source = new ByteArrayOutputStream();
        try (IResource file = Minecraft.getMinecraft().getResourceManager()
                .getResource(new ResourceLocation(newearth.NewEarth.MOD_ID, "warp/" + name));
                InputStream in = file.getInputStream()) {
            byte[] part = new byte[8192];
            for (int n; (n = in.read(part)) != -1; ) source.write(part, 0, n);
        }
        int s = glCreateShader(type);
        glShaderSource(s, new String(source.toByteArray(), StandardCharsets.UTF_8));
        glCompileShader(s);
        if (glGetShaderi(s, GL_COMPILE_STATUS) != 0) return s;
        String error = glGetShaderInfoLog(s, 2048);
        glDeleteShader(s);
        throw new IOException(name + ": " + error);
    }

    private static void colour(int at, int rgb) {
        glUniform3f(at, (rgb >> 16 & 255) / 255F, (rgb >> 8 & 255) / 255F, (rgb & 255) / 255F);
    }

    /** The caller chooses the depth test, so window frames and the hull can stay in front. */
    public void draw(WarpCurve now, double seconds, double opacity) {
        if (opacity <= 0 || !ready()) return;
        int previous = glGetInteger(GL_CURRENT_PROGRAM);
        glPushAttrib(GL_ENABLE_BIT | GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT | GL_CURRENT_BIT);
        try {
            glDisable(GL_CULL_FACE);
            glDisable(GL_ALPHA_TEST);
            glDisable(GL_FOG);
            glDisable(GL_LIGHTING);
            glDepthMask(false);
            glEnable(GL_BLEND);
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
            glUseProgram(program);
            glUniform4f(motion, (float) now.travel, (float) now.stretch, (float) now.light, (float) seconds);
            glUniform4f(field, sheath ? (float) now.sheath : 0, well ? (float) now.well : 0,
                    (float) now.flash, (float) opacity);
            colour(coolAt, cool);
            colour(warmAt, warm);
            Tessellator tessellator = Tessellator.getInstance();
            BufferBuilder b = tessellator.getBuffer();
            b.begin(GL_QUADS, DefaultVertexFormats.POSITION);
            for (int face = 0; face < 6; face++) for (int corner = 0; corner < 4; corner++) {
                double u = corner == 0 || corner == 3 ? -20 : 20, v = corner < 2 ? -20 : 20, w = face < 3 ? -20 : 20;
                int axis = face % 3;
                b.pos(axis == 0 ? w : u, axis == 1 ? w : axis == 0 ? u : v, axis == 2 ? w : v).endVertex();
            }
            tessellator.draw();
        } finally {
            glUseProgram(previous);
            glPopAttrib();
        }
    }
}

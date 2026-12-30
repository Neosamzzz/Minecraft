package newearth.client;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.resources.IResource;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.BufferUtils;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE;
import static org.lwjgl.opengl.GL13.*;
import static org.lwjgl.opengl.GL14.*;
import static org.lwjgl.opengl.GL15.*;
import static org.lwjgl.opengl.GL20.*;
import static org.lwjgl.opengl.GL30.*;

/** One animated texture, redrawn at most 30 times a second. Let each vanilla item transform orient a single plane. */
final class CoreParticles {
    private static final int RES = 512;
    /** A little under a thirtieth of a second, so that a 60 Hz screen settles on every other frame. */
    private static final long INTERVAL = 30_000_000L;
    private int vao, vbo, fbo, canvas, count, flow, light;
    private int axis, weight, plane;
    private int sprite, rimIcon, lastDraw = -1;
    private long drawn;
    private CoreBezel bezel;
    private final FloatBuffer matrix = BufferUtils.createFloatBuffer(16);

    private static byte[] data(String name) throws IOException {
        ResourceLocation id = new ResourceLocation(newearth.NewEarth.MOD_ID, "energy_core/" + name);
        try (IResource r = Minecraft.getMinecraft().getResourceManager().getResource(id);
            InputStream in = r.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    private static int shader(int type, String path) throws IOException {
        String source = new String(data(path), StandardCharsets.UTF_8);
        int s = glCreateShader(type);
        glShaderSource(s, source);
        glCompileShader(s);
        if (glGetShaderi(s, GL_COMPILE_STATUS)==0) {
            String err = glGetShaderInfoLog(s, 2048);
            glDeleteShader(s);
            throw new IOException(path+": "+err);
        }
        return s;
    }

    private static int program(String name) throws IOException {
        int v = shader(GL_VERTEX_SHADER, name+".vert"), f = 0, program = 0;
        try {
            f = shader(GL_FRAGMENT_SHADER, name+".frag");
            program = glCreateProgram();
            glAttachShader(program, v);
            glAttachShader(program, f);
            glBindAttribLocation(program, 0, "seed");
            glBindAttribLocation(program, 1, "shape");
            glBindAttribLocation(program, 2, "tint");
            glLinkProgram(program);
            if (glGetProgrami(program, GL_LINK_STATUS)==0) {
                String err = glGetProgramInfoLog(program, 2048);
                glDeleteProgram(program);
                throw new IOException(name+": "+err);
            }
            return program;
        } finally {
            glDeleteShader(v);
            if (f != 0) glDeleteShader(f);
        }
    }

    private static int texture(boolean hdr) {
        int tex = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, tex);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        glTexImage2D(GL_TEXTURE_2D, 0, hdr?GL_RGBA16F:GL_RGBA8, RES, RES, 0, GL_RGBA, GL_UNSIGNED_BYTE, (ByteBuffer)null);
        return tex;
    }

    private void init() throws IOException {
        bezel = new CoreBezel(data("bezel.bin"));
        byte[] rgba = data("bezel_ui.bin");
        if (rgba.length!=RES*RES*4) throw new IOException("Invalid bezel icon");
        ByteBuffer bitmap = BufferUtils.createByteBuffer(rgba.length);
        bitmap.put(rgba);
        bitmap.flip();
        rimIcon = texture(false);
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, RES, RES, GL_RGBA, GL_UNSIGNED_BYTE, bitmap);
        glGenerateMipmap(GL_TEXTURE_2D);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR);
        flow = program("flow");
        light = program("light");
        axis = glGetUniformLocation(flow, "view");
        weight = glGetUniformLocation(flow, "density");
        plane = glGetUniformLocation(light, "view");
        glUseProgram(light);
        glUniform1i(glGetUniformLocation(light, "cloud"), 0);
        glUniform1f(glGetUniformLocation(light, "texel"), 1f/RES);
        byte[] bins = data("dust.bin");
        count = bins.length/12;
        if (count==0||count*12!=bins.length) throw new IOException("Invalid particle record");
        ByteBuffer vertices = BufferUtils.createByteBuffer(bins.length);
        vertices.put(bins);
        vertices.flip();
        vao = glGenVertexArrays();
        glBindVertexArray(vao);
        vbo = glGenBuffers();
        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        glBufferData(GL_ARRAY_BUFFER, vertices, GL_STATIC_DRAW);
        for (int i = 0; i < 3; i++) glEnableVertexAttribArray(i);
        glVertexAttribPointer(0, 2, GL_UNSIGNED_SHORT, true, 12, 0L);
        glVertexAttribPointer(1, 4, GL_UNSIGNED_BYTE, true, 12, 4L);
        glVertexAttribPointer(2, 4, GL_UNSIGNED_BYTE, true, 12, 8L);
        canvas = texture(true);
        fbo = glGenFramebuffers();
        glBindFramebuffer(GL_FRAMEBUFFER, fbo);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, canvas, 0);
        if (glCheckFramebufferStatus(GL_FRAMEBUFFER)!=GL_FRAMEBUFFER_COMPLETE) throw new IOException("HDR target unsupported");
        org.apache.logging.log4j.LogManager.getLogger("NewEarth/EnergyCore").info("Loaded {} particles and the metal frame", count);
    }

    void dispose() {
        if (bezel!=null) bezel.dispose();
        if (flow!=0) glDeleteProgram(flow);
        if (light!=0) glDeleteProgram(light);
        if (vao!=0) glDeleteVertexArrays(vao);
        if (vbo!=0) glDeleteBuffers(vbo);
        if (canvas!=0) glDeleteTextures(canvas);
        if (fbo!=0) glDeleteFramebuffers(fbo);
        if (sprite!=0) glDeleteTextures(sprite);
        if (rimIcon!=0) glDeleteTextures(rimIcon);
    }

    private void generate(float t) throws IOException {
        int draw = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING), read = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
        int prog = glGetInteger(GL_CURRENT_PROGRAM), buffer = glGetInteger(GL_ARRAY_BUFFER_BINDING), array = glGetInteger(GL_VERTEX_ARRAY_BINDING);
        glPushAttrib(GL_VIEWPORT_BIT|GL_ENABLE_BIT|GL_COLOR_BUFFER_BIT|GL_POINT_BIT|GL_DEPTH_BUFFER_BIT|GL_CURRENT_BIT);
        try {
            if (fbo==0) init();
            if (sprite==0) sprite = texture(false);
            glBindFramebuffer(GL_FRAMEBUFFER, fbo);
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, canvas, 0);
            glViewport(0, 0, RES, RES);
            glDisable(GL_CULL_FACE);
            glDisable(GL_ALPHA_TEST);
            glDisable(GL_DEPTH_TEST);
            glDisable(GL_SCISSOR_TEST);
            glDisable(GL_STENCIL_TEST);
            glDisable(GL_FRAMEBUFFER_SRGB);
            glDisable(GL_FOG);
            glDepthMask(false);
            glColorMask(true, true, true, true);
            glClearColor(0, 0, 0, 0);
            glClear(GL_COLOR_BUFFER_BIT);
            glBindTexture(GL_TEXTURE_2D, 0);
            glEnable(GL_BLEND);
            glBlendEquation(GL_FUNC_ADD);
            glBlendFunc(GL_ONE, GL_ONE);
            glEnable(GL_VERTEX_PROGRAM_POINT_SIZE);
            glEnable(GL_POINT_SPRITE);
            glBindVertexArray(vao);
            glUseProgram(flow);
            float sp = .275637f, cp = .961262f, yaw = 0;
            glUniform4f(axis, t, sp, cp, yaw);
            glUniform2f(weight, RES, 1f);
            glDrawArrays(GL_POINTS, 0, count);
            glBindVertexArray(0);
            glDisable(GL_BLEND);
            glDisable(GL_POINT_SPRITE);
            glDisable(GL_VERTEX_PROGRAM_POINT_SIZE);
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, sprite, 0);
            glUseProgram(light);
            glUniform4f(plane, t, sp, cp, yaw);
            glBindTexture(GL_TEXTURE_2D, canvas);
            glBegin(GL_QUADS);
            glVertex2f(-1, -1);
            glVertex2f(1, -1);
            glVertex2f(1, 1);
            glVertex2f(-1, 1);
            glEnd();
            glBindTexture(GL_TEXTURE_2D, sprite);
            glGenerateMipmap(GL_TEXTURE_2D);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR);
        } finally {
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, draw);
            glBindFramebuffer(GL_READ_FRAMEBUFFER, read);
            glUseProgram(prog);
            glBindVertexArray(array);
            glBindBuffer(GL_ARRAY_BUFFER, buffer);
            glPopAttrib();
        }
    }

    // Shared by the two sides, UI, held items and frames. Accumulate outside the pack's entity pass.
    void prepare(int frame, float time) throws IOException {
        if (lastDraw!=frame-1) return;
        long now = System.nanoTime();
        if (sprite!=0 && now-drawn<INTERVAL) return;
        drawn = now;
        int unit = glGetInteger(GL_ACTIVE_TEXTURE);
        glActiveTexture(GL_TEXTURE0);
        int bound = glGetInteger(GL_TEXTURE_BINDING_2D);
        try {
            generate(time);
        } finally {
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D, bound);
            glActiveTexture(unit);
        }
    }

    void draw(int frame, float size, boolean gui) {
        lastDraw = frame;
        if (sprite==0) return;
        // Keep the exact frame/ground rotation, even at grazing angles. Swap UVs only
        // when looking at the back so that the vortex spins in the same direction.
        boolean back = false;
        if (!gui) {
            matrix.clear();
            net.minecraft.client.renderer.GlStateManager.getFloat(GL_MODELVIEW_MATRIX, matrix);
            back = matrix.get(8)*matrix.get(12)+matrix.get(9)*matrix.get(13)+matrix.get(10)*matrix.get(14)>0;
        }
        int active = glGetInteger(GL_ACTIVE_TEXTURE);
        glActiveTexture(GL_TEXTURE0);
        int prev = glGetInteger(GL_TEXTURE_BINDING_2D);
        try {
            glPushAttrib(GL_ENABLE_BIT|GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT|GL_CURRENT_BIT);
            try {
                glBindTexture(GL_TEXTURE_2D, sprite);
                glDisable(GL_LIGHTING);
                glDisable(GL_CULL_FACE);
                glEnable(GL_TEXTURE_2D);
                glEnable(GL_BLEND);
                glBlendFuncSeparate(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
                glEnable(GL_ALPHA_TEST);
                glAlphaFunc(GL_GREATER, gui?.018f:.063f);
                // Sky and cloud compositors need a surface depth for surviving star fragments.
                glDepthMask(!gui);
                glColor4f(1, 1, 1, 1);
                glScalef(size*.5f, size*.5f, size*.5f);
                Tessellator tess = Tessellator.getInstance();
                BufferBuilder out = tess.getBuffer();
                out.begin(GL_QUADS, DefaultVertexFormats.ITEM);
                float left = back?1:0, right = 1-left;
                int normal = back?-1:1;
                // The original transparent effect is unchanged. Its faint edge
                // ends under the metal lip, clear of the channel in the outer wall.
                float half = .92f;
                point(out, -half, -half, left, 0, normal);
                point(out, half, -half, right, 0, normal);
                point(out, half, half, right, 1, normal);
                point(out, -half, half, left, 1, normal);
                tess.draw();
                if (gui) {
                    glBindTexture(GL_TEXTURE_2D, rimIcon);
                    out.begin(GL_QUADS, DefaultVertexFormats.ITEM);
                    point(out, -1, -1, 0, 0, 1);
                    point(out, 1, -1, 1, 0, 1);
                    point(out, 1, 1, 1, 1, 1);
                    point(out, -1, 1, 0, 1, 1);
                    tess.draw();
                } else {
                    bezel.draw(matrix);
                }
            } finally {
                glPopAttrib();
            }
        } finally {
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D, prev);
            glActiveTexture(active);
        }
    }

    private static void point(BufferBuilder out, float x, float y, float u, float v, int normal) {
        out.pos(x, y, 0).color(255, 255, 255, 255).tex(u, v).normal(0, 0, normal).endVertex();
    }
}

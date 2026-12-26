package newearth.client;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import org.lwjgl.BufferUtils;
import static org.lwjgl.opengl.GL11.*;

/** Solid two-sided housing. Quads contain object-space positions, normals and metal or enamel colours. */
final class CoreBezel {
    private static final int METAL = 1, EMISSIVE = 2, CRYSTAL = 3;
    private static final int FLOATS_PER_FACE = 15; // normal then four xyz positions
    private static final int BYTES_PER_FACE = Integer.BYTES + FLOATS_PER_FACE * Float.BYTES;
    private final float[] data;
    private final int[] material;
    private final int white;

    CoreBezel(byte[] bytes) throws IOException {
        if (bytes.length == 0 || bytes.length % BYTES_PER_FACE != 0) throw new IOException("Bad housing mesh");
        DataInputStream stream = new DataInputStream(new ByteArrayInputStream(bytes));
        int count = bytes.length / BYTES_PER_FACE;
        data = new float[count * FLOATS_PER_FACE];
        material = new int[count];
        for (int i = 0; i < count; i++) {
            material[i] = stream.readInt();
            for (int p = 0; p < FLOATS_PER_FACE; p++) data[i * FLOATS_PER_FACE + p] = stream.readFloat();
        }
        ByteBuffer one = BufferUtils.createByteBuffer(4);
        one.putInt(-1);
        one.flip();
        white = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, white);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, 1, 1, 0, GL_RGBA, GL_UNSIGNED_BYTE, one);
    }

    void dispose() { glDeleteTextures(white); }

    private static int channel(float v) { return Math.min(255, Math.max(0, Math.round(v))); }

    void draw(FloatBuffer m) {
        float a = m.get(0), b = m.get(1), c = m.get(2);
        float inv = (float)(1./Math.sqrt(Math.max(.00000001, a*a+b*b+c*c)));
        float vx = -m.get(12), vy = -m.get(13), vz = -m.get(14);
        float iv = (float)(1./Math.sqrt(Math.max(.0000001, vx*vx+vy*vy+vz*vz)));
        vx*=iv;
        vy*=iv;
        vz*=iv;
        glBindTexture(GL_TEXTURE_2D, white);
        Tessellator tess = Tessellator.getInstance();
        BufferBuilder out = tess.getBuffer();
        out.begin(GL_QUADS, DefaultVertexFormats.ITEM);
        for (int f = 0; f < material.length; f++) {
            int k = FLOATS_PER_FACE * f;
            float x = data[k], y = data[k+1], z = data[k+2];
            float nx = (a*x+m.get(4)*y+m.get(8)*z)*inv;
            float ny = (b*x+m.get(5)*y+m.get(9)*z)*inv;
            float nz = (c*x+m.get(6)*y+m.get(10)*z)*inv;
            int tag = material[f], kind = tag >>> 24;
            float value = 1f, gloss = 0;
            // Shade the bevels in eye space so their highlights follow the item's rotation.
            if (kind != EMISSIVE) {
                float key = -.48f*nx+.69f*ny+.54f*nz;
                float edge = Math.max(0, .84f*nx-.28f*ny+.46f*nz);
                float h = (nx*vx+ny*vy+nz*vz);
                float spec = Math.max(0, Math.min(1, (key+h)*.556f));
                float s = spec*spec; s*=s; s*=s; s*=s;
                value = .61f+.50f*Math.max(0, key)+.26f*edge;
                if (kind == METAL) gloss = 72*s + 22*edge*edge*edge*edge;
                if (kind == CRYSTAL) {
                    value = .90f + .18f*key;
                    gloss = 36*s;
                }
            }
            int r = channel(((tag>>16)&255)*value+.8f*gloss);
            int g = channel(((tag>>8)&255)*value+.93f*gloss);
            int b0 = channel((tag&255)*value+gloss);
            for (int p = k + 3; p < k + FLOATS_PER_FACE; p += 3) {
                out.pos(data[p], data[p+1], data[p+2]).color(r, g, b0, 255).tex(.5, .5).normal(x, y, z).endVertex();
            }
        }
        tess.draw();
    }
}

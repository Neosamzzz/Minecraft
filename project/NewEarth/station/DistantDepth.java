package newearth.preview;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.apache.logging.log4j.LogManager;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL20.*;

/** Distant Horizons keeps the distant parts of the rings in a separate depth buffer. */
final class DistantDepth {
    private static final String API = "com.seibel.distanthorizons.api.";
    private static final DistantDepth INSTANCE = locate();
    private final Object renderer, enabled;
    private final Method id, read, direction;
    private final Field value, far;
    private int program;
    private boolean failed;

    private static DistantDepth locate() {
        try {
            return new DistantDepth();
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return null; // Optional mod absent, or an older API.
        }
    }

    private DistantDepth() throws ReflectiveOperationException {
        Class<?> api = Class.forName(API + "DhApi$Delayed");
        renderer = api.getField("renderProxy").get(null);
        Object config = api.getField("configs").get(null);
        if (renderer == null || config == null) throw new ReflectiveOperationException("DH not active");
        Class<?> proxy = Class.forName(API + "interfaces.render.IDhApiRenderProxy");
        id = proxy.getMethod("getDhDepthTextureGlId");
        direction = proxy.getMethod("getDepthDirection");
        far = direction.getReturnType().getField("farDepth");
        value = id.getReturnType().getField("payload");
        Object graphics = Class.forName(API + "interfaces.config.IDhApiConfig").getMethod("graphics").invoke(config);
        enabled = Class.forName(API + "interfaces.config.client.IDhApiGraphicsConfig")
                .getMethod("renderingEnabled").invoke(graphics);
        read = Class.forName(API + "interfaces.config.IDhApiConfigValue").getMethod("getValue");
    }

    private static int shader(int type, String src) {
        int shader = glCreateShader(type);
        glShaderSource(shader, "#version 120\n" + src);
        glCompileShader(shader);
        if (glGetShaderi(shader, GL_COMPILE_STATUS) == GL_FALSE) {
            String message = glGetShaderInfoLog(shader, 1024);
            glDeleteShader(shader);
            throw new IllegalStateException(message);
        }
        return shader;
    }

    private static int create() {
        int p = glCreateProgram();
        try {
            // Reserve only a far depth value for LOD geometry. Do not write colour,
            // approximate distances, force terrain generation, or read pixels back.
            int vs = shader(GL_VERTEX_SHADER, "varying vec2 uv; void main(){"
                    + "uv=gl_Vertex.xy*.5+.5; gl_Position=vec4(gl_Vertex.xy,0.99999964,1.);}");
            glAttachShader(p, vs);
            glDeleteShader(vs);
            int fs = shader(GL_FRAGMENT_SHADER, "varying vec2 uv; uniform sampler2D dh; uniform float clearDepth;"
                    + "void main(){if(texture2D(dh,uv).r==clearDepth) discard; gl_FragColor=vec4(0.);}");
            glAttachShader(p, fs);
            glDeleteShader(fs);
            glLinkProgram(p);
            if (glGetProgrami(p, GL_LINK_STATUS) == GL_FALSE)
                throw new IllegalStateException(glGetProgramInfoLog(p, 1024));
            return p;
        } catch (RuntimeException ex) {
            glDeleteProgram(p);
            throw ex;
        }
    }

    static void protect() {
        DistantDepth dh = INSTANCE;
        if (dh == null || dh.failed) return;
        try {
            if (!Boolean.TRUE.equals(dh.read.invoke(dh.enabled))) return;
            Object result = dh.value.get(dh.id.invoke(dh.renderer));
            if (!(result instanceof Integer) || (Integer)result <= 0 || !glIsTexture((Integer)result)) return;
            float clear = dh.far.getFloat(dh.direction.invoke(dh.renderer));
            if (dh.program == 0) dh.program = create();
            dh.mask((Integer)result, clear);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            dh.failed = true;
            LogManager.getLogger(StationPreview.ID).warn("Could not read the optional DH depth buffer", ex);
        }
    }

    private void mask(int texture, float clear) {
        int previous = glGetInteger(GL_CURRENT_PROGRAM);
        int binding = glGetInteger(GL_TEXTURE_BINDING_2D);
        glPushAttrib(GL_DEPTH_BUFFER_BIT | GL_COLOR_BUFFER_BIT | GL_ENABLE_BIT);
        try {
            glColorMask(false, false, false, false);
            glEnable(GL_DEPTH_TEST);
            glDepthMask(true);
            glDepthFunc(GL_LESS);
            glDisable(GL_CULL_FACE);
            glDisable(GL_ALPHA_TEST);
            glUseProgram(program);
            glUniform1f(glGetUniformLocation(program, "clearDepth"), clear);
            glBindTexture(GL_TEXTURE_2D, texture);
            glBegin(GL_QUADS);
            glVertex2f(-1, -1);
            glVertex2f(1, -1);
            glVertex2f(1, 1);
            glVertex2f(-1, 1);
            glEnd();
        } finally {
            glBindTexture(GL_TEXTURE_2D, binding);
            glUseProgram(previous);
            glPopAttrib();
        }
    }
}

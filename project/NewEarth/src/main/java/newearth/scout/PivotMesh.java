package newearth.scout;

import java.io.*;
import java.nio.*;
import java.util.zip.GZIPInputStream;
import org.lwjgl.BufferUtils;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL15.*;

/** Indexed mesh with shared samples for the rigid slides, skin folds and wheel carriers. */
final class PivotMesh {
    private static final class Batch {
        int group,texture,lamp;
        int count;
        long offset;
    }
    private final Batch[] parts;
    private final short[][] samples;
    private final int[] points;
    private final ByteBuffer colors;
    private final FloatBuffer coords,positions;
    private final float[] scratch;
    private final int xyzBuffer=glGenBuffers(),uvBuffer=glGenBuffers(),colorBuffer=glGenBuffers(),indexBuffer=glGenBuffers();
    private float last=-1;
    PivotMesh() throws IOException {
        this(false);
    }
    PivotMesh(boolean wreck) throws IOException {
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new GZIPInputStream(
                PivotMesh.class.getResourceAsStream(wreck?"/assets/newearth/scout/wreck.bin.gz":"/assets/newearth/scout/scout.bin.gz"),65536),65536))){
            if(in.readInt()!=0x53435436)throw new IOException("Pivot model version");
            int n=in.readInt();
            int[] texture=new int[n],lamp=new int[n];
            glPixelStorei(GL_UNPACK_ALIGNMENT,1);
            for(int i=0;i<n;i++){
                lamp[i]=in.readInt();
                int w=in.readInt(),h=in.readInt();
                byte[] image=new byte[w*h*3];in.readFully(image);
                ByteBuffer buf=BufferUtils.createByteBuffer(image.length);buf.put(image).flip();
                texture[i]=glGenTextures();glBindTexture(GL_TEXTURE_2D,texture[i]);
                glTexImage2D(GL_TEXTURE_2D,0,GL_RGB8,w,h,0,GL_RGB,GL_UNSIGNED_BYTE,buf);
                glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
                glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_NEAREST);
                glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_REPEAT);
                glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_REPEAT);
            }
            glPixelStorei(GL_UNPACK_ALIGNMENT,4);
            int nv=in.readInt(),nc=in.readInt();
            points=new int[nc];coords=BufferUtils.createFloatBuffer(nc*2);
            colors=BufferUtils.createByteBuffer(nc*4);positions=BufferUtils.createFloatBuffer(nc*3);
            scratch=new float[nc*3];
            byte[] rgba=new byte[4];
            for(int i=0;i<nc;i++){
                points[i]=3*in.readInt();coords.put(in.readFloat()).put(in.readFloat());
                in.readFully(rgba);colors.put(rgba);
            }
            colors.flip();coords.flip();
            parts=new Batch[in.readInt()];
            IntBuffer[] segments=new IntBuffer[parts.length];int total=0;
            for(int i=0;i<parts.length;i++){
                Batch p=parts[i]=new Batch();
                p.group=in.readInt();int id=in.readInt(),size=in.readInt();
                p.texture=texture[id];p.lamp=lamp[id];
                byte[] buf=new byte[size*4];in.readFully(buf);
                segments[i]=ByteBuffer.wrap(buf).asIntBuffer();p.count=size;p.offset=total*4L;total+=size;
            }
            IntBuffer indices=BufferUtils.createIntBuffer(total);
            for(IntBuffer segment:segments)indices.put(segment);
            indices.flip();
            int prevV=glGetInteger(GL_ARRAY_BUFFER_BINDING),prevI=glGetInteger(GL_ELEMENT_ARRAY_BUFFER_BINDING);
            glBindBuffer(GL_ARRAY_BUFFER,uvBuffer);glBufferData(GL_ARRAY_BUFFER,coords,GL_STATIC_DRAW);
            glBindBuffer(GL_ARRAY_BUFFER,colorBuffer);glBufferData(GL_ARRAY_BUFFER,colors,GL_STATIC_DRAW);
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,indexBuffer);glBufferData(GL_ELEMENT_ARRAY_BUFFER,indices,GL_STATIC_DRAW);
            glBindBuffer(GL_ARRAY_BUFFER,prevV);glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,prevI);
            samples=new short[in.readInt()][nv*3];
            if(samples.length!=(wreck?1:Pivot.forward.length))throw new IOException("Model frame count");
            byte[] bytes=new byte[nv*6];
            for(int f=0;f<samples.length;f++){
                in.readFully(bytes);ByteBuffer.wrap(bytes).asShortBuffer().get(samples[f]);
                if(f>0)for(int j=0;j<nv*3;j++)samples[f][j]+=samples[f-1][j];
            }
        }
    }
    void bind(float tick){
        glBindBuffer(GL_ARRAY_BUFFER,xyzBuffer);
        if(last!=tick){
            float f=tick/Pivot.STRIDE;
            boolean still=samples.length==1;
            int i=still?0:Math.min(samples.length-2,(int)f);
            float b=still?0:(f-i)/6200f,a=(still?1f/3100f:1f/6200f)-b;
            short[] src=samples[i],dst=still?src:samples[i+1];
            int j=0;
            for(int v:points){
                scratch[j++]=a*src[v]+b*dst[v];
                scratch[j++]=a*src[v+1]+b*dst[v+1];
                scratch[j++]=a*src[v+2]+b*dst[v+2];
            }
            positions.clear();positions.put(scratch).flip();
            glBufferData(GL_ARRAY_BUFFER,positions,GL_STREAM_DRAW);
            last=tick;
        }
        glEnableClientState(GL_VERTEX_ARRAY);glVertexPointer(3,GL_FLOAT,0,0L);
        glBindBuffer(GL_ARRAY_BUFFER,uvBuffer);
        glEnableClientState(GL_TEXTURE_COORD_ARRAY);glTexCoordPointer(2,GL_FLOAT,0,0L);
        glBindBuffer(GL_ARRAY_BUFFER,colorBuffer);
        glEnableClientState(GL_COLOR_ARRAY);glColorPointer(4,GL_UNSIGNED_BYTE,0,0L);
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,indexBuffer);
        glDisableClientState(GL_NORMAL_ARRAY);
    }
    void draw(int group,Rover r){
        for(Batch p:parts){
            if(p.group!=group)continue;
            if(p.lamp==0)glBindTexture(GL_TEXTURE_2D,p.texture);
            else {
                glDisableClientState(GL_COLOR_ARRAY);glDisable(GL_TEXTURE_2D);
                boolean stop=(r.pedals()&16)!=0;
                if(p.lamp==23)glColor3f(stop?1f:r.lit()?.64f:.23f,stop?.095f:.022f,.018f);
                else if(!r.lit())glColor3f(.21f,.24f,.27f);
                else if(p.lamp==22)glColor3f(1,.985f,.87f);
                else glColor3f(1,.69f,.32f);
            }
            glDrawElements(GL_TRIANGLES,p.count,GL_UNSIGNED_INT,p.offset);
            if(p.lamp!=0){glEnable(GL_TEXTURE_2D);glEnableClientState(GL_COLOR_ARRAY);}
        }
    }
}

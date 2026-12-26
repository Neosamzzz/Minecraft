package newearth.scout;

import net.minecraft.util.math.*;
import static org.lwjgl.opengl.GL11.*;

// Project the low beams onto exposed road and wall faces. No world edits.
final class Headlights {
    private final double[] reach=new double[57];
    private double x,y,z,s,c,brightness;
    void draw(Rover r,float pt,float angle,double rx,double ry,double rz){
        if(!r.lit()||rx*rx+ry*ry+rz*rz>48*48)return;
        double a=Math.toRadians(angle);
        s=Math.sin(a);c=Math.cos(a);
        x=r.lastTickPosX+(r.posX-r.lastTickPosX)*pt-3.34*s;
        y=r.lastTickPosY+(r.posY-r.lastTickPosY)*pt+.99;
        z=r.lastTickPosZ+(r.posZ-r.lastTickPosZ)*pt+3.34*c;
        double ex=x-15*s,ez=z+15*c;
        brightness=.37-.20*r.world.getSunBrightness(pt);
        Vec3d origin=new Vec3d(x,y,z);
        for(int i=0;i<reach.length;i++){
            double k=(i-28)/28.;
            Vec3d end=origin.add(15*(k*c-s),-.50,15*(k*s+c));
            RayTraceResult hit=r.world.rayTraceBlocks(origin,end,false,true,false);
            reach[i]=hit==null?15:(hit.hitVec.z-z)*c-(hit.hitVec.x-x)*s;
        }
        double dx=5.6*Math.abs(c),dz=5.6*Math.abs(s);
        java.util.List<AxisAlignedBB> floor=r.world.getCollisionBoxes(null,new AxisAlignedBB(
            Math.min(x,ex)-dx,y-2.7,Math.min(z,ez)-dz,Math.max(x,ex)+dx,y+1.1,Math.max(z,ez)+dz));
        glPushMatrix();glTranslated(rx-3.34*s-x,ry+.99-y,rz+3.34*c-z);
        glDisable(GL_TEXTURE_2D);glEnable(GL_BLEND);glBlendFunc(GL_SRC_ALPHA,GL_ONE);
        glDepthMask(false);glBegin(GL_QUADS);
        for(AxisAlignedBB b:floor){
            double u=b.minX,v=b.maxX,p=b.minZ,q=b.maxZ,t=b.maxY,l=b.minY;
            double ox=(u+v)*.5-x,oz=(p+q)*.5-z,f=oz*c-ox*s;
            if(f<-.5||f>15.7||Math.abs(ox*c+oz*s)>2.35+.30*f)continue;
            if(t<=y){
                double h=t+.008;
                vertex(u,h,p);vertex(v,h,p);vertex(v,h,q);vertex(u,h,q);
            }
            if(t<=y-.96)continue;
            if(x<u||x>v){
                double h=x<u?u-.008:v+.008;
                vertex(h,l,p);vertex(h,l,q);vertex(h,t,q);vertex(h,t,p);
            }
            if(z<p||z>q){
                double h=z<p?p-.008:q+.008;
                vertex(u,l,h);vertex(v,l,h);vertex(v,t,h);vertex(u,t,h);
            }
        }
        glEnd();glDepthMask(true);glDisable(GL_BLEND);glEnable(GL_TEXTURE_2D);
        glColor4f(1,1,1,1);glPopMatrix();
    }
    private void vertex(double u,double v,double w){
        double dx=u-x,dz=w-z,f=dz*c-dx*s,h=dx*c+dz*s;
        double alpha=0;
        if(f>0&&f<15&&v<y+1){
            int ray=MathHelper.clamp((int)Math.round(28+28*h/f),0,56);
            double d=(Math.abs(h)-.52)/(.91+.255*f);
            double fade=1-f/15;
            double cut=MathHelper.clamp((reach[ray]+.5-f)*2,0,1);
            alpha=brightness*Math.max(0,1-d*d)*Math.min(1,f*.82)*fade*(1+f*.035)*cut
                *MathHelper.clamp(1-(v-y),0,1);
        }
        glColor4f(1,.89f,.67f,(float)alpha);
        glVertex3d(u,v,w);
    }
}

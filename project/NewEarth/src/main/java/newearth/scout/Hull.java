package newearth.scout;

import java.util.List;
import net.minecraft.util.math.AxisAlignedBB;

// Coordinates in blocks from the model origin, +Z towards the nose.
// A rigid hull. Each part shares the same vertical displacement and yaw.
final class Hull {
    static final double EPS=1e-7;
    private static final double[][] PARTS={
        // lateral center, half width, rear, front, bottom, top
        {0,1.06,-2.60,2.32,.38,1.52},
        {0,.96,-1.95,1.25,1.52,1.90},
        {0,.88,-.94,.96,1.90,2.09},
        {0,.90,1.25,2.10,1.52,1.73},
        {0,.82,2.32,3.02,.43,1.32},
        {0,.69,3.02,3.45,.49,1.18},
        {0,1.54,-2.42,-1.61,.56,1.19},
        {0,1.54,1.54,2.43,.56,1.19},
        {1.864,.365,1.26,2.82,0,1.59},
        {-1.864,.365,1.26,2.82,0,1.59},
        {1.864,.365,-2.87,-1.31,0,1.59},
        {-1.864,.365,-2.87,-1.31,0,1.59}
    };
    final List<AxisAlignedBB> blocks;
    private final double[][] parts;
    private final double bottom,top;
    final double x,y,z;
    private double c,s,lo,hi;
    double dx,dy,dz;
    boolean grounded;
    Hull(List<AxisAlignedBB> blocks,double x,double y,double z){
        this(blocks,x,y,z,PARTS);
    }
    Hull(List<AxisAlignedBB> blocks,double x,double y,double z,double[][] parts){
        this.blocks=blocks;this.x=x;this.y=y;this.z=z;this.parts=parts;
        double lo=0,hi=0;
        for(double[] part:parts){lo=Math.min(lo,part[4]);hi=Math.max(hi,part[5]);}
        bottom=lo;top=hi;
    }
    private void orient(float yaw){
        double a=Math.toRadians(yaw);c=Math.cos(a);s=Math.sin(a);
    }
    // Time interval of overlap on one separating axis. Touching is allowed.
    private boolean axis(double d,double r,double speed){
        if(Math.abs(speed)<EPS)return Math.abs(d)<r-EPS;
        double t=-d/speed,w=r/Math.abs(speed);
        lo=Math.max(lo,t-w);hi=Math.min(hi,t+w);
        return hi>lo+EPS;
    }
    private boolean sweep(double[] p,AxisAlignedBB b,double ox,double oy,double oz,double vx,double vy,double vz){
        lo=0;hi=1;
        double bottom=y+oy+p[4],top=y+oy+p[5];
        if(!axis((bottom+top-b.minY-b.maxY)*.5,(top-bottom+b.maxY-b.minY)*.5,vy))return false;
        double f=(p[2]+p[3])*.5,l=(p[3]-p[2])*.5,w=p[1];
        double rx=x+ox+p[0]*c-f*s-(b.minX+b.maxX)*.5;
        double rz=z+oz+p[0]*s+f*c-(b.minZ+b.maxZ)*.5;
        double u=(b.maxX-b.minX)*.5,v=(b.maxZ-b.minZ)*.5;
        double ac=Math.abs(c),as=Math.abs(s);
        return axis(rx,u+ac*w+as*l,vx)&&axis(rz,v+as*w+ac*l,vz)
            &&axis(rx*c+rz*s,w+ac*u+as*v,vx*c+vz*s)
            &&axis(rz*c-rx*s,l+ac*v+as*u,vz*c-vx*s);
    }
    boolean blocked(float yaw){return blocked(yaw,parts);}
    boolean blocked(float yaw,double[][] parts){
        orient(yaw);
        for(AxisAlignedBB b:blocks)if(b.maxY>y-3&&b.minY<y+8)
            for(double[] p:parts)if(sweep(p,b,0,0,0,0,0,0))return true;
        return false;
    }
    float turn(float from,float to){
        orient(from);
        if(from==to||blocked(from))return from;
        int n=(int)Math.ceil(Math.abs(to-from)/1.25);
        float safe=from;
        for(int i=1;i<=n;i++){
            float next=from+(to-from)*i/n;
            if(blocked(next)){
                for(int j=0;j<8;j++){
                    float mid=(safe+next)*.5f;
                    if(blocked(mid))next=mid;else safe=mid;
                }
                orient(safe);return safe;
            }
            safe=next;
        }
        return safe;
    }
    private double clip(double ox,double oy,double oz,double vx,double vy,double vz){
        double t=1;
        for(AxisAlignedBB b:blocks){
            if(b.maxY<=y+oy+bottom+Math.min(0,vy)+EPS||b.minY>=y+oy+top+Math.max(0,vy)-EPS)continue;
            for(double[] p:parts){
                if(sweep(p,b,ox,oy,oz,vx,vy,vz)&&lo<t){
                    double hit=lo;
                    if(hit==0&&sweep(p,b,ox,oy,oz,0,0,0))continue;
                    t=hit;
                    if(t==0)return 0;
                }
            }
        }
        return t;
    }
    private void slide(double vx,double vz){
        double t=clip(0,dy,0,vx,0,vz);
        dx=t*vx;dz=t*vz;
        if(t==1)return;
        double rx=vx-dx,rz=vz-dz;
        double sx=rx*clip(dx,dy,dz,rx,0,0),sz=rz*clip(dx,dy,dz,0,0,rz);
        if(Math.abs(sx)>Math.abs(sz))dx+=sx;else dz+=sz;
    }
    void move(double vx,double vy,double vz,boolean wasGrounded,double step){
        dy=vy*clip(0,0,0,0,vy,0);
        grounded=vy<0&&dy>vy+EPS;
        slide(vx,vz);
        if(step<=0||!(grounded||wasGrounded)||vy>0||Math.hypot(dx-vx,dz-vz)<EPS)return;
        double bx=dx,by=dy,bz=dz;
        double rise=step*clip(0,by,0,0,step,0);
        if(rise<EPS)return;
        dy=by+rise;
        slide(vx,vz);
        if(dx*dx+dz*dz<=bx*bx+bz*bz+EPS){dx=bx;dy=by;dz=bz;return;}
        double down=clip(dx,dy,dz,0,-rise-.001,0);
        dy-=(rise+.001)*down;
        grounded=down<1;
    }
}

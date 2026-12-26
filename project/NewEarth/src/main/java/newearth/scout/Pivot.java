package newearth.scout;

import java.io.*;
import java.util.*;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.AxisAlignedBB;

/** Time and swept volumes from the very same evaluated poses used by the renderer. */
final class Pivot {
    static final int STRIDE=2, LAST;
    static final float[] forward, lift;
    static final double[][][] envelope;
    static {
        try(DataInputStream in=new DataInputStream(Pivot.class.getResourceAsStream("/assets/newearth/scout/pivot.dat"))){
            int count=in.readInt();
            LAST=(count-1)*STRIDE;
            forward=new float[count];lift=new float[count];
            envelope=new double[count][3][6];
            for(int i=0;i<count;i++){
                forward[i]=in.readFloat();lift[i]=in.readFloat();
                for(double[] part:envelope[i])for(int j=0;j<6;j++)part[j]=in.readFloat();
            }
        } catch(IOException e){throw new ExceptionInInitializerError(e);}
    }
    static float sample(float[] values,float tick){
        float t=Math.max(0,Math.min(LAST,tick))/STRIDE;
        int i=Math.min((int)t,values.length-2);
        return values[i]+(values[i+1]-values[i])*(t-i);
    }
    static double side(int seat){return (seat%2==0?1:-1)*(seat<2?.413:.428);}
    static double offset(int seat,float tick){return seat<2?sample(forward,tick):.045;}
    static double height(int seat,float tick){return (seat<2?1.814:2.12)+sample(lift,tick);}
    static boolean clear(Rover car,int from,int to){
        double x=car.posX,y=car.posY,z=car.posZ;
        AxisAlignedBB scan=new AxisAlignedBB(x-5.2,y+.001,z-5.2,x+5.2,y+3.8,z+5.2);
        List<AxisAlignedBB> solids=new ArrayList<>(car.world.getCollisionBoxes(null,scan));
        for(Entity e:car.world.getEntitiesWithinAABBExcludingEntity(car,scan)){
            if(!e.isDead&&!car.isPassenger(e)&&(e.canBeCollidedWith()||e.preventEntitySpawning))
                solids.add(e.getEntityBoundingBox());
        }
        if(solids.isEmpty())return true;
        Hull h=new Hull(solids,x,y,z);
        int a=Math.min(from,to)/STRIDE,b=(Math.max(from,to)+STRIDE-1)/STRIDE;
        for(int f=a;f<=b;f++)if(h.blocked(car.rotationYaw,envelope[f]))return false;
        return b*STRIDE<=LAST-8||!h.blocked(car.rotationYaw,Atmosphere.FEET);
    }
    private Pivot(){}
}

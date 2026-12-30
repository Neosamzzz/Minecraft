package newearth.scout;

import java.util.List;
import java.util.Locale;
import java.util.ArrayDeque;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.math.*;
import net.minecraft.world.World;

/** Unbound 0.18.3 ShipEntity.fly, atmosphere branch, adapted to the Scout's server-authoritative hull. */
final class Atmosphere {
    // assets/unbound/ships.json: Albatross. Speeds and angles are per second, response per tick.
    static final double CRUISE=20./20, BOOST=34./20, LIFT=8./20, STRAFE=6./20, ACCEL=.09;
    static final float TURN=100f/20, LIMIT=55;
    static final int UP=16,BOOST_KEY=32,DOWN=64;
    static final double AXIS=1.69;
    // Foot centres, half-widths, fore/aft limits and mounting heights.
    // Same local coordinates and box format as Hull.
    static final double[][] FEET={
        {0,.36,1.15,2.37,0,.56},
        {-1.86,.40,-1.89,-.39,0,1.04},
        { 1.86,.40,-1.89,-.39,0,1.04}
    };
    private final Rover r;
    private int input,fresh;
    int climbing;
    boolean descending;
    private float targetYaw,targetPitch,yawRate,pitchRate;
    float pitch,bank,prevPitch,prevBank;
    boolean grounded=true;
    double clearance;
    private float gear,oldGear;
    float gear(float pt){
        float t=oldGear+(gear-oldGear)*pt;
        return t*t*(3-2*t);
    }
    Atmosphere(Rover vehicle){r=vehicle;}
    void accept(int keys,float yaw,float desiredPitch){
        if(!Float.isFinite(yaw)||!Float.isFinite(desiredPitch)||Math.abs(yaw)>1e7)return;
        input=keys&127;targetYaw=MathHelper.wrapDegrees(yaw);
        targetPitch=MathHelper.clamp(desiredPitch,-LIMIT,LIMIT);
        fresh=5;
    }
    void release(){fresh=input=climbing=0;descending=false;targetYaw=r.rotationYaw;targetPitch=0;dock=null;}
    void reset(){
        release();pitch=prevPitch=bank=prevBank=yawRate=pitchRate=0;
        grounded=true;clearance=0;
    }
    float pitch(float pt){return prevPitch+(pitch-prevPitch)*pt;}
    float bank(float pt){return prevBank+(bank-prevBank)*pt;}
    // Vanilla positions and metadata may arrive in bursts. Keep complete poses
    // in server order, using the former one-tick interpolation delay as a buffer.
    private final ArrayDeque<NBTTagCompound> frames=new ArrayDeque<>(4);
    private boolean primed;
    void publish(){
        NBTTagCompound f=new NBTTagCompound();
        f.setDouble("x",r.posX);f.setDouble("y",r.posY);f.setDouble("z",r.posZ);
        f.setFloat("h",r.rotationYaw);f.setFloat("p",pitch);f.setFloat("b",bank);
        r.getDataManager().set(Rover.AIR_FRAME,f);
    }
    void enqueue(NBTTagCompound f){
        if(f.isEmpty()){frames.clear();primed=false;return;}
        if(frames.size()==4)frames.removeFirst();
        frames.addLast(f);
    }
    boolean client(){
        prevPitch=pitch;prevBank=bank;
        grounded=r.getDataManager().get(Rover.PARKED);
        double previous=clearance;
        clearance=r.getDataManager().get(Rover.AGL);
        oldGear=gear;
        // ShipEntity.gear blends over eight ticks. Anticipate contact on descent.
        if(!r.expanded())gear=MathHelper.clamp((r.pose(1)-Pivot.LAST+8)/8f,0f,1f);
        else{
            boolean lower=grounded||clearance<1.25&&(clearance<previous||clearance==previous&&gear>0);
            gear=MathHelper.clamp(gear+(lower?.125f:-.125f),0f,1f);
            if(r.ticksExisted<=2)oldGear=gear=grounded?1:0;
        }
        if(!r.expanded()||r.getDataManager().get(Rover.AIR_FRAME).isEmpty()){
            frames.clear();primed=false;pitch=bank=0;return false;
        }
        if(frames.isEmpty()){primed=false;return true;}
        if(!primed&&frames.size()==1&&r.ticksExisted>2){primed=true;return true;}
        primed=true;
        NBTTagCompound f=frames.removeFirst();
        double x=f.getDouble("x"),y=f.getDouble("y"),z=f.getDouble("z");
        float delta=MathHelper.wrapDegrees(f.getFloat("h")-r.rotationYaw);
        pitch=f.getFloat("p");bank=f.getFloat("b");
        if(r.getDistanceSq(x,y,z)>36||r.ticksExisted<=2){
            r.setPositionAndRotation(x,y,z,f.getFloat("h"),0);
            r.lastTickPosX=x;r.lastTickPosY=y;r.lastTickPosZ=z;
            prevPitch=pitch;prevBank=bank;
        }else{
            r.setPosition(x,y,z);r.rotationYaw+=delta;
        }
        RideClient.follow(r,delta);
        return true;
    }
    // Body first banks about its forward axis, then pitches about the lateral axis.
    static Vec3d pose(double x,double y,double z,float pitch,float bank){
        double p=Math.toRadians(pitch),b=Math.toRadians(bank);
        double u=x*Math.cos(b)+(y-AXIS)*Math.sin(b),v=(y-AXIS)*Math.cos(b)-x*Math.sin(b);
        return new Vec3d(u,AXIS+v*Math.cos(p)-z*Math.sin(p),v*Math.sin(p)+z*Math.cos(p));
    }
    private static double[] project(double[] a,float pitch,float bank){
        double x0=100,x1=-100,y0=100,y1=-100,z0=100,z1=-100;
        for(int i=0;i<8;i++){
            Vec3d c=pose(a[0]+((i&1)==0?a[1]:-a[1]),a[4+((i>>1)&1)],a[2+((i>>2)&1)],pitch,bank);
            x0=Math.min(x0,c.x);x1=Math.max(x1,c.x);y0=Math.min(y0,c.y);y1=Math.max(y1,c.y);
            z0=Math.min(z0,c.z);z1=Math.max(z1,c.z);
        }
        return new double[]{(x1+x0)/2,(x1-x0)/2,z0,z1,y0,y1};
    }
    // Only the three shoes touch down. Leave the space between them clear.
    private static double[][] shape(float pitch,float bank){
        double[][] source=Pivot.envelope[Pivot.envelope.length-1];
        double[][] parts=new double[9+FEET.length][];
        int i=0;
        for(double[] box:source){
            for(int j=0;j<3;j++){
                double[] a=box.clone();double step=(box[3]-box[2])/3;
                a[2]=box[2]+step*j;a[3]=a[2]+step;
                parts[i++]=project(a,pitch,bank);
            }
        }
        System.arraycopy(FEET,0,parts,i,FEET.length);
        return parts;
    }
    private double floor(){
        double x=r.posX,y=r.posY,z=r.posZ;
        double ground=y-14;
        for(AxisAlignedBB block:r.world.getCollisionBoxes(null,new AxisAlignedBB(x-.32,y-14,z-.32,x+.32,y+.01,z+.32)))
            if(block.maxY<=y+.015)ground=Math.max(ground,block.maxY);
        return Math.max(0,y-ground);
    }
    private static float rate(float old,float delta){
        return old+.3f*(MathHelper.clamp(delta*.3f,-TURN,TURN)-old);
    }
    private static double blend(double now,double desired,double alpha){
        double next=now+(desired-now)*alpha;
        return Math.abs(next)<.00012?0:next;
    }
    private static boolean nearUnloaded(World world,double x,double y,double z){
        return !world.isBlockLoaded(new BlockPos(x,MathHelper.clamp(y,1,250),z));
    }
    private BlockPos dock;
    private float dockYaw;
    private int dockingTicks;
    private boolean moored;
    private void stopDock(EntityPlayer p,String reason){
        dock=null;moored=false;
        r.motionX=r.motionY=r.motionZ=0;
        PackedScout.say(p,reason);
    }
    void toggleDock(EntityPlayer p){
        if(dock!=null){stopDock(p,moored?"已解除停靠":"已取消自动停靠");return;}
        if(r.energy()==0){PackedScout.say(p,"电量不足，无法自动停靠");return;}
        List<BlockPos> pads=ScoutPad.nearby(r,16);
        for(BlockPos c:pads){
            if(ScoutPad.occupied(r,c))continue;
            double x=c.getX()+.5,y=c.getY()+ScoutPad.PLATE.maxY,z=c.getZ()+.5;
            if(!r.world.isAreaLoaded(c,5))continue;
            Hull landing=new Hull(r.world.getCollisionBoxes(null,new AxisAlignedBB(x-5,y,z-5,x+5,y+4,z+5)),x,y,z,shape(0,0));
            // Keep the charger beside a high pod, never under the low keel.
            float cardinal=Math.round(r.rotationYaw/90f)*90f;
            for(int offset:new int[]{0,90,-90,180}){
                if(landing.blocked(cardinal+offset))continue;
                dock=c;dockYaw=cardinal+offset;dockingTicks=0;moored=false;
                yawRate=pitchRate=0;
                PackedScout.say(p,"正在停靠，再按一次取消");
                return;
            }
        }
        PackedScout.say(p,pads.isEmpty()?"16 格内没有完整的 5×5 充电平台":"平台已被占用或空间不足");
    }
    private static double approach(double amount,double limit){
        return Math.copySign(Math.min(Math.abs(amount),Math.min(limit,Math.abs(amount)*.22+.025)),amount);
    }
    private void approachPad(EntityPlayer p){
        if(++dockingTicks>180||!ScoutPad.complete(r.world,dock)||ScoutPad.occupied(r,dock)){
            stopDock(p,"平台不可用，已取消停靠");return;
        }
        double x=r.posX,y=r.posY,z=r.posZ;
        double dx=dock.getX()+.5-x,dz=dock.getZ()+.5-z,dy=dock.getY()+ScoutPad.PLATE.maxY-y;
        double horizontal=Math.hypot(dx,dz);
        List<AxisAlignedBB> blocks=r.world.getCollisionBoxes(null,new AxisAlignedBB(x-6,y-2,z-6,x+6,y+7,z+6));
        float nextPitch=pitch+MathHelper.clamp(-pitch,-5f,5f),nextBank=bank+MathHelper.clamp(-bank,-4f,4f);
        Hull h=new Hull(blocks,x,y,z,shape(nextPitch,nextBank));
        if(h.blocked(r.rotationYaw)){stopDock(p,"附近有障碍物，已取消停靠");return;}
        pitch=nextPitch;bank=nextBank;
        float delta=MathHelper.wrapDegrees(dockYaw-r.rotationYaw);
        boolean level=pitch==0&&bank==0;
        boolean aligned=horizontal<.001&&Math.abs(delta)<.01&&level;
        // Lift over the rim, centre and align, then descend through the normal swept hull.
        double limit=Math.min(.52,.08+dockingTicks*.046);
        double vy=approach(aligned?dy:dy+1.8,limit);
        if(aligned&&dy<=0)vy=Math.max(dy-.01,Math.min(-.055,vy));
        double vx=0,vz=0;
        if(dy<=-1.35&&level){
            r.rotationYaw=h.turn(r.rotationYaw,r.rotationYaw+MathHelper.clamp(delta,-5f,5f));
            if(horizontal>0){
                double scale=approach(horizontal,limit)/horizontal;
                vx=dx*scale;vz=dz*scale;
            }
        }
        h.move(vx,vy,vz,false,0);
        boolean touchdown=aligned&&h.grounded&&Math.abs(h.dy-dy)<.002;
        if(!touchdown&&(Math.abs(h.dx-vx)>Hull.EPS||Math.abs(h.dy-vy)>Hull.EPS||Math.abs(h.dz-vz)>Hull.EPS)){
            stopDock(p,"路径受阻，已取消停靠");return;
        }
        applyMove(h,vx,vy,vz,0,p);
        if(touchdown){
            moored=true;dockingTicks=0;
            PackedScout.say(p,"已停靠，按空格起飞");
        }
    }
    void tick(){
        EntityPlayer pilot=r.occupant(0) instanceof EntityPlayer?(EntityPlayer)r.occupant(0):null;
        boolean powered=pilot!=null&&r.energy()>0;
        if(fresh>0)fresh--;else release();
        int keys=powered?input:DOWN;
        climbing=powered && (keys & (UP|DOWN))==UP && r.posY>=r.world.getHeight()-20 ? climbing+1 : 0;
        descending=powered && (keys & (UP|DOWN))==DOWN;
        if(dock!=null){
            if(!powered||moored&&((keys&UP)!=0||!ScoutPad.complete(r.world,dock)))dock=null;
            else if(!moored){approachPad(pilot);return;}
            else {
                keys=0;
                if(++dockingTicks==16){
                    ScoutPad.Port pad=ScoutPad.controller(r.world,dock);
                    if(pad!=null)PackedScout.say(pilot,(r.energy()>=Rover.CAPACITY?"电量已满":pad.charging()?"已停靠，正在充电":"已停靠，尚未充电")+"，按空格起飞");
                }
            }
        }
        boolean forward=(keys&1)!=0,up=(keys&UP)!=0,down=(keys&DOWN)!=0;
        int lateral=((keys&4)!=0?1:0)-((keys&8)!=0?1:0);
        double x=r.posX,y=r.posY,z=r.posZ;
        double agl=floor();
        float attitude=(float)MathHelper.clamp(agl/2.5,0,1);
        boolean parked=grounded&&!up&&!forward;
        float yawDiff=powered&&!parked?MathHelper.wrapDegrees(targetYaw-r.rotationYaw):0;
        float pitchGoal=powered&&!parked&&(forward||agl>=6)?targetPitch:0;
        yawRate=parked?0:rate(yawRate,yawDiff);
        pitchRate=rate(pitchRate,pitchGoal-pitch);
        float nextPitch=MathHelper.clamp(pitch+pitchRate,-LIMIT*attitude,LIMIT*attitude);
        float nextBank=(bank+.2f*(lateral*20-bank));
        nextBank=MathHelper.clamp(nextBank,-20*attitude,20*attitude);
        if(Math.abs(nextPitch)<.01f)nextPitch=0;
        if(Math.abs(nextBank)<.01f)nextBank=0;
        List<AxisAlignedBB> blocks=r.world.getCollisionBoxes(null,new AxisAlignedBB(x-6.7,y-4,z-6.7,x+6.7,y+8.7,z+6.7));
        Hull hull=new Hull(blocks,x,y,z,shape(nextPitch,nextBank));
        if(hull.blocked(r.rotationYaw)){
            hull=new Hull(blocks,x,y,z,shape(pitch,bank));
            pitchRate=0;
        }else {pitch=nextPitch;bank=nextBank;}
        r.rotationYaw=hull.turn(r.rotationYaw,r.rotationYaw+yawRate);
        double a=Math.toRadians(r.rotationYaw),p=Math.toRadians(pitch);
        double c=Math.cos(a),s=Math.sin(a);
        double travel=forward?((keys&BOOST_KEY)!=0?BOOST:CRUISE):(keys&2)!=0?-.25*CRUISE:0;
        double horizontal=travel*Math.cos(p);
        double tx=c*lateral*STRAFE-s*horizontal;
        double tz=s*lateral*STRAFE+c*horizontal;
        double ty=-Math.sin(p)*travel+((up?1:0)-(down?1:0))*LIFT;
        double accel=(tx*tx+ty*ty+tz*tz<r.motionX*r.motionX+r.motionY*r.motionY+r.motionZ*r.motionZ)?ACCEL*1.6:ACCEL;
        double vx=blend(r.motionX,tx,accel),vy=blend(r.motionY,ty,accel),vz=blend(r.motionZ,tz,accel);
        // Unbound slows before entering chunks not yet available to the pilot.
        double length=Math.sqrt(vx*vx+vy*vy+vz*vz);
        if(length>.5&&nearUnloaded(r.world,x+30*vx,y,z+30*vz)){
            double k=.5/length;vx*=k;vy*=k;vz*=k;
        }
        if((agl<1.2||grounded)&&!up&&!forward)vy=Math.min(vy,-.08);
        if(vy<0&&agl<=12)vy=Math.max(vy,-Math.max(.06,agl*.05));
        if(y>r.world.getHeight()-12&&vy>0)vy=Math.min(vy,Math.max(0,(r.world.getHeight()-8-y)*.1));
        if(y<4&&vy<0)vy=Math.max(vy,Math.min(0,2-y));
        hull.move(vx,vy,vz,false,0);
        applyMove(hull,vx,vy,vz,keys,pilot);
    }
    private void applyMove(Hull hull,double vx,double vy,double vz,int keys,EntityPlayer pilot){
        double x=r.posX,y=r.posY,z=r.posZ;
        r.setPosition(x+hull.dx,y+hull.dy,z+hull.dz);
        r.collidedHorizontally=Math.abs(vx-hull.dx)>Hull.EPS||Math.abs(vz-hull.dz)>Hull.EPS;
        r.collidedVertically=Math.abs(vy-hull.dy)>Hull.EPS;
        r.collided=r.collidedHorizontally||r.collidedVertically;
        r.motionX=r.collidedHorizontally?hull.dx*.4:vx;
        r.motionZ=r.collidedHorizontally?hull.dz*.4:vz;
        r.motionY=r.collidedVertically?0:vy;
        r.fallDistance=0;
        r.onGround=grounded=hull.grounded;
        clearance=floor();
        double distance=Math.sqrt(hull.dx*hull.dx+hull.dy*hull.dy+hull.dz*hull.dz);
        r.speed=distance;r.odometer+=distance;
        if(distance>.0001)r.charge(r.storedEnergy()-Rover.COST_PER_BLOCK*distance);
        r.turn=bank/20;
        r.getDataManager().set(Rover.SPEED,(float)distance);
        r.getDataManager().set(Rover.TURN,r.turn);
        r.getDataManager().set(Rover.HEADING,r.rotationYaw);
        r.getDataManager().set(Rover.DISTANCE,(float)r.odometer);
        r.getDataManager().set(Rover.PEDALS,(byte)keys);
        r.getDataManager().set(Rover.PARKED,grounded);
        publish();
        r.getDataManager().set(Rover.AGL,(float)clearance);
    }
}

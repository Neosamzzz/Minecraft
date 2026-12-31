package newearth.scout;
import micdoodle8.mods.galacticraft.core.TransformerHooks;
import net.minecraft.block.material.Material;
import net.minecraft.init.Blocks;
import net.minecraft.entity.*;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.datasync.*;
import net.minecraft.util.*;
import net.minecraft.util.math.*;
import net.minecraft.world.World;

public class Rover extends Entity implements micdoodle8.mods.galacticraft.api.entity.ITelemetry {
    // CRAB tuning in blocks per game tick. The cockpit and its seat offsets stay Scout-sized.
    private static final double ROAD_SPEED=.42, THROTTLE=.030, GRIP=.52, COAST=.014, BRAKE=.05;
    private static final float STEER_DEGREES=6.5f;
    static final DataParameter<Float> SPEED=EntityDataManager.createKey(Rover.class,DataSerializers.FLOAT);
    static final DataParameter<Float> TURN=EntityDataManager.createKey(Rover.class,DataSerializers.FLOAT);
    static final DataParameter<Float> DISTANCE=EntityDataManager.createKey(Rover.class,DataSerializers.FLOAT);
    static final DataParameter<Float> HEADING=EntityDataManager.createKey(Rover.class,DataSerializers.FLOAT);
    static final DataParameter<Byte> PEDALS=EntityDataManager.createKey(Rover.class,DataSerializers.BYTE);
    static final DataParameter<Integer> ENERGY=EntityDataManager.createKey(Rover.class,DataSerializers.VARINT);
    static final DataParameter<Boolean> LAMPS=EntityDataManager.createKey(Rover.class,DataSerializers.BOOLEAN);
    boolean lit(){return dataManager.get(LAMPS)&&energy()>0;}
    static final DataParameter<NBTTagCompound> AIR_FRAME=EntityDataManager.createKey(Rover.class,DataSerializers.COMPOUND_TAG);
    static final DataParameter<Float> AGL=EntityDataManager.createKey(Rover.class,DataSerializers.FLOAT);
    static final DataParameter<Boolean> PARKED=EntityDataManager.createKey(Rover.class,DataSerializers.BOOLEAN);
    final Atmosphere flight=new Atmosphere(this);
    static final int CAPACITY=16000;
    static final double COST_PER_BLOCK=3.0;
    private double stored=CAPACITY;
    net.minecraft.inventory.InventoryBasic trunk;
    public double speed,odometer,prevWheel;
    public float turn,lastTurn;
    static final String[] GEARS={"P","R","N","D"};
    private int gear;
    int gearSlot(){return gear;}
    private static final DataParameter<Integer> PHASE=EntityDataManager.createKey(Rover.class,DataSerializers.VARINT);
    private static final java.util.List<DataParameter<Integer>> SEATS=java.util.Arrays.asList(
        EntityDataManager.createKey(Rover.class,DataSerializers.VARINT),EntityDataManager.createKey(Rover.class,DataSerializers.VARINT),
        EntityDataManager.createKey(Rover.class,DataSerializers.VARINT),EntityDataManager.createKey(Rover.class,DataSerializers.VARINT));
    private final java.util.UUID[] restored=new java.util.UUID[4];
    private int phase,lastPhase,direction;
    private final java.util.ArrayDeque<Integer> inputs=new java.util.ArrayDeque<>(2);
    private int held;
    void sample(int flags){
        if(phase!=0||direction!=0)return;
        if(inputs.size()==2)inputs.removeFirst();
        inputs.addLast(flags);
    }
    void brakeInput(){inputs.clear();held=0;flight.release();}
    private int nextInput(){
        if(!inputs.isEmpty())return held=inputs.removeFirst();
        int fallback=held&~12;held=0;
        return fallback;
    }
    float pose(float pt){return lastPhase+(phase-lastPhase)*pt;}
    boolean folded(){return phase==0&&direction==0;}
    boolean expanded(){return phase==Pivot.LAST&&direction==0;}
    public int seat(Entity e){
        for(int i=0;i<4;i++)if(dataManager.get(SEATS.get(i))==e.getEntityId())return i;
        return -1;
    }
    public Entity occupant(int index){
        int id=dataManager.get(SEATS.get(index));
        for(Entity e:getPassengers())if(e.getEntityId()==id)return e;
        return null;
    }
    private int vacant(Entity e){
        int limit=expanded()?4:2;
        for(int i=0;i<limit;i++)if(occupant(i)==null&&e.getUniqueID().equals(restored[i]))return i;
        for(int i=0;i<limit;i++)if(occupant(i)==null)return i;
        return -1;
    }
    @Override protected void addPassenger(Entity e){
        int index=world.isRemote?-1:vacant(e);
        super.addPassenger(e);
        if(index>=0){
            if(index==0 && e instanceof EntityPlayer)getEntityData().setString("LastPilot",e.getName());
            dataManager.set(SEATS.get(index),e.getEntityId());
            restored[index]=null;
            if(index==0)brakeInput();
        }
    }
    @Override protected void removePassenger(Entity e){
        int index=seat(e);
        super.removePassenger(e);
        if(!world.isRemote&&index>=0){
            dataManager.set(SEATS.get(index),-1);
            if(index==0)brakeInput();
        }
    }
    private boolean upgraded;
    private void install(EntityPlayer player, EnumHand hand){
        if (upgraded) {PackedScout.say(player,"该车辆已安装飞行改装件");return;}
        if (!folded() || !onGround || Math.hypot(motionX,motionZ)>.005 || Math.abs(speed)>.005 || isBeingRidden()) {
            PackedScout.say(player,"请先停稳车辆并让乘客下车");return;
        }
        upgraded=true;
        if(!player.capabilities.isCreativeMode)player.getHeldItem(hand).shrink(1);
        world.playSound(null,getPosition(),net.minecraft.init.SoundEvents.BLOCK_ANVIL_USE,SoundCategory.BLOCKS,.5f,1.4f);
        PackedScout.say(player,"改装完成，上车后按 R 切换形态");
    }
    void requestChange(EntityPlayer p){
        if(seat(p)!=0||direction!=0)return;
        if(!upgraded){PackedScout.say(p,"需要飞行改装件。所需的飞行核心可在土星的飞行器残骸中找到");return;}
        if(phase!=0&&(!flight.grounded||Math.abs(flight.pitch)>1||Math.abs(flight.bank)>1)){
            PackedScout.say(p,"请先平稳降落，再切换形态");
            return;
        }
        if(!onGround||Math.hypot(motionX,motionZ)>.005||Math.abs(speed)>.005){
            PackedScout.say(p,"请先停稳车辆，再切换形态");return;
        }
        if(occupant(2)!=null||occupant(3)!=null){
            PackedScout.say(p,"后排有乘客，无法切换形态");return;
        }
        int end=phase==0?Pivot.LAST:0;
        if(!Pivot.clear(this,phase,end)){
            PackedScout.say(p,"车辆周围或上方空间不足");return;
        }
        direction=end>phase?1:-1;
        flight.reset();
        dataManager.set(AIR_FRAME,new NBTTagCompound());
        dataManager.set(AGL,0f);dataManager.set(PARKED,true);
        brakeInput();
        motionX=motionY=motionZ=speed=0;
        dataManager.set(SPEED,0f);dataManager.set(PEDALS,(byte)0);
    }
    private void advance(){
        // Anchor to the parked chassis during conversion only.
        onGround=true;fallDistance=0;motionX=motionY=motionZ=0;
        turn=(float)approach(turn,0,.22);dataManager.set(TURN,turn);
        if(direction==0)return;
        if(!Pivot.clear(this,phase,phase+direction)){
            if(ticksExisted%25==0&&occupant(0) instanceof EntityPlayer)
                PackedScout.say((EntityPlayer)occupant(0),"变形受阻，请移开障碍物");
            return;
        }
        phase+=direction;
        dataManager.set(PHASE,phase);
        if(phase==0||phase==Pivot.LAST){
            direction=0;
            if(occupant(0) instanceof EntityPlayer)
                PackedScout.say((EntityPlayer)occupant(0),phase==0?"陆地形态，可乘坐两人":"飞行形态，空格上升，Shift 下降，按住 Alt 自由观察");
        }
    }
    private void resizeHull(){
        float w=4.35f,h=2.07f;
        if(phase>0){
            double[][] parts=Pivot.envelope[(phase+1)/Pivot.STRIDE];
            w=(float)Math.max(w,2*(parts[1][0]+parts[1][1]));
            for(double[] part:parts)h=(float)Math.max(h,part[5]);
        }
        // Entity.setSize moves the entity when the width increases. Keep the axle origin fixed.
        if(width!=w||height!=h){width=w;height=h;setPosition(posX,posY,posZ);}
    }
    double tx,ty,tz;int steps;
    private int riseTicks;
    private double crestRemaining;
    private final Cargo cargo=new Cargo();
    public Rover(World w){super(w);trunk=cargo.attach(this);setSize(4.35f,2.07f);stepHeight=1.0f;preventEntitySpawning=true;ignoreFrustumCheck=true;}
    @Override protected void entityInit(){
        dataManager.register(PHASE,0);
        dataManager.register(AIR_FRAME,new NBTTagCompound());
        dataManager.register(AGL,0f);dataManager.register(PARKED,true);
        for(DataParameter<Integer> index:SEATS)dataManager.register(index,-1);
        dataManager.register(SPEED,0f);dataManager.register(TURN,0f);dataManager.register(DISTANCE,0f);
        dataManager.register(HEADING,0f);dataManager.register(PEDALS,(byte)0);
        dataManager.register(ENERGY,CAPACITY);dataManager.register(LAMPS,false);
    }
    /** Set on the copy that GC draws on a telemetry display. It stands in no world, so it casts nothing on one. */
    boolean pictured;
    // GC has already put the speed in the third place.
    @Override public void transmitData(int[] data){data[0]=percent();data[1]=phase;data[3]=airborne()?1:0;}
    @Override public void receiveData(int[] data,String[] str){
        str[0]=data[3]>0?"飞行中":data[2]>100?"行驶中":"停着";
        str[2]=micdoodle8.mods.galacticraft.core.client.screen.GameScreenText.makeSpeedString(data[2]);
        str[3]="电量: "+data[0]+"%";
    }
    @Override public void adjustDisplay(int[] data){
        pictured=true;
        phase=lastPhase=MathHelper.clamp(data[1],0,Pivot.LAST);
        // GC sizes a target by its folded hull. The nose is longer than that, and in the air it is wider still.
        double[] body=Pivot.envelope[(phase+1)/Pivot.STRIDE][1];
        float fit=.8f*(float)Math.min(1,4.35/(2*(body[0]+body[1])));
        org.lwjgl.opengl.GL11.glScalef(fit,fit,fit);
        org.lwjgl.opengl.GL11.glRotatef(30,0,1,0);
    }
    float renderYaw(float pt){return prevRotationYaw+MathHelper.wrapDegrees(rotationYaw-prevRotationYaw)*pt;}
    int pedals(){return dataManager.get(PEDALS)&255;}
    int energy(){return dataManager.get(ENERGY);}
    public int percent(){return energy()==0?0:Math.max(1,Math.round(100f*energy()/CAPACITY));}
    float acceptCharge(float offeredGJ,boolean commit){
        float ratio=micdoodle8.mods.galacticraft.core.energy.EnergyConfigHandler.TO_RF_RATIO;
        if(!(ratio>0)||stored>=CAPACITY)return 0;
        float request=(float)((CAPACITY-stored)/ratio);
        float used=Math.min(offeredGJ,request);
        if(commit&&used>0)charge(used>=request?CAPACITY:stored+(double)used*ratio);
        return used;
    }
    double storedEnergy(){return stored;}
    public boolean airborne(){return expanded()&&!flight.grounded;}
    public boolean aircraft(){return expanded();}
    public boolean ascending(){return expanded()&&upgraded&&flight.climbing>=10&&energy()>0&&motionY>=0;}
    public boolean descending(){return expanded()&&flight.descending&&motionY<0;}
    public int transferDelay;
    public void holdAbove(int floor){
        setPosition(posX,floor+9,posZ);
        motionY=0;
        fallDistance=0;
        if(expanded())flight.publish();
    }
    void charge(double amount){
        stored=MathHelper.clamp(amount,0,CAPACITY);
        dataManager.set(ENERGY,(int)stored);
    }
    @Override public boolean canBeCollidedWith(){return !isDead&&!(world.isRemote&&RideClient.inCab(this));}
    @Override public boolean canBePushed(){return false;}
    private float dismantleDamage;
    private int lastStrike;
    @Override public boolean attackEntityFrom(DamageSource source,float amount){
        if(isDead||isEntityInvulnerable(source)||amount<=0||!"player".equals(source.getDamageType())
                ||!(source.getImmediateSource() instanceof EntityPlayer)
                ||source.getImmediateSource()!=source.getTrueSource()||source.isProjectile()||source.isExplosion())return false;
        if(world.isRemote)return true;
        EntityPlayer player=(EntityPlayer)source.getTrueSource();
        if(player instanceof net.minecraftforge.common.util.FakePlayer)return false;
        if(!PackedScout.canRecover(this,player))return false;
        // GC rockets lose one damage point per tick and break above 90.
        dismantleDamage=Math.max(0,dismantleDamage-(ticksExisted-lastStrike))+amount*10;
        lastStrike=ticksExisted;
        if(!player.capabilities.isCreativeMode&&dismantleDamage<=90)return true;
        return PackedScout.drop(this,player);
    }
    boolean emergencyExit(){
        return airborne()&&energy()==0&&world.provider instanceof micdoodle8.mods.galacticraft.api.world.IOrbitDimension;
    }
    @Override public boolean processInitialInteract(EntityPlayer player,EnumHand h){
        if(player.isSpectator()||player.isRiding()||isDead)return false;
        if(player.getHeldItem(h).getItem()==Scout.UPGRADE){
            if(!world.isRemote)install(player,h);
            return true;
        }
        if(player.isSneaking()&&h==EnumHand.MAIN_HAND){
            if(!world.isRemote)PackedScout.pack(this,player);
            return true;
        }
        if(!player.isSneaking()&&!world.isRemote&&!player.isRiding()){
            if(!folded()&&!expanded()){PackedScout.say(player,"请等待变形完成");return true;}
            if(canFitPassenger(player))player.startRiding(this,true);
            else PackedScout.say(player,"座位已满");
        }
        return true;
    }
    @Override public boolean canFitPassenger(Entity p){return (folded()||expanded())&&vacant(p)>=0;}
    // 1.12 forwards the vehicle's own fall to its passengers in Entity.fall().
    // Only this chassis absorbs the impact. Dismounted players keep normal damage rules.
    @Override public void fall(float distance,float multiplier){
    }
    @Override public double getMountedYOffset(){return 1.814-1.62;}
    // Entity.turn calls this immediately after a mouse delta, before rendering.
    @Override public void applyOrientationToEntity(Entity passenger){
        if(world.isRemote&&passenger==RideClient.mc.player&&RideClient.inCab(this))
            RideClient.constrainLook(this,true);
    }
    @Override public void updatePassenger(Entity p){
        if(!isPassenger(p))return;
        int slot=seat(p);
        if(slot<0)return;
        double a=Math.toRadians(rotationYaw),side=Pivot.side(slot),f=Pivot.offset(slot,phase);
        Vec3d seat=Atmosphere.pose(side,Pivot.height(slot,phase),f,flight.pitch,flight.bank);
        p.setPosition(posX+Math.cos(a)*seat.x-Math.sin(a)*seat.z,
                posY+seat.y-p.getEyeHeight(),
                posZ+Math.sin(a)*seat.x+Math.cos(a)*seat.z);
        p.fallDistance=0;
    }
    @Override public void notifyDataManagerChange(DataParameter<?> key){
        super.notifyDataManagerChange(key);
        if(AIR_FRAME.equals(key)&&world.isRemote)flight.enqueue(dataManager.get(AIR_FRAME));
    }
    @Override public void setPositionAndRotationDirect(double x,double y,double z,float yaw,float pitch,int ticks,boolean force){
        if(expanded()&&!dataManager.get(AIR_FRAME).isEmpty())return;
        if(getDistanceSq(x,y,z)>25 || ticksExisted<2){setPositionAndRotation(x,y,z,yaw,pitch);steps=riseTicks=0;return;}
        if(!expanded()&&y-(steps>0?ty:posY)>.25)riseTicks=3;
        tx=x;ty=y;tz=z;steps=2;
    }
    @Override public void onUpdate(){
        super.onUpdate();
        if(!world.isRemote && transferDelay>0){
            --transferDelay;
            if(transferDelay==35||transferDelay==20||transferDelay==1)
                for(Entity passenger:getPassengers())if(passenger instanceof net.minecraft.entity.player.EntityPlayerMP){
                    net.minecraft.entity.player.EntityPlayerMP p=(net.minecraft.entity.player.EntityPlayerMP)passenger;
                    p.connection.sendPacket(new net.minecraft.network.play.server.SPacketEntityMetadata(getEntityId(),dataManager,true));
                    p.connection.sendPacket(new net.minecraft.network.play.server.SPacketSetPassengers(this));
                }
        }
        lastTurn=turn;prevWheel=odometer;lastPhase=phase;
        if(world.isRemote) {
            phase=dataManager.get(PHASE);
            boolean air=flight.client();
            if(ticksExisted<=1||Math.abs(lastPhase-phase)>5)lastPhase=phase;
            resizeHull();
            // Vanilla movement packets quantize yaw to 1/256 turn. Use the
            // same full-precision heading for the car, passenger and camera.
            if(air)steps=riseTicks=0;
            float change=air?0:MathHelper.wrapDegrees(dataManager.get(HEADING)-rotationYaw);
            float dyaw=Math.abs(change)<.02f||Math.abs(change)>30?change:change*.68f;
            rotationYaw+=dyaw;
            RideClient.follow(this,dyaw);
            if(steps>0) {
                // Ease a block step together with the occupants, never move the eye through the dashboard.
                int vertical=riseTicks>0 ? riseTicks-- : steps;
                setPosition(posX+(tx-posX)/steps,posY+(ty-posY)/vertical,posZ+(tz-posZ)/steps);
               steps--;
            }else if(riseTicks>0){
                setPosition(posX,posY+(ty-posY)/riseTicks--,posZ);
            }
            speed=dataManager.get(SPEED);turn=dataManager.get(TURN);odometer=dataManager.get(DISTANCE);
            gear=speed<-.001?1:speed>.001?3:0;
            return;
        }
        if(expanded()){flight.tick();return;}
        if(direction!=0){advance();resizeHull();return;}
        Entity pilot=occupant(0);
        int in=pilot instanceof EntityPlayer?nextInput():0;
        boolean grounded=onGround, wet=isInWater();
        int throttle=((in&1)!=0?1:0)-((in&2)!=0?1:0), steer=((in&8)!=0?1:0)-((in&4)!=0?1:0);
        if(energy()==0){throttle=0;if(dataManager.get(LAMPS))dataManager.set(LAMPS,false);}
        boolean braking=(in&16)!=0, sprint=(in&32)!=0;
        double gravity=TransformerHooks.getGravityForEntity(this);
        double yaw=Math.toRadians(rotationYaw), sin=Math.sin(yaw), cos=Math.cos(yaw);
        double along=motionZ*cos-motionX*sin, lateral=motionX*cos+motionZ*sin;
        // A short tap trims the course. Full lock still reaches CRAB's rate.
        // Unwind faster than lock builds, especially when counter-steering.
        float request=grounded?steer:0;
        float rateOfTurn=request==0?.34f:request*turn<0?.46f:.22f;
        turn=(float)approach(turn,request,rateOfTurn);
        Hull hull=new Hull(world.getCollisionBoxes(this,new AxisAlignedBB(posX-4.3,posY+Math.min(-.2,motionY-gravity),posZ-4.3,
                posX+4.3,posY+3.2+Math.max(0,motionY),posZ+4.3)),posX,posY,posZ);
        float desiredYaw=rotationYaw;
        if(grounded){
            boolean loose=looseSurface();
            double grip=GRIP*Math.min(1,.35+.65*Math.sqrt(Math.max(0,gravity/.08)))*(loose?.45:1);
            double limit=ROAD_SPEED*(wet?.35:loose?.70:1);
            double target=throttle>0?limit*(sprint?1.25:1):throttle<0?-limit*.4:0;
            double rate=throttle==0?COAST:THROTTLE*(sprint?1.2:1);
            if(braking || (along*throttle<-.02))rate=BRAKE;
            desiredYaw+=turn*STEER_DEGREES*Math.min(1,Math.abs(along)/.12)*(along<-.01?-1:1);
            along=approach(along,braking?0:target,rate);
            lateral*=1-grip*(braking?.35:1);
            if(Math.abs(lateral)<1e-5)lateral=0;
        }else{
            // No tyre forces in the air, including steering and braking.
            along*=.995; lateral*=.995;
        }
        rotationYaw=hull.turn(rotationYaw,desiredYaw);
        yaw=Math.toRadians(rotationYaw);sin=Math.sin(yaw);cos=Math.cos(yaw);
        motionX=lateral*cos-along*sin;
        motionZ=lateral*sin+along*cos;
        motionY-=gravity;
        if(wet)motionY=Math.max(-.08,motionY*.8);
        motionY*=.985;
        double x=posX,y=posY,z=posZ,vertical=motionY;
        double attempted=Math.hypot(motionX,motionZ);
        hull.move(motionX,motionY,motionZ,grounded,stepHeight);
        setPosition(x+hull.dx,y+hull.dy,z+hull.dz);
        collidedHorizontally=Math.hypot(hull.dx-motionX,hull.dz-motionZ)>Hull.EPS;
        collidedVertically=Math.abs(hull.dy-motionY)>Hull.EPS;
        collided=collidedHorizontally||collidedVertically;
        onGround=hull.grounded;
        if(onGround){
            if(fallDistance>0)fall(fallDistance,1);
            fallDistance=0;
        }else if(hull.dy<0)fallDistance-=hull.dy;
        if(collidedVertically)motionY=0;
        if(Math.abs(hull.dx-motionX)>Hull.EPS)motionX=0;
        if(Math.abs(hull.dz-motionZ)>Hull.EPS)motionZ=0;
        doBlockCollisions();
        if(posY-y-Math.max(0,vertical)>.25)crestRemaining=2.2+3;
        if(onGround){
            if(motionY<0)motionY=0;
            crestRemaining=Math.max(0,crestRemaining-attempted);
        }else if(grounded){
            if(crestRemaining>0 && attempted>.2 && vertical<=0)motionY=attempted*.6;
            crestRemaining=0;
        }
        speed=motionZ*cos-motionX*sin;
        double run=Math.hypot(posX-x,posZ-z);
        odometer+=Math.copySign(run,along);
        double traveled=Math.hypot(run,posY-y);
        if(traveled>.01)charge(stored-Math.min(8,traveled)*COST_PER_BLOCK);
        dataManager.set(SPEED,(float)speed);dataManager.set(TURN,turn);dataManager.set(DISTANCE,(float)odometer);
        dataManager.set(HEADING,rotationYaw);
        dataManager.set(PEDALS,(byte)(in&51));
    }
    private boolean looseSurface(){
        net.minecraft.block.state.IBlockState surface=world.getBlockState(new BlockPos(posX,posY-.2,posZ));
        Material m=surface.getMaterial();
        return m==Material.SAND || m==Material.SNOW || m==Material.CRAFTED_SNOW ||
               m==Material.GROUND || m==Material.GRASS || m==Material.CLAY || surface.getBlock()==Blocks.GRAVEL;
    }
    static double approach(double a,double b,double step){return a<b?Math.min(a+step,b):Math.max(a-step,b);}
    @Override protected void readEntityFromNBT(NBTTagCompound n){
        upgraded=n.getBoolean("FlightUpgrade");
        phase=lastPhase=upgraded?MathHelper.clamp(n.getInteger("PivotTick"),0,Pivot.LAST):0;
        direction=(phase==0||phase==Pivot.LAST)?0:(n.getBoolean("Deploying")?1:-1);
        dataManager.set(PHASE,phase);resizeHull();
        flight.reset();
        if(expanded()){
            flight.grounded=n.getBoolean("FlightParked");
            dataManager.set(PARKED,flight.grounded);
            flight.pitch=MathHelper.clamp(n.getFloat("FlightNose"),-55,55);
            flight.bank=MathHelper.clamp(n.getFloat("FlightBank"),-20,20);
            flight.publish();
            // Resume an airborne save in a hover with no stale thrust.
            motionX=motionY=motionZ=0;
        }
        for(int i=0;i<4;i++)if(n.hasUniqueId("Seat"+i))restored[i]=n.getUniqueId("Seat"+i);
        if(n.hasKey("Cargo",10))cargo.readFromNBT(n.getCompoundTag("Cargo"));
        trunk=cargo.attach(this);
        dataManager.set(HEADING,rotationYaw);
        odometer=n.getDouble("Meters");charge(n.hasKey("Energy")?n.getDouble("Energy"):CAPACITY);
    }
    @Override protected void writeEntityToNBT(NBTTagCompound n){
        if(expanded()){
            n.setBoolean("FlightParked",flight.grounded);
            n.setFloat("FlightNose",flight.pitch);n.setFloat("FlightBank",flight.bank);
        }
        n.setBoolean("FlightUpgrade",upgraded);
        n.setInteger("PivotTick",phase);n.setBoolean("Deploying",direction>0);
        for(int i=0;i<4;i++)if(occupant(i) instanceof EntityPlayer)n.setUniqueId("Seat"+i,occupant(i).getUniqueID());
        n.setTag("Cargo",cargo.writeToNBT(new NBTTagCompound()));n.setDouble("Meters",odometer);n.setDouble("Energy",stored);}
    @Override public AxisAlignedBB getRenderBoundingBox(){return getEntityBoundingBox().grow(2,1,2);}
}

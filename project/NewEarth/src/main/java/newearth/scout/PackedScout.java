package newearth.scout;

import java.util.*;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.*;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.*;
import net.minecraft.util.math.*;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.world.World;

public final class PackedScout extends Item {
    static final PackedScout ITEM=new PackedScout();
    PackedScout(){
        setRegistryName("newearth","packed_scout");
        setTranslationKey("newearth.packed_scout");
        setCreativeTab(net.minecraft.creativetab.CreativeTabs.TRANSPORTATION);
        setMaxStackSize(1);
    }
    @net.minecraftforge.fml.relauncher.SideOnly(net.minecraftforge.fml.relauncher.Side.CLIENT)
    @Override public void addInformation(ItemStack stack,World w,List<String> info,ITooltipFlag flag){
        NBTTagCompound n=stack.getSubCompound("Scout");
        if(n==null){
            info.add("§7"+net.minecraft.client.resources.I18n.format("newearth.scout_schematic.hint"));
            n=factoryState();
        }
        info.add(n.getBoolean("FlightUpgrade")?"§b已安装飞行改装件，驾驶时按 R 切换形态":"§7安装飞行改装件后可以飞行");
        info.add("§b电量  "+(int)n.getDouble("Energy")+" / "+Rover.CAPACITY+" FE");
        info.add("§7后备箱  "+n.getCompoundTag("Cargo").getTagList("Items",10).tagCount()+" / "+Cargo.SIZE+" 格");
        info.add("§7右键放车，空手潜行右键收车，左键敲击拆卸");
    }
    private static NBTTagCompound factoryState(){
        NBTTagCompound n=new NBTTagCompound();
        n.setDouble("Energy",Rover.CAPACITY);
        n.setTag("Cargo",new NBTTagCompound());
        return n;
    }
    static void say(EntityPlayer p,String text){p.sendStatusMessage(new TextComponentString(text),true);}
    static ItemStack capture(Rover r){
        ItemStack stack=new ItemStack(ITEM);
        NBTTagCompound n=stack.getOrCreateSubCompound("Scout");
        r.writeEntityToNBT(n);
        // The placement check is for the road chassis, even after an orbital recovery.
        n.setInteger("PivotTick",0);
        n.removeTag("FlightParked");
        n.removeTag("FlightNose");
        n.removeTag("FlightBank");
        n.setUniqueId("Vehicle",r.getUniqueID());
        return stack;
    }
    static void pack(Rover r,EntityPlayer p){
        if(r.isDead||p.getRidingEntity()!=null||!p.getHeldItemMainhand().isEmpty()){
            say(p,"请先下车，再空手潜行右键收车");return;
        }
        if(!canRecover(r,p))return;
        ItemStack stack=capture(r);
        p.setHeldItem(EnumHand.MAIN_HAND,stack);
        if(p.getHeldItemMainhand()!=stack)return;
        finish(r);
        p.inventory.markDirty();
        say(p,"车辆已收起，剩余电量 "+r.percent()+"%，后备箱物品已保留");
    }
    static boolean canRecover(Rover r,EntityPlayer p){
        if(r.world.isRemote||r.isDead||r.world!=p.world||p.isSpectator()||!p.isEntityAlive()||p.isRiding())return false;
        if(r.isBeingRidden()){say(p,"请先让乘客下车");return false;}
        if(!r.folded()&&!r.expanded()){say(p,"请等待变形完成");return false;}
        if(r.folded()&&(!r.onGround||Math.hypot(r.motionX,r.motionZ)>.005)){
            say(p,"车辆尚未停稳");return false;
        }
        return true;
    }
    static boolean drop(Rover r,EntityPlayer p){
        // The hull is several blocks wide. Spawn within pickup range, not under the cabin.
        net.minecraft.entity.item.EntityItem item=new net.minecraft.entity.item.EntityItem(
                r.world,p.posX,p.posY+.45,p.posZ,capture(r));
        item.motionX=item.motionY=item.motionZ=0;
        if(!r.world.spawnEntity(item))return false;
        finish(r);
        return true;
    }
    private static void finish(Rover r){
        r.setDead();
        r.trunk.clear();
        if(OrbitReturn.recovered!=null)OrbitReturn.recovered.accept(r);
    }
    static boolean fits(World w,double x,double y,double z,float yaw){
        BlockPos center=new BlockPos(x,y,z);
        if(y<0||y+2.1>w.getHeight()||!w.isAreaLoaded(center,5))return false;
        AxisAlignedBB area=new AxisAlignedBB(x-3.6,y,z-3.6,x+3.6,y+2.1,z+3.6);
        if(!w.getWorldBorder().contains(area))return false;
        List<AxisAlignedBB> solids=new ArrayList<>(w.getCollisionBoxes(null,area));
        for(Entity e:w.getEntitiesWithinAABBExcludingEntity(null,area)){
            if(e.isDead)continue;
            if(e instanceof Rover)return false;
            if(e.canBeCollidedWith()||e.preventEntitySpawning)solids.add(e.getEntityBoundingBox());
        }
        if(new Hull(solids,x,y,z).blocked(yaw))return false;
        double a=Math.toRadians(yaw),s=Math.sin(a),c=Math.cos(a);
        for(int i=0;i<4;i++){
            double side=(i%2==0?1:-1)*1.864,f=i<2?2.038:-2.087;
            double u=x+side*c-f*s,v=z+side*s+f*c;
            if(w.getCollisionBoxes(null,new AxisAlignedBB(u-.19,y-.26,v-.22,u+.19,y,v+.22)).isEmpty())return false;
        }
        return true;
    }
    @Override public EnumActionResult onItemUse(EntityPlayer p,World w,BlockPos pos,EnumHand hand,
                                               EnumFacing face,float hitX,float hitY,float hitZ){
        ItemStack stack=p.getHeldItem(hand);
        if(face!=EnumFacing.UP||p.isRiding()||stack.getCount()!=1||!p.canPlayerEdit(pos.up(),face,stack)
           ||!w.isBlockModifiable(p,pos))return EnumActionResult.FAIL;
        NBTTagCompound state=stack.getSubCompound("Scout");
        if(state==null)state=factoryState();
        if(!state.hasKey("Cargo",10)||!state.hasKey("Energy",99))return EnumActionResult.FAIL;
        if(w.isRemote)return EnumActionResult.SUCCESS;
        ScoutPad.Port dock=ScoutPad.controller(w,pos);
        if(dock!=null)pos=dock.getPos();
        AxisAlignedBB ground=w.getBlockState(pos).getCollisionBoundingBox(w,pos);
        if(ground==null)return EnumActionResult.FAIL;
        double x=pos.getX()+.5,y=pos.getY()+ground.maxY,z=pos.getZ()+.5;
        float yaw=p.getHorizontalFacing().getHorizontalAngle();
        if(!fits(w,x,y,z,yaw)){
            say(p,"空间不足，需要约 5×7 格的平地");return EnumActionResult.FAIL;
        }
        Rover car=deploy(w,x,y,z,yaw,state);
        if(car==null)return EnumActionResult.FAIL;
        stack.shrink(1);
        p.inventory.markDirty();
        say(p,"车辆已放置，电量 "+car.percent()+"%，右键上车");
        return EnumActionResult.SUCCESS;
    }
    static Rover deploy(World w,double x,double y,double z,float yaw,NBTTagCompound state){
        Rover car=new Rover(w);
        car.setLocationAndAngles(x,y,z,yaw,0);
        car.readEntityFromNBT(state.copy());
        // Unpacked, it is still the same vehicle to whatever was watching it. A copied item gets a new identity.
        if(state.hasUniqueId("Vehicle")&&w.getMinecraftServer().getEntityFromUuid(state.getUniqueId("Vehicle"))==null)
            car.setUniqueId(state.getUniqueId("Vehicle"));
        car.getDataManager().set(Rover.HEADING,yaw);
        if(!w.spawnEntity(car))return null;
        return car;
    }
}

package newearth.scout;

import net.minecraft.block.*;
import net.minecraft.block.material.Material;
import net.minecraft.block.properties.PropertyInteger;
import net.minecraft.block.state.*;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.*;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.*;
import net.minecraft.util.math.*;
import net.minecraft.world.*;
import com.mjr.extraplanets.api.block.IPowerable;

public final class ScoutPad extends Block {
    static final PropertyInteger LAMP=PropertyInteger.create("lamp",0,8);
    static final PropertyInteger SHAPE=PropertyInteger.create("shape",0,9);
    static final ScoutPad BLOCK=new ScoutPad();
    static final AxisAlignedBB PLATE=new AxisAlignedBB(0,0,0,1,.125,1);

    private ScoutPad(){
        super(Material.IRON);
        setRegistryName("newearth","scout_pad");
        setTranslationKey("newearth.scout_pad");
        setHardness(1.2f);setSoundType(SoundType.METAL);
        setCreativeTab(net.minecraft.creativetab.CreativeTabs.TRANSPORTATION);
        setDefaultState(blockState.getBaseState().withProperty(LAMP,0).withProperty(SHAPE,0));
    }
    @Override public BlockStateContainer createBlockState(){return new BlockStateContainer(this,LAMP,SHAPE);}
    @Override public IBlockState getStateFromMeta(int meta){return getDefaultState().withProperty(LAMP,Math.min(meta,8));}
    @Override public int getMetaFromState(IBlockState s){return s.getValue(LAMP);}
    @Override public boolean isOpaqueCube(IBlockState s){return false;}
    @Override public boolean isFullCube(IBlockState s){return false;}
    @Override public AxisAlignedBB getBoundingBox(IBlockState s,IBlockAccess w,BlockPos p){return PLATE;}
    @Override public int getLightValue(IBlockState s,IBlockAccess w,BlockPos p){return s.getValue(LAMP)>0?6:0;}
    @Override public boolean hasTileEntity(IBlockState s){return true;}
    @Override public TileEntity createTileEntity(World w,IBlockState s){return new Port();}
    static boolean plate(IBlockAccess w,BlockPos p){return w.getBlockState(p).getBlock()==BLOCK;}
    @Override public IBlockState getActualState(IBlockState s,IBlockAccess w,BlockPos p){
        if(s.getValue(LAMP)==0)return s;
        boolean n=!plate(w,p.north()),e=!plate(w,p.east()),b=!plate(w,p.south()),l=!plate(w,p.west());
        int shape=n&&l?6:n&&e?7:b&&e?8:b&&l?9:n?2:e?3:b?4:l?5:
            (plate(w,p.north(2))&&plate(w,p.south(2))&&plate(w,p.east(2))&&plate(w,p.west(2))?1:0);
        return s.withProperty(SHAPE,shape);
    }
    static boolean complete(World w,BlockPos c){
        if(!w.isAreaLoaded(c,3)||!plate(w,c))return false;
        for(EnumFacing f:EnumFacing.HORIZONTALS)if(!plate(w,c.offset(f,2))||plate(w,c.offset(f,3)))return false;
        for(int i=-2;i<=2;i++)for(int j=-2;j<=2;j++)if(!plate(w,c.add(i,0,j)))return false;
        return true;
    }
    static Port controller(World w,BlockPos p){
        if(!plate(w,p))return null;
        BlockPos c=p;
        for(int i=0;i<4&&plate(w,c.west());i++)c=c.west();
        for(int i=0;i<4&&plate(w,c.north());i++)c=c.north();
        c=c.add(2,0,2);
        if(!complete(w,c))return null;
        TileEntity t=w.getTileEntity(c);
        return t instanceof Port?(Port)t:null;
    }
    // Only inspect already loaded tiles, once per key press. The client never chooses a target.
    static java.util.List<BlockPos> nearby(Rover r,int radius){
        java.util.List<BlockPos> pads=new java.util.ArrayList<>();
        for(TileEntity tile:r.world.loadedTileEntityList){
            if(!(tile instanceof Port)||tile.isInvalid())continue;
            BlockPos p=tile.getPos();
            double dx=p.getX()+.5-r.posX,dz=p.getZ()+.5-r.posZ,dy=r.posY-p.getY()-PLATE.maxY;
            if(dx*dx+dz*dz<=radius*radius&&dy>=-3&&dy<=20&&complete(r.world,p))pads.add(p);
        }
        pads.sort(java.util.Comparator.comparingDouble(p->r.getDistanceSq(p.getX()+.5,p.getY()+PLATE.maxY,p.getZ()+.5)));
        return pads;
    }
    static boolean occupied(Rover r,BlockPos p){
        double y=p.getY()+PLATE.maxY;
        AxisAlignedBB zone=new AxisAlignedBB(p.getX()-2,y,p.getZ()-2,p.getX()+3,y+2.9,p.getZ()+3);
        for(net.minecraft.entity.Entity e:r.world.getEntitiesWithinAABBExcludingEntity(r,zone))
            if(!e.isDead&&!r.isPassenger(e)&&(e.canBeCollidedWith()||e instanceof Rover))return true;
        return false;
    }
    @Override public boolean onBlockActivated(World w,BlockPos p,IBlockState s,EntityPlayer player,EnumHand hand,
                                               EnumFacing side,float hitX,float hitY,float hitZ){
        if(!player.getHeldItem(hand).isEmpty())return false;
        if(!w.isRemote){
            Port center=controller(w,p);
            if(center==null)PackedScout.say(player,"充电板 · 请铺成独立的 5×5 平台");
            else {
                Rover car=center.vehicle();
                String status=car==null?"等待停靠":("车辆 "+car.percent()+"% · "+
                    (car.storedEnergy()>=Rover.CAPACITY?"已充满":center.charging()?"充电中":"请检查旁边的漫游车充能器和电源"));
                PackedScout.say(player,"探索车平台 · "+status);
            }
        }
        return true;
    }

    /** A service block sits immediately beyond one edge. Never load terrain to find a platform. */
    public static Port beside(World world, BlockPos machine) {
        Port found = null;
        for (EnumFacing face : EnumFacing.HORIZONTALS) {
            BlockPos edge = machine.offset(face);
            if (!world.isBlockLoaded(edge) || !plate(world, edge)) continue;
            if (!world.isAreaLoaded(edge, 4)) continue;
            Port candidate = controller(world, edge);
            if (candidate != null && found != null && candidate != found) return null;
            if (candidate != null) found = candidate;
        }
        return found;
    }

    public static final class Port extends TileEntity implements ITickable,IPowerable {
        /** Revalidate on each transaction. Do not cache this view across packing, takeoff or unload. */
        public net.minecraft.inventory.IInventory dockedTrunk() {
            Rover rover = vehicle();
            return rover != null && (rover.folded() || rover.expanded()) ? rover.trunk : null;
        }
        public String berthState() {
            Rover rover = vehicle();
            if (rover == null) return world.getEntitiesWithinAABB(Rover.class, new AxisAlignedBB(pos).grow(2)).isEmpty()
                    ? "空闲" : "未停稳";
            return rover.percent() + "% · " + (rover.storedEnergy() >= Rover.CAPACITY ? "已充满" : charging() ? "充电中" : "已停稳");
        }
        private boolean active;
        private long lastTransfer=-100;
        boolean charging(){return world.getTotalWorldTime()-lastTransfer<6;}
        @Override public boolean shouldRefresh(World w,BlockPos p,IBlockState old,IBlockState next){
            return old.getBlock()!=next.getBlock();
        }
        private Port main(){
            return world==null||isInvalid()||!world.isBlockLoaded(pos)||world.getTileEntity(pos)!=this?null:controller(world,pos);
        }
        @Override public float removePower(float amount){return 0;}
        @Override public float addPower(float amount,boolean commit){
            if(!(amount>0)||!Float.isFinite(amount)||world==null||world.isRemote)return 0;
            // The charger caches this edge tile for 100 ticks. Recheck the full pad and vehicle each time.
            Port center=main();
            if(center==null)return 0;
            Rover car=center.vehicle();
            if(car==null)return 0;
            float used=car.acceptCharge(amount,commit);
            if(commit&&used>0){
                center.lastTransfer=world.getTotalWorldTime();
            }
            return used;
        }
        Rover vehicle(){
            double x=pos.getX()+.5,y=pos.getY()+.125,z=pos.getZ()+.5;
            for(Rover r:world.getEntitiesWithinAABB(Rover.class,new AxisAlignedBB(pos).grow(1))){
                if(!r.isDead&&r.onGround&&Math.abs(r.posY-y)<.08&&Math.abs(r.posX-x)<=.85&&Math.abs(r.posZ-z)<=.85
                   &&Math.hypot(r.motionX,r.motionZ)<.005)return r;
            }
            return null;
        }
        private void light(int stage){
            for(int i=-2;i<=2;i++)for(int j=-2;j<=2;j++){
                BlockPos b=pos.add(i,0,j);
                IBlockState s=world.getBlockState(b);
                if(s.getBlock()==BLOCK&&s.getValue(LAMP)!=stage)world.setBlockState(b,s.withProperty(LAMP,stage),2);
            }
        }
        void service(boolean refresh){
            if(!complete(world,pos)){active=false;return;}
            active=true;
            Rover car=vehicle();
            int stage=car==null?1:car.storedEnergy()>=Rover.CAPACITY?8:!charging()?2:3+Math.min(4,car.percent()/20);
            if(refresh||world.getBlockState(pos).getValue(LAMP)!=stage)light(stage);
        }
        @Override public void update(){
            if(world.isRemote||isInvalid())return;
            boolean refresh=world.getTotalWorldTime()%5==0;
            if(active||refresh)service(refresh);
            if(refresh&&!active&&world.getBlockState(pos).getBlock()==BLOCK&&world.getBlockState(pos).getValue(LAMP)!=0&&main()==null)
                world.setBlockState(pos,BLOCK.getDefaultState(),2);
        }
    }
}

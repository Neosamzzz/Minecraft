package newearth.scout;

import java.util.Random;
import net.minecraft.block.*;
import net.minecraft.block.material.Material;
import net.minecraft.block.properties.PropertyInteger;
import net.minecraft.block.state.*;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.*;
import net.minecraft.item.*;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.*;
import net.minecraft.util.math.*;
import net.minecraft.world.*;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.event.terraingen.DecorateBiomeEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

/** One saved hatch per wreck. Metadata 0..3 is orientation, bit 2 is spent, 8 and 9 are hull colliders. */
public final class Wreck extends Block {
    static final PropertyInteger PART=PropertyInteger.create("part",0,9);
    static final Wreck BLOCK=new Wreck();
    static final Item CORE=new Item().setCreativeTab(net.minecraft.creativetab.CreativeTabs.TRANSPORTATION).setMaxStackSize(1).setRegistryName("newearth","flight_core").setTranslationKey("newearth.flight_core");
    private Wreck(){
        super(Material.IRON);setRegistryName("newearth","wreck");setTranslationKey("newearth.wreck");
        setBlockUnbreakable();setResistance(1200);setLightOpacity(0);
        setDefaultState(blockState.getBaseState().withProperty(PART,0));
    }
    @Override protected BlockStateContainer createBlockState(){return new BlockStateContainer(this,PART);}
    @Override public int getMetaFromState(IBlockState s){return s.getValue(PART);}
    @Override public IBlockState getStateFromMeta(int i){return getDefaultState().withProperty(PART,Math.min(i,9));}
    @Override public boolean isOpaqueCube(IBlockState s){return false;}
    @Override public boolean isFullCube(IBlockState s){return false;}
    @Override public int quantityDropped(Random rng){return 0;}
    @Override public EnumBlockRenderType getRenderType(IBlockState s){return EnumBlockRenderType.INVISIBLE;}
    @Override public int getLightValue(IBlockState s,IBlockAccess w,BlockPos p){return getMetaFromState(s)<4?7:0;}
    @Override public void randomDisplayTick(IBlockState s,World w,BlockPos p,Random rng){
        int m=getMetaFromState(s);
        if(m>=4)return;
        BlockPos vent=local(p,m,2,0,-4);
        for(int i=0;i<3;i++)
            w.spawnParticle(EnumParticleTypes.SMOKE_LARGE,vent.getX()+.5+rng.nextGaussian()*.13,
                vent.getY()+1.02+i*.20,vent.getZ()+.5+rng.nextGaussian()*.13,.018,.045,0);
    }
    @Override public boolean hasTileEntity(IBlockState s){return getMetaFromState(s)<8;}
    @Override public TileEntity createTileEntity(World w,IBlockState s){return new Bay();}
    @Override public AxisAlignedBB getBoundingBox(IBlockState s,IBlockAccess w,BlockPos p){
        int m=getMetaFromState(s);
        return m==9?new AxisAlignedBB(0,0,0,1,.5,1):FULL_BLOCK_AABB;
    }
    @Override public boolean onBlockActivated(World w,BlockPos p,IBlockState s,EntityPlayer player,EnumHand hand,
                                              EnumFacing side,float hx,float hy,float hz){
        if(w.isRemote||hand!=EnumHand.MAIN_HAND||player.isSpectator()||!w.isBlockModifiable(player,p))return true;
        if(w.getBlockState(p).getBlock()!=this||player.getDistanceSq(p) > 36)return true;
        int m=getMetaFromState(w.getBlockState(p));
        if(m>=8){PackedScout.say(player,"驾驶舱破损的一侧有检修口，找橙色外圈");return true;}
        if(m>=4){PackedScout.say(player,"检修口已空，飞行核心已取走");return true;}
        int slot=player.inventory.getFirstEmptyStack();
        if(slot<0){PackedScout.say(player,"背包已满，请先留出一格");return true;}
        if(!w.setBlockState(p,getStateFromMeta(m|4),3))return true;
        player.inventory.setInventorySlotContents(slot,new ItemStack(CORE));
        player.inventory.markDirty();
        if(w instanceof WorldServer)((WorldServer)w).spawnParticle(EnumParticleTypes.CRIT,
            p.getX()+.5,p.getY()+.66,p.getZ()+.5,12,.16,.13,.16,.08);
        w.playSound(null,p,SoundEvents.BLOCK_IRON_TRAPDOOR_OPEN,SoundCategory.BLOCKS,.65f,.86f);
        w.playSound(null,p,SoundEvents.ENTITY_ITEM_PICKUP,SoundCategory.PLAYERS,.8f,.86f);
        PackedScout.say(player,"已回收飞行核心");
        return true;
    }
    public static final class Bay extends TileEntity{
        @Override public AxisAlignedBB getRenderBoundingBox(){return new AxisAlignedBB(pos).grow(10,4,10);}
        @Override public double getMaxRenderDistanceSquared(){return 160*160;}
        @Override public boolean shouldRefresh(World w,BlockPos p,IBlockState a,IBlockState b){return a.getBlock()!=b.getBlock();}
    }
    // A jittered candidate per cell, leaving a buffer between neighbouring cells.
    static ChunkPos candidate(long seed,int rx,int rz){
        Random rng=new Random(seed ^ (rx*341873128712L+rz*132897987541L) ^ 0x740b4e19L);
        return new ChunkPos(rx*8+1+rng.nextInt(6),rz*8+1+rng.nextInt(6));
    }
    static BlockPos local(BlockPos p,int dir,int x,int y,int z){
        switch(dir&3){
            case 1:return p.add(-z,y,x);
            case 2:return p.add(-x,y,-z);
            case 3:return p.add(z,y,-x);
            default:return p.add(x,y,z);
        }
    }
    private static boolean soil(IBlockState s){
        Block b=s.getBlock();ResourceLocation k=b.getRegistryName();
        if(b==Blocks.GRAVEL||b==Blocks.STONE||b==Blocks.SAND)return true;
        if(k==null||!"extraplanets".equals(k.getNamespace()))return false;
        int meta=b.getMetaFromState(s);
        return ("saturn".equals(k.getPath())&&(meta<=2||meta==10||meta==11))||"saturn_gravel".equals(k.getPath());
    }
    // ExtraPlanets posts this on EVENT_BUS after decorating Saturn. GC filters ordinary world generators.
    @SubscribeEvent public void decorate(DecorateBiomeEvent.Post e){
        World world=e.getWorld();
        if(world.isRemote || !world.provider.getClass().getName().equals(
            "com.mjr.extraplanets.planets.Saturn.WorldProviderSaturn"))return;
        int cx=e.getPos().getX()>>4,cz=e.getPos().getZ()>>4;
        ChunkPos site=candidate(world.getSeed(),Math.floorDiv(cx,8),Math.floorDiv(cz,8));
        if(cx!=site.x||cz!=site.z)return;
        Random rng=new Random(world.getSeed()^cx*1894973L^cz*497239L);
        int facing=rng.nextInt(4);
        Chunk chunk=world.getChunk(cx,cz);
        int base=chunk.getHeightValue(8,8);
        BlockPos center=new BlockPos(cx*16+8,base,cz*16+8);
        if(base<12||base>240)return;
        // Inspect *before* writing. All touched positions stay within this populated chunk.
        for(int x=-4;x<=6;x++)for(int z=-7;z<=4;z++){
            BlockPos q=local(center,facing,x,0,z);
            int h=chunk.getHeightValue(q.getX()&15,q.getZ()&15);
            if(Math.abs(h-base)>(Math.abs(x)<=3&&Math.abs(z)<=3?1:2))return;
            for(int y=Math.min(base-2,h-1);y<h;y++){
                IBlockState b=chunk.getBlockState(new BlockPos(q.getX(),y,q.getZ()));
                if(!soil(b)&&(y>=h-1||y>=base-1||!b.isFullCube()||b.getBlock().hasTileEntity(b)))return;
            }
            for(int y=h;y<base+4;y++)if(!world.isAirBlock(new BlockPos(q.getX(),y,q.getZ())))return;
        }
        BlockPos hatch=local(center,facing,2,0,1);
        IBlockState surface=chunk.getBlockState(center.down());
        IBlockState ash=Blocks.STAINED_HARDENED_CLAY.getStateFromMeta(7);
        IBlockState dark=Blocks.STAINED_HARDENED_CLAY.getStateFromMeta(15);
        IBlockState dust=Blocks.STAINED_HARDENED_CLAY.getStateFromMeta(12);
        for(int x=-4;x<=6;x++)for(int z=-7;z<=4;z++){
            BlockPos q=local(center,facing,x,0,z);
            int h=chunk.getHeightValue(q.getX()&15,q.getZ()&15);
            double scar=Math.abs(x+.20*Math.min(0,z+2));
            boolean skid=z<-2&&scar<=1.4+rng.nextDouble()*.75;
            boolean pit=skid&&z<-3&&scar<.96&&h>=base;
            boolean engine=x>=3&&z<0&&Math.hypot(x-4,z+3)<2.45;
            boolean body=Math.abs(x)<=2&&z<=3&&z>=-3;
            if(!body&&!engine&&!skid&&!(x>1&&z<=0&&z>=-5))continue;
            int ground=base-(pit?1:0);
            for(int y=h-1;y>=ground;y--)world.setBlockState(new BlockPos(q.getX(),y,q.getZ()),Blocks.AIR.getDefaultState(),18);
            for(int y=h;y<ground;y++)world.setBlockState(new BlockPos(q.getX(),y,q.getZ()),surface,18);
            if(skid||engine||body&&rng.nextFloat()<.65f)
                world.setBlockState(q.add(0,ground-base-1,0),pit?dark:rng.nextBoolean()?ash:dust,18);
        }
        for(int z=-3;z<=3;z++){
            place(world,center,facing,0,0,z,z==3?9:8);
            if(z>=-2&&z<=1)place(world,center,facing,0,1,z,8);
            if(z>=-2&&z<=2){
                place(world,center,facing,-1,0,z,8);place(world,center,facing,1,0,z,8);
                if(z<1)place(world,center,facing,-2,0,z,8);
            }
        }
        for(int z=-4;z<=-2;z++)place(world,center,facing,4,0,z,9);
        world.setBlockState(hatch,getStateFromMeta(facing),18);
    }
    private void place(World w,BlockPos center,int dir,int x,int y,int z,int meta){
        w.setBlockState(local(center,dir,x,y,z),getStateFromMeta(meta),18);
    }
}

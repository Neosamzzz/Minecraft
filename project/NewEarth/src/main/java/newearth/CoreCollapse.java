package newearth;

import io.netty.buffer.ByteBuf;
import net.minecraft.block.Block;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.util.math.BlockPos;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import micdoodle8.mods.galacticraft.core.tile.TileEntityNasaWorkbench;
import net.minecraft.util.SoundCategory;
import net.minecraft.init.SoundEvents;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.registry.IEntityAdditionalSpawnData;

/** Owns the finished stack between removal of the workbench and release of the drop. */
public final class CoreCollapse extends Entity implements IEntityAdditionalSpawnData {
    public static final int BURST = 46, END = 80;
    public int elapsed, stateId;
    private ItemStack result = ItemStack.EMPTY;

    public CoreCollapse(World world) {
        super(world);
        setSize(1, 1);
        noClip = true;
        setEntityInvulnerable(true);
    }

    static boolean finish(World world, BlockPos pos) {
        if (world.isRemote || !(world.getTileEntity(pos) instanceof TileEntityNasaWorkbench)) return false;
        CoreCollapse effect = new CoreCollapse(world);
        effect.setPosition(pos.getX()+.5, pos.getY()+1.5, pos.getZ()+.5);
        effect.stateId = Block.getStateId(world.getBlockState(pos));
        effect.result = Manufacturing.own("final_energy_core");
        // GC removes the dummy blocks when its base is replaced.
        if (!world.spawnEntity(effect) || !world.setBlockToAir(pos)) {
            effect.setDead();
            return false;
        }
        world.playSound(null,pos,SoundEvents.BLOCK_END_PORTAL_SPAWN,SoundCategory.BLOCKS,.6f,1.6f);
        return true;
    }

    /** Hold the reward in place even with modded item gravity. Normal pickup and age animation still tick. */
    public static final class Reward extends EntityItem {
        public Reward(World world) { super(world); }
        Reward(World world,double x,double y,double z,ItemStack stack) { super(world,x,y,z,stack); }

        @Override public void onUpdate() {
            double x=posX,y=posY,z=posZ;
            super.onUpdate();
            setPosition(x,y,z);
            motionX=motionY=motionZ=0;
        }
    }

    @Override public void onUpdate() {
        super.onUpdate();
        elapsed++;
        if (world.isRemote) return;
        if (elapsed == BURST)
            world.playSound(null, posX,posY,posZ, SoundEvents.ENTITY_GENERIC_EXPLODE, SoundCategory.BLOCKS, 1.6f,.65f);
        if (elapsed >= BURST && !result.isEmpty()) {
            EntityItem drop = new Reward(world,posX,posY-.25,posZ,result.copy());
            drop.motionX = drop.motionY = drop.motionZ = 0;
            drop.setNoGravity(true);
            drop.lifespan = Integer.MAX_VALUE;
            drop.setPickupDelay(END-BURST);
            if (world.spawnEntity(drop)) result = ItemStack.EMPTY;
        }
        if (elapsed >= END && result.isEmpty()) setDead();
    }

    @Override protected void entityInit() {}
    @Override protected void writeEntityToNBT(NBTTagCompound tag) {
        tag.setInteger("Elapsed",elapsed);
        tag.setInteger("Machine",stateId);
        if (!result.isEmpty()) tag.setTag("Result",result.writeToNBT(new NBTTagCompound()));
    }
    @Override protected void readEntityFromNBT(NBTTagCompound tag) {
        elapsed = tag.getInteger("Elapsed");
        stateId = tag.getInteger("Machine");
        result = new ItemStack(tag.getCompoundTag("Result"));
    }
    @Override public void writeSpawnData(ByteBuf buf) { buf.writeInt(elapsed).writeInt(stateId); }
    @Override public void readSpawnData(ByteBuf buf) { elapsed = buf.readInt(); stateId = buf.readInt(); }
}

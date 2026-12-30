package newearth;

import io.netty.buffer.ByteBuf;
import net.minecraft.block.Block;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.SoundCategory;
import net.minecraft.init.SoundEvents;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.registry.IEntityAdditionalSpawnData;

/** Owns the finished stack between removal of the assembler and release of the drop. */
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

    // Called immediately after GS consumes the inputs, within its server tick.
    public static void finish(Object machine) {
        TileEntity tile = (TileEntity) machine;
        IInventory inv = (IInventory) machine;
        World world = tile.getWorld();
        ItemStack stack = inv.getStackInSlot(1);
        if (world.isRemote || stack.isEmpty() || stack.getItem() != Manufacturing.ITEMS.get("final_energy_core")
                || world.getTileEntity(tile.getPos()) != tile) return;
        CoreCollapse effect = new CoreCollapse(world);
        effect.setPosition(tile.getPos().getX()+.5, tile.getPos().getY()+.5, tile.getPos().getZ()+.5);
        effect.stateId = Block.getStateId(world.getBlockState(tile.getPos()));
        effect.result = stack.copy();
        inv.setInventorySlotContents(1, ItemStack.EMPTY);
        // BlockAdvancedTile.breakBlock returns the remaining grid, battery and upgrades.
        if (!world.spawnEntity(effect) || !world.setBlockToAir(tile.getPos())) {
            effect.setDead();
            inv.setInventorySlotContents(1, stack);
            return;
        }
        world.playSound(null, tile.getPos(), SoundEvents.BLOCK_END_PORTAL_SPAWN, SoundCategory.BLOCKS, .6f, 1.6f);
    }

    @Override public void onUpdate() {
        super.onUpdate();
        elapsed++;
        if (world.isRemote) return;
        if (elapsed == BURST)
            world.playSound(null, posX,posY,posZ, SoundEvents.ENTITY_GENERIC_EXPLODE, SoundCategory.BLOCKS, 1.6f,.65f);
        if (elapsed >= BURST && !result.isEmpty()) {
            EntityItem drop = new EntityItem(world,posX,posY-.15,posZ,result.copy());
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

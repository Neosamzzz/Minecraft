package newearth.outpost;

import net.minecraft.block.BlockHorizontal;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.server.SPacketUpdateTileEntity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.world.World;
import newearth.ManufacturingGuiHandler;
import newearth.NewEarth;

/** Only visual state is broadcast. Inventories, measurements and configuration stay server-side. */
public abstract class ConsoleTile extends TileEntity {
    /** A wrench only turns the block, so the contents and settings have to stay. */
    @Override public final boolean shouldRefresh(World world, BlockPos pos, IBlockState before, IBlockState after) {
        return before.getBlock() != after.getBlock();
    }

    public final EnumFacing facing() {
        if (world == null) return EnumFacing.NORTH;
        IBlockState state = world.getBlockState(pos);
        return state.getBlock() instanceof OutpostBlock ? state.getValue(BlockHorizontal.FACING) : EnumFacing.NORTH;
    }

    final boolean reachable(EntityPlayer player) {
        return world != null && player.world == world && player.isEntityAlive() && !player.isSpectator()
                && !isInvalid() && world.isBlockLoaded(pos) && world.getTileEntity(pos) == this
                && player.getDistanceSq(pos.getX()+.5, pos.getY()+.5, pos.getZ()+.5) <= 64;
    }

    void placed(EntityLivingBase placer, ItemStack stack) {}
    void removed() {}
    int power(EnumFacing towards) { return 0; }

    void use(EntityPlayer player) {
        player.openGui(NewEarth.instance, ManufacturingGuiHandler.OUTPOST_GUI_ID, world, pos.getX(), pos.getY(), pos.getZ());
    }
    static void tell(EntityPlayer player, String message) { player.sendStatusMessage(new TextComponentString(message), true); }
    void panel(OutpostMenu menu, NBTTagCompound info) {}
    void press(OutpostMenu menu, int action) {}

    final void signalChanged() {
        if (world != null && !world.isRemote && !isInvalid()) world.notifyNeighborsOfStateChange(pos, getBlockType(), false);
    }
    final void visualChanged() {
        markDirty();
        if (world == null || world.isRemote || isInvalid()) return;
        IBlockState state = world.getBlockState(pos);
        world.notifyBlockUpdate(pos, state, state, 2);
    }
    void writeVisual(NBTTagCompound tag) {}
    void readVisual(NBTTagCompound tag) {}
    @Override public final NBTTagCompound getUpdateTag() {
        NBTTagCompound tag = super.writeToNBT(new NBTTagCompound());
        writeVisual(tag);
        return tag;
    }
    @Override public final void handleUpdateTag(NBTTagCompound tag) { readVisual(tag); }
    @Override public final SPacketUpdateTileEntity getUpdatePacket() { return new SPacketUpdateTileEntity(pos, 0, getUpdateTag()); }
    @Override public final void onDataPacket(NetworkManager manager, SPacketUpdateTileEntity packet) { readVisual(packet.getNbtCompound()); }
}

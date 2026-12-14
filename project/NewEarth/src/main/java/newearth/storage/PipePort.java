package newearth.storage;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.world.World;
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;

public final class PipePort {
    public static final String IN = "pipe_import_bus";
    public static final String OUT = "pipe_export_bus";

    private PipePort() { }

    public static final class BusItem extends Item {
        final boolean inlet;
        public BusItem(boolean inlet) {
            this.inlet = inlet;
            setMaxStackSize(64);
        }
    }

    static IItemHandler inventory(World world, TileEntity pipe, EnumFacing face) {
        if (pipe == null || pipe.isInvalid()) return null;
        net.minecraft.util.math.BlockPos pos = pipe.getPos().offset(face);
        if (!world.isBlockLoaded(pos)) return null;
        TileEntity tile = world.getTileEntity(pos);
        if (tile == null || tile.isInvalid()) return null;
        if (DrawerNetwork.isEndpoint(tile) && DrawerNetwork.resolveEndpoint(world, tile) == null) return null;
        return tile.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, face.getOpposite());
    }

    static boolean transfer(StoragePipe.PipeTile sourcePipe, EnumFacing inputFace,
            StoragePipe.PipeTile targetPipe, EnumFacing outputFace) {
        ItemStack pending = sourcePipe.pending(inputFace);
        IItemHandler target = inventory(targetPipe.getWorld(), targetPipe, outputFace);
        if (target == null) return false;
        if (!pending.isEmpty()) {
            int before = pending.getCount();
            sourcePipe.setPending(inputFace, ItemHandlerHelper.insertItem(target, pending.copy(), false));
            return sourcePipe.pending(inputFace).getCount() < before;
        }
        IItemHandler source = inventory(sourcePipe.getWorld(), sourcePipe, inputFace);
        if (source == null) return false;
        for (int slot = 0; slot < source.getSlots(); slot++) {
            ItemStack sample = source.extractItem(slot, 1, true);
            if (sample.isEmpty() || !ItemHandlerHelper.insertItem(target, sample, true).isEmpty()) continue;
            ItemStack taken = source.extractItem(slot, 1, false);
            if (taken.isEmpty()) continue;
            sourcePipe.setPending(inputFace, taken);
            ItemStack remainder = ItemHandlerHelper.insertItem(target, taken.copy(), false);
            sourcePipe.setPending(inputFace, remainder);
            return remainder.getCount() < taken.getCount();
        }
        return false;
    }
}

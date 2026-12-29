package newearth;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.network.IGuiHandler;
import net.minecraftforge.fml.relauncher.*;

public final class ManufacturingGuiHandler implements IGuiHandler {
    public static final int MANUFACTURING_GUI_ID = 1;
    public static final int ASSEMBLY_GUI_ID = 2;
    public static final int DISASSEMBLY_GUI_ID = 3;
    public static final int WOOL_GUI_ID = 4;
    public static final int OUTPOST_GUI_ID = 5;
    public static final int TRUNK_GUI_ID = 6;

    @Override
    public Object getServerGuiElement(int id, EntityPlayer player, World world, int x, int y, int z) {
        if (id == TRUNK_GUI_ID) return newearth.scout.TrunkMenu.open(player, x);
        TileEntity te = world.getTileEntity(new BlockPos(x, y, z));
        if (id == MANUFACTURING_GUI_ID && te instanceof ManufacturingTile) {
            return new ManufacturingContainer(player.inventory, (ManufacturingTile) te);
        }
        if (id == ASSEMBLY_GUI_ID && te instanceof AssemblyStationTile) {
            return new AssemblyStationContainer(player.inventory, (AssemblyStationTile) te);
        }
        if (id == DISASSEMBLY_GUI_ID && te instanceof DisassemblyStationTile) {
            return new DisassemblyStationContainer(player.inventory, (DisassemblyStationTile) te);
        }
        if (id == WOOL_GUI_ID && te instanceof WoolMachine.Tile) return new WoolContainer(player.inventory, (WoolMachine.Tile) te);
        if (id == OUTPOST_GUI_ID && te instanceof newearth.outpost.ConsoleTile)
            return new newearth.outpost.OutpostMenu(player, (newearth.outpost.ConsoleTile) te);
        return null;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public Object getClientGuiElement(int id, EntityPlayer player, World world, int x, int y, int z) {
        if (id == TRUNK_GUI_ID) return new newearth.scout.TrunkScreen(player);
        TileEntity te = world.getTileEntity(new BlockPos(x, y, z));
        if (id == MANUFACTURING_GUI_ID && te instanceof ManufacturingTile) {
            ManufacturingTile station = (ManufacturingTile) te;
            return station.engine()
                    ? new newearth.client.ManufacturingGui(player.inventory, station)
                    : new newearth.client.MaterialStationGui(player.inventory, station);
        }
        if (id == ASSEMBLY_GUI_ID && te instanceof AssemblyStationTile) {
            return new newearth.client.AssemblyStationGui(player.inventory, (AssemblyStationTile) te);
        }
        if (id == DISASSEMBLY_GUI_ID && te instanceof DisassemblyStationTile) {
            return new newearth.client.DisassemblyStationGui(player.inventory, (DisassemblyStationTile) te);
        }
        if (id == WOOL_GUI_ID && te instanceof WoolMachine.Tile) return new newearth.client.WoolGui(player.inventory, (WoolMachine.Tile) te);
        if (id == OUTPOST_GUI_ID && te instanceof newearth.outpost.ConsoleTile)
            return new newearth.outpost.OutpostScreen(player, (newearth.outpost.ConsoleTile) te);
        return null;
    }
}

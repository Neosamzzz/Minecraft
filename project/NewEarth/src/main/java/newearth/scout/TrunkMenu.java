package newearth.scout;

import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.*;
import net.minecraft.item.ItemStack;

/** An ordinary chest laid out in wide rows. Slot order, shift-click and sorting stay those of a chest. */
public final class TrunkMenu extends ContainerChest {
    static final int COLUMNS=15,WIDTH=COLUMNS*18+14,PLAYER_X=(WIDTH-9*18)/2+1;

    TrunkMenu(EntityPlayer player,IInventory trunk){
        super(player.inventory,trunk,player);
        for(int i=0;i<Cargo.SIZE;i++){
            Slot slot=new Slot(trunk,i,8+i%COLUMNS*18,18+i/COLUMNS*18){
                @Override public boolean isItemValid(ItemStack stack){return trunk.isItemValidForSlot(getSlotIndex(),stack);}
            };
            slot.slotNumber=i;
            inventorySlots.set(i,slot);
        }
        for(int i=0;i<36;i++){
            Slot slot=getSlot(Cargo.SIZE+i);
            slot.xPos=PLAYER_X+i%9*18;
            slot.yPos=i<27?140+i/9*18:198;
        }
    }
    /** The trunk belongs to an entity, so the first coordinate of the GUI request carries its id. */
    public static TrunkMenu open(EntityPlayer player,int id){
        Entity car=player.world.getEntityByID(id);
        return car instanceof Rover&&((Rover)car).trunk.isUsableByPlayer(player)?new TrunkMenu(player,((Rover)car).trunk):null;
    }
    /** Inventory Tweaks adds this method to every container and asks it for the row length. */
    public int invtweaks$rowSize(){return COLUMNS;}
}

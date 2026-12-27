package newearth.scout;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.ContainerChest;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.inventory.ItemStackHelper;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.NonNullList;
import net.minecraft.world.IInteractionObject;

final class Cargo {
    static final String TITLE="探索车后备箱";
    static final int SIZE=54;
    private final NonNullList<ItemStack> items=NonNullList.withSize(SIZE,ItemStack.EMPTY);
    public void readFromNBT(NBTTagCompound tag){
        items.clear();
        ItemStackHelper.loadAllItems(tag,items);
    }
    public NBTTagCompound writeToNBT(NBTTagCompound tag){
        return ItemStackHelper.saveAllItems(tag,items);
    }
    InventoryBasic attach(Rover car){
        InventoryBasic box=new Trunk(car);
        for(int i=0;i<SIZE;i++)box.setInventorySlotContents(i,items.get(i));
        box.addInventoryChangeListener(inv->{
            for(int i=0;i<SIZE;i++)items.set(i,inv.getStackInSlot(i));
        });
        return box;
    }
    /** The ordinary chest screen, except that a packed car never fits inside another trunk. */
    private static final class Trunk extends InventoryBasic implements IInteractionObject {
        private final Rover car;
        Trunk(Rover car){super(TITLE,true,SIZE);this.car=car;}
        @Override public boolean isUsableByPlayer(EntityPlayer p){
            return !car.isDead&&p.isEntityAlive()&&p.getRidingEntity()==car&&p.world==car.world;
        }
        @Override public boolean isItemValidForSlot(int slot,ItemStack stack){return stack.getItem()!=PackedScout.ITEM;}
        @Override public String getGuiID(){return "minecraft:container";}
        @Override public Container createContainer(InventoryPlayer inventory,EntityPlayer player){
            ContainerChest chest=new ContainerChest(inventory,this,player);
            for(int i=0;i<SIZE;i++){
                Slot old=chest.getSlot(i);
                Slot slot=new Slot(this,i,old.xPos,old.yPos){
                    @Override public boolean isItemValid(ItemStack stack){return !car.isDead&&isItemValidForSlot(getSlotIndex(),stack);}
                };
                slot.slotNumber=i;
                chest.inventorySlots.set(i,slot);
            }
            return chest;
        }
    }
}

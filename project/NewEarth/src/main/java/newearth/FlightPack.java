package newearth;

import galaxyspace.systems.SolarSystem.planets.overworld.items.armor.ItemJetpack;
import galaxyspace.systems.SolarSystem.planets.overworld.items.armor.ItemSpaceSuit;
import io.netty.buffer.ByteBuf;
import net.minecraft.block.Block;
import net.minecraft.block.BlockShulkerBox;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.*;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.NonNullList;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.world.IInteractionObject;
import net.minecraftforge.common.util.Constants;
import net.minecraftforge.fml.common.network.NetworkRegistry;
import net.minecraftforge.fml.common.network.simpleimpl.*;
import net.minecraftforge.fml.relauncher.Side;
import newearth.scout.PackedScout;

/** Storage inside the worn flight armour. The items live in the armour's own data, so they travel with it. */
public final class FlightPack {
    public static final String TITLE = "飞行背包";
    public static final int SIZE = 27;
    static final String TAG = "NewEarthPack";
    private static final String MODULE = "jetpack";
    private static SimpleNetworkWrapper channel;

    private FlightPack() { }
    static void init() {
        channel = NetworkRegistry.INSTANCE.newSimpleChannel("newearth_pack");
        channel.registerMessage(Handler.class, Open.class, 0, Side.SERVER);
    }
    public static void requestOpen() { channel.sendToServer(new Open()); }

    public static ItemStack worn(EntityPlayer player) { return player.inventory.armorInventory.get(2); }

    /** Armour that flies: the separate jetpack, or a space suit chest with the jetpack module installed. */
    public static boolean flies(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (stack.getItem() instanceof ItemJetpack) return true;
        return suitChest(stack) && stack.hasTagCompound() && stack.getTagCompound().getBoolean(MODULE);
    }
    private static boolean suitChest(ItemStack stack) {
        return stack.getItem() instanceof ItemSpaceSuit
                && ((ItemArmor) stack.getItem()).armorType == EntityEquipmentSlot.CHEST;
    }
    /** A suit that lost its module still opens while something is inside. */
    public static boolean opens(ItemStack stack) { return flies(stack) || used(stack) > 0; }

    public static int used(ItemStack stack) {
        NBTTagCompound saved = stack.isEmpty() ? null : stack.getSubCompound(TAG);
        return saved == null ? 0 : saved.getTagList("Items", Constants.NBT.TAG_COMPOUND).tagCount();
    }

    static NonNullList<ItemStack> load(ItemStack stack) {
        NonNullList<ItemStack> items = NonNullList.withSize(SIZE, ItemStack.EMPTY);
        NBTTagCompound saved = stack.getSubCompound(TAG);
        if (saved != null) ItemStackHelper.loadAllItems(saved, items);
        return items;
    }

    /** No storage inside storage: other flight armour, packed cars and shulker boxes stay out. */
    static boolean accepts(ItemStack stack) {
        return !(stack.getItem() instanceof ItemJetpack) && !suitChest(stack) && !(stack.getItem() instanceof PackedScout)
                && !(Block.getBlockFromItem(stack.getItem()) instanceof BlockShulkerBox);
    }

    /** Called before GS takes items for a module or research. A jetpack is emptied first, so nothing inside is lost. */
    public static void beforeConsume(IInventory inventory, ItemStack wanted) {
        if (!(wanted.getItem() instanceof ItemJetpack) || !(inventory instanceof InventoryPlayer)) return;
        EntityPlayer player = ((InventoryPlayer) inventory).player;
        for (int i = 0; i < inventory.getSizeInventory(); i++) {
            ItemStack stack = inventory.getStackInSlot(i);
            if (stack.getItem() != wanted.getItem()) continue;
            if (wanted.getItemDamage() != net.minecraftforge.oredict.OreDictionary.WILDCARD_VALUE
                    && wanted.getItemDamage() != stack.getItemDamage()) continue;
            if (used(stack) == 0) return;
            NonNullList<ItemStack> items = load(stack);
            stack.removeSubCompound(TAG);
            for (ItemStack item : items)
                if (!item.isEmpty() && !player.inventory.addItemStackToInventory(item)) player.dropItem(item, false);
            player.sendStatusMessage(new TextComponentString("喷气背包里的物品已取出，放不下的掉在脚边"), true);
            return;
        }
    }

    static void open(EntityPlayerMP player) {
        if (!player.isEntityAlive() || player.isSpectator() || player.openContainer != player.inventoryContainer
                || !player.inventory.getItemStack().isEmpty()) return;
        ItemStack stack = worn(player);
        if (!opens(stack)) {
            player.sendStatusMessage(new TextComponentString("穿上喷气背包，或装了喷气背包模块的宇航胸甲后才能打开"), true);
            return;
        }
        // Return anything left in the 2x2 crafting grid before leaving the player screen.
        player.inventoryContainer.onContainerClosed(player);
        player.displayGUIChest(new Storage(player, stack));
    }

    /** The ordinary chest screen. It works only while the same armour is still being worn. */
    static final class Storage extends InventoryBasic implements IInteractionObject {
        private final EntityPlayer owner;
        private final ItemStack armour;
        Storage(EntityPlayer owner, ItemStack armour) {
            super(TITLE, true, SIZE);
            this.owner = owner;
            this.armour = armour;
            NonNullList<ItemStack> items = load(armour);
            for (int i = 0; i < SIZE; i++) setInventorySlotContents(i, items.get(i));
            addInventoryChangeListener(changed -> save());
        }
        boolean live() { return owner.isEntityAlive() && !armour.isEmpty() && worn(owner) == armour; }
        private void save() {
            if (!live()) return;
            NonNullList<ItemStack> items = NonNullList.withSize(SIZE, ItemStack.EMPTY);
            for (int i = 0; i < SIZE; i++) items.set(i, getStackInSlot(i));
            if (isEmpty()) armour.removeSubCompound(TAG);
            else armour.setTagInfo(TAG, ItemStackHelper.saveAllItems(new NBTTagCompound(), items));
        }
        @Override public boolean isUsableByPlayer(EntityPlayer player) { return player == owner && live(); }
        @Override public boolean isItemValidForSlot(int slot, ItemStack stack) { return live() && flies(armour) && accepts(stack); }
        @Override public String getGuiID() { return "minecraft:container"; }
        @Override public Container createContainer(InventoryPlayer inventory, EntityPlayer player) {
            ContainerChest chest = new ContainerChest(inventory, this, player);
            for (int i = 0; i < SIZE; i++) {
                Slot old = chest.getSlot(i);
                Slot slot = new Slot(this, i, old.xPos, old.yPos) {
                    @Override public boolean isItemValid(ItemStack stack) { return isItemValidForSlot(getSlotIndex(), stack); }
                    @Override public boolean canTakeStack(EntityPlayer taker) { return live(); }
                };
                slot.slotNumber = i;
                chest.inventorySlots.set(i, slot);
            }
            return chest;
        }
    }

    public static final class Open implements IMessage {
        @Override public void fromBytes(ByteBuf buffer) { }
        @Override public void toBytes(ByteBuf buffer) { }
    }
    public static final class Handler implements IMessageHandler<Open, IMessage> {
        @Override public IMessage onMessage(Open message, MessageContext context) {
            EntityPlayerMP player = context.getServerHandler().player;
            player.getServerWorld().addScheduledTask(() -> open(player));
            return null;
        }
    }
}

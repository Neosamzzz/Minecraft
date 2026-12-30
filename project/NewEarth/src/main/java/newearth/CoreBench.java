package newearth;

import java.util.List;
import micdoodle8.mods.galacticraft.api.recipe.SchematicPage;
import micdoodle8.mods.galacticraft.api.recipe.SchematicRegistry;
import micdoodle8.mods.galacticraft.core.GCBlocks;
import micdoodle8.mods.galacticraft.core.entities.player.GCPlayerStats;
import net.minecraft.entity.player.*;
import net.minecraft.init.SoundEvents;
import net.minecraft.inventory.*;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.server.SPacketTitle;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

/** One permanent personal GC page. The preview is never a transferable stack. */
public final class CoreBench extends Container {
    private static final int PAGE = 7302;
    private static final Page RECIPE = new Page();
    private static final int[] GRID = {5,0,5,1,2,3,5,4,5};
    private static List<ItemStack> materials;
    private final InventoryCrafting matrix = new InventoryCrafting(this,3,3);
    private final InventoryCraftResult preview = new InventoryCraftResult();
    private final BlockPos pos;
    private boolean spent;

    static void configure(List<ItemStack> inputs) { materials = inputs; }
    public static ItemStack ingredient(int i) {
        ItemStack stack = materials.get(GRID[i]).copy();
        stack.setCount(1);
        return stack;
    }

    static void register() {
        if (SchematicRegistry.getMatchingRecipeForID(PAGE)!=null) throw new IllegalStateException("Core page ID occupied");
        SchematicRegistry.registerSchematicRecipe(RECIPE);
        MinecraftForge.EVENT_BUS.register(RECIPE);
    }

    static boolean collected(Iterable<ItemStack> stacks, net.minecraft.item.Item diamond) {
        int mask = 0;
        for (ItemStack stack : stacks) {
            if (stack.isEmpty() || stack.getItem()!=diamond) continue;
            int meta = stack.getMetadata();
            if (meta>=0 && meta<5) mask |= 1<<meta;
        }
        return mask==31;
    }

    public static final class Page extends SchematicPage {
        @Override public int getPageID() { return PAGE; }
        @Override public int getGuiID() { return PAGE; }
        @Override public ItemStack getRequiredItem() { return null; }
        @Override public Container getResultContainer(EntityPlayer player,BlockPos pos) {
            return new CoreBench(player.inventory,pos);
        }
        @Override @SideOnly(Side.CLIENT)
        public net.minecraft.client.gui.GuiScreen getResultScreen(EntityPlayer player,BlockPos pos) {
            return new newearth.client.CoreScreen(player,pos);
        }
        @SubscribeEvent public void tick(TickEvent.PlayerTickEvent e) {
            if (e.phase!=TickEvent.Phase.END || !(e.player instanceof EntityPlayerMP) || materials==null) return;
            EntityPlayerMP p=(EntityPlayerMP)e.player;
            if (p.connection==null || p instanceof net.minecraftforge.common.util.FakePlayer || GCPlayerStats.get(p).getUnlockedSchematics().contains(this)
                    || !collected(p.inventory.mainInventory,materials.get(0).getItem())) return;
            SchematicRegistry.addUnlockedPage(p,this);
            p.connection.sendPacket(new SPacketTitle(8,60,16));
            p.connection.sendPacket(new SPacketTitle(SPacketTitle.Type.SUBTITLE,new TextComponentTranslation("newearth.core.unlocked")));
            p.connection.sendPacket(new SPacketTitle(SPacketTitle.Type.TITLE,new TextComponentTranslation("newearth.core.resonance")));
            p.connection.sendPacket(new net.minecraft.network.play.server.SPacketSoundEffect(SoundEvents.ENTITY_PLAYER_LEVELUP,SoundCategory.PLAYERS,p.posX,p.posY,p.posZ,.8f,.85f));
        }
    }

    public CoreBench(InventoryPlayer inv, BlockPos pos) {
        this.pos=pos;
        addSlotToContainer(new Slot(preview,0,135,55) {
            @Override public boolean isItemValid(ItemStack s) { return false; }
            @Override public boolean canTakeStack(EntityPlayer p) { return false; }
        });
        for (int i=0;i<9;i++) {
            final ItemStack expected=ingredient(i);
            addSlotToContainer(new Slot(matrix,i,25+22*(i%3),33+22*(i/3)) {
                @Override public boolean isItemValid(ItemStack s) { return ItemStack.areItemsEqual(expected,s); }
                @Override public int getSlotStackLimit() { return 1; }
            });
        }
        for(int i=0;i<36;i++) addSlotToContainer(new Slot(inv,(i+9)%36,8+i%9*18,i<27?138+i/9*18:196));
    }

    @Override public boolean canInteractWith(EntityPlayer p) {
        return !spent && p.getDistanceSq(pos)<=64 && p.world.getBlockState(pos).getBlock()==GCBlocks.nasaWorkbench
                && (p.world.isRemote || GCPlayerStats.get(p).getUnlockedSchematics().contains(RECIPE));
    }

    private boolean ready() {
        for (int i=0;i<9;i++) if (!getSlot(i+1).isItemValid(matrix.getStackInSlot(i))) return false;
        return true;
    }

    @Override public void onCraftMatrixChanged(IInventory inv) {
        preview.setInventorySlotContents(0,ready()?Manufacturing.own("final_energy_core"):ItemStack.EMPTY);
    }

    @Override public ItemStack slotClick(int index,int button,ClickType type,EntityPlayer p) {
        if (!canInteractWith(p)) return ItemStack.EMPTY;
        if (index!=0) return super.slotClick(index,button,type,p);
        // Leave the cursor empty on both sides. Only the effect owns the completed core.
        if (!p.world.isRemote && (type==ClickType.PICKUP || type==ClickType.QUICK_MOVE)
                && p.inventory.getItemStack().isEmpty() && ready() && CoreCollapse.finish(p.world,pos)) {
            spent=true;
            for(int i=0;i<9;i++) matrix.decrStackSize(i,1);
            // canInteractWith closes all viewers on the next tick, after click acknowledgement.
        }
        return ItemStack.EMPTY;
    }

    @Override public ItemStack transferStackInSlot(EntityPlayer p,int index) {
        if (index<=0 || index>=inventorySlots.size()) return ItemStack.EMPTY;
        Slot slot=getSlot(index);
        ItemStack stack=slot.getStack(), before=stack.copy();
        if (index<10) {
            if (!mergeItemStack(stack,10,46,true)) return ItemStack.EMPTY;
        } else {
            for (int i=1;i<=9 && !stack.isEmpty();i++) {
                Slot target=getSlot(i);
                if (!target.getHasStack() && target.isItemValid(stack)) target.putStack(stack.splitStack(1));
            }
            if (before.getCount()==stack.getCount()) return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.putStack(ItemStack.EMPTY);
        else slot.onSlotChanged();
        slot.onTake(p,stack);
        return before;
    }

    @Override public void onContainerClosed(EntityPlayer p) {
        super.onContainerClosed(p);
        if (!p.world.isRemote) clearContainer(p,p.world,matrix);
    }
}

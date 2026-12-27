package newearth.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.inventory.GuiChest;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.inventory.ContainerChest;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.InputEvent;
import newearth.FlightPack;
import org.lwjgl.input.Keyboard;

/** The key that opens and closes the pack, and the item count on the armour's tooltip. */
public final class FlightPackClient {
    private final KeyBinding key = new KeyBinding("打开飞行背包", Keyboard.KEY_N, "NewEarth · 飞行背包");

    private FlightPackClient() { ClientRegistry.registerKeyBinding(key); }
    public static void register() { MinecraftForge.EVENT_BUS.register(new FlightPackClient()); }

    @SubscribeEvent public void press(InputEvent.KeyInputEvent event) {
        while (key.isPressed()) if (Minecraft.getMinecraft().currentScreen == null) FlightPack.requestOpen();
    }

    @SubscribeEvent public void close(GuiScreenEvent.KeyboardInputEvent.Pre event) {
        Minecraft mc = Minecraft.getMinecraft();
        if (!Keyboard.getEventKeyState() || Keyboard.isRepeatEvent() || !key.isActiveAndMatches(Keyboard.getEventKey())
                || !(event.getGui() instanceof GuiChest) || !(mc.player.openContainer instanceof ContainerChest)) return;
        IInventory shown = ((ContainerChest) mc.player.openContainer).getLowerChestInventory();
        if (shown.getSizeInventory() != FlightPack.SIZE || !FlightPack.TITLE.equals(shown.getDisplayName().getUnformattedText())) return;
        event.setCanceled(true);
        mc.player.closeScreen();
    }

    @SubscribeEvent public void tooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        if (!FlightPack.opens(stack)) return;
        event.getToolTip().add("§b背包  " + count(stack));
        event.getToolTip().add(FlightPack.flies(stack) ? "§7穿上后按 " + key.getDisplayName() + " 打开"
                : "§7已拆下喷气背包，只能取出物品");
    }

    private static String count(ItemStack stack) { return FlightPack.used(stack) + " / " + FlightPack.SIZE + " 格"; }
}

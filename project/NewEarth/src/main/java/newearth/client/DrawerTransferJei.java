package newearth.client;

import java.util.*;
import mezz.jei.api.gui.*;
import mezz.jei.api.recipe.IRecipeCategory;
import mezz.jei.api.recipe.transfer.*;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.item.ItemStack;
import newearth.storage.*;

/** Wrap the selected JEI handler after plugin registration, retaining vanilla fallback away from drawers. */
public final class DrawerTransferJei {
    private static final Map<Container,TransferNetwork.EndpointState> ENDPOINTS=new WeakHashMap<>();
    private static final Map<Container,Map<String,Preview>> PREVIEWS=new WeakHashMap<>();
    private static final long RETRY=2000000000L,POLL=1000000000L,TRUST=3000000000L;
    private static java.lang.ref.WeakReference<Container> watched=new java.lang.ref.WeakReference<>(null);
    private static int contents,changes;
    private static int nextToken;
    private static int ticks;
    public static void register(){net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(DrawerTransferJei.class);}
    @net.minecraftforge.fml.common.eventhandler.SubscribeEvent
    public static void tick(net.minecraftforge.fml.common.gameevent.TickEvent.ClientTickEvent event) {
        if(event.phase!=net.minecraftforge.fml.common.gameevent.TickEvent.Phase.END || ++ticks%10!=0)return;
        EntityPlayer player=Minecraft.getMinecraft().player;
        if(player==null || !ENDPOINTS.containsKey(player.openContainer) || !showing())return;
        watch(player,player.openContainer);
    }
    /** JEI rebuilds the whole page on a refresh, so only do that when something it shows has changed. */
    private static void watch(EntityPlayer player,Container container) {
        int now=mark(player.inventory.getItemStack());
        for(net.minecraft.inventory.Slot slot:container.inventorySlots)now=now*31+mark(slot.getStack());
        boolean changed=watched.get()==container && now!=contents;
        if(watched.get()!=container)watched=new java.lang.ref.WeakReference<>(container);
        contents=now;
        if(changed) {
            changes++;
            refresh();
            return;
        }
        connected(container);
        Map<String,Preview> previews=PREVIEWS.get(container);
        if(previews==null)return;
        int page=Integer.MIN_VALUE;
        for(Preview preview:previews.values())page=Math.max(page,preview.seen);
        // Others may use the same drawers. Ask again for the recipes on this page only.
        boolean lost=false;
        long time=System.nanoTime();
        for(Preview preview:previews.values())if(preview.seen==page
                && time-preview.state.requestedAt>(preview.state.ready?POLL:RETRY))lost|=request(container,preview,time);
        if(lost)refresh();
    }
    private static int mark(ItemStack stack) {
        return stack.isEmpty()?0:(System.identityHashCode(stack.getItem())*31+stack.getMetadata())*31+stack.getCount();
    }
    private static boolean showing() {
        return Minecraft.getMinecraft().currentScreen instanceof mezz.jei.gui.recipes.RecipesGui;
    }
    private static void refresh() {
        if(showing())((mezz.jei.gui.recipes.RecipesGui)Minecraft.getMinecraft().currentScreen).onStateChange();
    }
    /** Kept separate so proxy construction does not load optional JEI types when JEI is absent. */
    public static final class Bridge extends TransferNetwork.ClientBridge {
        @Override public void receive(TransferNetwork.Endpoint message) {
            if(net.minecraftforge.fml.common.Loader.isModLoaded("jei"))DrawerTransferJei.receive(message);
        }
        @Override public void receive(TransferNetwork.PreviewResult message) {
            if(net.minecraftforge.fml.common.Loader.isModLoaded("jei"))DrawerTransferJei.receive(message);
        }
    }
    private static void receive(TransferNetwork.PreviewResult message) {
        Minecraft.getMinecraft().addScheduledTask(() -> {
            EntityPlayer player=Minecraft.getMinecraft().player;if(player==null)return;
            Map<String,Preview> previews=PREVIEWS.get(player.openContainer);if(previews==null)return;
            for(Preview preview:previews.values()) {
                TransferNetwork.PreviewState state=preview.state;
                boolean ready=state.ready;String error=state.error;List<Integer> missing=state.missingSlots;
                if(!state.accept(message))continue;
                if(!ready || !Objects.equals(error,state.error) || !missing.equals(state.missingSlots))refresh();
                break;
            }
        });
    }
    private static void receive(TransferNetwork.Endpoint message) {
        Minecraft.getMinecraft().addScheduledTask(() -> {
            EntityPlayer player=Minecraft.getMinecraft().player;
            if(player==null)return;
            TransferNetwork.EndpointState state=ENDPOINTS.get(player.openContainer);
            Boolean previous=state==null?null:state.connected;
            if(state!=null && state.accept(message) && !Objects.equals(previous,state.connected)
                    && Minecraft.getMinecraft().currentScreen instanceof mezz.jei.gui.recipes.RecipesGui)
                ((mezz.jei.gui.recipes.RecipesGui)Minecraft.getMinecraft().currentScreen).onStateChange();
        });
    }
    private static Boolean connected(Container container) {
        TransferNetwork.EndpointState state=ENDPOINTS.get(container);
        if(state==null) {
            state=new TransferNetwork.EndpointState(container.windowId,++nextToken);
            ENDPOINTS.put(container,state);
        }
        long now=System.nanoTime();
        if(state.lastQuery==0 || now-state.lastQuery>1000000000L) {
            state.lastQuery=now;TransferNetwork.query(state.window,state.token);
        }
        return state.connected;
    }
    /** One recipe as last asked of the server. */
    private static final class Preview {
        final String category;final List<DrawerTransfer.Request> requests;
        TransferNetwork.PreviewState state;
        int seen,changes;
        Preview(String category,List<DrawerTransfer.Request> requests) { this.category=category;this.requests=requests; }
    }
    private static TransferNetwork.PreviewState preview(Container container,String category,List<DrawerTransfer.Request> requests,boolean shown) {
        StringBuilder key=new StringBuilder(category);
        for(DrawerTransfer.Request request:requests) {
            key.append('|').append(request.slot).append(':');
            for(ItemStack stack:request.alternatives)key.append(stack.serializeNBT()).append(';');
        }
        Map<String,Preview> previews=PREVIEWS.computeIfAbsent(container,c->new LinkedHashMap<>());
        String recipe=key.toString();Preview preview=previews.get(recipe);long now=System.nanoTime();
        if(preview==null) {
            if(previews.size()>=64)previews.clear();
            preview=new Preview(category,requests);previews.put(recipe,preview);
        }
        if(shown)preview.seen=ticks;
        if(preview.state==null || preview.changes!=changes
                || now-preview.state.requestedAt>(preview.state.ready?POLL:RETRY))request(container,preview,now);
        return preview.state;
    }
    /** Keeps showing a recent answer until the next one arrives. Returns true once it is too old for that. */
    private static boolean request(Container container,Preview preview,long now) {
        TransferNetwork.PreviewState last=preview.state,next=new TransferNetwork.PreviewState(container.windowId,++nextToken,now);
        boolean ready=last!=null && last.ready;
        if(ready && now-last.receivedAt<TRUST) {
            next.ready=true;next.error=last.error;next.receivedAt=last.receivedAt;next.missingSlots=last.missingSlots;
        }
        preview.state=next;preview.changes=changes;
        TransferNetwork.preview(container.windowId,next.token,preview.category,preview.requests);
        return ready && !next.ready;
    }
    public static Object wrap(Object original,Object rawContainer,Object rawCategory) {
        Container container=(Container)rawContainer;IRecipeCategory<?> category=(IRecipeCategory<?>)rawCategory;
        TransferProfiles.Profile profile=TransferProfiles.get(container,category.getUid());
        if (profile==null || profile.slots(container).isEmpty()) return original;
        return new Handler((IRecipeTransferHandler<?>)original,profile);
    }
    private static final class Handler implements IRecipeTransferHandler<Container> {
        private final IRecipeTransferHandler fallback;
        private final TransferProfiles.Profile profile;
        Handler(IRecipeTransferHandler<?> fallback,TransferProfiles.Profile profile) { this.fallback=fallback;this.profile=profile; }
        public Class<Container> getContainerClass() { return Container.class; }
        public IRecipeTransferError transferRecipe(Container container,IRecipeLayout layout,EntityPlayer player,boolean max,boolean perform) {
            // Vanilla's client GuiCrafting uses BlockPos.ORIGIN, so only the server knows the real anchor.
            Boolean connected=connected(container);
            if(connected==null)return error("正在确认工作台的抽屉连接，请稍候");
            // Keep vanilla batch transfer behaviour when no drawer network is connected.
            if (!connected && fallback!=null) return fallback.transferRecipe(container,layout,player,max,perform);
            if (!player.inventory.getItemStack().isEmpty()) return error("请先放下鼠标上的物品");
            Map<Integer,? extends IGuiIngredient<ItemStack>> ingredients=layout.getItemStacks().getGuiIngredients();
            List<DrawerTransfer.Request> requests=new ArrayList<>();
            Map<Integer,Integer> slots=profile.slots(container);
            for (Map.Entry<Integer,Integer> pair:slots.entrySet()) {
                IGuiIngredient<ItemStack> ingredient=ingredients.get(pair.getKey());
                List<ItemStack> choices=new ArrayList<>();boolean special=false;
                if (ingredient!=null && ingredient.isInput()) for (ItemStack stack:ingredient.getAllIngredients()) {
                    if (stack.isEmpty()) continue;
                    if (TransferProfiles.special(stack)) { special=true;continue; }
                    if (choices.size()>=128 || stack.getCount()>64) return error("该配方的材料选项过多，需手动放置");
                    choices.add(stack.copy());
                }
                // Excluded inputs stay exactly as the player placed them, even when changing recipes.
                if ((choices.isEmpty() && special) || TransferProfiles.special(container.getSlot(pair.getValue()).getStack())) continue;
                requests.add(new DrawerTransfer.Request(pair.getValue(),choices));
            }
            if (requests.isEmpty()) return error("该配方只有特殊输入，请手动放置");
            TransferNetwork.PreviewState state=preview(container,profile.category,requests,!perform);
            if(!state.ready)return error("正在检查背包和抽屉中的可用材料，请稍候");
            if(state.error!=null) {
                List<Integer> missingIngredients=new ArrayList<>();
                for(Map.Entry<Integer,Integer> pair:slots.entrySet()) {
                    if(state.missingSlots.contains(pair.getValue()))missingIngredients.add(pair.getKey());
                }
                return error(state.error,missingIngredients);
            }
            if (perform) {
                TransferNetwork.fill(container.windowId,profile.category,requests,max);
                PREVIEWS.remove(container);
            }
            return null;
        }
    }
    private static IRecipeTransferError error(String message) {
        return error(message,Collections.emptyList());
    }
    private static IRecipeTransferError error(String message,List<Integer> missingIngredients) {
        return new IRecipeTransferError() {
            public Type getType() { return Type.USER_FACING; }
            public void showError(Minecraft mc,int mouseX,int mouseY,IRecipeLayout layout,int recipeX,int recipeY) {
                if(!missingIngredients.isEmpty()) {
                    float opacity=(float)(0.3+0.15*Math.cos(System.nanoTime()/160_000_000.0));
                    java.awt.Color highlight=new java.awt.Color(1F,0F,0F,opacity);
                    Map<Integer,? extends IGuiIngredient<ItemStack>> ingredients=layout.getItemStacks().getGuiIngredients();
                    for(int index:missingIngredients) {
                        IGuiIngredient<ItemStack> ingredient=ingredients.get(index);
                        if(ingredient!=null && ingredient.isInput())ingredient.drawHighlight(mc,highlight,recipeX,recipeY);
                    }
                }
                net.minecraft.client.gui.GuiScreen screen=mc.currentScreen;
                if (screen!=null) screen.drawHoveringText(Collections.singletonList(message),mouseX,mouseY);
            }
        };
    }
}

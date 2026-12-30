package newearth.outpost;

import java.io.IOException;
import java.util.*;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.relauncher.*;
import net.minecraftforge.items.ItemStackHandler;
import org.lwjgl.input.Keyboard;

/** A shared console face. The first 134 pixels belong to the device; player slots stay in place. */
@SideOnly(Side.CLIENT)
public final class OutpostScreen extends GuiContainer {
    private static final int INK=0xff182832, PANEL=0xff243946, EDGE=0xff5a727e, LABEL=0xffb5cad2,
            TEXT=0xffecf8fa, OK=0xff6be5d2, AMBER=0xffffbb65;
    private final OutpostMenu menu;
    private final ConsoleTile tile;
    private final List<Key> keys = new ArrayList<>();
    private final ItemStackHandler icons = new ItemStackHandler(OrderFiller.LINES);
    private NBTTagCompound previous;
    private GuiTextField label;
    private boolean named;
    private int mx, my;
    private String hint;

    public OutpostScreen(EntityPlayer player, ConsoleTile tile) {
        super(new OutpostMenu(player, tile));
        this.menu=(OutpostMenu)inventorySlots;
        this.tile=tile;
        xSize=234; ySize=222;
    }
    @Override public void initGui() {
        super.initGui();
        if (tile instanceof DockBeacon) {
            label=new GuiTextField(0,fontRenderer,12,24,160,15);
            label.setMaxStringLength(16);
            named=false;
        }
    }
    @Override public void updateScreen() { super.updateScreen(); if (label!=null) label.updateCursorCounter(); }
    @Override public void drawScreen(int x,int y,float partial) {
        hint=null;
        drawDefaultBackground();
        super.drawScreen(x,y,partial);
        if (hint!=null) drawHoveringText(fontRenderer.listFormattedStringToWidth(hint,176),x,y);
        else renderHoveredToolTip(x,y);
    }
    @Override protected void drawGuiContainerBackgroundLayer(float partial,int mouseX,int mouseY) {
        GlStateManager.pushMatrix();
        GlStateManager.translate(guiLeft,guiTop,0);
        drawRect(0,0,xSize,ySize,0xff101a24);
        drawRect(1,1,xSize-1,ySize-1,0xff72848d);
        drawRect(2,2,xSize-2,ySize-2,0xff344856);
        drawRect(5,5,xSize-5,134,INK);
        drawRect(5,5,xSize-5,21,PANEL);
        drawRect(6,6,9,20,OK);
        drawRect(6,135,xSize-6,136,EDGE);
        for(Slot slot:inventorySlots.inventorySlots) {
            int x=slot.xPos,y=slot.yPos;
            drawRect(x-1,y-1,x+17,y+17,EDGE);
            drawRect(x-1,y-1,x+16,y+16,0xff152833);
            drawRect(x,y,x+16,y+16,0xff647887);
        }
        GlStateManager.popMatrix();
        GlStateManager.color(1,1,1,1);
    }

    private void text(String s,int x,int y,int color) { fontRenderer.drawString(s,x,y,color); }
    private void right(String s,int x,int y,int color) { text(s,x-fontRenderer.getStringWidth(s),y,color); }
    private void row(int y,String k,String v,int color) {
        text(k,13,y,LABEL);
        right(fontRenderer.trimStringToWidth(v,126),220,y,color);
    }
    private void key(int id,int x,int y,int w,int h,String title,boolean selected) {
        Key k = new Key(id,x,y,w,h);
        keys.add(k);
        boolean hover=k.contains(mx,my);
        drawRect(x,y,x+w,y+h,hover?OK:selected?0xff478c92:EDGE);
        drawRect(x+1,y+1,x+w-1,y+h-1,hover?0xff415b69:selected?0xff285459:PANEL);
        String t=fontRenderer.trimStringToWidth(title,w-4);
        text(t,x+(w-fontRenderer.getStringWidth(t))/2,y+(h-8)/2,selected?OK:TEXT);
    }
    private static final class Key {
        final int id,x,y,w,h;
        Key(int id,int x,int y,int w,int h) { this.id=id;this.x=x;this.y=y;this.w=w;this.h=h; }
        boolean contains(int u,int v) { return u>=x && u<x+w && v>=y && v<y+h; }
    }

    @Override protected void drawGuiContainerForegroundLayer(int mouseX,int mouseY) {
        mx=mouseX-guiLeft; my=mouseY-guiTop;
        keys.clear();
        GlStateManager.disableLighting();
        GlStateManager.disableDepth();
        text(tile.getBlockType().getLocalizedName(),13,9,TEXT);
        NBTTagCompound data=menu.data;
        right("NE   /   "+tile.facing().getName().toUpperCase(Locale.ROOT),220,9,LABEL);
        if (data.isEmpty()) text("连接中…",14,32,LABEL);
        else if(tile instanceof OrderFiller) order(data);
        else if(tile instanceof DockBeacon) beacon(data);
        else if(tile instanceof PowerPanel) power(data);
        else if(tile instanceof AirlockInterlock) airlock(data);
        else if(tile instanceof EnvironmentMonitor) monitor(data);
        else if(tile instanceof PlanetProjector) projector(data);
        else if(tile instanceof VehicleLoader) loader(data);
        else if(tile instanceof ChunkLoader) chunks(data);
        GlStateManager.enableDepth();
        GlStateManager.enableLighting();
        GlStateManager.color(1,1,1,1);
    }
    private void order(NBTTagCompound d) {
        if (previous!=d) {
            icons.deserializeNBT(d.getCompoundTag("Filters"));
            previous=d;
        }
        int[] targets=d.getIntArray("Wanted"), counts=d.getIntArray("Counts");
        if(targets.length!=9 || counts.length!=9) return;
        boolean ready=d.getBoolean("Ready"), empty=d.getBoolean("Empty");
        int missing=0;
        for (int i=0;i<9;i++) missing+=Math.max(0,targets[i]-counts[i]);
        String state=ready?(empty?"本批已出库":"待取货"):missing==0?"清单为空":"缺货  "+missing+" 件";
        text(state,12,26,ready?OK:LABEL);
        if (ready&&empty) key(60,158,23,63,14,"下一批",true);
        if (!ready) key(61,158,23,63,14,"背包补货",false);
        for (int i=0;i<9;i++) {
            int x=13+i*23;
            Key k=new Key(i,x,39,22,34);
            ItemStack icon=icons.getStackInSlot(i);
            drawRect(x,39,x+22,73, k.contains(mx,my)?EDGE:PANEL);
            if(empty&&!ready) keys.add(k);
            if (icon.isEmpty()) {
                text("+",x+8,46,LABEL);
                if(k.contains(mx,my) && empty && !ready) hint="添加货物";
            } else {
                GlStateManager.enableDepth();
                net.minecraft.client.renderer.RenderHelper.enableGUIStandardItemLighting();
                itemRender.renderItemAndEffectIntoGUI(icon,x+3,40);
                net.minecraft.client.renderer.RenderHelper.disableStandardItemLighting();
                GlStateManager.disableDepth();
                String amount=String.valueOf(targets[i]);
                GlStateManager.pushMatrix();
                GlStateManager.translate(x+11,58,0);
                GlStateManager.scale(.8,.8,1);
                text(amount,-fontRenderer.getStringWidth(amount)/2,0,TEXT);
                GlStateManager.popMatrix();
                drawRect(x+2,68,x+20,71,INK);
                drawRect(x+2,68,x+2+18*counts[i]/targets[i],71,counts[i]>=targets[i]?OK:AMBER);
                if(k.contains(mx,my)) hint=icon.getDisplayName()+"  "+counts[i]+" / "+targets[i]
                        +(counts[i]<targets[i]?"  缺 "+(targets[i]-counts[i])+" 件":"");
            }
        }
    }
    private void power(NBTTagCompound d) {
        row(26,"储存电量",d.getInteger("Stored")+" / "+PowerPanel.CAPACITY+" FE",OK);
        int[] load=d.getIntArray("Load");
        for(int i=0;i<4;i++) {
            int y=40+i*18;
            boolean on=(d.getInteger("Mask")&(1<<i))!=0, first=d.getInteger("First")==i;
            text(new String[]{"左路","右路","上路","下路"}[i],14,y+4,TEXT);
            right((load.length>i?load[i]:0)+" FE/t",105,y+4, LABEL);
            key(i,114,y,47,16,on?"接通":"断开",on);
            key(i+4,166,y,54,16,first?"优先":"普通",first);
        }
        text("背面接电，左右以正对面板为准",14,118,LABEL);
    }
    private void monitor(NBTTagCompound d) {
        row(26,"面前空气",d.getString("Air"),d.getBoolean("Alarm")?AMBER:OK);
        row(41,"背后供氧机",d.getString("Seal"),TEXT);
        row(56,"温度",d.getString("Thermal"),TEXT);
        row(71,"基础重力",d.getString("Gravity"),TEXT);
        row(86,"累积辐射",d.getString("Radiation"),TEXT);
        row(109,"氧气报警",d.getBoolean("Alarm")?"报警中":"正常",d.getBoolean("Alarm")?AMBER:OK);
    }
    private void airlock(NBTTagCompound d) {
        row(26,"本侧 / 对侧",d.getString("Here")+" / "+d.getString("There"),TEXT);
        row(43,"过渡间空气",d.getString("Air"),TEXT);
        row(60,"状态",d.getString("Status"),OK);
        key(0,12,76,68,19,"请求通行",false);
        key(1,83,76,65,19,"关闭此门",false);
        key(2,151,76,70,19,d.getBoolean("Require")?"需有氧":"自动判断",d.getBoolean("Require"));
        key(3,12,101,93,20,"配置两道门",false);
        text("管理权限 · 门主",112,107,LABEL);
    }
    private void projector(NBTTagCompound d) {
        int planet=d.getInteger("Planet");
        row(29,"正在展示",PlanetProjector.name(planet),OK);
        row(46,"已到访天体",d.getIntArray("Visited").length+" 处",TEXT);
        key(1,12,66,67,20,"上一颗",false);
        key(0,83,66,67,20,d.getBoolean("Dark")?"开启投影":"关闭投影",!d.getBoolean("Dark"));
        key(2,154,66,67,20,"下一颗",false);
    }
    private void loader(NBTTagCompound d) {
        int mode=d.getInteger("Mode");
        row(27,"停靠状态",d.getString("Port"),TEXT);
        row(44,"装卸状态",d.getString("Status"),OK);
        key(1,12,60,67,20,"装入车辆",mode==1);
        key(0,83,60,67,20,"暂停",mode==0);
        key(2,154,60,67,20,"卸到缓存",mode==2);
        text("停稳后装卸，下方为缓存",36,118,LABEL);
    }
    private void chunks(NBTTagCompound d) {
        int radius=d.getInteger("Radius"), held=d.getInteger("Held"), wanted=(2*radius+1)*(2*radius+1);
        for (int i=0;i<25;i++) {
            int dx=i%5-2, dz=i/5-2, x=14+i%5*17, y=27+i/5*17;
            boolean on=held>0 && Math.max(Math.abs(dx),Math.abs(dz))<=radius;
            drawRect(x,y,x+16,y+16,dx==0&&dz==0?AMBER:on?OK:EDGE);
            drawRect(x+1,y+1,x+15,y+15,on?0xff285459:INK);
        }
        text("上北，橙框为本机区块",14,118,LABEL);
        text("加载范围（区块）",116,29,LABEL);
        for (int i=0;i<=ChunkLoader.REACH;i++) key(i,116+i*35,42,33,18,(2*i+1)+"×"+(2*i+1),i==radius);
        text(held==0?"没有加载":"正在加载 "+held+" 个区块",116,72,held<wanted?AMBER:OK);
        text(held<wanted?"已达服务器加载上限":"有人在线时持续运行",116,87,held<wanted?AMBER:TEXT);
    }
    private void beacon(NBTTagCompound d) {
        if (!named) { label.setText(d.getString("Name"));named=true; }
        label.setEnabled(d.getBoolean("Editable"));
        label.drawTextBox();
        if (d.getBoolean("Editable")) key(20,176,24,45,15,"命名",false);
        for (int i=0;i<DockBeacon.PAGE_SIZE;i++) if(d.hasKey("Label"+i)) {
            BlockPos destination=BlockPos.fromLong(d.getLong("Pos"+i));
            int distance=(int)Math.sqrt(menu.player.getDistanceSq(destination));
            int y=43+i*17;
            key(i,12,y,97,16,d.getString("Label"+i),destination.equals(tile.getPos()));
            right(distance+"m",149,y+4,LABEL);
            right(fontRenderer.trimStringToWidth(d.getString("State"+i),68),221,y+4,OK);
            if(my>=y && my<y+16 && mx>=12 && mx<221)hint=d.getString("Label"+i)+"  "+destination.getX()+" / "+destination.getY()+" / "+destination.getZ();
        }
        key(4,12,114,34,16,"上页",false);
        text((d.getInteger("Page")+1)+"/"+d.getInteger("Pages"),54,118,LABEL);
        key(5,87,114,34,16,"下页",false);
        key(6,148,114,73,16,"结束导航",false);
    }
    private void rename() {
        OutpostNetwork.rename(menu,label.getText());
        label.setFocused(false);
    }
    @Override protected void mouseClicked(int x,int y,int button) throws IOException {
        int u=x-guiLeft,v=y-guiTop;
        if (label!=null && label.mouseClicked(u,v,button)) return;
        for(Key k:keys) if(k.contains(u,v)) {
            int action=k.id;
            if(tile instanceof OrderFiller && action<9) {
                boolean cursor=!mc.player.inventory.getItemStack().isEmpty();
                int op=button==2?5:cursor?0:(button==1?2:1)+(isShiftKeyDown()?2:0);
                action+=op*9;
            } else if (button!=0) return;
            if(tile instanceof DockBeacon && action==20) rename();
            else mc.playerController.sendEnchantPacket(menu.windowId,action);
            return;
        }
        super.mouseClicked(x,y,button);
    }
    @Override protected void keyTyped(char typed,int key) throws IOException {
        if(label!=null && label.isFocused()) {
            if(key==Keyboard.KEY_RETURN || key==Keyboard.KEY_NUMPADENTER) { rename();return; }
            if(key!=Keyboard.KEY_ESCAPE) { label.textboxKeyTyped(typed,key);return; }
        }
        super.keyTyped(typed,key);
    }
}

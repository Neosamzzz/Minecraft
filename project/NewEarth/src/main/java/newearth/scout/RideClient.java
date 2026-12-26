package newearth.scout;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.*;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.settings.*;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.Entity;
import net.minecraft.util.*;
import net.minecraft.util.math.*;
import net.minecraft.world.*;
import net.minecraftforge.client.event.*;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;
import org.lwjgl.BufferUtils;
import java.nio.FloatBuffer;
import java.util.*;
@net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid="newearth",value=net.minecraftforge.fml.relauncher.Side.CLIENT)
public final class RideClient {
    @SubscribeEvent public static void tooltip(net.minecraftforge.event.entity.player.ItemTooltipEvent e){
        net.minecraft.item.Item item=e.getItemStack().getItem();
        if(item==Scout.SCHEMATIC)e.getToolTip().add("§7"+net.minecraft.client.resources.I18n.format("newearth.scout_schematic.hint"));
        if(item==Scout.UPGRADE||item==Wreck.CORE)
            e.getToolTip().add("§7"+net.minecraft.client.resources.I18n.format(
                item==Scout.UPGRADE?"newearth.flight_upgrade.hint":"newearth.flight_core.hint"));
    }
    public static void register(){
        net.minecraftforge.fml.client.registry.RenderingRegistry.registerEntityRenderingHandler(Rover.class,Cab::new);
        net.minecraftforge.fml.client.registry.ClientRegistry.bindTileEntitySpecialRenderer(Wreck.Bay.class,new WreckRender());
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(new RideClient());
    }
    @SubscribeEvent public static void models(ModelRegistryEvent event){
        for(net.minecraft.item.Item item:new net.minecraft.item.Item[]{
                PackedScout.ITEM,Wreck.CORE,Scout.UPGRADE,Scout.SCHEMATIC,net.minecraft.item.Item.getItemFromBlock(ScoutPad.BLOCK)})
            net.minecraftforge.client.model.ModelLoader.setCustomModelResourceLocation(item,0,
                new net.minecraft.client.renderer.block.model.ModelResourceLocation(item.getRegistryName(),"inventory"));
    }
    static final Minecraft mc=Minecraft.getMinecraft();
    // Let Minecraft queue short taps and offer remapping through the regular controls menu.
    private final KeyBinding lights=new KeyBinding("开关车灯",Keyboard.KEY_V,"NewEarth · 探索车");
    private final KeyBinding transform=new KeyBinding("切换陆地与飞行形态",Keyboard.KEY_R,"NewEarth · 探索车");
    private final KeyBinding dock=new KeyBinding("自动停靠充电平台或取消",Keyboard.KEY_I,"NewEarth · 探索车");
    private boolean dockDown;
    private final KeyBinding freeLook=new KeyBinding("飞行时按住自由观察",Keyboard.KEY_LMENU,"NewEarth · 探索车");
    private boolean rDown,descending,looking,returning;
    private float lockedYaw,lockedPitch;
    private Rover lastCraft;
    private static boolean pilot(Rover r){return r.expanded()&&r.seat(mc.player)==0;}
    @SubscribeEvent(priority=net.minecraftforge.fml.common.eventhandler.EventPriority.LOWEST)
    public void descent(InputUpdateEvent e){
        if(e.getEntityPlayer()!=mc.player)return;
        Rover r=seated();
        if(r==null||!mc.gameSettings.keyBindSneak.isKeyDown()){descending=false;return;}
        if(!r.folded()&&(!r.expanded()||!r.flight.grounded))descending=true;
        // Keep Shift consumed all the way through touchdown. A fresh press exits when parked.
        if(descending)e.getMovementInput().sneak=false;
    }
    private void sendFlight(Rover r,int keys){
        EntityPlayerSP p=mc.player;
        if(lastCraft!=r){
            lastCraft=r;looking=returning=false;
            lockedYaw=p.rotationYaw;lockedPitch=p.rotationPitch;
        }
        if(freeLook.isKeyDown()){
            if(!looking){
                lockedYaw=r.rotationYaw;lockedPitch=r.flight.pitch;
                looking=true;returning=false;
            }
        }else{
            if(looking){looking=false;returning=true;}
            if(returning){
                float dy=MathHelper.wrapDegrees(lockedYaw-p.rotationYaw),dp=lockedPitch-p.rotationPitch;
                if(Math.abs(dy)<.6f&&Math.abs(dp)<.6f){
                    look(r,MathHelper.wrapDegrees(lockedYaw-r.rotationYaw),lockedPitch);returning=false;
                }else{
                    p.rotationYaw+=dy*.32f;p.rotationPitch+=dp*.32f;
                }
            }else{
                lockedYaw=p.rotationYaw;lockedPitch=p.rotationPitch;
                if(r.flight.grounded&&(keys&Atmosphere.UP)!=0&&Math.abs(p.rotationPitch-8.1)<.15){
                    p.rotationPitch=lockedPitch=0;
                }
            }
        }
        if(mc.gameSettings.keyBindSneak.isKeyDown()&&descending)keys|=Atmosphere.DOWN;
        DriveInput.fly(r,keys,lockedYaw,lockedPitch);
    }
    private void switchForm(Rover r){
        if(r==null||mc.currentScreen!=null)return;
        if(r.seat(mc.player)==0)DriveInput.send(r,DriveInput.CHANGE);
        else PackedScout.say(mc.player,"只有驾驶员能切换形态");
    }
    RideClient(){
        net.minecraftforge.fml.client.registry.ClientRegistry.registerKeyBinding(transform);
        net.minecraftforge.fml.client.registry.ClientRegistry.registerKeyBinding(dock);
        net.minecraftforge.fml.client.registry.ClientRegistry.registerKeyBinding(freeLook);
        net.minecraftforge.fml.client.registry.ClientRegistry.registerKeyBinding(lights);
    }
    // Forge dispatches key input after queuing bindings, before vanilla swaps hands.
    @SubscribeEvent(priority=net.minecraftforge.fml.common.eventhandler.EventPriority.HIGHEST)
    public void cargoKey(net.minecraftforge.fml.common.gameevent.InputEvent.KeyInputEvent e){
        if(Keyboard.getEventKey()==Keyboard.KEY_F&&Keyboard.getEventKeyState()&&!Keyboard.isRepeatEvent()
                &&!GuiScreen.isCtrlKeyDown()&&!GuiScreen.isAltKeyDown()&&!GuiScreen.isShiftKeyDown())openCargo();
    }
    private void openCargo(){
        Rover r=seated();
        if(r==null||mc.currentScreen!=null)return;
        for(KeyBinding k:mc.gameSettings.keyBindings)
            if(k.getKeyCode()==Keyboard.KEY_F)while(k.isPressed()){}
        DriveInput.send(r,DriveInput.CARGO);
    }
    private boolean cargoScreen(){
        if(seated()==null||!(mc.currentScreen instanceof net.minecraft.client.gui.inventory.GuiChest)
           ||!(mc.player.openContainer instanceof net.minecraft.inventory.ContainerChest))return false;
        net.minecraft.inventory.IInventory inv=((net.minecraft.inventory.ContainerChest)mc.player.openContainer).getLowerChestInventory();
        return inv.getSizeInventory()==Cargo.SIZE&&Cargo.TITLE.equals(inv.getDisplayName().getUnformattedText());
    }
    @SubscribeEvent public void closeCargo(GuiScreenEvent.KeyboardInputEvent.Pre e){
        if(cargoScreen()&&Keyboard.getEventKey()==Keyboard.KEY_F&&Keyboard.getEventKeyState()&&!Keyboard.isRepeatEvent()){
            e.setCanceled(true);
            mc.player.closeScreen();
        }
    }
    private final FloatBuffer viewMatrix=BufferUtils.createFloatBuffer(16);
    private Rover mount,orbitCar;
    private int orbitMode;
    private static final double BOOM=7.25;
    private double orbitClock,orbitHeight,orbitDistance;
    private float orbitYaw,orbitBlend;
    static boolean inCab(Rover r){return mc.player!=null&&mc.player.getRidingEntity()==r;}
    static Rover seated(){
        if(mc.player==null || !(mc.player.getRidingEntity() instanceof Rover))return null;
        return (Rover)mc.player.getRidingEntity();
    }
    static void follow(Rover r,float delta) {
        if(!inCab(r)||pilot(r))return;
        EntityPlayerSP p=mc.player;
        p.rotationYaw+=delta;p.prevRotationYaw+=delta;
        p.rotationYawHead+=delta;p.prevRotationYawHead+=delta;
    }
    static final float LEFT_STOP=-112,RIGHT_STOP=115,UP_STOP=-46,DOWN_STOP=68;
    static float constrainLook(Rover r,boolean mouse){
        EntityPlayerSP p=mc.player;
        float raw=p.rotationYaw-r.rotationYaw;
        if(mc.gameSettings.thirdPersonView!=0)return MathHelper.wrapDegrees(raw);
        // At tick boundaries the player may have made many complete orbits
        // in F5. Rebase there. Mouse deltas must retain their direction even
        // when one flick would go past the back of the seat (180 degrees).
        boolean flying=r.expanded()&&!r.flight.grounded;
        float angle=MathHelper.clamp(mouse&&Math.abs(raw)<270?raw:MathHelper.wrapDegrees(raw),LEFT_STOP,RIGHT_STOP);
        float pitch=MathHelper.clamp(p.rotationPitch,flying?-76:UP_STOP,flying?82:DOWN_STOP);
        if(angle!=raw){
            float target=r.rotationYaw+angle;
            p.prevRotationYaw+=target-p.rotationYaw;
            p.rotationYaw=target;
            p.setRotationYawHead(target);
        }
        if(pitch!=p.rotationPitch){
            p.prevRotationPitch+=pitch-p.rotationPitch;
            p.rotationPitch=pitch;
        }
        return angle;
    }
    static void look(Rover r,float yaw,float pitch){
        if(mc.player==null)return;
        mc.player.rotationYaw=mc.player.prevRotationYaw=r.rotationYaw+yaw;
        mc.player.rotationYawHead=mc.player.prevRotationYawHead=mc.player.rotationYaw;
        mc.player.rotationPitch=mc.player.prevRotationPitch=pitch;
    }
    @SubscribeEvent public void tick(TickEvent.ClientTickEvent e) {
        if(e.phase!=TickEvent.Phase.END)return;
        if(mc.player==null||mc.world==null)return;
        Rover r=seated();
        boolean down=transform.isKeyDown(),press=false;
        while(transform.isPressed())press=true;
        if((press||down)&&!rDown&&!GuiScreen.isCtrlKeyDown()&&!GuiScreen.isAltKeyDown()&&!GuiScreen.isShiftKeyDown())
            switchForm(r);
        rDown=down;
        boolean docking=dock.isKeyDown();
        while(dock.isPressed())docking=true;
        if(docking&&!dockDown&&r!=null&&mc.currentScreen==null){
            if(GuiScreen.isCtrlKeyDown())DriveInput.send(r,DriveInput.BEACON);
            else if(pilot(r))DriveInput.send(r,DriveInput.DOCK);
            else PackedScout.say(mc.player,r.expanded()?"只有驾驶员能停靠":"请先切换到飞行形态");
        }
        dockDown=docking;
        while(lights.isPressed())if(r!=null&&mc.currentScreen==null&&r.folded()&&r.seat(mc.player)==0)DriveInput.send(r,DriveInput.LIGHTS);
        if(r==null){
            lastCraft=null;mount=null;orbitCar=null;return;
        }
        if(mount!=r){mount=r;look(r,0,8.1f);}
        if(!pilot(r)){lastCraft=null;looking=returning=false;}
        if(mc.currentScreen!=null){
            if(pilot(r))DriveInput.fly(r,0,r.rotationYaw,0);
            else if(r.seat(mc.player)==0)DriveInput.send(r,0);
            return;
        }
        GameSettings s=mc.gameSettings;
        constrainLook(r,false);
        int keys=(s.keyBindForward.isKeyDown()?1:0)|(s.keyBindBack.isKeyDown()?2:0)|(s.keyBindLeft.isKeyDown()?4:0)|(s.keyBindRight.isKeyDown()?8:0)|(s.keyBindJump.isKeyDown()?16:0)|(s.keyBindSprint.isKeyDown()?32:0);
        if(pilot(r))sendFlight(r,keys);
        else if(r.seat(mc.player)==0&&r.folded())DriveInput.send(r,keys);
    }
    @SubscribeEvent public void hand(RenderHandEvent e){if(seated()!=null && mc.gameSettings.thirdPersonView==0)e.setCanceled(true);}
    @SubscribeEvent public void seatModel(RenderPlayerEvent.Pre e){
        // Cab draws this occupant with the player's own skin and a rigged seat pose.
        if(e.getEntityPlayer().getRidingEntity() instanceof Rover)e.setCanceled(true);
    }
    private static double lerp(double a,double b,float t){return a+(b-a)*t;}
    private double clearLength(Vec3d pivot,float yaw,float pitch,int sign){
        double a=Math.toRadians(yaw),b=Math.toRadians(pitch);
        double boom=BOOM+1.25*orbitBlend;
        double d=sign*boom,reach=d*Math.cos(b);
        Vec3d end=pivot.add(-Math.sin(a)*reach,-d*Math.sin(b),Math.cos(a)*reach);
        double length=boom;
        for(int i=0;i<5;i++){
            double x=i==0?0:((i&1)==1?.14:-.14),y=i==0?0:(i<3?.12:-.12);
            double dx=x*Math.cos(a),dz=x*Math.sin(a);
            Vec3d from=pivot.add(dx,y,dz);
            RayTraceResult hit=mc.world.rayTraceBlocks(from,end.add(dx,y,dz),false,true,false);
            if(hit!=null&&hit.typeOfHit==RayTraceResult.Type.BLOCK)
                length=Math.min(length,Math.max(.15,from.distanceTo(hit.hitVec)-.23));
        }
        return length;
    }
    private void orbit(Rover r,float pt,float yaw,float pitch,int view){
        int sign=view==2?1:-1;
        double clock=r.ticksExisted+(double)pt;
        double x=lerp(r.lastTickPosX,r.posX,pt),y=lerp(r.lastTickPosY,r.posY,pt),z=lerp(r.lastTickPosZ,r.posZ,pt);
        boolean reset=orbitCar!=r||orbitMode!=view||clock<orbitClock||clock-orbitClock>4||Math.abs(y-orbitHeight)>4;
        double dt=reset?0:Math.min(2,clock-orbitClock);
        double oldHeight=orbitHeight,oldBoom=orbitDistance;
        // Filter only vertical impacts. No recentering, added roll or mouse lag.
        orbitHeight=reset?y:orbitHeight+(y-orbitHeight)*(1-Math.exp(-dt/1.25));
        orbitBlend=r.pose(pt)/Pivot.LAST;
        double focus=orbitHeight+2.40+.21*orbitBlend;
        Vec3d pivot=new Vec3d(x,focus,z);
        double clear=clearLength(pivot,yaw,pitch,sign);
        double goal=clear;
        if(!reset&&dt>0){
            float omega=MathHelper.clamp(MathHelper.wrapDegrees(yaw-orbitYaw)/(float)dt,-9f,9f);
            double vx=r.posX-r.lastTickPosX,vz=r.posZ-r.lastTickPosZ;
            // Start pulling in before the camera sweeps through a pillar.
            if(Math.abs(omega)>.1f||vx*vx+vz*vz>.001){
                for(float ahead:new float[]{.75f,1.5f,2.25f}){
                    double next=clearLength(pivot.add(ahead*vx,0,ahead*vz),yaw+ahead*omega,pitch,sign);
                    goal=Math.min(goal,next+.26*ahead);
                }
            }
        }
        if(reset)orbitDistance=clear;
        else orbitDistance=Math.min(clear,orbitDistance+(goal-orbitDistance)*(1-Math.exp(-dt/(goal<orbitDistance?.70:3.6))));
        orbitCar=r;orbitMode=view;orbitClock=clock;orbitYaw=yaw;
        // At CameraSetup the vanilla boom (including its own obstruction
        // correction) is already on the stack. Replace its actual distance.
        viewMatrix.clear();GlStateManager.getFloat(GL11.GL_MODELVIEW_MATRIX,viewMatrix);
        double vanilla=Math.abs(viewMatrix.get(14));
        Entity p=mc.player;
        double px=lerp(p.lastTickPosX,p.posX,pt)-x,py=lerp(p.lastTickPosY,p.posY,pt)+p.getEyeHeight()-focus;
        double pz=lerp(p.lastTickPosZ,p.posZ,pt)-z;
        double a=Math.toRadians(yaw),b=Math.toRadians(pitch);
        double side=-Math.cos(a)*px-Math.sin(a)*pz,depth=Math.sin(a)*px-Math.cos(a)*pz;
        GlStateManager.translate(side,Math.cos(b)*py-Math.sin(b)*depth,
                sign*(orbitDistance-vanilla)+Math.sin(b)*py+Math.cos(b)*depth);
    }
    @SubscribeEvent public void camera(EntityViewRenderEvent.CameraSetup e){
        Rover r=seated();
        if(r==null||e.getEntity()!=mc.player)return;
        // MC snapshots the rider's previous yaw *after* the vehicle ticks.
        // Preserve immediate mouse look, interpolating only the chassis motion.
        float pt=(float)e.getRenderPartialTicks();
        float body=r.renderYaw(pt),look=MathHelper.wrapDegrees(mc.player.rotationYaw-r.rotationYaw);
        float desired=pilot(r)?mc.player.rotationYaw+180f:body+look+180f;
        float correction=MathHelper.wrapDegrees(desired-e.getYaw());
        e.setYaw(e.getYaw()+correction);
        int view=mc.gameSettings.thirdPersonView;
        if(view!=0)orbit(r,pt,desired-180f,e.getPitch(),view);else orbitCar=null;
    }
}

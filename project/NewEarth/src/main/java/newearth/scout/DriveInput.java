package newearth.scout;

import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraftforge.fml.common.network.NetworkRegistry;
import net.minecraftforge.fml.common.network.simpleimpl.*;
import net.minecraftforge.fml.relauncher.Side;

/** Driver input is routed to the sending player's actual mount on the server thread. */
public final class DriveInput implements IMessage {
    static final SimpleNetworkWrapper NET=NetworkRegistry.INSTANCE.newSimpleChannel("newearth_scout");
    static final int CHANGE=64;
    private static final int FLY=65;
    static final int DOCK=66;
    static final int CARGO=67,LIGHTS=68,BEACON=69,EXIT=70;
    private int id,flags,keys;
    private float yaw,pitch;
    public DriveInput(){}
    static void init(){NET.registerMessage(Handler.class,DriveInput.class,0,Side.SERVER);}
    static void send(Rover r,int flags){
        DriveInput d=new DriveInput();d.id=r.getEntityId();d.flags=flags;NET.sendToServer(d);
    }
    static void fly(Rover r,int keys,float yaw,float pitch){
        DriveInput d=new DriveInput();d.id=r.getEntityId();d.flags=FLY;
        d.keys=keys;d.yaw=yaw;d.pitch=pitch;NET.sendToServer(d);
    }
    public void fromBytes(ByteBuf buf){
        id=buf.readInt();flags=buf.readUnsignedByte();
        if(flags==FLY){keys=buf.readUnsignedByte();yaw=buf.readFloat();pitch=buf.readFloat();}
    }
    public void toBytes(ByteBuf buf){
        buf.writeInt(id);buf.writeByte(flags);
        if(flags==FLY){buf.writeByte(keys);buf.writeFloat(yaw);buf.writeFloat(pitch);}
    }
    public static final class Handler implements IMessageHandler<DriveInput,IMessage>{
        public IMessage onMessage(DriveInput d,MessageContext context){
            EntityPlayerMP p=context.getServerHandler().player;
            p.getServerWorld().addScheduledTask(()->{
                if(!p.isEntityAlive()||!(p.getRidingEntity() instanceof Rover))return;
                Rover r=(Rover)p.getRidingEntity();
                if(r.isDead||r.getEntityId()!=d.id||r.world!=p.world||r.seat(p)<0||p.isSpectator())return;
                if(d.flags==BEACON && p.openContainer==p.inventoryContainer) {
                    newearth.outpost.DockBeacon.cycle(p);
                    return;
                }
                if(d.flags==EXIT){
                    if(r.emergencyExit()&&p.openContainer==p.inventoryContainer&&r.transferDelay==0){
                        p.setSneaking(false);
                        p.dismountRidingEntity();
                    }
                    return;
                }
                if(d.flags==CARGO){
                    if(p.openContainer==p.inventoryContainer&&r.trunk.isUsableByPlayer(p))
                        p.openGui(newearth.NewEarth.instance,newearth.ManufacturingGuiHandler.TRUNK_GUI_ID,p.world,r.getEntityId(),0,0);
                    return;
                }
                if(r.seat(p)!=0)return;
                if(d.flags==LIGHTS&&r.folded()&&p.openContainer==p.inventoryContainer){
                    r.getDataManager().set(Rover.LAMPS,!r.lit()&&r.energy()>0);
                    PackedScout.say(p,r.energy()==0?"电量不足":r.lit()?"车灯已开启":"车灯已关闭");
                    return;
                }
                if(d.flags==CHANGE){
                    if(p.openContainer==p.inventoryContainer)r.requestChange(p);
                }else if(d.flags==DOCK&&r.expanded()&&p.openContainer==p.inventoryContainer){
                    r.flight.toggleDock(p);
                }else if(d.flags==FLY&&r.expanded()&&p.openContainer==p.inventoryContainer){
                    r.flight.accept(d.keys,d.yaw,d.pitch);
                }else if(d.flags<CHANGE)r.sample(d.flags);
            });
            return null;
        }
    }
}

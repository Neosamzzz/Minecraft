package newearth.outpost;

import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.common.network.*;
import net.minecraftforge.fml.common.network.simpleimpl.*;
import net.minecraftforge.fml.relauncher.Side;

public final class OutpostNetwork {
    private static final SimpleNetworkWrapper CHANNEL = NetworkRegistry.INSTANCE.newSimpleChannel("ne_facilities");

    public static void register() {
        CHANNEL.registerMessage(Receive.class, Update.class, 0, Side.CLIENT);
        CHANNEL.registerMessage(Edit.class, Rename.class, 1, Side.SERVER);
    }

    static void panel(EntityPlayerMP player, OutpostMenu menu, NBTTagCompound data) {
        Update update = new Update();
        update.window = menu.windowId;
        update.pos = menu.tile.getPos();
        update.data = data;
        CHANNEL.sendTo(update, player);
    }
    static void route(EntityPlayerMP player, BlockPos pos, NBTTagCompound data) {
        Update update = new Update();
        update.window = -1;
        update.pos = pos;
        update.data = data;
        CHANNEL.sendTo(update, player);
    }
    static void rename(OutpostMenu menu, String label) {
        Rename command = new Rename();
        command.window = menu.windowId;
        command.pos = menu.tile.getPos();
        command.label = label;
        CHANNEL.sendToServer(command);
    }

    public static final class Update implements IMessage {
        int window;
        BlockPos pos;
        NBTTagCompound data;
        @Override public void fromBytes(ByteBuf buf) {
            window = buf.readInt();
            pos = BlockPos.fromLong(buf.readLong());
            data = ByteBufUtils.readTag(buf);
        }
        @Override public void toBytes(ByteBuf buf) {
            buf.writeInt(window);
            buf.writeLong(pos.toLong());
            ByteBufUtils.writeTag(buf, data);
        }
    }
    public static final class Receive implements IMessageHandler<Update, IMessage> {
        @Override public IMessage onMessage(Update message, MessageContext context) {
            OutpostClient.receive(message);
            return null;
        }
    }
    public static final class Rename implements IMessage {
        int window;
        BlockPos pos;
        String label;
        @Override public void fromBytes(ByteBuf buf) {
            window = buf.readInt();
            pos = BlockPos.fromLong(buf.readLong());
            label = new net.minecraft.network.PacketBuffer(buf).readString(24);
        }
        @Override public void toBytes(ByteBuf buf) {
            buf.writeInt(window);
            buf.writeLong(pos.toLong());
            new net.minecraft.network.PacketBuffer(buf).writeString(label);
        }
    }
    public static final class Edit implements IMessageHandler<Rename, IMessage> {
        @Override public IMessage onMessage(Rename message, MessageContext context) {
            EntityPlayerMP player = context.getServerHandler().player;
            player.getServerWorld().addScheduledTask(() -> {
                if (!(player.openContainer instanceof OutpostMenu)) return;
                OutpostMenu menu = (OutpostMenu)player.openContainer;
                if (menu.windowId != message.window || !menu.tile.getPos().equals(message.pos)
                        || !menu.canInteractWith(player) || !(menu.tile instanceof DockBeacon)) return;
                ((DockBeacon)menu.tile).rename(player, message.label);
                menu.refresh();
            });
            return null;
        }
    }
}

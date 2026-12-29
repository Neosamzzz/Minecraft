package newearth.preview;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import micdoodle8.mods.galacticraft.api.GalacticraftRegistry;
import micdoodle8.mods.galacticraft.api.client.IGameScreen;
import micdoodle8.mods.galacticraft.api.client.IScreenManager;
import micdoodle8.mods.galacticraft.core.client.render.tile.TileEntityScreenRenderer;
import micdoodle8.mods.galacticraft.core.client.screen.DrawGameScreen;
import micdoodle8.mods.galacticraft.core.dimension.WorldProviderOverworldOrbit;
import micdoodle8.mods.galacticraft.core.tile.TileEntityScreen;
import micdoodle8.mods.galacticraft.core.tile.TileEntityPanelLight;
import micdoodle8.mods.galacticraft.core.tick.TickHandlerClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import net.minecraft.world.World;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import org.lwjgl.opengl.GL11;

/** GC owns the blocks, joining, channel persistence, network packets and frame rendering. */
enum StationDisplays implements IGameScreen {
    DECK("双环总览", "STATION"),
    ORBIT("停靠天体", "ORBIT"),
    LIFT("电梯接驳", "TRANSIT"),
    PORT("发射调度", "CONTROL"),
    WEST("西井遥测", "BAY  01"),
    EAST("东井遥测", "BAY  02"),
    GRID("能源母线", "POWER"),
    AIR("生命维持", "HABITAT"),
    DRIVE("主推进器", "PROPULSION"),
    CARGO("物流路径", "FREIGHT"),
    FLEET("飞行器泊位", "SHUTTLE"),
    DATA("存储阵列", "STORAGE"),
    CPU("制造工序", "FABRICATION"),
    BOTANY("水培花园", "BOTANY"),
    CREW("生活甲板", "QUARTERS"),
    // Appended after the selectable pages. Existing GC channel numbers stay stable.
    AREA("区域名称", "");

    private static final String PRESET = "NewEarthScreen";
    private static final String RECT = "NewEarthDisplayRect";
    private static final Map<BlockPos, Integer> pending = new HashMap<>();
    private static final IdentityHashMap<IScreenManager, Boolean> drawn = new IdentityHashMap<>();
    final String title, subtitle;
    private int channel;
    private float border;

    StationDisplays(String title, String subtitle) {
        this.title = title;
        this.subtitle = subtitle;
    }

    static void register() {
        for (StationDisplays page : values()) page.channel = GalacticraftRegistry.registerScreen(page);
    }

    static void identify(TileEntity tile, String name) {
        if (!(tile instanceof TileEntityScreen)) throw new IllegalArgumentException("Missing GC display " + tile);
        ((TileEntityScreen)tile).imageType = AREA.channel;
        tile.getTileData().setLong("RouteOrigin", tile.getPos().toLong());
        tile.getTileData().setString("NewEarthRoute", name);
        tile.markDirty();
    }

    static boolean named(TileEntity tile) {
        return (tile instanceof TileEntityScreen || tile instanceof TileEntityPanelLight) && !tile.isInvalid()
                && tile.getTileData().hasKey("NewEarthRoute")
                && tile.getTileData().getLong("RouteOrigin") == tile.getPos().toLong();
    }

    static Map<BlockPos, String> routes(int dimension) {
        return dimension == 0 ? LiftTerminal.NAMES : StationPlan.Directory.names;
    }

    // Legacy panels have no screen channel. The first generation of native
    // displays also has four side-facing pylons hidden from the main aisle.
    static EnumFacing overlay(TileEntity tile, int dimension) {
        if (!named(tile)) return null;
        EnumFacing planned = dimension == 0 ? null : StationPlan.Directory.faces.get(tile.getPos());
        if (tile instanceof TileEntityPanelLight)
            return planned != null ? planned : EnumFacing.byIndex(tile.getTileData().getInteger("RouteFace"));
        if (planned == null || !StationPlan.Directory.moved.containsKey(tile.getPos())
                || (tile.getBlockMetadata() & 7) == planned.getIndex()) return null;
        return planned;
    }

    static BlockPos panelSurface(TileEntity tile) {
        BlockPos pos = tile.getPos();
        if (tile.getWorld().provider.getDimension() == 0) return pos;
        BlockPos next = StationPlan.Directory.moved.get(pos);
        if (next == null || !tile.getWorld().isBlockLoaded(next)) return pos;
        // Only draw the legacy side display on the pylon's original casing.
        net.minecraft.block.state.IBlockState state = tile.getWorld().getBlockState(next);
        return "galaxyspace:decoblocks".equals(String.valueOf(state.getBlock().getRegistryName()))
                && state.getBlock().getMetaFromState(state) == 9 ? next : pos;
    }

    static String nameOf(TileEntity tile) {
        if (!named(tile)) return "";
        BlockPos pos = tile.getPos();
        int dim = tile.getWorld().provider.getDimension();
        if (StationPreview.constructing()) {
            LiftLink.State lift = LiftLink.view;
            if (!(tile.getWorld().provider instanceof micdoodle8.mods.galacticraft.core.dimension.WorldProviderOverworldOrbit)) {
                if (lift != null && OrbitalLift.button(tile.getWorld(), pos) && !lift.here(dim))
                    return lift.direction == 0 ? "呼梯" : "运行中";
                return tile.getTileData().getString("NewEarthRoute");
            }
            if (lift != null && pos.equals(LiftSite.DOCK.add(2, 1, 6))) return lift.site.planet.title + "地面站";
        }
        if (LiftLink.view != null && OrbitalLift.button(tile.getWorld(), pos) && !LiftLink.view.here(dim))
            return LiftLink.view.direction == 0 ? "呼梯" : "运行中";
        return routes(dim).getOrDefault(pos, "");
    }

    static void configure(TileEntity tile, String[] args) throws IOException {
        if (!(tile instanceof TileEntityScreen)) throw new IOException("Missing display " + tile);
        TileEntityScreen g = (TileEntityScreen) tile;
        StationDisplays page = valueOf(args[1]);
        g.imageType = page.channel;
        int left = Integer.parseInt(args[2]), down = Integer.parseInt(args[3]);
        int width = Integer.parseInt(args[4]), height = Integer.parseInt(args[5]);
        connect(g, left, down, width, height);
        g.getTileData().setString(PRESET, page.name());
        if (g.isMultiscreen)
            g.getTileData().setIntArray(RECT, new int[]{left, down, width, height, g.getBlockMetadata()});
    }

    private static void connect(TileEntityScreen g, int left, int down, int width, int height) {
        g.connectionsLeft = left;
        g.connectionsDown = down;
        g.connectionsRight = width - left - 1;
        g.connectionsUp = height - down - 1;
        g.connectedLeft = g.connectionsLeft > 0;
        g.connectedRight = g.connectionsRight > 0;
        g.connectedDown = g.connectionsDown > 0;
        g.connectedUp = g.connectionsUp > 0;
        g.isMultiscreen = g.connectedLeft || g.connectedRight || g.connectedDown || g.connectedUp;
    }

    // GC checks neighbours as their chunks arrive. The first half of a wall may temporarily
    // become single tiles. Reunite a complete original rectangle after the last chunk arrives.
    // No block writes, channel changes, chunk tickets or repair of removed/rotated hardware.
    private static boolean queue(TileEntity tile) {
        if (!(tile instanceof TileEntityScreen)) return false;
        int[] r = tile.getTileData().getIntArray(RECT);
        if (r.length != 5 || r[4] < 2 || r[4] > 5 || r[2] > 9 || r[3] > 9
                || r[0] < 0 || r[0] >= r[2] || r[1] < 0 || r[1] >= r[3] || tile.getBlockMetadata() != r[4])
            return false;
        EnumFacing axis = EnumFacing.byIndex(r[4]).rotateY();
        pending.putIfAbsent(tile.getPos().offset(axis, -r[0]).down(r[1]), 1);
        return true;
    }

    static void arrived(TileEntity tile) {
        queue(tile);
    }

    // GC's recursive refresh can revisit a stale neighbouring tile mid-update when a wall
    // straddles two packets. Replace the deferred refresh only for intact factory layouts.
    // Removed, split or rotated panels and player-placed displays keep GC's own connections.
    static void beforeRefresh(World world) {
        Iterator<TileEntityScreen> it = TickHandlerClient.screenConnectionsUpdateList.iterator();
        while (it.hasNext()) {
            TileEntityScreen tile = it.next();
            if (tile.getWorld() != world || !tile.getTileData().hasKey(RECT)) continue;
            BlockPos p = tile.getPos();
            if (tile.isInvalid() || !world.isBlockLoaded(p) || world.getTileEntity(p) != tile) {
                it.remove();
                continue;
            }
            if (!tile.refreshOnUpdate || !queue(tile)) continue;
            int[] r = tile.getTileData().getIntArray(RECT);
            if (tile.connectedLeft == (r[0] > 0) && tile.connectedRight == (r[0] + 1 < r[2])
                    && tile.connectedDown == (r[1] > 0) && tile.connectedUp == (r[1] + 1 < r[3])) {
                tile.refreshOnUpdate = false;
                it.remove();
            }
        }
    }

    static void settle(World world) {
        Iterator<Map.Entry<BlockPos, Integer>> it = pending.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<BlockPos, Integer> next = it.next();
            if (next.getValue() > 0) {
                next.setValue(next.getValue() - 1);
                continue;
            }
            regroup(world, next.getKey());
            it.remove();
        }
    }

    private static void regroup(World world, BlockPos origin) {
        if (!world.isBlockLoaded(origin)) return;
        TileEntity first = world.getTileEntity(origin);
        if (!(first instanceof TileEntityScreen)) return;
        int[] r = first.getTileData().getIntArray(RECT);
        if (r.length != 5 || r[0] != 0 || r[1] != 0 || r[2] < 1 || r[3] < 1
                || r[2] > 9 || r[3] > 9 || r[4] < 2 || r[4] > 5) return;
        int w = r[2], h = r[3];
        EnumFacing axis = EnumFacing.byIndex(r[4]).rotateY();
        List<TileEntityScreen> cells = new ArrayList<>();
        boolean split = false;
        for (int i = 0; i < w; ++i) for (int j = 0; j < h; ++j) {
            BlockPos p = origin.offset(axis, i).up(j);
            if (!world.isBlockLoaded(p)) return;
            TileEntity part = world.getTileEntity(p);
            if (!(part instanceof TileEntityScreen) || part.getBlockMetadata() != r[4]) return;
            int[] q = part.getTileData().getIntArray(RECT);
            if (q.length != 5 || q[0] != i || q[1] != j || q[2] != w || q[3] != h || q[4] != r[4]) return;
            TileEntityScreen screen = (TileEntityScreen) part;
            if (screen.imageType != ((TileEntityScreen) first).imageType) return;
            if (!screen.isMultiscreen || screen.screen == null || screen.screen != ((TileEntityScreen) first).screen
                    || screen.screenOffsetx != i || screen.screenOffsetz != h - j - 1
                    || screen.connectionsLeft + screen.connectionsRight + 1 != w
                    || screen.connectionsDown + screen.connectionsUp + 1 != h) split = true;
            cells.add(screen);
        }
        if (!split) return;
        DrawGameScreen driver = new DrawGameScreen(w, h, first);
        for (int i = 0; i < cells.size(); ++i) {
            TileEntityScreen tile = cells.get(i);
            connect(tile, i / h, i % h, w, h);
            tile.screenOffsetx = tile.connectionsLeft;
            tile.screenOffsetz = tile.connectionsUp;
            tile.screen = driver;
            tile.refreshOnUpdate = false;
        }
        world.markBlockRangeForRenderUpdate(origin, origin.offset(axis, w - 1).up(h - 1));
    }

    private static TileEntitySpecialRenderer<TileEntityScreen> original;
    private static final TileEntityScreenRenderer ONCE = new TileEntityScreenRenderer() {
        @Override public void render(TileEntityScreen tile, double x, double y, double z, float t, int damage, float alpha) {
            if (damage < 0 && tile.imageType >= DECK.channel && tile.imageType <= AREA.channel) {
                if (drawn.containsKey(tile.screen) || StationSky.shadowPass()) return;
                // A rear view shows the GC casing. Never cull a whole joined
                // screen just because one of its cells is behind a wall.
                EnumFacing face = EnumFacing.byIndex(tile.getBlockMetadata() & 7);
                if (face.getAxis().isHorizontal() && Minecraft.getMinecraft().gameSettings.thirdPersonView == 0
                        && (x + .5) * face.getXOffset() + (z + .5) * face.getZOffset() > 1) return;
                if (!tile.isMultiscreen && StationStrips.hidden(tile, t)) return;
            }
            super.render(tile, x, y, z, t, damage, alpha);
        }
    };

    static void install(boolean orbit) {
        if (!orbit) pending.clear();
        if (orbit == (original != null)) return;
        TileEntitySpecialRenderer<TileEntityScreen> current =
                TileEntityRendererDispatcher.instance.getRenderer(TileEntityScreen.class);
        if (orbit) {
            if (current == null || current.getClass() != TileEntityScreenRenderer.class) return;
            original = current;
            ClientRegistry.bindTileEntitySpecialRenderer(TileEntityScreen.class, ONCE);
        } else {
            if (current == ONCE) ClientRegistry.bindTileEntitySpecialRenderer(TileEntityScreen.class, original);
            original = null;
        }
    }

    @Override public void setFrameSize(float size) { border = size; }

    static void beginFrame() { drawn.clear(); }

    @Override public void render(int type, float ticks, float w, float h, IScreenManager manager) {
        // GC can ask each visible corner to draw the same full panel. Keep the first,
        // even if the driver tile is outside the frustum. The block frame is still rendered.
        if (StationSky.shadowPass() || drawn.put(manager, Boolean.TRUE) != null) return;
        if (this == AREA) {
            if (!(manager instanceof DrawGameScreen)) return;
            DisplayArt.bindName(nameOf(((DrawGameScreen) manager).driver));
        } else DisplayArt.bind(this, w, h);
        draw(w, h, border);
    }

    static void draw(float w, float h, float border) {
        GlStateManager.color(1, 1, 1, 1);
        BufferBuilder b = Tessellator.getInstance().getBuffer();
        b.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX);
        b.pos(border, h - border, 0).tex(0, 1).endVertex();
        b.pos(w - border, h - border, 0).tex(1, 1).endVertex();
        b.pos(w - border, border, 0).tex(1, 0).endVertex();
        b.pos(border, border, 0).tex(0, 0).endVertex();
        Tessellator.getInstance().draw();
    }

    static boolean open(PlayerInteractEvent.RightClickBlock event, TileEntity tile) {
        if (!(tile instanceof TileEntityScreen) || !tile.getTileData().hasKey(PRESET)) return false;
        event.setCancellationResult(EnumActionResult.SUCCESS);
        event.setCanceled(true);
        if (event.getWorld().isRemote)
            Minecraft.getMinecraft().displayGuiScreen(new Pages((TileEntityScreen) tile));
        return true;
    }

    // Only the local, integrated preview can use this menu. Re-read the entire group on the
    // server thread before changing anything: the player may have removed or rotated a tile.
    private static void select(IntegratedServer server, UUID id, BlockPos pos, int page) {
        if (!StationPreview.running() || !StationPreview.SAVE.equals(server.getFolderName())) return;
        EntityPlayerMP p = server.getPlayerList().getPlayerByUUID(id);
        if (p == null || !(p.world.provider instanceof WorldProviderOverworldOrbit)
                || pos.distanceSqToCenter(p.posX, p.posY, p.posZ) > 64) return;
        WorldServer world = p.getServerWorld();
        TileEntity tile = world.getTileEntity(pos);
        if (!(tile instanceof TileEntityScreen) || !tile.getTileData().hasKey(PRESET)) return;
        TileEntityScreen g = (TileEntityScreen) tile;
        EnumFacing axis = g.byIndex().rotateY();
        List<TileEntityScreen> group = new ArrayList<>();
        for (int x = -g.connectionsLeft; x <= g.connectionsRight; ++x) {
            for (int y = -g.connectionsDown; y <= g.connectionsUp; ++y) {
                BlockPos q = pos.offset(axis, x).up(y);
                if (!world.isBlockLoaded(q)) return;
                TileEntity member = world.getTileEntity(q);
                if (!(member instanceof TileEntityScreen)) return;
                TileEntityScreen side = (TileEntityScreen) member;
                if (!side.getTileData().getString(PRESET).equals(g.getTileData().getString(PRESET))
                        || side.byIndex() != g.byIndex() || side.connectionsLeft != g.connectionsLeft + x
                        || side.connectionsRight != g.connectionsRight - x || side.connectionsDown != g.connectionsDown + y
                        || side.connectionsUp != g.connectionsUp - y) return;
                group.add(side);
            }
        }
        for (TileEntityScreen member : group) {
            member.imageType = page;
            member.markDirty();
            member.updateAllInDimension();
        }
    }

    /** A local selector. Held tools and sneaking keep GC's own placement and wrench behaviour. */
    static final class Pages extends GuiScreen {
        private static final int WIDTH = 288, HEIGHT = 212;
        private final BlockPos target;
        private final int current, original;
        private final List<Integer> channels = new ArrayList<>();
        private final List<String> labels = new ArrayList<>();

        Pages(TileEntityScreen tile) {
            target = tile.getPos();
            current = tile.imageType;
            original = valueOf(tile.getTileData().getString(PRESET)).channel;
            for (StationDisplays page : values()) if (page != AREA) add(page.channel, page.title);
            add(1, "地球影像");
            add(2, "星图");
            add(5, "遥测");
            add(0, "息屏");
            add(original, "默认画面");
        }

        private void add(int id, String text) {
            channels.add(id);
            labels.add(text);
        }

        private int hit(int x, int y) {
            int u = x - (width - WIDTH) / 2 - 9, v = y - (height - HEIGHT) / 2 - 32;
            if (u < 0 || u >= 270 || u % 90 >= 86 || v < 0 || v >= 161 || v % 23 >= 20) return -1;
            int i = v / 23 * 3 + u / 90;
            return i < labels.size() ? i : -1;
        }

        @Override public void drawScreen(int x, int y, float partial) {
            drawDefaultBackground();
            int u = (width - WIDTH) / 2, v = (height - HEIGHT) / 2;
            drawRect(u, v, u + WIDTH, v + HEIGHT, 0xfc071625);
            drawRect(u, v, u + WIDTH, v + 2, 0xff72e2db);
            fontRenderer.drawString("显示频道", u + 10, v + 13, 0xf3fafc);
            int hover = hit(x, y);
            for (int i = 0; i < labels.size(); i++) {
                int a = u + 9 + i % 3 * 90, b = v + 32 + i / 3 * 23;
                boolean active = channels.get(i) == current && i != labels.size() - 1;
                drawRect(a, b, a + 86, b + 20, hover == i ? 0xff315674 : active ? 0xff124644 : 0xff102839);
                if (active) drawRect(a, b, a + 2, b + 20, 0xff6cf9cc);
                fontRenderer.drawString(labels.get(i), a + 8, b + 6, active ? 0x7fffd7 : 0xdfecf7);
            }
        }

        @Override protected void mouseClicked(int x, int y, int button) {
            int index = hit(x, y);
            if (button != 0 || index < 0) return;
            IntegratedServer server = mc.getIntegratedServer();
            if (server == null || mc.player == null) return;
            UUID id = mc.player.getUniqueID();
            int ch = channels.get(index);
            server.addScheduledTask(() -> select(server, id, target, ch));
            mc.displayGuiScreen(null);
        }
        @Override public boolean doesGuiPauseGame() { return false; }
    }
}

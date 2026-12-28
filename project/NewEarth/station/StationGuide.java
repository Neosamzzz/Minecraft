package newearth.preview;

import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextFormatting;
import net.minecraft.util.text.event.ClickEvent;
import net.minecraft.util.text.event.HoverEvent;

/** Fast inspection points for the creative preview, distinct from actual GC transit. */
final class StationGuide {
    private final NBTTagList pages = new NBTTagList();

    private void page(String title, String hint, String... places) {
        ITextComponent page = new TextComponentString(title + "\n\n");
        page.getStyle().setColor(TextFormatting.DARK_GRAY);
        for (String place : places) {
            int split = place.indexOf('|');
            String name = place.substring(0, split), position = place.substring(split + 1);
            ITextComponent link = new TextComponentString("› " + name + "\n");
            link.getStyle().setColor(TextFormatting.DARK_AQUA)
                    .setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/tp @s " + position))
                    .setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                            new TextComponentString("前往 " + name + "\n" + position)));
            page.appendSibling(link);
        }
        page.appendText("\n" + hint);
        pages.appendTag(new NBTTagString(ITextComponent.Serializer.componentToJson(page)));
    }

    private void berths(String title, OrbitSurface first, OrbitSurface last) {
        ITextComponent page = new TextComponentString("停靠预览  /  " + title + "\n\n");
        page.getStyle().setColor(TextFormatting.DARK_GRAY);
        for (OrbitSurface b : StationOrbit.berths()) {
            if (b.compareTo(first) < 0 || b.compareTo(last) > 0) continue;
            ITextComponent choice = new TextComponentString("› " + b.title + "   " + b.feature + "\n");
            choice.getStyle().setColor(TextFormatting.DARK_AQUA)
                    .setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/neorbit " + b.key))
                    .setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                            new TextComponentString("预览" + b.title + "上空")));
            page.appendSibling(choice);
        }
        pages.appendTag(new NBTTagString(ITextComponent.Serializer.componentToJson(page)));
    }

    static ItemStack book() {
        StationGuide guide = new StationGuide();
        guide.page("双环站  /  到达", "点蓝字前往。这里只供创造预览，站内换乘请站上发光传送台。",
                "中央大厅|0.5 145.05 9.5 180 -4",
                "主轴外观|75 191 -129 30 18",
                "下沉观景台|-28.5 143.1 -8.5 116 34",
                "货舱接收间|0.5 126 7.5 180 3",
                "稳定环入口|0.5 65 0.5 134 3",
                "下望电梯接驳|0.5 65.05 3.5 180 76",
                "太空电梯返程|0.5 44.05 11.5 180 0");
        guide.page("北厅  /  共建基地", "货舱中央卸货机通北厅。沿北桥走，整条线加载后自动入库。两侧卸货机只存本地。",
                "北桥中段|0.5 146 -90.5 180 8",
                "内环换乘厅|0.5 146 -209.5 180 0",
                "共建主舱|-10.5 146 -226.5 145 -5",
                "共用仓库|9.5 146 -228.5 205 -5",
                "共建厂房|37.5 146 -228.5 210 -5",
                "共建机库|9.5 146 -285.5 -90 -4");
        guide.page("外环  /  生活区", "从花园到餐厅，北侧小路通向三套住宅和六间单人舱。",
                "水培花园|-37.5 155 -361.5 15 -5",
                "观景餐厅|-70.5 154 -366.5 24 1",
                "观星套房|-80.5 154 -394.5 175 3",
                "领航员小舱|36.5 154 -394.5 166 3",
                "外环空舱|0.5 154 -393.5 180 -3");
        guide.page("指挥  /  生产", "空手右键指挥廊中席的调度屏，可切换停靠预览。星图厅在上一层。",
                "悬挑指挥廊|-5.5 165 -7.5 200 4",
                "星图与通信厅|-4.5 177 4.5 -162 -6",
                "硬盘柜与航标|0.5 195 -7.5 0 -6",
                "行星样本馆|-73.5 146 -149.5 -166 1",
                "制造与维修间|25.5 146 -174.5 -90 -3",
                "收货分拣厅|-36.5 146 -168.5 180 -5");
        guide.page("公共设施  /  舱外", "东侧供电，西侧供氧。站上液压平台，空格上行，潜行下行。",
                "光伏储能机房|187.5 146 -20.5 158 -3",
                "光伏观测廊|216.5 155 -42.5 -96 10",
                "制氧充装间|-187.5 146 20.5 -29 -4",
                "储氧气密间|-187.5 146 -22.5 162 -2",
                "三人休眠室|0.5 146 -178 160 0",
                "出舱准备室|84.5 146 -241.5 -90 2");
        guide.page("南厅  /  航天港", "机库向西开放，火箭从上方进出。露天作业请保持创造飞行。",
                "港口调度室|0.5 167 321.5 180 -8",
                "一号发射井|-24.5 147 316 78 -23",
                "飞行器装卸库|-99.5 146 319.5 -90 -5",
                "推进剂机房|0.5 116 251 180 -2",
                "主推进器大厅|5.5 88.5 262.3 14 19");
        guide.page("屏幕  /  舱内操作", "空手或持导览书右键选页。卸货机放 18 个铁锭，在合成终端订 16 个铁栏杆，回仓库取货。",
                "选择指挥主屏|0.5 177.05 -8.8 180 -35",
                "仓库面板|-44.5 146 -177.5 180 -22",
                "分拣入库|-43.5 146 -167.5 0 0",
                "合成终端|32.5 146 -176 180 -20",
                "主推进剖面|0.5 87 255.5 180 -7");
        guide.page("站外  /  环体", "窗边空手右键调度屏，或翻页换星球。俯视用 DH 或 31 区块。",
                "高空俯视|0.5 567 0.5 0 90",
                "轨道天际线|80 205 -118 32.9 21.3",
                "双泊位上方|0.5 201 267.5 0 36",
                "返回到达大厅|0.5 145.05 9.5 180 -4",
                "南窗 · 行星环|-42.5 154.05 442.5 0 6",
                "站外远眺行星|-281 198 313 74.4 19.7",
                "北窗 · 母星|43.5 145.05 -442.5 180 -4");
        guide.berths("内太阳系", OrbitSurface.EARTH, OrbitSurface.ASTEROIDS);
        guide.berths("木星与土星", OrbitSurface.JUPITER, OrbitSurface.IAPETUS);
        guide.berths("远日天体", OrbitSurface.URANUS, OrbitSurface.ERIS);
        guide.berths("系外", OrbitSurface.PROXIMA_B, OrbitSurface.TRARS9);
        return guide.item("双环空间站 · 导览");
    }

    private ItemStack item(String title) {
        NBTTagCompound data = new NBTTagCompound();
        data.setBoolean("NewEarthGuide", true);
        data.setString("title", title);
        data.setString("author", "NewEarth");
        data.setBoolean("resolved", true);
        data.setTag("pages", pages);
        ItemStack stack = new ItemStack(Items.WRITTEN_BOOK);
        stack.setTagCompound(data);
        return stack;
    }

    static boolean held(ItemStack stack) {
        return stack.getItem() == Items.WRITTEN_BOOK && stack.hasTagCompound()
                && stack.getTagCompound().getBoolean("NewEarthGuide");
    }
}

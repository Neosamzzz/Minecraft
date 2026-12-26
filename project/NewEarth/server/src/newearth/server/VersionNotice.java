package newearth.server;

import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.common.network.handshake.NetworkDispatcher;

/** NewEarth 版本不对而被拒绝的玩家，看到的是这里的提示，不是 Forge 的英文原文。日志里仍是原文。 */
public final class VersionNotice {
    private static final String MOD = "newearth";

    // 断线界面不能调字号，用色块拼。这个字符在中英文字体里都一样宽。
    private static final char CELL = '\u2b1b';
    static final String[] ART = {
        ".........................",
        ".###########...#.......#.",
        "......#......#####..###..",
        "..#########...#.#..#.....",
        "..#...#...#..#####.#.....",
        "..#########....#...#####.",
        "..#...#...#..#####.#..#..",
        "..#########....#...#..#..",
        "...#..#.......###..#..#..",
        "....##.......#.#.#.#..#..",
        "...#.###.......#..#...#..",
        ".##.....####..##.#....#..",
        ".........................",
    };

    // %1$s 玩家，%2$s 玩家的版本，%3$s 服务器的版本
    static final String[][] LINES = {
        {"%1$s，你怎么还在用 %2$s？？", "服务器都 %3$s 了，就等你一个，懒死你算了！"},
        {"%1$s，%2$s 是能吃还是能喝？", "留着它过年吗，赶紧给我更新到 %3$s！"},
        {"又是你，%1$s！", "让你点个更新，跟要你命一样？"},
        {"%1$s，你这 %2$s 是从地里刨出来的吧！", "考古队都比你更新得勤快！"},
        {"这么大两个字，%1$s 你还装没看见？", "说的就是你，拿着 %2$s 的那个！"},
        {"%1$s，火箭都会造，点个更新不会？", "%2$s 飞不起来的，换 %3$s！"},
        {"%1$s，拿着 %2$s 敲什么门！", "门口的苦力怕都更新到 %3$s 了！"},
        {"别人在 %3$s 开飞船，", "就你 %1$s 还在 %2$s 挖土！"},
    };

    private static int last = -1;

    private VersionNotice() { }

    /** 由 NetworkDispatcher 在发送断线原因前调用。出任何问题都退回原文。 */
    public static String replace(String reason, NetworkDispatcher connection) {
        try {
            if (connection.getModList() == null || !Loader.isModLoaded(MOD)) return reason;
            String mine = connection.getModList().get(MOD);
            String online = Loader.instance().getIndexedModList().get(MOD).getVersion();
            if (mine == null || mine.equals(online)) return reason;
            String player = connection.getNetHandler() instanceof NetHandlerPlayServer
                    ? ((NetHandlerPlayServer) connection.getNetHandler()).player.getName() : "喂";
            return compare(mine, online) > 0 ? newer(player, mine, online) : older(player, mine, online, pick());
        } catch (RuntimeException | LinkageError error) {
            return reason;
        }
    }

    private static synchronized int pick() {
        int next = ThreadLocalRandom.current().nextInt(LINES.length - 1);
        if (last >= 0 && next >= last) next++; // 不连着骂同一句
        return last = next;
    }

    static String older(String player, String mine, String online, int line) {
        StringBuilder text = new StringBuilder();
        for (String row : ART) {
            char color = 0;
            for (char cell : row.toCharArray()) {
                char wanted = cell == '#' ? 'e' : '4';
                if (wanted != color) text.append('\u00a7').append(color = wanted);
                text.append(CELL);
            }
            text.append('\n');
        }
        // 游戏算行宽时，换颜色不会取消加粗，要用 §r，否则后面几行居中会偏。
        return text.append("\n\u00a7c\u00a7l").append(String.format(LINES[line][0], player, shown(mine), online))
                .append("\n\u00a7r\u00a7e").append(String.format(LINES[line][1], player, shown(mine), online))
                .append("\n\n\u00a7f进不去是因为版本不一样：你 ").append(shown(mine)).append("，服务器 ").append(online)
                .append("\n\u00a7a关掉游戏 → 打开 NewEarthUpdater.exe → 点更新")
                .append("\n\u00a77服务器没坏，更新完就能进。没有更新器再找服主要").toString();
    }

    static String newer(String player, String mine, String online) {
        return "\u00a7e\u00a7l" + player + "，你跑太快了！\n\n\u00a7r\u00a7f你装的是 NewEarth " + shown(mine) + "，服务器还在 " + online
                + "。\n\u00a77等服主更新服务器再来。";
    }

    /** 版本号由客户端发来，长得不像版本号就不照抄。 */
    private static String shown(String version) {
        return version.matches("[0-9A-Za-z.+_-]{1,20}") ? version : "不知道什么版本";
    }

    static int compare(String left, String right) {
        String[] a = left.split("\\D+"), b = right.split("\\D+");
        for (int index = 0; index < Math.max(a.length, b.length); index++) {
            int order = Long.compare(part(a, index), part(b, index));
            if (order != 0) return order;
        }
        return 0;
    }

    private static long part(String[] parts, int index) {
        if (index >= parts.length || parts[index].isEmpty()) return 0;
        return parts[index].length() > 9 ? Integer.MAX_VALUE : Long.parseLong(parts[index]);
    }
}

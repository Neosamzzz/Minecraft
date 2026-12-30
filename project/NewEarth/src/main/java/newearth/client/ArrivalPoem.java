package newearth.client;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiWinGame;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.FMLLog;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

/** Rolls the arrival text on the vanilla credits screen, leaving the End's own poem untouched. */
final class ArrivalPoem extends GuiWinGame {
    private static final ResourceLocation TEXT = new ResourceLocation("newearth", "texts/arrival.txt");
    private static final int WIDTH = 274, LINE_HEIGHT = 12, CREDITS_GAP = 8;
    /** The first line takes about 15 seconds to appear. This keeps the music in step with the text. */
    private static final int MUSIC_DELAY = 120;
    private boolean loaded;
    private int ticks;

    ArrivalPoem(Runnable finished) {
        // Without the poem flag, vanilla loads only the credits that follow the text.
        super(false, finished);
    }

    @Override public boolean doesGuiPauseGame() { return false; }

    @Override public void updateScreen() {
        if (ticks++ == MUSIC_DELAY) ArrivalMusic.poem();
        super.updateScreen();
    }

    @Override public void initGui() {
        super.initGui();
        if (loaded) return;
        loaded = true;
        List<String> lines = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                mc.getResourceManager().getResource(TEXT).getInputStream(), StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null;) {
                lines.addAll(fontRenderer.listFormattedStringToWidth(
                        line.replace("PLAYERNAME", mc.getSession().getUsername()), WIDTH));
                lines.add("");
            }
        } catch (IOException error) {
            FMLLog.log.error("Could not load the arrival text", error);
        }
        for (int i = 0; i < CREDITS_GAP; i++) lines.add("");
        List<String> credits = ReflectionHelper.getPrivateValue(GuiWinGame.class, this, "lines", "field_146582_i");
        credits.addAll(0, lines);
        ReflectionHelper.setPrivateValue(GuiWinGame.class, this, credits.size() * LINE_HEIGHT,
                "totalScrollLength", "field_146579_r");
        // The credits-only mode scrolls faster; restore the poem's reading speed.
        ReflectionHelper.setPrivateValue(GuiWinGame.class, this, 0.5F, "scrollSpeed", "field_146578_s");
    }
}

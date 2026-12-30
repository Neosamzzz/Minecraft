package newearth.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.ISound;
import net.minecraft.client.audio.MovingSound;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.SoundEvent;
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.Side;
import newearth.dimension.ArrivalNetwork;

/** One track under the arrival text and one after the first landing. Other music stays out of their way. */
@Mod.EventBusSubscriber(modid = "newearth", value = Side.CLIENT)
public final class ArrivalMusic {
    private static final int FADE = 40, SILENT = 40;
    private static Track track;
    /** Set from the first arrival message until the landing, so a later visit never counts as a first landing. */
    private static boolean arriving, poemPlayed;

    private ArrivalMusic() { }

    /** Called once for each new stage of the arrival. */
    static void stage(int stage) {
        if (stage == ArrivalNetwork.LANDED) {
            if (arriving) play("music.arrival_landing");
            arriving = false;
            return;
        }
        if (stage == ArrivalNetwork.POEM) poemPlayed = false;
        arriving = true;
        if (stage == ArrivalNetwork.RELEASE) fade();
    }

    static void poem() {
        poemPlayed = true;
        play("music.arrival_poem");
    }

    /** The player is in another dimension or has disconnected. */
    static void leave() {
        arriving = false;
        fade();
    }

    private static void play(String name) {
        Minecraft mc = Minecraft.getMinecraft();
        mc.getSoundHandler().stop("", SoundCategory.MUSIC);
        track = new Track(name);
        mc.getSoundHandler().playSound(track);
    }

    private static void fade() {
        if (track != null && track.fade < 0) track.fade = FADE;
    }

    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getMinecraft();
        if (event.phase != TickEvent.Phase.END || track == null || mc.isGamePaused()) return;
        // A streamed sound is not reported as playing until its first buffers are queued.
        track.silent = mc.getSoundHandler().isSoundPlaying(track) ? 0 : track.silent + 1;
        if (track.isDonePlaying() || track.silent >= SILENT) {
            mc.getSoundHandler().stopSound(track);
            track = null;
        }
    }

    @SubscribeEvent public static void otherMusic(PlaySoundEvent event) {
        ISound sound = event.getSound();
        if (sound.getCategory() != SoundCategory.MUSIC || sound instanceof Track) return;
        // The credits outlast the track. Vanilla's own credits music takes over for the rest of them.
        boolean credits = poemPlayed && Minecraft.getMinecraft().currentScreen instanceof ArrivalPoem;
        if (track != null || arriving && !credits) event.setResultSound(null);
    }

    private static final class Track extends MovingSound {
        private int fade = -1, silent;

        Track(String name) {
            super(new SoundEvent(new ResourceLocation("newearth", name)), SoundCategory.MUSIC);
            attenuationType = ISound.AttenuationType.NONE;
        }

        @Override public void update() {
            if (fade < 0) return;
            if (fade > 0) fade--;
            volume = fade / (float) FADE;
            if (fade == 0) donePlaying = true;
        }
    }
}

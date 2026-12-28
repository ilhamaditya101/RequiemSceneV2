package dev.ilhamaditya.requiemscene;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.title.Title;

import java.time.Duration;
import java.util.List;

/**
 * Isi layar cutscene, dikirim sebagai title. Judulnya satu glyph yang direntangkan jadi layar
 * penuh oleh core shader di resource pack, subtitle-nya teks keyframe yang dipindahkan shader ke
 * letterbox. Karena digambar di HUD, tidak terpengaruh FOV, GUI scale, maupun resolusi.
 */
final class Overlay {
    private static final Key FONT = Key.key("requiemscene", "cinematic");
    private static final String GLYPH = "\uF801\uE000\uF802";   // mundur, glyph, mundur: lebar total 0
    private static final Title.Times TIMES = Title.Times.times(Duration.ZERO, Duration.ofSeconds(5), Duration.ZERO);
    private static final int KEEPALIVE_TICKS = 5;

    private final double bar;
    private final CaptionRenderer captions;
    private CaptionText text;
    private List<CaptionRenderer.Row> rows = List.of();
    private Component caption = Component.empty();
    private int color = -1, visible, level, age;

    Overlay(double bar, CaptionRenderer captions) {
        this.bar = bar;
        this.captions = captions;
    }

    /** R = mata tertutup, G = fade, B = 128 + tebal bar. Harus cocok dengan rendertype_text.fsh. */
    static int color(double closure, double fade, double bar) {
        return level(closure, 1, 255) << 16 | level(fade, 1, 255) << 8 | (128 + level(bar, 0.4, 127));
    }

    private static int level(double value, double max, int steps) {
        return (int) Math.round(Math.max(0, Math.min(max, value)) / max * steps);
    }

    /** Panggil sekali per tick. @return title yang harus dikirim, atau null kalau layar tidak berubah. */
    Title next(Timeline.Step step) {
        boolean changed = update(step.caption());
        int now = color(step.closure(), step.fade(), bar);
        // Dikirim ulang berkala supaya kembali lagi kalau plugin lain menimpa title.
        if (!changed && now == color && ++age < KEEPALIVE_TICKS) return null;
        color = now;
        age = 0;
        return Title.title(Component.text(GLYPH).font(FONT).color(TextColor.color(color)), caption, TIMES);
    }

    /** @return true kalau teks di layar harus diganti. */
    private boolean update(Timeline.Shown shown) {
        CaptionText newText = shown == null ? null : shown.text();
        int newVisible = shown == null ? 0 : shown.visible();
        int newLevel = shown == null ? 0 : level(shown.alpha(), 1, 15);
        if (newText == text && newVisible == visible && newLevel == level) return false;
        if (newText != text) rows = newText == null ? List.of() : captions.layout(newText);
        text = newText;
        visible = newVisible;
        level = newLevel;
        caption = text == null ? Component.empty() : captions.render(rows, visible, level / 15.0);
        return true;
    }
}

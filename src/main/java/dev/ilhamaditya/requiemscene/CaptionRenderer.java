package dev.ilhamaditya.requiemscene;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;

import java.util.ArrayList;
import java.util.List;

/**
 * Menyusun teks keyframe jadi subtitle yang dipindahkan core shader ke letterbox. Posisi tiap huruf
 * diatur dengan glyph spasi (lebar total 0), sedangkan warna, alpha, dan tinggi baris dikodekan di
 * warna teks. Harus cocok dengan rendertype_text.vsh.
 */
final class CaptionRenderer {
    enum Size { SMALL, MEDIUM, LARGE }
    enum Position { BOTTOM, ABOVE, TOP }

    private static final double PIXEL = 0.0009;          // tinggi layar per piksel font
    private static final double STEP = 0.005;            // satuan jarak baris di warna
    private static final int[] PITCH = {8, 10, 12};      // jarak antar baris (langkah)
    private static final int MAX_WIDTH = 1280, MAX_ROWS = 5;

    /** Huruf yang sudah ditempatkan. order = urutan ketik, -1 = selalu tampil. */
    record Placed(int x, CaptionText.Glyph glyph, int order) {}
    record Row(List<Placed> glyphs, int dist) {}
    private record Letter(CaptionText.Glyph glyph, int order) {}

    private final Size size;
    private final Position position;
    private final double bar;
    private final float scale;
    private final Key font;

    CaptionRenderer(Size size, Position position, double bar) {
        this.size = size;
        this.position = position;
        this.bar = Math.max(0, Math.min(0.4, bar));
        this.scale = CaptionMetrics.HEIGHTS[size.ordinal()] / (float) CaptionMetrics.CELL_HEIGHT;
        this.font = Key.key("requiemscene", "caption_" + size.name().toLowerCase(java.util.Locale.ROOT));
    }

    List<Row> layout(CaptionText text) {
        List<List<Letter>> rows = new ArrayList<>();
        if (!text.name.isEmpty()) rows.addAll(wrap(text.name.stream().map(g -> new Letter(g, -1)).toList()));
        int order = 0;
        for (List<CaptionText.Glyph> line : text.lines) {
            List<Letter> letters = new ArrayList<>();
            for (CaptionText.Glyph g : line) letters.add(new Letter(g, order++));
            rows.addAll(wrap(letters));
        }
        if (rows.size() > MAX_ROWS) rows = rows.subList(0, MAX_ROWS);

        int count = rows.size(), pitch = PITCH[size.ordinal()];
        // Jarak dari tengah baris ke ujung huruf, dalam bagian tinggi layar.
        double reach = 0.55 * CaptionMetrics.EM * scale * PIXEL, first;
        if (position == Position.ABOVE) {
            first = bar + 0.012 + reach;
        } else {
            // Rapatkan sedikit kalau dengan itu semua baris muat di dalam bar.
            if (!fits(count, pitch, reach) && fits(count, pitch - 2, reach)) pitch -= 2;
            if (fits(count, pitch, reach)) {
                first = bar / 2 - (count - 1) * pitch * STEP / 2;
            } else {   // tidak muat: tepi bar jatuh di sela dua baris supaya tidak ada huruf terbelah
                double lowest = reach + 0.004;
                int inside = Math.min(count - 2, (int) Math.floor((bar - lowest) / (pitch * STEP) - 0.5));
                first = inside >= 0 ? bar - (inside + 0.5) * pitch * STEP : lowest;
            }
        }
        int base = (int) Math.round(first / STEP);   // baris yang paling dekat tepi layar

        List<Row> out = new ArrayList<>();
        for (int row = 0; row < count; row++) {
            int dist = base + pitch * (position == Position.TOP ? row : count - 1 - row);
            out.add(new Row(place(rows.get(row)), Math.max(0, Math.min(63, dist))));
        }
        return out;
    }

    private boolean fits(int rows, int pitch, double reach) {
        return (rows - 1) * pitch * STEP / 2 + reach + 0.004 <= bar / 2 + 1e-9;   // plus sedikit jarak ke tepi
    }

    private List<List<Letter>> wrap(List<Letter> line) {
        List<List<Letter>> rows = new ArrayList<>();
        List<Letter> row = new ArrayList<>();
        for (Letter letter : line) {
            row.add(letter);
            if (letter.glyph().symbol() == ' ' || width(row) <= MAX_WIDTH) continue;
            int space = row.size() - 1;
            while (space > 0 && row.get(space).glyph().symbol() != ' ') space--;
            int cut = space > 0 ? space : row.size() - 1;   // satu kata terlalu panjang: potong paksa
            rows.add(new ArrayList<>(row.subList(0, cut)));
            row = new ArrayList<>(row.subList(space > 0 ? cut + 1 : cut, row.size()));
        }
        rows.add(row);
        return rows;
    }

    private float width(List<Letter> row) {
        float width = 0;
        for (Letter letter : row) width += advance(letter.glyph()) * scale;
        return width;
    }

    /** Posisi x tepi kiri glyph, dengan baris berada di tengah. */
    private List<Placed> place(List<Letter> row) {
        List<Placed> out = new ArrayList<>();
        float pen = -width(row) / 2;
        for (Letter letter : row) {
            if (letter.glyph().symbol() != ' ')
                out.add(new Placed(Math.round(pen - CaptionMetrics.PAD * scale), letter.glyph(), letter.order()));
            pen += advance(letter.glyph()) * scale;
        }
        return out;
    }

    private static float advance(CaptionText.Glyph g) {
        if (g.symbol() == ' ') return CaptionMetrics.SPACE;
        int index = CaptionMetrics.CHARS.indexOf(g.symbol());
        return g.bold() ? CaptionMetrics.ADVANCE_BOLD[index] : CaptionMetrics.ADVANCE[index];
    }

    /** Lebar yang dipakai Minecraft sendiri untuk glyph ini (lihat BitmapProvider). */
    int minecraftAdvance(CaptionText.Glyph g) {
        int index = CaptionMetrics.CHARS.indexOf(g.symbol());
        int ink = g.bold() ? CaptionMetrics.INK_BOLD[index] : CaptionMetrics.INK[index];
        return (int) (0.5 + (double) ((float) ink * scale)) + 1;
    }

    /** @param visible jumlah huruf dialog yang sudah diketik. @param alpha 0..1. */
    Component render(List<Row> rows, int visible, double alpha) {
        int level = (int) Math.round(Math.max(0, Math.min(1, alpha)) * 15);
        if (level == 0) return Component.empty();
        Segments out = new Segments();
        for (Row row : rows) {
            int pen = 0;
            for (Placed p : row.glyphs()) {
                if (p.order() >= visible) continue;
                CaptionText.Glyph g = p.glyph();
                int color = encode(g.color(), level, position == Position.TOP, row.dist());
                out.move(p.x() - pen);
                int point = g.bold() ? CaptionMetrics.BOLD_BASE + CaptionMetrics.CHARS.indexOf(g.symbol()) : g.symbol();
                out.glyph((char) point, color, g.italic(), g.obfuscated());
                pen = p.x() + minecraftAdvance(g);
            }
            out.move(-pen);
        }
        return out.build(font);
    }

    static int encode(int rgb, int level, boolean fromTop, int dist) {
        int bits = four(rgb >> 16) << 19 | four(rgb >> 8) << 15 | four(rgb) << 11
                | level << 7 | (fromTop ? 1 : 0) << 6 | dist;
        return 0x800000 | bits;   // bit teratas membedakannya dari salinan bayangan
    }

    private static int four(int channel) { return ((channel & 255) + 8) / 17; }

    /** Menggabungkan glyph berurutan yang gayanya sama jadi satu komponen. */
    private static final class Segments {
        private final List<Component> parts = new ArrayList<>();
        private final StringBuilder text = new StringBuilder();
        private int color = 0xFFFFFF;
        private boolean italic, obfuscated;

        void move(int distance) {
            if (distance == 0) return;
            if (obfuscated) style(color, false, false);   // spasi acak akan jadi huruf sembarang
            int left = Math.abs(distance), base = distance > 0 ? 0xF821 : 0xF831;
            for (int bit = 11; bit >= 0; bit--)
                while (left >= 1 << bit) {
                    text.append((char) (base + bit));
                    left -= 1 << bit;
                }
        }

        void glyph(char c, int color, boolean italic, boolean obfuscated) {
            if (color != this.color || italic != this.italic || obfuscated != this.obfuscated)
                style(color, italic, obfuscated);
            text.append(c);
        }

        private void style(int color, boolean italic, boolean obfuscated) {
            flush();
            this.color = color;
            this.italic = italic;
            this.obfuscated = obfuscated;
        }

        private void flush() {
            if (text.isEmpty()) return;
            TextComponent part = Component.text(text.toString(), TextColor.color(color));
            if (italic) part = part.decorate(TextDecoration.ITALIC);
            if (obfuscated) part = part.decorate(TextDecoration.OBFUSCATED);
            parts.add(part);
            text.setLength(0);
        }

        Component build(Key font) {
            flush();
            return Component.text().font(font).append(parts).build();
        }
    }
}

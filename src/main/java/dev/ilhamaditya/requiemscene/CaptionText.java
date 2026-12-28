package dev.ilhamaditya.requiemscene;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Teks satu keyframe setelah kode warna dan barisnya diurai. Tidak bergantung ke Bukkit.
 *
 * <p>Kode: &amp;0-&amp;f dan &amp;#RRGGBB warna, &amp;l tebal, &amp;o miring, &amp;k acak, &amp;r reset.
 * "Nama|Dialog" menampilkan nama berwarna emas di atas dialog, "\n" ganti baris biasa.
 */
final class CaptionText {
    static final int WHITE = 0xFFFFFF, NAME = 0xEECC77;
    private static final String CODES = "0123456789abcdef";
    private static final int[] COLORS = {0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00,
            0xAAAAAA, 0x555555, 0x5555FF, 0x55FF55, 0x55FFFF, 0xFF5555, 0xFF55FF, 0xFFFF55, 0xFFFFFF};

    record Glyph(char symbol, int color, boolean bold, boolean italic, boolean obfuscated) {}

    /** Baris nama pembicara (selalu tampil utuh), atau daftar kosong. */
    final List<Glyph> name;
    /** Baris dialog; inilah yang diketik di mode t. */
    final List<List<Glyph>> lines;
    /** Ada karakter yang tidak ada di font dan diganti "?". */
    final boolean replaced;

    private CaptionText(List<Glyph> name, List<List<Glyph>> lines, boolean replaced) {
        this.name = name;
        this.lines = lines;
        this.replaced = replaced;
    }

    static CaptionText parse(String raw) {
        String text = Normalizer.normalize(raw == null ? "" : raw, Normalizer.Form.NFC)
                .replace("\r", "").replace("\\n", "\n");
        boolean[] replaced = {false};
        List<Glyph> name = List.of();
        int bar = text.indexOf('|');
        if (bar >= 0) {
            name = line(text.substring(0, bar).replace('\n', ' '), NAME, true, replaced);
            text = text.substring(bar + 1).replace('|', '\n');
        }
        List<List<Glyph>> lines = new ArrayList<>();
        for (String part : text.split("\n", -1)) lines.add(line(part, WHITE, false, replaced));
        while (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) lines.remove(lines.size() - 1);
        while (!lines.isEmpty() && lines.get(0).isEmpty()) lines.remove(0);
        return new CaptionText(name, lines, replaced[0]);
    }

    boolean isEmpty() {
        return name.isEmpty() && lines.isEmpty();
    }

    /** Jumlah huruf dialog, untuk lama mengetik. */
    int length() {
        return lines.stream().mapToInt(List::size).sum();
    }

    private static List<Glyph> line(String text, int baseColor, boolean baseBold, boolean[] replaced) {
        List<Glyph> out = new ArrayList<>();
        int color = baseColor;
        boolean bold = baseBold, italic = false, obfuscated = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ((c == '&' || c == '§') && i + 1 < text.length()) {
                char code = Character.toLowerCase(text.charAt(i + 1));
                int index = CODES.indexOf(code);
                boolean hex = code == '#' && i + 8 <= text.length() && text.substring(i + 2, i + 8).matches("[0-9a-fA-F]{6}");
                if (index >= 0 || hex) {   // warna baru mengembalikan format, seperti di Minecraft
                    color = hex ? Integer.parseInt(text.substring(i + 2, i + 8), 16) : COLORS[index];
                    bold = baseBold;
                    italic = obfuscated = false;
                    i += hex ? 7 : 1;
                    continue;
                }
                if ("klmnor".indexOf(code) >= 0) {
                    if (code == 'l') bold = true;
                    else if (code == 'o') italic = true;
                    else if (code == 'k') obfuscated = true;
                    else if (code == 'r') {
                        color = baseColor;
                        bold = baseBold;
                        italic = obfuscated = false;
                    }
                    i++;   // &m dan &n tidak didukung
                    continue;
                }
            }
            int point = text.codePointAt(i);
            if (point > 0xFFFF) i++;
            int type = Character.getType(point);
            if (point != '\t' && (type == Character.CONTROL || type == Character.FORMAT
                    || type == Character.NON_SPACING_MARK)) continue;
            char symbol = symbol(point);
            if (symbol == '?' && point != '?') replaced[0] = true;
            out.add(new Glyph(symbol, color, bold, italic, obfuscated));
        }
        // Spasi di ujung baris membuat teks tidak di tengah.
        while (!out.isEmpty() && out.get(out.size() - 1).symbol() == ' ') out.remove(out.size() - 1);
        while (!out.isEmpty() && out.get(0).symbol() == ' ') out.remove(0);
        return out;
    }

    private static char symbol(int point) {
        if (point == '\t' || Character.isSpaceChar(point)) return ' ';
        if (point <= 0xFFFF && CaptionMetrics.CHARS.indexOf(point) >= 0) return (char) point;
        String base = Normalizer.normalize(new String(Character.toChars(point)), Normalizer.Form.NFD);
        return CaptionMetrics.CHARS.indexOf(base.charAt(0)) >= 0 ? base.charAt(0) : '?';
    }

    /** Isi "/rc k &lt;angka&gt; ..." setelah nomor keyframe. typing null = mode tidak diubah. */
    record Input(Action action, Boolean typing, String text) {}
    enum Action { SHOW, REMOVE, MODE, TEXT }

    static Input input(List<String> arguments) {
        List<String> words = new ArrayList<>(arguments);
        words.removeIf(String::isEmpty);   // spasi ganda
        if (!words.isEmpty() && words.get(0).equalsIgnoreCase("text")) words.remove(0);
        if (words.isEmpty()) return new Input(Action.SHOW, null, "");
        Boolean first = mode(words.get(0)), last = mode(words.get(words.size() - 1));
        if (words.size() == 1) {
            if (first != null) return new Input(Action.MODE, first, "");
            if (List.of("hapus", "remove", "clear", "-").contains(words.get(0).toLowerCase(Locale.ROOT)))
                return new Input(Action.REMOVE, null, "");
        }
        Boolean typing = null;
        if (words.size() > 1 && first != null) {
            typing = first;
            words = words.subList(1, words.size());
        } else if (words.size() > 1 && last != null) {
            typing = last;
            words = words.subList(0, words.size() - 1);
        }
        String text = String.join(" ", words);
        if (text.length() > 1 && text.startsWith("\"") && text.endsWith("\""))
            text = text.substring(1, text.length() - 1);
        return new Input(Action.TEXT, typing, text);
    }

    /** n = muncul biasa (false), t = diketik (true), selain itu null. */
    static Boolean mode(String word) {
        return word.equalsIgnoreCase("t") ? Boolean.TRUE : word.equalsIgnoreCase("n") ? Boolean.FALSE : null;
    }
}

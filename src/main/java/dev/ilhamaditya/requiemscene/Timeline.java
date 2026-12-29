package dev.ilhamaditya.requiemscene;

import java.util.ArrayList;
import java.util.List;

/** Seluruh cutscene dihitung di awal: satu Step per tick. Tidak bergantung ke Bukkit. */
public final class Timeline {
    public record Point(double x, double y, double z, float yaw, float pitch) {}
    /** Posisi camera point yang harus dilihat kamera. */
    record Target(double x, double y, double z) {}
    /** typing false = mode n (fade in/out), true = mode t (diketik). aim null = arah bebas. */
    record Key(Point point, boolean cut, CaptionText text, boolean typing, Target aim) {
        Key(Point point, boolean cut, CaptionText text, boolean typing) {
            this(point, cut, text, typing, null);
        }
    }
    /** Teks yang sedang tampil: jumlah huruf dialog yang terlihat dan alpha 0..1. */
    record Shown(CaptionText text, int visible, double alpha) {}
    /** closure: 0 = letterbox, 1 = mata tertutup. fade: 0 = bening, 1 = hitam. */
    record Step(Point camera, double closure, double fade, boolean jump, Shown caption) {}
    /** holdTicks 0 = teks tetap tampil sampai teks berikutnya. */
    record CaptionTiming(int holdTicks, int fadeTicks, double charsPerTick) {}
    record Settings(int ticksPerSegment, boolean introBlink, boolean blinkOnCut, int fadeTicks, int fadeHoldTicks,
                    CaptionTiming caption) {}

    /** Keyframe yang teksnya mulai di tick tertentu. */
    private record Cue(int start, Key key) {}

    private final List<Step> steps = new ArrayList<>();
    private final List<Cue> cues = new ArrayList<>();
    private Point camera;
    private double closure;
    private boolean jump;

    /** @param opening tempat kedip pembuka (mis. mata pemain yang memulai), atau null = keyframe pertama. */
    static List<Step> build(List<Key> keys, Settings s, Point opening) {
        if (keys.size() < 2) throw new IllegalStateException("Minimal buat 2 keyframe.");
        List<List<Key>> shots = shots(keys);
        Timeline t = new Timeline();
        Key first = shots.get(0).get(0);
        t.camera = first.point();
        if (s.introBlink()) {
            if (opening != null) t.camera = opening;
            t.intro(opening != null ? first.point() : null, first);
        } else {
            t.cue(first);
        }

        for (int n = 0; n < shots.size(); n++) {
            List<Key> shot = shots.get(n);
            if (n > 0) {
                if (s.blinkOnCut()) {
                    t.ramp(1, 4);
                    t.jumpTo(shot.get(0).point());
                    t.hold(8);
                    t.cue(shot.get(0));
                    t.ramp(0, 2);
                } else {
                    t.jumpTo(shot.get(0).point());
                    t.cue(shot.get(0));
                }
            }
            t.add(0);
            if (shot.size() == 1) t.hold(s.ticksPerSegment());
            else for (int i = 0; i < shot.size() - 1; i++) {
                for (int tick = 1; tick <= s.ticksPerSegment(); tick++) {
                    t.camera = interpolate(shot, i, (double) tick / s.ticksPerSegment());
                    if (tick == s.ticksPerSegment()) t.cue(shot.get(i + 1));
                    t.add(0);
                }
            }
            t.waitForCaption(s.caption(), n == shots.size() - 1);
        }
        t.addCaptions(s.caption());
        t.steps.addAll(fadeOut(t.steps.get(t.steps.size() - 1), s.fadeTicks(), s.fadeHoldTicks()));
        return t.steps;
    }

    static List<Step> fadeOut(Step from, int fadeTicks, int holdTicks) {
        List<Step> out = new ArrayList<>();
        Shown text = from.caption();
        for (int i = 1; i <= fadeTicks; i++) {
            double fade = from.fade() + (1 - from.fade()) * i / fadeTicks;
            Shown caption = text == null || text.alpha() == 0 || i == fadeTicks ? null
                    : new Shown(text.text(), text.visible(), text.alpha() * (fadeTicks - i) / fadeTicks);
            out.add(new Step(from.camera(), from.closure(), fade, false, caption));
        }
        for (int i = 0; i < holdTicks; i++) out.add(new Step(from.camera(), from.closure(), 1, false, null));
        return out;
    }

    /** Keyframe CUT memulai shot baru, jadi kurva tidak pernah tertarik ke titik CUT. */
    static List<List<Key>> shots(List<Key> keys) {
        List<List<Key>> shots = new ArrayList<>();
        for (Key key : keys) {
            if (shots.isEmpty() || key.cut()) shots.add(new ArrayList<>());
            shots.get(shots.size() - 1).add(key);
        }
        return shots;
    }

    /** Cuplikan untuk /rc overlay: kedip pembuka, contoh teks mode n lalu mode t, kemudian fade out. */
    static List<Step> preview(CaptionText normal, CaptionText typed, CaptionTiming timing, int fadeTicks, int holdTicks) {
        if (timing.holdTicks() == 0) timing = new CaptionTiming(40, timing.fadeTicks(), timing.charsPerTick());
        Timeline t = new Timeline();
        t.camera = new Point(0, 0, 0, 0, 0);
        t.intro(null, new Key(t.camera, false, normal, false));
        t.waitForCaption(timing, true);
        t.cue(new Key(t.camera, false, typed, true));
        t.add(0);
        t.waitForCaption(timing, true);
        t.addCaptions(timing);
        t.steps.addAll(fadeOut(t.steps.get(t.steps.size() - 1), fadeTicks, holdTicks));
        return t.steps;
    }

    /** Lama teks muncul: fade in (mode n) atau diketik (mode t). */
    private static int appearTicks(Key key, CaptionTiming timing) {
        if (!key.typing()) return timing.fadeTicks();
        return Math.max(1, (int) Math.ceil(key.text().length() / timing.charsPerTick()));
    }

    private void cue(Key key) {
        if (!key.text().isEmpty()) cues.add(new Cue(steps.size(), key));
    }

    /** Kamera diam dulu di akhir shot sampai teksnya selesai dibaca. */
    private void waitForCaption(CaptionTiming timing, boolean lastShot) {
        if (cues.isEmpty()) return;
        Cue cue = cues.get(cues.size() - 1);
        int until = cue.start() + appearTicks(cue.key(), timing);
        if (timing.holdTicks() > 0) until += timing.holdTicks() + timing.fadeTicks();
        else if (lastShot) until += 40;
        else return;
        hold(until - steps.size());
    }

    /** Teks yang terdesak teks berikutnya dipercepat supaya sempat muncul dan hilang. */
    private void addCaptions(CaptionTiming timing) {
        for (int i = 0; i < cues.size(); i++) {
            Cue cue = cues.get(i);
            boolean last = i == cues.size() - 1;
            int next = last ? steps.size() : cues.get(i + 1).start();
            int window = next - cue.start();
            int in = appearTicks(cue.key(), timing), out = timing.fadeTicks(), end = next;
            if (timing.holdTicks() == 0) {
                out = last ? 0 : Math.min(out, Math.max(1, window / 3));
                in = Math.max(1, Math.min(in, window - out));
            } else if (window >= in + timing.holdTicks() + out) {
                end = cue.start() + in + timing.holdTicks() + out;
            } else {
                out = Math.min(out, window / 3);
                in = Math.max(1, Math.min(in, window - out - Math.min(10, window / 3)));
            }
            int total = cue.key().text().length();
            for (int tick = 0; tick < end - cue.start(); tick++) {
                double alpha = cue.key().typing() ? 1 : Math.min(1, (tick + 1.0) / in);
                int left = end - cue.start() - tick;
                if (left <= out) alpha = Math.min(alpha, (left - 1.0) / out);   // tick terakhir sudah bersih
                int visible = cue.key().typing() ? (int) Math.min(total, Math.ceil(total * (tick + 1.0) / in)) : total;
                Step step = steps.get(cue.start() + tick);
                steps.set(cue.start() + tick, new Step(step.camera(), step.closure(), step.fade(), step.jump(),
                        new Shown(cue.key().text(), visible, alpha)));
            }
        }
    }

    /** Pola kedip mengikuti video referensi: setengah, setengah, lalu tutup penuh. */
    private void intro(Point then, Key first) {
        closure = 1;
        hold(10);       // layar gelap selagi chunk dimuat
        ramp(0, 2);
        hold(12);
        ramp(.87, 1); ramp(0, 2);
        hold(11);
        ramp(.55, 1); hold(2); ramp(0, 1);
        hold(8);
        ramp(1, 4);
        if (then != null) {
            jumpTo(then);   // pindah ke keyframe pertama selagi mata tertutup
            hold(16);       // beri waktu chunk tujuan dimuat
        } else {
            hold(8);
        }
        cue(first);         // teks keyframe pertama muncul saat mata membuka
        ramp(0, 2);
    }

    private void add(double fade) {
        steps.add(new Step(camera, closure, fade, jump, null));
        jump = false;
    }
    private void jumpTo(Point p) { camera = p; jump = true; }
    private void hold(int ticks) { for (int i = 0; i < ticks; i++) add(0); }
    private void ramp(double target, int ticks) {
        double from = closure;
        for (int i = 1; i <= ticks; i++) {
            closure = from + (target - from) * i / ticks;
            add(0);
        }
    }

    private static Point interpolate(List<Key> shot, int i, double t) {
        Point a = shot.get(i).point(), b = shot.get(i + 1).point();
        Point before = i > 0 ? shot.get(i - 1).point() : a;
        Point after = i + 2 < shot.size() ? shot.get(i + 2).point() : b;
        double eased = t * t * (3 - 2 * t);
        float yaw = (float) (a.yaw() + (((b.yaw() - a.yaw()) % 360 + 540) % 360 - 180) * eased);
        float pitch = (float) (a.pitch() + (b.pitch() - a.pitch()) * eased);
        Point at = new Point(catmull(before.x(), a.x(), b.x(), after.x(), t),
                catmull(before.y(), a.y(), b.y(), after.y(), t),
                catmull(before.z(), a.z(), b.z(), after.z(), t), yaw, pitch);
        // Dua keyframe dengan point yang sama: kamera terus mengunci point itu selama bergerak.
        Target aim = shot.get(i).aim();
        return aim != null && aim.equals(shot.get(i + 1).aim()) ? lookAt(at, aim) : at;
    }

    /** Posisi yang sama dengan arah menghadap target. */
    static Point lookAt(Point from, Target to) {
        double dx = to.x() - from.x(), dy = to.y() - from.y(), dz = to.z() - from.z();
        double flat = Math.sqrt(dx * dx + dz * dz);
        if (flat < 1.0e-4 && Math.abs(dy) < 1.0e-4) return from;
        // Tepat di atas/bawah target, yaw tidak terdefinisi: pakai yaw yang ada.
        float yaw = flat < 1.0e-4 ? from.yaw() : (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, flat));
        return new Point(from.x(), from.y(), from.z(), yaw, pitch);
    }
    private static double catmull(double p0, double p1, double p2, double p3, double t) {
        double t2 = t * t, t3 = t2 * t;
        return .5 * ((2 * p1) + (-p0 + p2) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t2 + (-p0 + 3 * p1 - 3 * p2 + p3) * t3);
    }
}

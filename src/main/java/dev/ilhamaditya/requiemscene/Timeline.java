package dev.ilhamaditya.requiemscene;

import java.util.ArrayList;
import java.util.List;

/** Seluruh cutscene dihitung di awal: satu Step per tick. Tidak bergantung ke Bukkit. */
public final class Timeline {
    public record Point(double x, double y, double z, float yaw, float pitch) {}
    public record Key(Point point, boolean cut, String text) {}
    /** closure: 0 = letterbox, 1 = mata tertutup. fade: 0 = bening, 1 = hitam. */
    public record Step(Point camera, double closure, double fade, String caption, boolean jump) {}
    public record Settings(int ticksPerSegment, boolean introBlink, boolean blinkOnCut, int fadeTicks, int fadeHoldTicks) {}

    private final List<Step> steps = new ArrayList<>();
    private Point camera;
    private double closure;
    private boolean jump;

    public static List<Step> build(List<Key> keys, Settings s) {
        if (keys.size() < 2) throw new IllegalStateException("Minimal buat 2 keyframe.");
        List<List<Key>> shots = shots(keys);
        Timeline t = new Timeline();
        t.camera = shots.get(0).get(0).point();
        if (s.introBlink()) t.intro();

        for (int n = 0; n < shots.size(); n++) {
            List<Key> shot = shots.get(n);
            if (n > 0) {
                if (s.blinkOnCut()) {
                    t.ramp(1, 4);
                    t.jumpTo(shot.get(0).point());
                    t.hold(8);
                    t.ramp(0, 2);
                } else {
                    t.jumpTo(shot.get(0).point());
                }
            }
            t.add(0, shot.get(0).text());
            if (shot.size() == 1) t.hold(s.ticksPerSegment());
            else for (int i = 0; i < shot.size() - 1; i++) {
                for (int tick = 1; tick <= s.ticksPerSegment(); tick++) {
                    t.camera = interpolate(shot, i, (double) tick / s.ticksPerSegment());
                    t.add(0, tick == s.ticksPerSegment() ? shot.get(i + 1).text() : null);
                }
            }
        }
        t.steps.addAll(fadeOut(t.steps.get(t.steps.size() - 1), s.fadeTicks(), s.fadeHoldTicks()));
        return t.steps;
    }

    public static List<Step> fadeOut(Step from, int fadeTicks, int holdTicks) {
        List<Step> out = new ArrayList<>();
        for (int i = 1; i <= fadeTicks; i++) {
            double fade = from.fade() + (1 - from.fade()) * i / fadeTicks;
            out.add(new Step(from.camera(), from.closure(), fade, null, false));
        }
        for (int i = 0; i < holdTicks; i++) out.add(new Step(from.camera(), from.closure(), 1, null, false));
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

    /** Pola kedip mengikuti video referensi: setengah, setengah, lalu tutup penuh. */
    private void intro() {
        closure = 1;
        hold(10);       // layar gelap selagi chunk dimuat
        ramp(0, 2);
        hold(12);
        ramp(.87, 1); ramp(0, 2);
        hold(11);
        ramp(.55, 1); hold(2); ramp(0, 1);
        hold(8);
        ramp(1, 4);
        hold(8);
        ramp(0, 2);
    }

    private void add(double fade, String caption) {
        steps.add(new Step(camera, closure, fade, caption == null || caption.isBlank() ? null : caption, jump));
        jump = false;
    }
    private void jumpTo(Point p) { camera = p; jump = true; }
    private void hold(int ticks) { for (int i = 0; i < ticks; i++) add(0, null); }
    private void ramp(double target, int ticks) {
        double from = closure;
        for (int i = 1; i <= ticks; i++) {
            closure = from + (target - from) * i / ticks;
            add(0, null);
        }
    }

    private static Point interpolate(List<Key> shot, int i, double t) {
        Point a = shot.get(i).point(), b = shot.get(i + 1).point();
        Point before = i > 0 ? shot.get(i - 1).point() : a;
        Point after = i + 2 < shot.size() ? shot.get(i + 2).point() : b;
        double eased = t * t * (3 - 2 * t);
        float yaw = (float) (a.yaw() + (((b.yaw() - a.yaw()) % 360 + 540) % 360 - 180) * eased);
        float pitch = (float) (a.pitch() + (b.pitch() - a.pitch()) * eased);
        return new Point(catmull(before.x(), a.x(), b.x(), after.x(), t),
                catmull(before.y(), a.y(), b.y(), after.y(), t),
                catmull(before.z(), a.z(), b.z(), after.z(), t), yaw, pitch);
    }
    private static double catmull(double p0, double p1, double p2, double p3, double t) {
        double t2 = t * t, t3 = t2 * t;
        return .5 * ((2 * p1) + (-p0 + p2) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t2 + (-p0 + 3 * p1 - 3 * p2 + p3) * t3);
    }
}
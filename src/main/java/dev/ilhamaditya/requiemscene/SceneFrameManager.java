package dev.ilhamaditya.requiemscene;

import org.bukkit.*;
import java.util.*;

/** Data kamera: keyframe (scene.frames) dan camera point (scene.points) di config.yml. */
public final class SceneFrameManager {
    /** typing: false = teks mode n (fade), true = mode t (diketik). aim: id camera point, 0 = tidak ada. */
    public record Frame(String world, double x, double y, double z, float yaw, float pitch, boolean cut, String text,
                        boolean typing, int aim) {
        public Location location() {
            World w = Bukkit.getWorld(world);
            return w == null ? null : new Location(w, x, y, z, yaw, pitch);
        }
    }

    /** Titik yang dilihat kamera. */
    public record AimPoint(int id, String world, double x, double y, double z) {
        public Location location() {
            World w = Bukkit.getWorld(world);
            return w == null ? null : new Location(w, x, y, z);
        }
    }

    private final RequiemScene plugin;
    private final List<Frame> frames = new ArrayList<>();
    private final List<AimPoint> points = new ArrayList<>();

    public SceneFrameManager(RequiemScene plugin) {
        this.plugin = plugin;
        load();
    }

    public List<Frame> frames() { return Collections.unmodifiableList(frames); }
    public List<AimPoint> points() { return Collections.unmodifiableList(points); }
    public int size() { return frames.size(); }

    public AimPoint point(int id) {
        for (AimPoint p : points) if (p.id() == id) return p;
        return null;
    }

    public void load() {
        frames.clear();
        points.clear();
        for (Map<?, ?> map : plugin.getConfig().getMapList("scene.points")) {
            Object w = map.get("world");
            int id = (int) number(map.get("id"));
            if (w == null || id < 1) continue;
            points.add(new AimPoint(id, String.valueOf(w), number(map.get("x")), number(map.get("y")),
                    number(map.get("z"))));
        }
        for (Map<?, ?> map : plugin.getConfig().getMapList("scene.frames")) {
            Object w = map.get("world");
            if (w == null) continue;
            Object c = map.get("cut");
            frames.add(aimed(new Frame(String.valueOf(w), number(map.get("x")), number(map.get("y")),
                    number(map.get("z")), (float) number(map.get("yaw")), (float) number(map.get("pitch")),
                    c != null && Boolean.parseBoolean(String.valueOf(c)),
                    map.get("text") == null ? "" : String.valueOf(map.get("text")),
                    Boolean.TRUE.equals(CaptionText.mode(String.valueOf(map.get("mode")))),
                    (int) number(map.get("aim")))));
        }
    }

    private double number(Object value) { return value instanceof Number n ? n.doubleValue() : 0.0; }

    /** Hitung ulang arah keyframe yang terhubung ke point; lepas kalau point-nya sudah tidak ada. */
    private Frame aimed(Frame f) {
        if (f.aim() == 0) return f;
        AimPoint p = point(f.aim());
        if (p == null || !p.world().equals(f.world())) return with(f, f.yaw(), f.pitch(), 0);
        Timeline.Point look = Timeline.lookAt(new Timeline.Point(f.x(), f.y(), f.z(), f.yaw(), f.pitch()),
                new Timeline.Target(p.x(), p.y(), p.z()));
        return with(f, look.yaw(), look.pitch(), f.aim());
    }

    private static Frame with(Frame f, float yaw, float pitch, int aim) {
        return new Frame(f.world(), f.x(), f.y(), f.z(), yaw, pitch, f.cut(), f.text(), f.typing(), aim);
    }

    private void save() {
        List<Map<String, Object>> serialized = new ArrayList<>();
        for (Frame f : frames) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("world", f.world()); m.put("x", f.x()); m.put("y", f.y()); m.put("z", f.z());
            m.put("yaw", f.yaw()); m.put("pitch", f.pitch()); m.put("cut", f.cut()); m.put("text", f.text());
            m.put("mode", f.typing() ? "t" : "n");
            if (f.aim() != 0) m.put("aim", f.aim());
            serialized.add(m);
        }
        List<Map<String, Object>> aims = new ArrayList<>();
        for (AimPoint p : points) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", p.id()); m.put("world", p.world()); m.put("x", p.x()); m.put("y", p.y()); m.put("z", p.z());
            aims.add(m);
        }
        plugin.getConfig().set("scene.frames", serialized);
        plugin.getConfig().set("scene.points", aims);
        plugin.saveConfig();
        plugin.editor().sync();
    }

    public int add(Location l, boolean cut) {
        if (l.getWorld() == null) throw new IllegalArgumentException("World tidak valid.");
        if (!frames.isEmpty() && !frames.get(0).world().equals(l.getWorld().getName()))
            throw new IllegalArgumentException("Semua keyframe harus berada di world yang sama.");
        frames.add(new Frame(l.getWorld().getName(), l.getX(), l.getY(), l.getZ(), l.getYaw(), l.getPitch(), cut,
                "", false, 0));
        save();
        return frames.size();
    }

    public boolean remove(int n) {
        if (n < 1 || n > frames.size()) return false;
        frames.remove(n - 1); save(); return true;
    }

    public boolean reset() {
        if (frames.isEmpty()) return false;
        frames.clear(); save(); return true;
    }

    public boolean setText(int n, String text, boolean typing) {
        if (n < 1 || n > frames.size()) return false;
        Frame f = frames.get(n - 1);
        frames.set(n - 1, new Frame(f.world(), f.x(), f.y(), f.z(), f.yaw(), f.pitch(), f.cut(), text, typing, f.aim()));
        save(); return true;
    }

    /** @return id point baru. */
    public int addPoint(Location l) {
        if (l.getWorld() == null) throw new IllegalArgumentException("World tidak valid.");
        int id = 1;
        for (AimPoint p : points) id = Math.max(id, p.id() + 1);
        points.add(new AimPoint(id, l.getWorld().getName(), l.getX(), l.getY(), l.getZ()));
        save();
        return id;
    }

    /** Pindahkan point; keyframe yang terhubung ikut mengarah ke posisi baru. */
    public boolean movePoint(int id, Location l) {
        AimPoint old = point(id);
        if (old == null || l.getWorld() == null) return false;
        points.set(points.indexOf(old), new AimPoint(id, l.getWorld().getName(), l.getX(), l.getY(), l.getZ()));
        frames.replaceAll(this::aimed);
        save();
        return true;
    }

    public boolean removePoint(int id) {
        if (!points.removeIf(p -> p.id() == id)) return false;
        frames.replaceAll(this::aimed);
        save();
        return true;
    }

    public void removeAllPoints() {
        points.clear();
        frames.replaceAll(this::aimed);
        save();
    }

    /** Arahkan keyframe n ke camera point. */
    public void link(int n, int pointId) {
        if (n < 1 || n > frames.size()) throw new IllegalArgumentException("Keyframe #" + n + " tidak ditemukan.");
        AimPoint p = point(pointId);
        if (p == null) throw new IllegalArgumentException("Camera Point #" + pointId + " tidak ditemukan.");
        Frame f = frames.get(n - 1);
        if (!p.world().equals(f.world()))
            throw new IllegalArgumentException("Point dan keyframe harus berada di world yang sama.");
        frames.set(n - 1, aimed(with(f, f.yaw(), f.pitch(), pointId)));
        save();
    }

    /** Lepas dari point; arah kamera terakhir tetap dipakai. */
    public boolean unlink(int n) {
        if (n < 1 || n > frames.size() || frames.get(n - 1).aim() == 0) return false;
        Frame f = frames.get(n - 1);
        frames.set(n - 1, with(f, f.yaw(), f.pitch(), 0));
        save();
        return true;
    }
}

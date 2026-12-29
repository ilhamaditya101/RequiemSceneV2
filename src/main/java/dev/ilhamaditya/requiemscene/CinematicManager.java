package dev.ilhamaditya.requiemscene;

import com.destroystokyo.paper.event.player.PlayerStopSpectatingEntityEvent;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;

public final class CinematicManager implements Listener {
    private static final int SMOOTHING = 2;
    private static final String PREVIEW_NORMAL = "RequiemScene|Contoh teks mode n, muncul dengan fade.";
    private static final String PREVIEW_TYPED = "RequiemScene|Contoh teks mode t... diketik satu per satu.";
    private final RequiemScene plugin;
    private final NamespacedKey returnKey;
    private final Map<UUID, PlayerState> viewers = new HashMap<>();
    private final Map<UUID, BukkitTask> previews = new HashMap<>();
    private BukkitTask task;
    private ItemDisplay camera;
    private Overlay overlay;
    private LightningShow lightning;
    private World world;
    private List<Timeline.Step> timeline = List.of();
    private int index, age, sinceJump;
    private boolean stopping, attaching;

    private record PlayerState(Location location, GameMode gameMode, boolean allowFlight, boolean flying,
                               float walkSpeed, float flySpeed) {}

    public CinematicManager(RequiemScene plugin) {
        this.plugin = plugin;
        this.returnKey = new NamespacedKey(plugin, "return_state");
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    public boolean running() { return task != null; }

    /**
     * @param initiator pemain yang menjalankan command (boleh null); kedip pembuka terjadi di tempatnya.
     * @return false kalau cutscene sedang berjalan.
     */
    public boolean start(Player initiator) {
        if (running()) return false;

        // Semua validasi dulu, baru ubah state.
        List<SceneFrameManager.Frame> frames = plugin.frames().frames();
        if (frames.size() < 2) throw new IllegalStateException("Minimal buat 2 keyframe.");
        List<Timeline.Key> keys = new ArrayList<>();
        for (var f : frames) {
            Location l = f.location();
            if (l == null) throw new IllegalStateException("World keyframe tidak ditemukan: " + f.world());
            if (!f.world().equals(frames.get(0).world()))
                throw new IllegalStateException("Semua keyframe harus berada di world yang sama.");
            var aim = plugin.frames().point(f.aim());
            keys.add(new Timeline.Key(new Timeline.Point(f.x(), f.y(), f.z(), f.yaw(), f.pitch()), f.cut(),
                    CaptionText.parse(f.text()), f.typing(),
                    aim == null ? null : new Timeline.Target(aim.x(), aim.y(), aim.z())));
        }
        var config = plugin.getConfig();
        int ticksPerSegment = Math.max(1, (int) Math.round(Math.max(.05,
                config.getDouble("cutscene.seconds-per-frame", 3.0)) * 20));
        World target = Bukkit.getWorld(frames.get(0).world());
        Timeline.Point opening = null;
        if (initiator != null && !initiator.isDead() && initiator.getWorld().equals(target)
                && config.getBoolean("cutscene.overlay.blink-at-player", true)) {
            Location eye = initiator.getEyeLocation();
            opening = new Timeline.Point(eye.getX(), eye.getY(), eye.getZ(), eye.getYaw(), eye.getPitch());
        }
        timeline = Timeline.build(keys, new Timeline.Settings(ticksPerSegment,
                config.getBoolean("cutscene.overlay.intro-blink", true),
                config.getBoolean("cutscene.overlay.blink-on-cut", true),
                fadeTicks(), holdTicks(), captionTiming()), opening);

        endPreviews();
        plugin.editor().despawn();   // armor stand editor tidak boleh ikut terekam
        world = target;
        lightning = new LightningShow(plugin, target);
        Location first = location(timeline.get(0).camera());
        camera = world.spawn(first, ItemDisplay.class, e -> {
            e.setPersistent(false);
            e.setVisibleByDefault(false);
        });
        overlay = newOverlay();
        Title firstScreen = overlay.next(timeline.get(0));
        index = 0; age = 0; sinceJump = 100; stopping = false;

        Sound sound = sound();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.isDead()) continue;
            PlayerState state = new PlayerState(p.getLocation().clone(), p.getGameMode(), p.getAllowFlight(),
                    p.isFlying(), p.getWalkSpeed(), p.getFlySpeed());
            save(p, state);
            p.showTitle(firstScreen);   // layar sudah gelap sebelum pemain dipindah
            p.leaveVehicle();
            p.setGameMode(GameMode.SPECTATOR);
            // Mata pemain tepat di posisi kamera, jadi tidak ada lompatan saat kamera dikunci.
            p.teleport(first.clone().subtract(0, p.getEyeHeight(), 0));
            viewers.put(p.getUniqueId(), state);
            p.showEntity(plugin, camera);
            p.playSound(first, sound, 1f, .7f);
        }
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
        return true;
    }

    private void tick() {
        if (camera == null || !camera.isValid() || index >= timeline.size()) { finish(); return; }
        Timeline.Step step = timeline.get(index);
        boolean jumpSoon = index + 1 < timeline.size() && timeline.get(index + 1).jump();
        int smoothing = step.jump() || jumpSoon ? 0 : SMOOTHING;
        Location at = location(step.camera());
        camera.setTeleportDuration(smoothing);
        camera.teleport(at);
        Title screen = overlay.next(step);
        if (!stopping) lightning.tick(age);

        age++;
        sinceJump = step.jump() ? 0 : sinceJump + 1;
        // Kirim ulang beberapa kali: client mengabaikan target kalau entity belum dimuat,
        // juga setelah kamera melompat jauh.
        boolean resend = age == 5 || age == 15 || age == 30 || sinceJump == 5 || sinceJump == 15;
        for (UUID id : viewers.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) continue;
            if (screen != null) p.showTitle(screen);
            if (resend || (age > 5 && !camera.equals(p.getSpectatorTarget()))) attach(p);
        }
        if (++index >= timeline.size()) finish();
    }

    private void attach(Player p) {
        attaching = true;
        try {
            p.setSpectatorTarget(null);
            p.setSpectatorTarget(camera);
        } finally {
            attaching = false;
        }
    }

    /** Berhenti dengan fade out. @return false kalau tidak ada cutscene. */
    public boolean stop() {
        if (!running()) return false;
        if (!stopping) {
            stopping = true;
            // Mulai dari tampilan terakhir yang sudah dikirim.
            Timeline.Step now = timeline.get(Math.max(0, Math.min(index - 1, timeline.size() - 1)));
            timeline = Timeline.fadeOut(now, fadeTicks(), holdTicks());
            index = 0;
        }
        return true;
    }

    public boolean stop(Player p) {
        PlayerState state = viewers.remove(p.getUniqueId());
        if (state == null) return false;
        // Hanya perlu saat keluar sendirian; finish() menghapus entity kameranya sekalian.
        if (camera != null && plugin.isEnabled()) p.hideEntity(plugin, camera);
        release(p, state);
        return true;
    }

    /** Langsung bersihkan semuanya (selesai normal atau plugin dimatikan). */
    public void finish() {
        if (task != null) task.cancel();
        task = null;
        endPreviews();
        for (UUID id : new ArrayList<>(viewers.keySet())) {
            PlayerState state = viewers.remove(id);
            Player p = Bukkit.getPlayer(id);
            if (p != null) release(p, state);
        }
        if (camera != null) camera.remove();
        overlay = null;
        camera = null;
        timeline = List.of();
        stopping = false;
    }

    /** Memutar overlay di layar sendiri tanpa memindahkan kamera. @return false kalau sedang dipakai. */
    public boolean preview(Player p) {
        UUID id = p.getUniqueId();
        if (running() || previews.containsKey(id)) return false;
        List<Timeline.Step> steps = Timeline.preview(CaptionText.parse(PREVIEW_NORMAL), CaptionText.parse(PREVIEW_TYPED),
                captionTiming(), fadeTicks(), holdTicks());
        Overlay screen = newOverlay();
        int[] at = {0};
        previews.put(id, Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (at[0] >= steps.size()) {
                endPreview(id);
                return;
            }
            Title title = screen.next(steps.get(at[0]++));
            if (title != null) p.showTitle(title);
        }, 1L, 1L));
        return true;
    }

    private void endPreview(UUID id) {
        BukkitTask preview = previews.remove(id);
        if (preview == null) return;
        preview.cancel();
        Player p = Bukkit.getPlayer(id);
        if (p != null) p.resetTitle();
    }

    private void endPreviews() {
        for (UUID id : new ArrayList<>(previews.keySet())) endPreview(id);
    }

    private Overlay newOverlay() {
        var config = plugin.getConfig();
        double bar = config.getDouble("cutscene.overlay.letterbox-size", 0.12);
        return new Overlay(bar, new CaptionRenderer(
                option(CaptionRenderer.Size.class, "cutscene.caption-size", CaptionRenderer.Size.MEDIUM),
                option(CaptionRenderer.Position.class, "cutscene.caption-position", CaptionRenderer.Position.BOTTOM),
                bar));
    }

    private Timeline.CaptionTiming captionTiming() {
        var config = plugin.getConfig();
        return new Timeline.CaptionTiming(
                (int) Math.round(Math.max(0, config.getDouble("cutscene.caption-seconds", 3.0)) * 20),
                Math.max(1, config.getInt("cutscene.caption-fade-ticks", 10)),
                Math.max(1, config.getDouble("cutscene.typing-speed", 30)) / 20);
    }

    private <T extends Enum<T>> T option(Class<T> type, String path, T fallback) {
        String value = plugin.getConfig().getString(path);
        if (value == null) return fallback;
        try {
            return Enum.valueOf(type, value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            plugin.getLogger().warning(path + ": \"" + value + "\" tidak dikenal, memakai "
                    + fallback.name().toLowerCase(Locale.ROOT) + ".");
            return fallback;
        }
    }

    private void release(Player p, PlayerState state) {
        p.resetTitle();
        restore(p, state);
    }

    private void restore(Player p, PlayerState state) {
        p.setSpectatorTarget(null);
        p.setGameMode(state.gameMode());
        boolean moved = p.teleport(state.location());
        p.setWalkSpeed(state.walkSpeed());
        p.setFlySpeed(state.flySpeed());
        p.setAllowFlight(state.allowFlight());
        if (state.flying() && state.allowFlight()) p.setFlying(true);
        // Kalau teleport gagal, data tetap disimpan dan dicoba lagi saat join.
        if (moved) p.getPersistentDataContainer().remove(returnKey);
    }

    private void save(Player p, PlayerState s) {
        Location l = s.location();
        String data = String.join(";", s.gameMode().name(), l.getWorld().getName(),
                String.valueOf(l.getX()), String.valueOf(l.getY()), String.valueOf(l.getZ()),
                String.valueOf(l.getYaw()), String.valueOf(l.getPitch()), String.valueOf(s.allowFlight()),
                String.valueOf(s.flying()), String.valueOf(s.walkSpeed()), String.valueOf(s.flySpeed()));
        p.getPersistentDataContainer().set(returnKey, PersistentDataType.STRING, data);
    }

    private PlayerState load(Player p) {
        String data = p.getPersistentDataContainer().get(returnKey, PersistentDataType.STRING);
        if (data == null) return null;
        String[] v = data.split(";");
        World w = Bukkit.getWorld(v[1]);
        if (w == null) w = Bukkit.getWorlds().get(0);
        Location l = new Location(w, Double.parseDouble(v[2]), Double.parseDouble(v[3]), Double.parseDouble(v[4]),
                Float.parseFloat(v[5]), Float.parseFloat(v[6]));
        return new PlayerState(l, GameMode.valueOf(v[0]), Boolean.parseBoolean(v[7]), Boolean.parseBoolean(v[8]),
                Float.parseFloat(v[9]), Float.parseFloat(v[10]));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        endPreview(e.getPlayer().getUniqueId());
        stop(e.getPlayer());
    }

    /** Cadangan untuk server crash atau restore yang gagal saat keluar. */
    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!p.isOnline() || viewers.containsKey(p.getUniqueId())) return;
            PlayerState state = load(p);
            if (state != null) restore(p, state);
        });
    }

    /** Shift tidak bisa melepas pemain dari kamera. */
    @EventHandler
    public void onStopSpectating(PlayerStopSpectatingEntityEvent e) {
        if (!attaching && viewers.containsKey(e.getPlayer().getUniqueId())
                && camera != null && camera.isValid() && camera.equals(e.getSpectatorTarget())) e.setCancelled(true);
    }

    /** Blokir menu teleport spectator; teleport ke posisi kamera sendiri tetap boleh. */
    @EventHandler
    public void onSpectatorTeleport(PlayerTeleportEvent e) {
        if (attaching || camera == null || e.getCause() != PlayerTeleportEvent.TeleportCause.SPECTATE
                || !viewers.containsKey(e.getPlayer().getUniqueId())) return;
        Location to = e.getTo();
        if (!to.getWorld().equals(world) || to.distanceSquared(camera.getLocation()) > 16) e.setCancelled(true);
    }

    private Location location(Timeline.Point p) { return new Location(world, p.x(), p.y(), p.z(), p.yaw(), p.pitch()); }
    private int fadeTicks() { return Math.max(1, plugin.getConfig().getInt("cutscene.overlay.fade-duration-ticks", 30)); }
    private int holdTicks() { return Math.max(0, plugin.getConfig().getInt("cutscene.overlay.fade-hold-ticks", 10)); }

    private Sound sound() {
        try { return Sound.valueOf(plugin.getConfig().getString("cutscene.sound", "BLOCK_BEACON_ACTIVATE")); }
        catch (IllegalArgumentException ex) { return Sound.BLOCK_BEACON_ACTIVATE; }
    }
}

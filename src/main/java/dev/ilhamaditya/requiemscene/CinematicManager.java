package dev.ilhamaditya.requiemscene;

import com.destroystokyo.paper.event.player.PlayerStopSpectatingEntityEvent;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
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
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();
    private static final int SMOOTHING = 2;
    private final RequiemScene plugin;
    private final NamespacedKey returnKey;
    private final Map<UUID, PlayerState> viewers = new HashMap<>();
    private BukkitTask task;
    private ItemDisplay camera;
    private Overlay overlay;
    private World world;
    private List<Timeline.Step> timeline = List.of();
    private int index, age;
    private boolean stopping, attaching;

    private record PlayerState(Location location, GameMode gameMode, boolean allowFlight, boolean flying,
                               float walkSpeed, float flySpeed) {}

    public CinematicManager(RequiemScene plugin) {
        this.plugin = plugin;
        this.returnKey = new NamespacedKey(plugin, "return_state");
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    public boolean running() { return task != null; }

    public boolean start() {
        if (running()) return false;
        List<SceneFrameManager.Frame> frames = plugin.frames().frames();
        List<Timeline.Key> keys = new ArrayList<>();
        for (var f : frames) {
            Location l = f.location();
            if (l == null) throw new IllegalStateException("World keyframe tidak ditemukan: " + f.world());
            if (!f.world().equals(frames.get(0).world()))
                throw new IllegalStateException("Semua keyframe harus berada di world yang sama.");
            keys.add(new Timeline.Key(new Timeline.Point(f.x(), f.y(), f.z(), f.yaw(), f.pitch()), f.cut(), f.text()));
        }
        var config = plugin.getConfig();
        int ticksPerSegment = Math.max(1, (int) Math.round(Math.max(.05,
                config.getDouble("cutscene.seconds-per-frame", 3.0)) * 20));
        timeline = Timeline.build(keys, new Timeline.Settings(ticksPerSegment,
                config.getBoolean("cutscene.overlay.intro-blink", true),
                config.getBoolean("cutscene.overlay.blink-on-cut", true), fadeTicks(), holdTicks()));

        world = Bukkit.getWorld(frames.get(0).world());
        Location first = location(timeline.get(0).camera());
        camera = world.spawn(first, ItemDisplay.class, e -> {
            e.setPersistent(false);
            e.setVisibleByDefault(false);
        });
        overlay = new Overlay(plugin, first, config.getDouble("cutscene.overlay.fov", 70),
                config.getDouble("cutscene.overlay.letterbox-size", 0.12));
        overlay.update(first, timeline.get(0).closure(), 0, 0);
        index = 0; age = 0; stopping = false;

        Sound sound = sound();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.isDead()) continue;
            PlayerState state = new PlayerState(p.getLocation().clone(), p.getGameMode(), p.getAllowFlight(),
                    p.isFlying(), p.getWalkSpeed(), p.getFlySpeed());
            save(p, state);
            p.leaveVehicle();
            p.setGameMode(GameMode.SPECTATOR);
            p.teleport(first.clone().subtract(0, p.getEyeHeight(), 0));
            viewers.put(p.getUniqueId(), state);
            p.showEntity(plugin, camera);
            overlay.show(p);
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
        overlay.update(at, step.closure(), step.fade(), smoothing);
        age++;
        boolean resend = age == 5 || age == 15 || age == 30;
        for (UUID id : viewers.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) continue;
            if (resend || (age > 5 && !camera.equals(p.getSpectatorTarget()))) attach(p);
            if (step.caption() != null) p.sendActionBar(LEGACY.deserialize(step.caption()));
        }
        if (++index >= timeline.size()) finish();
    }

    private void attach(Player p) {
        attaching = true;
        try { p.setSpectatorTarget(null); p.setSpectatorTarget(camera); }
        finally { attaching = false; }
    }

    public boolean stop() {
        if (!running()) return false;
        if (!stopping) {
            stopping = true;
            Timeline.Step now = timeline.get(Math.max(0, Math.min(index, timeline.size() - 1)));
            timeline = Timeline.fadeOut(now, fadeTicks(), holdTicks());
            index = 0;
        }
        return true;
    }

    public boolean stop(Player p) {
        PlayerState state = viewers.remove(p.getUniqueId());
        if (state == null) return false;
        if (overlay != null && plugin.isEnabled()) {
            overlay.hide(p);
            p.hideEntity(plugin, camera);
        }
        release(p, state);
        return true;
    }

    public void finish() {
        if (task != null) task.cancel();
        task = null;
        for (UUID id : new ArrayList<>(viewers.keySet())) {
            PlayerState state = viewers.remove(id);
            Player p = Bukkit.getPlayer(id);
            if (p != null) release(p, state);
        }
        if (overlay != null) overlay.remove();
        if (camera != null) camera.remove();
        overlay = null; camera = null; timeline = List.of(); stopping = false;
    }

    private void release(Player p, PlayerState state) {
        p.sendActionBar(net.kyori.adventure.text.Component.empty());
        restore(p, state);
    }

    private void restore(Player p, PlayerState state) {
        p.setSpectatorTarget(null);
        p.setGameMode(state.gameMode());
        boolean moved = p.teleport(state.location());
        p.setWalkSpeed(state.walkSpeed()); p.setFlySpeed(state.flySpeed());
        p.setAllowFlight(state.allowFlight());
        if (state.flying() && state.allowFlight()) p.setFlying(true);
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

    @EventHandler public void onQuit(PlayerQuitEvent e) { stop(e.getPlayer()); }

    @EventHandler public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!p.isOnline() || viewers.containsKey(p.getUniqueId())) return;
            PlayerState state = load(p);
            if (state != null) restore(p, state);
        });
    }

    @EventHandler public void onStopSpectating(PlayerStopSpectatingEntityEvent e) {
        if (!attaching && viewers.containsKey(e.getPlayer().getUniqueId())
                && camera != null && camera.isValid() && camera.equals(e.getSpectatorTarget())) e.setCancelled(true);
    }

    @EventHandler public void onSpectatorTeleport(PlayerTeleportEvent e) {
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
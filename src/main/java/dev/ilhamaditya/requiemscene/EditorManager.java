package dev.ilhamaditya.requiemscene;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.*;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.EulerAngle;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.*;

/** Wand editor dan tampilan /rc show: armor stand keyframe/camera point serta pointer arah kamera. */
public final class EditorManager implements Listener {
    enum Tool {
        SCENE("scene", Material.STICK, "&d&lScene Camera Tool",
                "&7Klik untuk menyimpan keyframe.", "&dKamera bergerak smooth menuju titik ini."),
        CHANGE("change", Material.BLAZE_ROD, "&6&lCamera Change Tool",
                "&7Klik untuk membuat CUT keyframe.", "&eKamera berpindah instan ke titik ini."),
        AIM("aim", Material.BREEZE_ROD, "&b&lCamera Aim Tool",
                "&7Klik kanan keyframe, lalu klik kiri camera point.", "&bShift + klik kanan keyframe untuk melepas.");

        final String id;
        final Material material;
        final String title;
        final String[] lore;

        Tool(String id, Material material, String title, String... lore) {
            this.id = id;
            this.material = material;
            this.title = title;
            this.lore = lore;
        }
    }

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();
    private static final double STAND_EYE = 0.9875;     // tinggi mata armor stand kecil
    private static final double HIDE_DISTANCE = 1.2;    // disembunyikan kalau menutupi mata admin
    private static final double DRAW_DISTANCE = 48;
    private static final long CLICK_COOLDOWN_MS = 200;

    private final RequiemScene plugin;
    private final NamespacedKey itemKey;
    private final Set<UUID> watchers = new HashSet<>();
    private final Map<UUID, Integer> selected = new HashMap<>();
    private final Map<UUID, Long> lastClick = new HashMap<>();
    private final List<ArmorStand> frameStands = new ArrayList<>();
    private final Map<Integer, ArmorStand> pointStands = new HashMap<>();

    public EditorManager(RequiemScene plugin) {
        this.plugin = plugin;
        itemKey = new NamespacedKey(plugin, "scene_tool");
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 4L, 4L);
    }

    public ItemStack createTool(Tool tool) {
        ItemStack item = new ItemStack(tool.material);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(color(tool.title));
        List<String> lore = new ArrayList<>();
        for (String line : tool.lore) lore.add(color(line));
        meta.setLore(lore);
        meta.getPersistentDataContainer().set(itemKey, PersistentDataType.STRING, tool.id);
        item.setItemMeta(meta);
        return item;
    }

    private Tool tool(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        String id = item.getItemMeta().getPersistentDataContainer().get(itemKey, PersistentDataType.STRING);
        for (Tool tool : Tool.values()) if (tool.id.equals(id)) return tool;
        return null;
    }

    public void setShow(Player p, boolean show) {
        if (show) {
            watchers.add(p.getUniqueId());
        } else {
            watchers.remove(p.getUniqueId());
            selected.remove(p.getUniqueId());
            for (ArmorStand stand : stands()) p.hideEntity(plugin, stand);
        }
        sync();
    }

    public void clearSelection() {
        selected.clear();
    }

    private List<ArmorStand> stands() {
        List<ArmorStand> all = new ArrayList<>(frameStands);
        all.addAll(pointStands.values());
        all.removeIf(Objects::isNull);
        return all;
    }

    private boolean isMarker(Entity entity) {
        return entity instanceof ArmorStand && (frameStands.contains(entity) || pointStands.containsValue(entity));
    }

    public void despawn() {
        for (ArmorStand stand : stands()) stand.remove();
        frameStands.clear();
        pointStands.clear();
    }

    /** Samakan armor stand dengan data keyframe dan point. */
    public void sync() {
        // Kamera cutscene lewat tepat di posisi keyframe, jadi semua penanda harus hilang.
        if (watchers.isEmpty() || plugin.cinematic().running()) {
            despawn();
            return;
        }
        var frames = plugin.frames().frames();
        while (frameStands.size() > frames.size()) remove(frameStands.remove(frameStands.size() - 1));
        while (frameStands.size() < frames.size()) frameStands.add(null);
        for (int i = 0; i < frames.size(); i++) {
            var f = frames.get(i);
            String label = (f.cut() ? "&6Keyframe #" + (i + 1) + " CUT" : "&aKeyframe #" + (i + 1))
                    + (f.aim() == 0 ? "" : " &d> Point #" + f.aim());
            frameStands.set(i, place(frameStands.get(i), f.location(),
                    f.cut() ? Material.PIGLIN_HEAD : Material.PLAYER_HEAD, label, selected.containsValue(i + 1)));
        }

        Set<Integer> ids = new HashSet<>();
        for (var point : plugin.frames().points()) {
            ids.add(point.id());
            ArmorStand stand = place(pointStands.get(point.id()), point.location(), Material.TARGET,
                    "&dCamera Point #" + point.id(), false);
            if (stand == null) pointStands.remove(point.id());
            else pointStands.put(point.id(), stand);
        }
        pointStands.entrySet().removeIf(entry -> {
            if (ids.contains(entry.getKey())) return false;
            remove(entry.getValue());
            return true;
        });

        for (UUID id : watchers) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) continue;
            for (ArmorStand stand : stands()) updateVisibility(p, stand);
        }
    }

    private static void remove(ArmorStand stand) {
        if (stand != null) stand.remove();
    }

    private ArmorStand place(ArmorStand stand, Location camera, Material head, String label, boolean glowing) {
        if (camera == null) {
            remove(stand);
            return null;
        }
        Location feet = camera.clone().subtract(0, STAND_EYE, 0);
        feet.setPitch(0);
        if (stand == null || !stand.isValid()) {
            if (!camera.getWorld().isChunkLoaded(camera.getBlockX() >> 4, camera.getBlockZ() >> 4)) return null;
            stand = camera.getWorld().spawn(feet, ArmorStand.class, e -> {
                e.setVisibleByDefault(false);
                e.setPersistent(false);
                e.setInvulnerable(true);
                e.setGravity(false);
                e.setSmall(true);
                e.setArms(false);
                e.setBasePlate(false);
                e.setCanPickupItems(false);
                e.setCustomNameVisible(true);
                e.addEquipmentLock(EquipmentSlot.HEAD, ArmorStand.LockType.REMOVING_OR_CHANGING);
            });
        } else {
            Location now = stand.getLocation();
            if (!now.getWorld().equals(feet.getWorld()) || now.distanceSquared(feet) > 1.0e-6
                    || Math.abs(now.getYaw() - feet.getYaw()) > 0.01f) stand.teleport(feet);
        }
        stand.setRotation(feet.getYaw(), 0);
        stand.setHeadPose(new EulerAngle(Math.toRadians(camera.getPitch()), 0, 0));
        ItemStack helmet = stand.getEquipment().getHelmet();
        if (helmet == null || helmet.getType() != head) stand.getEquipment().setHelmet(new ItemStack(head));
        stand.customName(LEGACY.deserialize(label));
        stand.setGlowing(glowing);
        return stand;
    }

    private void updateVisibility(Player p, ArmorStand stand) {
        boolean visible = stand.getWorld().equals(p.getWorld())
                && stand.getLocation().add(0, STAND_EYE, 0).distanceSquared(p.getEyeLocation())
                > HIDE_DISTANCE * HIDE_DISTANCE;
        if (visible && !p.canSee(stand)) p.showEntity(plugin, stand);
        else if (!visible && p.canSee(stand)) p.hideEntity(plugin, stand);
    }

    private void tick() {
        sync();
        if (plugin.cinematic().running()) return;
        for (UUID id : watchers) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) drawPointers(p);
        }
    }

    private void drawPointers(Player p) {
        Location eye = p.getEyeLocation();
        for (var f : plugin.frames().frames()) {
            Location from = f.location();
            if (from == null || !from.getWorld().equals(p.getWorld())) continue;
            double away = from.distanceSquared(eye);
            if (away > DRAW_DISTANCE * DRAW_DISTANCE || away < HIDE_DISTANCE * HIDE_DISTANCE) continue;

            var aim = plugin.frames().point(f.aim());
            Vector direction;
            double length;
            if (aim != null && aim.location() != null) {
                direction = aim.location().toVector().subtract(from.toVector());
                length = direction.length();
                direction.normalize();
            } else {
                direction = from.getDirection();
                length = 3;
            }
            Color color = aim != null ? Color.FUCHSIA : f.cut() ? Color.ORANGE : Color.LIME;
            var dust = new Particle.DustOptions(color, 0.7f);
            double step = Math.max(0.25, length / 40);
            for (double d = 0.45; d <= length; d += step) dot(p, along(from, direction, d), dust);

            // Kepala panah.
            Location tip = along(from, direction, Math.min(length, 3));
            Vector side = direction.clone().crossProduct(new Vector(0, 1, 0));
            if (side.lengthSquared() < 1.0e-6) side = new Vector(1, 0, 0);
            side.normalize();
            for (double d = 0.1; d <= 0.5; d += 0.1) {
                Location back = along(tip, direction, -d);
                dot(p, back.clone().add(side.clone().multiply(d * 0.6)), dust);
                dot(p, back.clone().add(side.clone().multiply(-d * 0.6)), dust);
            }
        }
    }

    private static Location along(Location from, Vector direction, double distance) {
        return from.clone().add(direction.clone().multiply(distance));
    }

    private static void dot(Player p, Location at, Particle.DustOptions dust) {
        p.spawnParticle(Particle.DUST, at, 1, 0, 0, 0, 0, dust);
    }

    /** Armor stand yang dibidik, boleh dari jauh. */
    private Entity lookingAt(Player p, boolean keyframe) {
        Location eye = p.getEyeLocation();
        RayTraceResult hit = p.getWorld().rayTraceEntities(eye, eye.getDirection(), DRAW_DISTANCE, 0.25,
                e -> (keyframe ? frameStands.contains(e) : pointStands.containsValue(e)) && p.canSee(e));
        return hit == null ? null : hit.getHitEntity();
    }

    private void click(Player p, Tool tool, boolean right, Entity target) {
        long now = System.currentTimeMillis();
        // Satu klik bisa memicu dua event (klik entity + ayunan tangan).
        if (now - lastClick.getOrDefault(p.getUniqueId(), 0L) < CLICK_COOLDOWN_MS) return;
        lastClick.put(p.getUniqueId(), now);
        if (!p.hasPermission("requiemscene.admin")) { p.sendMessage(plugin.message("no-permission")); return; }
        if (plugin.cinematic().running()) {
            p.sendMessage(ChatColor.RED + "Hentikan cutscene sebelum mengedit keyframe.");
            return;
        }
        try {
            if (tool == Tool.AIM) {
                aimClick(p, right, target);
                return;
            }
            boolean cut = tool == Tool.CHANGE;
            int n = plugin.frames().add(p.getEyeLocation(), cut);
            say(p, "&aKeyframe #" + n + " disimpan &7(" + (cut ? "CUT" : "SMOOTH") + ")");
        } catch (IllegalArgumentException ex) {
            p.sendMessage(ChatColor.RED + ex.getMessage());
        }
    }

    private void aimClick(Player p, boolean right, Entity target) {
        UUID id = p.getUniqueId();
        if (!watchers.contains(id)) {
            setShow(p, true);
            say(p, "&eTampilan editor dinyalakan. Sekarang klik armor stand-nya.");
            return;
        }
        boolean matches = target != null
                && (right ? frameStands.contains(target) : pointStands.containsValue(target));
        if (!matches) target = lookingAt(p, right);

        if (right) {
            int n = target == null ? 0 : frameStands.indexOf(target) + 1;
            if (n == 0) { say(p, "&eKlik kanan ke armor stand keyframe."); return; }
            if (p.isSneaking()) {
                say(p, plugin.frames().unlink(n) ? "&eKeyframe #" + n + " dilepas dari camera point."
                        : "&eKeyframe #" + n + " tidak terhubung ke point.");
                return;
            }
            selected.put(id, n);
            sync();
            say(p, "&bKeyframe #" + n + " dipilih. &7Klik kiri armor stand camera point.");
            return;
        }

        Integer n = selected.get(id);
        if (n == null) { say(p, "&ePilih keyframe dulu dengan klik kanan."); return; }
        for (var entry : pointStands.entrySet()) {
            if (!entry.getValue().equals(target)) continue;
            int point = entry.getKey();
            plugin.frames().link(n, point);
            say(p, "&aKeyframe #" + n + " sekarang mengarah ke Camera Point #" + point + ".");
            return;
        }
        say(p, "&eKlik kiri ke armor stand camera point.");
    }

    private void say(Player p, String text) {
        p.sendMessage(color("&5&lRequiemScene &8» " + text));
    }

    private static String color(String text) {
        return ChatColor.translateAlternateColorCodes('&', text);
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || e.getAction() == Action.PHYSICAL) return;
        Tool tool = tool(e.getItem());
        if (tool == null) return;
        e.setCancelled(true);
        boolean right = e.getAction() == Action.RIGHT_CLICK_AIR || e.getAction() == Action.RIGHT_CLICK_BLOCK;
        click(e.getPlayer(), tool, right, null);
    }

    @EventHandler
    public void onClickStand(PlayerInteractAtEntityEvent e) {
        if (!isMarker(e.getRightClicked())) return;
        e.setCancelled(true);
        if (e.getHand() != EquipmentSlot.HAND) return;
        Tool tool = tool(e.getPlayer().getInventory().getItemInMainHand());
        if (tool != null) click(e.getPlayer(), tool, true, e.getRightClicked());
    }

    @EventHandler
    public void onPunchStand(PrePlayerAttackEntityEvent e) {
        if (!isMarker(e.getAttacked())) return;
        e.setCancelled(true);
        Tool tool = tool(e.getPlayer().getInventory().getItemInMainHand());
        if (tool != null) click(e.getPlayer(), tool, false, e.getAttacked());
    }

    @EventHandler
    public void onManipulate(PlayerArmorStandManipulateEvent e) {
        if (isMarker(e.getRightClicked())) e.setCancelled(true);
    }

    @EventHandler
    public void onDamage(EntityDamageEvent e) {
        if (isMarker(e.getEntity())) e.setCancelled(true);
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        if (tool(e.getItemDrop().getItemStack()) == null) return;
        e.setCancelled(true);
        // Tombol Q juga mengayunkan tangan; jangan dihitung sebagai klik kiri.
        lastClick.put(e.getPlayer().getUniqueId(), System.currentTimeMillis());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        watchers.remove(id);
        selected.remove(id);
        lastClick.remove(id);
    }
}

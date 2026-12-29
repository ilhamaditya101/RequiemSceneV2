package dev.ilhamaditya.requiemscene;

import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.*;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class CrystalManager {
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();
    private final RequiemScene plugin;
    private Display display;
    private TextDisplay nameTag;
    private BukkitTask animation;

    public CrystalManager(RequiemScene plugin) { this.plugin = plugin; }

    public Location location() {
        var c = plugin.getConfig();
        World w = Bukkit.getWorld(c.getString("crystal.world", "world"));
        return w == null ? null : new Location(w, c.getDouble("crystal.x"), c.getDouble("crystal.y"), c.getDouble("crystal.z"));
    }

    public void spawn() {
        remove();
        Location loc = location();
        if (loc == null) throw new IllegalStateException("Configured crystal world is not loaded.");

        boolean itemMode = "ITEM".equalsIgnoreCase(plugin.getConfig().getString("crystal.type", "BLOCK"));
        Material material = Material.matchMaterial(plugin.getConfig().getString("crystal.material", "AMETHYST_BLOCK"));
        if (material == null || material.isAir() || !(itemMode ? material.isItem() : material.isBlock()))
            material = Material.AMETHYST_BLOCK;
        final Material blockMaterial = material;
        // /rc spawn hand menyimpan item lengkap (termasuk custom model) di crystal.item.
        ItemStack saved = itemMode ? plugin.getConfig().getItemStack("crystal.item") : null;
        final ItemStack item = !itemMode ? null : saved != null ? saved : new ItemStack(material);
        CrystalEffects effects = new CrystalEffects(plugin);

        spawnEntities(loc, blockMaterial, item);

        long start = System.currentTimeMillis();
        long[] ticks = {0};
        animation = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            // Entity tidak persistent: buat ulang setelah chunk dimuat kembali.
            if (display == null || !display.isValid()) {
                if (loc.getWorld().isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4)) {
                    removeEntities();
                    spawnEntities(loc, blockMaterial, item);
                }
                return;
            }
            double elapsed = (System.currentTimeMillis() - start) / 1000.0;
            double bobHeight = plugin.getConfig().getDouble("crystal.bob-height", 0.18);
            double bobSpeed = plugin.getConfig().getDouble("crystal.bob-speed", 0.8);
            float bob = (float) (Math.sin(elapsed * bobSpeed) * bobHeight);
            float scale = (float) plugin.getConfig().getDouble("crystal.block-scale", 1.8);
            float degreesPerSecond = (float) plugin.getConfig().getDouble("crystal.rotation-speed", 20.0);
            float angle = (float) Math.toRadians(elapsed * degreesPerSecond);

            // Keep the enlarged block rotating around its geometric center.
            Quaternionf rotation = new Quaternionf().rotateY(angle);
            Vector3f translation = new Vector3f(0.5f, 0.5f + bob, 0.5f);
            if (item != null) {
                // Item display sudah berpusat di titik entity.
                scale = (float) plugin.getConfig().getDouble("crystal.item-scale", 1.8);
            } else {
                Vector3f centerOffset = new Vector3f(0.5f * scale, 0.5f * scale, 0.5f * scale);
                rotation.transform(centerOffset);
                translation.sub(centerOffset);
            }
            display.setTransformation(new Transformation(translation, rotation,
                    new Vector3f(scale, scale, scale), new Quaternionf()));

            double tagHeight = plugin.getConfig().getDouble("crystal.name-tag-height", 2.2);
            if (nameTag != null && nameTag.isValid()) nameTag.teleport(loc.clone().add(0.5, tagHeight + bob, 0.5));
            effects.play(loc.clone().add(0.5, 0.5 + bob, 0.5), ticks[0]++, elapsed);
        }, 1L, 1L);
    }

    private void spawnEntities(Location loc, Material blockMaterial, ItemStack item) {
        if (item == null) {
            display = loc.getWorld().spawn(loc, BlockDisplay.class, e -> {
                e.setBlock(blockMaterial.createBlockData());
                setup(e);
            });
        } else {
            display = loc.getWorld().spawn(loc, ItemDisplay.class, e -> {
                e.setItemStack(item);
                setup(e);
            });
        }

        String tag = plugin.getConfig().getString("crystal.name-tag", "&5&lETERNAL CRYSTAL");
        double tagHeight = plugin.getConfig().getDouble("crystal.name-tag-height", 2.2);
        float tagScale = (float) plugin.getConfig().getDouble("crystal.name-tag-scale", 1.0);
        if (tag != null && !tag.isBlank()) {
            nameTag = loc.getWorld().spawn(loc.clone().add(0.5, tagHeight, 0.5), TextDisplay.class, e -> {
                e.text(LEGACY.deserialize(tag));
                e.setBillboard(Display.Billboard.CENTER);
                e.setSeeThrough(false);
                e.setShadowed(true);
                e.setTeleportDuration(2);
                e.setDefaultBackground(false);
                e.setPersistent(false);
                e.setTransformation(new Transformation(new Vector3f(0, 0, 0), new AxisAngle4f(0, 0, 1, 0),
                        new Vector3f(tagScale, tagScale, tagScale), new AxisAngle4f(0, 0, 1, 0)));
            });
        }
    }

    private static void setup(Display e) {
        e.setBillboard(Display.Billboard.FIXED);
        e.setPersistent(false);
        e.setInvulnerable(true);
        e.setTeleportDuration(1);
        e.setInterpolationDuration(1);
    }

    public boolean active() { return animation != null; }

    public void remove() {
        if (animation != null) animation.cancel();
        animation = null;
        removeEntities();
    }

    private void removeEntities() {
        if (display != null && display.isValid()) display.remove();
        display = null;
        if (nameTag != null && nameTag.isValid()) nameTag.remove();
        nameTag = null;
    }
}
package dev.ilhamaditya.requiemscene;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/** Particle di sekitar Eternal Crystal, dibaca dari crystal.particles di config.yml. */
final class CrystalEffects {
    private enum Shape { RANDOM, RING, SPIRAL, SPHERE }

    private record Effect(Particle particle, Shape shape, int count, double radius, double height, double speed,
                          int interval, double yOffset, Object data) {}

    private final List<Effect> effects = new ArrayList<>();

    CrystalEffects(RequiemScene plugin) {
        if (!plugin.getConfig().getBoolean("crystal.particles.enabled", true)) return;
        for (Map<?, ?> map : plugin.getConfig().getMapList("crystal.particles.effects")) {
            try {
                effects.add(parse(map));
            } catch (IllegalArgumentException ex) {
                plugin.getLogger().warning("crystal.particles: efek " + map.get("type") + " dilewati ("
                        + ex.getMessage() + ")");
            }
        }
    }

    private static Effect parse(Map<?, ?> map) {
        Particle particle = Particle.valueOf(text(map, "type", "").toUpperCase(Locale.ROOT));
        Shape shape = Shape.valueOf(text(map, "shape", "random").toUpperCase(Locale.ROOT));
        return new Effect(particle, shape,
                (int) Math.max(1, Math.min(200, number(map, "count", 5))),
                number(map, "radius", 0.5), number(map, "height", 0.5), number(map, "speed", 0.02),
                (int) Math.max(1, number(map, "interval-ticks", 1)),
                number(map, "y-offset", 0), data(particle.getDataType(), map));
    }

    /** Sebagian particle butuh data tambahan (warna, block, item). */
    private static Object data(Class<?> type, Map<?, ?> map) {
        if (type == Void.class) return null;
        Color color = color(text(map, "color", "#B05CFF"));
        float size = (float) number(map, "size", 1.0);
        if (type == Particle.DustOptions.class) return new Particle.DustOptions(color, size);
        if (type == Particle.DustTransition.class)
            return new Particle.DustTransition(color, color(text(map, "to-color", "#FFFFFF")), size);
        if (type == Color.class) return color;
        if (type == Float.class) return 1.0f;
        if (type == Integer.class) return 0;
        if (type == BlockData.class || type == ItemStack.class) {
            Material material = Material.matchMaterial(text(map, "material", "AMETHYST_BLOCK"));
            if (material == null) throw new IllegalArgumentException("material tidak valid");
            if (type == ItemStack.class) return new ItemStack(material);
            return material.createBlockData();
        }
        throw new IllegalArgumentException("particle ini belum didukung");
    }

    private static String text(Map<?, ?> map, String key, String fallback) {
        Object value = map.get(key);
        return value == null ? fallback : String.valueOf(value);
    }

    private static double number(Map<?, ?> map, String key, double fallback) {
        return map.get(key) instanceof Number n ? n.doubleValue() : fallback;
    }

    private static Color color(String hex) {
        return Color.fromRGB(Integer.parseInt(hex.replace("#", "").trim(), 16));
    }

    /** Panggil sekali per tick. */
    void play(Location center, long tick, double elapsed) {
        World world = center.getWorld();
        var random = ThreadLocalRandom.current();
        for (Effect e : effects) {
            if (tick % e.interval() != 0) continue;
            Location base = center.clone().add(0, e.yOffset(), 0);
            if (e.shape() == Shape.RANDOM) {
                world.spawnParticle(e.particle(), base, e.count(), e.radius(), e.height(), e.radius(),
                        e.speed(), e.data());
                continue;
            }
            for (int i = 0; i < e.count(); i++) {
                double t = (double) i / e.count();
                double x, y, z;
                if (e.shape() == Shape.RING) {
                    double angle = elapsed * 1.5 + t * Math.PI * 2;
                    x = Math.cos(angle) * e.radius();
                    y = 0;
                    z = Math.sin(angle) * e.radius();
                } else if (e.shape() == Shape.SPIRAL) {
                    double angle = elapsed * 2 + t * Math.PI * 4;
                    x = Math.cos(angle) * e.radius();
                    y = (t * 2 - 1) * e.height();
                    z = Math.sin(angle) * e.radius();
                } else {
                    double angle = random.nextDouble(Math.PI * 2);
                    double up = random.nextDouble(-1, 1);
                    double flat = Math.sqrt(1 - up * up);
                    x = Math.cos(angle) * flat * e.radius();
                    y = up * e.radius();
                    z = Math.sin(angle) * flat * e.radius();
                }
                world.spawnParticle(e.particle(), base.clone().add(x, y, z), 1, 0, 0, 0, e.speed(), e.data());
            }
        }
    }
}

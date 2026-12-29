package dev.ilhamaditya.requiemscene;

import org.bukkit.Location;
import org.bukkit.World;

import java.util.concurrent.ThreadLocalRandom;

/** Petir visual (tanpa damage dan api) di sekitar Eternal Crystal selama cutscene. */
final class LightningShow {
    private final boolean enabled;
    private final Location center;
    private final int interval, jitter, bolts;
    private final double minRadius, maxRadius;
    private int next;

    LightningShow(RequiemScene plugin, World world) {
        var config = plugin.getConfig();
        center = plugin.crystal().location();
        enabled = config.getBoolean("crystal.lightning.enabled", true)
                && center != null && center.getWorld().equals(world);
        next = ticks(config.getDouble("crystal.lightning.start-delay-seconds", 4.0));
        interval = Math.max(1, ticks(config.getDouble("crystal.lightning.interval-seconds", 2.0)));
        jitter = ticks(config.getDouble("crystal.lightning.random-delay-seconds", 1.0));
        bolts = Math.max(1, Math.min(10, config.getInt("crystal.lightning.bolts", 1)));
        minRadius = Math.max(0, config.getDouble("crystal.lightning.min-radius", 3.0));
        maxRadius = Math.max(minRadius, config.getDouble("crystal.lightning.max-radius", 8.0));
    }

    private static int ticks(double seconds) {
        return (int) Math.round(Math.max(0, seconds) * 20);
    }

    /** @param age tick sejak cutscene dimulai. */
    void tick(int age) {
        if (!enabled || age < next) return;
        var random = ThreadLocalRandom.current();
        next = age + interval + (jitter > 0 ? random.nextInt(jitter + 1) : 0);
        for (int i = 0; i < bolts; i++) strike(random);
    }

    private void strike(ThreadLocalRandom random) {
        double angle = random.nextDouble(Math.PI * 2);
        double radius = minRadius + random.nextDouble() * (maxRadius - minRadius);
        Location at = center.clone().add(0.5 + Math.cos(angle) * radius, 0, 0.5 + Math.sin(angle) * radius);
        World world = at.getWorld();
        // Jatuhkan sampai tanah supaya petir tidak berhenti di udara.
        int y = at.getBlockY();
        for (int depth = 0; depth < 16 && y - 1 >= world.getMinHeight()
                && world.getBlockAt(at.getBlockX(), y - 1, at.getBlockZ()).isPassable(); depth++) y--;
        at.setY(y);
        world.strikeLightningEffect(at);
    }
}

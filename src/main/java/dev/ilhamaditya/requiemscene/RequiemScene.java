package dev.ilhamaditya.requiemscene;

import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

public final class RequiemScene extends JavaPlugin {
    private CrystalManager crystalManager;
    private SceneFrameManager frameManager;
    private CinematicManager cinematicManager;
    private EditorManager editorManager;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        upgradeConfig();
        if (!new java.io.File(getDataFolder(), "messages.yml").exists()) saveResource("messages.yml", false);
        crystalManager = new CrystalManager(this);
        frameManager = new SceneFrameManager(this);
        editorManager = new EditorManager(this);
        cinematicManager = new CinematicManager(this);
        new PackSender(this);
        getCommand("rc").setExecutor(new EternalCrystalCommand(this));
        getLogger().info("RequiemScene enabled. Use /rc to manage the camera scene.");
    }

    @Override
    public void onDisable() {
        if (cinematicManager != null) cinematicManager.finish();
        if (editorManager != null) editorManager.despawn();
        if (crystalManager != null) crystalManager.remove();
    }

    public CrystalManager crystal() { return crystalManager; }
    public SceneFrameManager frames() { return frameManager; }
    public CinematicManager cinematic() { return cinematicManager; }
    public EditorManager editor() { return editorManager; }

    /** Tambahkan setting baru ke config.yml lama tanpa menimpa isi (dan keyframe) yang sudah ada. */
    private void upgradeConfig() {
        var config = getConfig();
        var defaults = config.getDefaults();
        if (defaults == null) return;
        boolean changed = false;
        String old = config.isSet("crystal.particle") ? config.getString("crystal.particle") : null;
        if (old != null) {
            // Format lama satu particle. PORTAL = bawaan, jadi cukup pakai default baru.
            if (!old.equalsIgnoreCase("PORTAL") && !config.isSet("crystal.particles")) {
                config.set("crystal.particles.enabled", true);
                config.set("crystal.particles.effects", java.util.List.of(java.util.Map.of(
                        "type", old, "shape", "random", "count", 5, "radius", 0.35, "height", 0.45, "speed", 0.02)));
            }
            config.set("crystal.particle", null);
            changed = true;
        }
        for (String key : defaults.getKeys(true)) {
            if (config.isSet(key)) continue;
            if (defaults.isConfigurationSection(key)) config.createSection(key);
            else config.set(key, defaults.get(key));
            config.setComments(key, defaults.getComments(key));
            config.setInlineComments(key, defaults.getInlineComments(key));
            changed = true;
        }
        if (changed) saveConfig();
    }

    public String message(String key) {
        String raw = getConfig().getString("messages." + key);
        if (raw == null) {
            var yml = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                    new java.io.File(getDataFolder(), "messages.yml"));
            var bundled = getResource("messages.yml");
            if (bundled != null) yml.setDefaults(org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                    new java.io.InputStreamReader(bundled, java.nio.charset.StandardCharsets.UTF_8)));
            raw = yml.getString(key);   // bentuk satu argumen: ikut membaca default dari JAR
            if (raw == null) raw = key;
        }
        return org.bukkit.ChatColor.translateAlternateColorCodes('&', raw);
    }
}

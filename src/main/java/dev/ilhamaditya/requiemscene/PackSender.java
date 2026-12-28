package dev.ilhamaditya.requiemscene;

import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Mengirim resource pack cutscene saat pemain join. Tidak aktif kalau resource-pack.url kosong. */
public final class PackSender implements Listener {
    private final RequiemScene plugin;

    public PackSender(RequiemScene plugin) {
        this.plugin = plugin;
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        var config = plugin.getConfig();
        String url = config.getString("resource-pack.url", "").trim();
        if (url.isEmpty()) return;
        String sha1 = config.getString("resource-pack.sha1", "").trim();
        if (!sha1.isEmpty() && !sha1.matches("[0-9a-fA-F]{40}")) {
            plugin.getLogger().warning("resource-pack.sha1 harus 40 karakter heksadesimal, jadi diabaikan.");
            sha1 = "";
        }
        try {
            ResourcePackInfo pack = ResourcePackInfo.resourcePackInfo(
                    UUID.nameUUIDFromBytes(url.getBytes(StandardCharsets.UTF_8)), URI.create(url), sha1);
            e.getPlayer().sendResourcePacks(ResourcePackRequest.resourcePackRequest()
                    .packs(pack)
                    .replace(false)     // pack lain milik server tetap terpasang
                    .required(config.getBoolean("resource-pack.required", true))
                    .prompt(Component.text("Resource pack untuk cutscene"))
                    .build());
        } catch (IllegalArgumentException ex) {
            plugin.getLogger().warning("resource-pack.url tidak valid: " + ex.getMessage());
        }
    }
}

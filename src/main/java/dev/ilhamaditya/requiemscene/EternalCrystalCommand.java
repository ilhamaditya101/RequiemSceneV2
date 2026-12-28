package dev.ilhamaditya.requiemscene;

import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class EternalCrystalCommand implements CommandExecutor {
    private final RequiemScene plugin;
    public EternalCrystalCommand(RequiemScene plugin) { this.plugin = plugin; }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) { sender.sendMessage(plugin.message("usage")); return true; }
        String sub = args[0].toLowerCase();
        if (sub.equals("stop") && args.length >= 2 && args[1].equalsIgnoreCase("me")) {
            if (!(sender instanceof Player p)) { sender.sendMessage("Command ini hanya untuk player."); return true; }
            if (!p.hasPermission("requiemscene.stop.me")) { p.sendMessage(plugin.message("no-permission")); return true; }
            if (plugin.cinematic().stop(p)) p.sendMessage(plugin.message("event-stopped"));
            else p.sendMessage(ChatColor.YELLOW + "Kamu tidak sedang mengikuti cutscene.");
            return true;
        }
        if (!sender.hasPermission("requiemscene.admin")) { sender.sendMessage(plugin.message("no-permission")); return true; }
        try {
            switch (sub) {
                case "set" -> {
                    if (!(sender instanceof Player p)) return true;
                    Location l = p.getLocation(); var c = plugin.getConfig();
                    c.set("crystal.world", l.getWorld().getName()); c.set("crystal.x", l.getX());
                    c.set("crystal.y", l.getY()); c.set("crystal.z", l.getZ()); plugin.saveConfig();
                    sender.sendMessage(plugin.message("crystal-set"));
                }
                case "spawn" -> {
                    if (args.length >= 2) {
                        Material m = Material.matchMaterial(args[1].toUpperCase());
                        if (m == null || !m.isBlock()) { sender.sendMessage(ChatColor.RED + "Material block tidak valid."); return true; }
                        plugin.getConfig().set("crystal.material", m.name()); plugin.saveConfig();
                    }
                    plugin.crystal().spawn(); sender.sendMessage(plugin.message("crystal-spawned"));
                }
                case "remove" -> {
                    if (args.length >= 2 && args[1].equalsIgnoreCase("frame")) {
                        if (args.length < 3) { sender.sendMessage(ChatColor.RED + "Gunakan: /rc remove frame <angka>"); return true; }
                        int n = Integer.parseInt(args[2]);
                        sender.sendMessage(plugin.frames().remove(n) ? ChatColor.GREEN + "Keyframe #" + n + " berhasil dihapus." : ChatColor.RED + "Keyframe #" + n + " tidak ditemukan.");
                    } else { plugin.crystal().remove(); sender.sendMessage(plugin.message("crystal-removed")); }
                }
                case "reset" -> {
                    sender.sendMessage(plugin.frames().reset() ? ChatColor.GREEN + "Semua keyframe berhasil dihapus." : ChatColor.YELLOW + "Tidak ada keyframe untuk dihapus.");
                }
                case "k", "frame" -> caption(sender, args);
                case "item" -> {
                    if (!(sender instanceof Player p)) return true;
                    if (args.length < 2) { p.sendMessage(ChatColor.RED + "Gunakan: /rc item <scene|change>"); return true; }
                    boolean cut;
                    if (args[1].equalsIgnoreCase("scene")) cut = false;
                    else if (args[1].equalsIgnoreCase("change")) cut = true;
                    else { p.sendMessage(ChatColor.RED + "Pilihan item: scene atau change."); return true; }
                    var leftover = p.getInventory().addItem(plugin.frames().createTool(cut));
                    leftover.values().forEach(i -> p.getWorld().dropItemNaturally(p.getLocation(), i));
                    p.sendMessage(ChatColor.GREEN + (cut ? "Camera Change Tool diberikan." : "Scene Camera Tool diberikan."));
                }
                case "frames" -> {
                    if (plugin.frames().size() == 0) { sender.sendMessage(ChatColor.YELLOW + "Belum ada keyframe."); return true; }
                    sender.sendMessage(ChatColor.LIGHT_PURPLE + "Camera keyframes: " + plugin.frames().size());
                    for (int i=0;i<plugin.frames().frames().size();i++) {
                        var f=plugin.frames().frames().get(i);
                        sender.sendMessage(ChatColor.GRAY + "#" + (i+1) + " " + (f.cut()?ChatColor.GOLD+"CUT":ChatColor.GREEN+"SMOOTH") +
                                ChatColor.GRAY + " - " + String.format("%.1f %.1f %.1f",f.x(),f.y(),f.z()) +
                                (f.text().isEmpty()?"":ChatColor.WHITE+" | Teks ("+(f.typing()?"t":"n")+"): "+f.text()));
                    }
                }
                case "overlay" -> {
                    if (!(sender instanceof Player p)) { sender.sendMessage("Command ini hanya untuk player."); return true; }
                    p.sendMessage(plugin.cinematic().preview(p)
                            ? ChatColor.GREEN + "Tes overlay diputar di layar kamu (resource pack harus aktif)."
                            : ChatColor.YELLOW + "Overlay sedang dipakai, tunggu sebentar.");
                }
                case "preview", "start" -> sender.sendMessage(plugin.message(
                        plugin.cinematic().start(sender instanceof Player p ? p : null) ? "event-started" : "already-running"));
                case "stop" -> sender.sendMessage(plugin.cinematic().stop() ? plugin.message("event-stopped") : ChatColor.YELLOW + "Tidak ada cutscene yang berjalan.");
                case "reload" -> { plugin.reloadConfig(); plugin.frames().load(); if (plugin.crystal().active()) plugin.crystal().spawn(); sender.sendMessage(plugin.message("reloaded")); }
                default -> sender.sendMessage(plugin.message("usage"));
            }
        } catch (NumberFormatException ex) { sender.sendMessage(ChatColor.RED + "Nomor frame harus berupa angka."); }
        catch (Exception ex) { sender.sendMessage(ChatColor.RED + "Gagal: " + ex.getMessage()); plugin.getLogger().warning("Command error: " + ex.getMessage()); }
        return true;
    }

    /** /rc k &lt;angka&gt; &lt;teks&gt; &lt;n|t&gt; (atau /rc frame ...). */
    private void caption(CommandSender sender, String[] args) {
        List<String> words = new ArrayList<>(Arrays.asList(args).subList(1, args.length));
        words.removeIf(String::isEmpty);
        if (words.isEmpty()) {
            sender.sendMessage(ChatColor.RED + "Gunakan: /rc k <angka> <teks> <n|t>, /rc k <angka> <n|t>, atau /rc k <angka> hapus");
            return;
        }
        int n = Integer.parseInt(words.get(0));
        if (n < 1 || n > plugin.frames().size()) {
            sender.sendMessage(ChatColor.RED + "Keyframe #" + n + " tidak ditemukan.");
            return;
        }
        SceneFrameManager.Frame frame = plugin.frames().frames().get(n - 1);
        CaptionText.Input input = CaptionText.input(words.subList(1, words.size()));
        boolean typing = input.typing() == null ? frame.typing() : input.typing();
        String mode = typing ? "mode t (diketik)" : "mode n (fade)";
        switch (input.action()) {
            case SHOW -> sender.sendMessage(frame.text().isEmpty()
                    ? ChatColor.YELLOW + "Keyframe #" + n + " belum punya teks."
                    : ChatColor.GRAY + "Keyframe #" + n + " " + mode + ": " + ChatColor.WHITE + frame.text());
            case REMOVE -> {
                plugin.frames().setText(n, "", false);
                sender.sendMessage(ChatColor.YELLOW + "Teks keyframe #" + n + " dihapus.");
            }
            case MODE -> {
                if (frame.text().isEmpty()) {
                    sender.sendMessage(ChatColor.YELLOW + "Keyframe #" + n + " belum punya teks. Gunakan: /rc k " + n + " <teks> <n|t>");
                    return;
                }
                plugin.frames().setText(n, frame.text(), typing);
                sender.sendMessage(ChatColor.GREEN + "Keyframe #" + n + " sekarang " + mode + ".");
            }
            case TEXT -> {
                plugin.frames().setText(n, input.text(), typing);
                sender.sendMessage(ChatColor.GREEN + "Teks keyframe #" + n + " disimpan, " + mode + ".");
                if (CaptionText.parse(input.text()).replaced)
                    sender.sendMessage(ChatColor.YELLOW + "Catatan: ada karakter yang tidak ada di font, diganti \"?\".");
            }
        }
    }
}
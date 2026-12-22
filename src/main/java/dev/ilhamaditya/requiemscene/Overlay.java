package dev.ilhamaditya.requiemscene;

import net.kyori.adventure.text.Component;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * Letterbox, kelopak mata, dan fade dari TextDisplay hitam di depan kamera (tanpa resource pack).
 * Posisi layar dihitung dari FOV di config, karena server tidak tahu FOV pemain.
 */
final class Overlay {
    private static final float DISTANCE = 0.3f;   // jarak dari mata (blok)
    private static final float WIDTH = 4f;        // cukup untuk layar ultrawide
    private static final float HEIGHT = 4f;
    private static final int[] FEATHER_ALPHA = {204, 153, 102, 51};
    private static final int FEATHERS = FEATHER_ALPHA.length;

    private final RequiemScene plugin;
    private final float half;                     // setengah tinggi layar pada DISTANCE
    private final float edge;                     // tepi dalam letterbox
    private final List<TextDisplay> all = new ArrayList<>();
    private final TextDisplay top, bottom, fader;
    private final TextDisplay[] topFeather = new TextDisplay[FEATHERS], bottomFeather = new TextDisplay[FEATHERS];
    private double closure = -1, fade = -1;

    Overlay(RequiemScene plugin, Location at, double fov, double barSize) {
        this.plugin = plugin;
        half = (float) (DISTANCE * Math.tan(Math.toRadians(Math.max(30, Math.min(110, fov)) / 2)));
        edge = half * (1 - 2 * (float) Math.max(0, Math.min(.4, barSize)));
        top = panel(at);
        bottom = panel(at);
        for (int i = 0; i < FEATHERS; i++) { topFeather[i] = panel(at); bottomFeather[i] = panel(at); }
        fader = panel(at);
    }

    private TextDisplay panel(Location at) {
        TextDisplay display = at.getWorld().spawn(at, TextDisplay.class, e -> {
            e.text(Component.text(" "));
            e.setBillboard(Display.Billboard.FIXED);
            e.setDefaultBackground(false);
            e.setBackgroundColor(Color.fromARGB(255, 0, 0, 0));
            // Harus ikut depth test (bukan see-through): background see-through tidak menulis depth,
            // sehingga air, block display, dan name tag yang digambar belakangan menimpanya.
            e.setSeeThrough(false);
            e.setBrightness(new Display.Brightness(15, 15));
            e.setPersistent(false);
            e.setVisibleByDefault(false);
        });
        all.add(display);
        return display;
    }

    void show(Player p) { all.forEach(d -> p.showEntity(plugin, d)); }
    void hide(Player p) { all.forEach(d -> p.hideEntity(plugin, d)); }
    void remove() { all.forEach(TextDisplay::remove); all.clear(); }

    void update(Location camera, double newClosure, double newFade, int teleportDuration) {
        for (TextDisplay d : all) {
            d.setTeleportDuration(teleportDuration);
            d.teleport(camera);
        }
        if (newClosure != closure) {
            closure = newClosure;
            // Saat tertutup penuh kedua kelopak sedikit tumpang tindih supaya tidak ada celah.
            float inner = (float) (edge * (1 - closure) - half * .03 * closure);
            float strip = half * .025f;
            int strength = (int) Math.round(Math.min(1, closure * 4) * 100);
            place(top, inner, HEIGHT, DISTANCE);
            place(bottom, -inner - HEIGHT, HEIGHT, DISTANCE);
            for (int i = 0; i < FEATHERS; i++) {
                int alpha = FEATHER_ALPHA[i] * strength / 100;
                // Panel transparan disembunyikan supaya tidak menulis depth dan menghilangkan air di belakangnya.
                float size = alpha > 0 ? strip : 0;
                place(topFeather[i], inner - strip * (i + 1), size, DISTANCE + .001f);
                place(bottomFeather[i], -inner + strip * i, size, DISTANCE + .001f);
                color(topFeather[i], alpha);
                color(bottomFeather[i], alpha);
            }
        }
        if (newFade != fade) {
            fade = newFade;
            int alpha = (int) Math.round(fade * 255);
            // Sedikit lebih jauh dari letterbox supaya tidak z-fighting.
            place(fader, -HEIGHT / 2, alpha > 0 ? HEIGHT : 0, DISTANCE + .01f);
            color(fader, alpha);
        }
    }

    private void color(TextDisplay d, int alpha) { d.setBackgroundColor(Color.fromARGB(alpha, 0, 0, 0)); }

    /** Latar teks " " berukuran 0.125 x 0.25 blok, bagian bawahnya di titik translasi. */
    private void place(TextDisplay d, float bottomY, float height, float depth) {
        d.setInterpolationDelay(0);
        // Panel yang baru muncul tidak boleh "tumbuh" dari ukuran nol.
        d.setInterpolationDuration(d == fader ? 0 : 1);
        d.setTransformation(new Transformation(
                new Vector3f(height > 0 ? 0.1f * WIDTH : 0, bottomY, depth),
                new Quaternionf().rotationY((float) Math.PI),   // muka teks menghadap kamera
                new Vector3f(height > 0 ? WIDTH / 0.125f : 0, height / 0.25f, 1f),
                new Quaternionf()));
    }
}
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
    private static final float DISTANCE = 0.3f;
    private static final float WIDTH = 4f;
    private static final float HEIGHT = 4f;
    private static final int[] FEATHER_ALPHA = {170, 80};

    private final RequiemScene plugin;
    private final float half;
    private final float edge;
    private final List<TextDisplay> all = new ArrayList<>();
    private final TextDisplay top, bottom, fader;
    private final TextDisplay[] topFeather = new TextDisplay[2], bottomFeather = new TextDisplay[2];
    private double closure = -1, fade = -1;

    Overlay(RequiemScene plugin, Location at, double fov, double barSize) {
        this.plugin = plugin;
        half = (float) (DISTANCE * Math.tan(Math.toRadians(Math.max(30, Math.min(110, fov)) / 2)));
        edge = half * (1 - 2 * (float) Math.max(0, Math.min(.4, barSize)));
        top = panel(at);
        bottom = panel(at);
        for (int i = 0; i < 2; i++) { topFeather[i] = panel(at); bottomFeather[i] = panel(at); }
        fader = panel(at);
        place(fader, -HEIGHT / 2, HEIGHT);
        color(fader, 0);
    }

    private TextDisplay panel(Location at) {
        TextDisplay display = at.getWorld().spawn(at, TextDisplay.class, e -> {
            e.text(Component.text(" "));
            e.setBillboard(Display.Billboard.FIXED);
            e.setDefaultBackground(false);
            e.setBackgroundColor(Color.fromARGB(255, 0, 0, 0));
            e.setSeeThrough(true);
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
            float inner = (float) (edge * (1 - closure) - half * .03 * closure);
            float strip = half * .05f;
            int strength = (int) Math.round(Math.min(1, closure * 4) * 100);
            place(top, inner, HEIGHT);
            place(bottom, -inner - HEIGHT, HEIGHT);
            for (int i = 0; i < 2; i++) {
                place(topFeather[i], inner - strip * (i + 1), strip);
                place(bottomFeather[i], -inner + strip * i, strip);
                color(topFeather[i], FEATHER_ALPHA[i] * strength / 100);
                color(bottomFeather[i], FEATHER_ALPHA[i] * strength / 100);
            }
        }
        if (newFade != fade) {
            fade = newFade;
            color(fader, (int) Math.round(fade * 255));
        }
    }

    private void color(TextDisplay d, int alpha) { d.setBackgroundColor(Color.fromARGB(alpha, 0, 0, 0)); }

    private void place(TextDisplay d, float bottomY, float height) {
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(1);
        d.setTransformation(new Transformation(
                new Vector3f(0.1f * WIDTH, bottomY, DISTANCE),
                new Quaternionf().rotationY((float) Math.PI),
                new Vector3f(WIDTH / 0.125f, height / 0.25f, 1f),
                new Quaternionf()));
    }
}
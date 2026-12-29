# RequiemScene

Replay-style editable cinematic camera for Paper 1.21.11 / Java 21.

## Dependencies
- Paper 1.21.11
- Players on Minecraft Java 1.21.11 with the RequiemScene resource pack (`resourcepack/`)
- No other plugins

## Build
`mvn clean package`

The plugin JAR is generated in `target/RequiemScene-1.4.0.jar`.

## Install
1. Put RequiemScene in the server's `plugins` folder.
2. Give players the resource pack (see below).
3. Restart the server.
4. Set the crystal location with `/rc set`, then use `/rc spawn`.

### Resource pack
Zip the **contents** of `resourcepack/`, so that `pack.mcmeta` sits at the root of the zip. Then pick one:

- Upload the zip somewhere with a direct download link and set `resource-pack.url` (and `resource-pack.sha1`) in `config.yml`. The plugin sends it to players when they join.
- Or use `resource-pack=` in `server.properties`.

The pack is added next to other server packs. After changing the URL, players need to rejoin.

Test it first with `/rc overlay`: it plays the blink, letterbox, sample subtitles (mode n and t) and fade on your screen only.

## Camera editing
The camera path is saved automatically in `plugins/RequiemScene/config.yml` under `scene.frames`.

- `/rc wand` — gives all wands: Stick (smooth keyframe), Blaze Rod (CUT keyframe: the camera jumps instantly) and Breeze Rod (Camera Aim).
- `/rc show <on|off>` — shows armor stands for keyframes and camera points, plus a particle arrow for each keyframe's view direction (green = smooth, orange = CUT, pink = linked to a point). Per player. Hidden during cutscenes, and an armor stand is hidden while it is right in front of your eyes.
- `/rc point add` — adds a camera point at your eye position (no limit). Also `/rc point list`, `/rc point move <number>`, `/rc point remove <number|all>`.
- Camera Aim wand: right-click a keyframe armor stand, then left-click a camera point armor stand. The keyframe now faces that point. Sneak + right-click a keyframe unlinks it. Aiming from a distance (up to 48 blocks) works too. If two consecutive smooth keyframes share a point, the camera stays locked on it while moving.
- `/rc frames` — lists saved keyframes and their type.
- `/rc remove frame <number>` — removes a keyframe. The remaining frames are automatically renumbered.
- `/rc k <number> <text> <n|t>` — sets the subtitle of a keyframe (see below).
- `/rc preview` — plays the camera path for everyone online.
- `/rc overlay` — tests the screen overlay on your own screen without moving the camera.
- `/rc stop` — stops playback and restores players.
- `/rc reload` — reloads configuration and saved keyframes.

### Suggested workflow
1. `/rc wand`, then `/rc show on`.
2. Fly to each camera position and click with the Stick (or Blaze Rod for a cut).
3. Fly to what the camera should look at and run `/rc point add`.
4. With the Breeze Rod, right-click a keyframe, then left-click the point.
5. Play it with `/rc preview`.

Keyframes store your eye location, yaw and pitch. The time between frames is `cutscene.seconds-per-frame` (default 3 seconds).

## Eternal Crystal
- `/rc spawn <block>` or `/rc spawn <item>`, `/rc spawn item <material>` (block shown as an item), `/rc spawn hand` (the held item, including custom models).
- `crystal.lightning` in `config.yml`: visual-only lightning around the crystal location during cutscenes, with start delay, interval, radius and on/off.
- `crystal.particles` in `config.yml`: a list of particle effects with shape `random`, `ring`, `spiral` or `sphere`.

## Keyframe subtitles (teks di letterbox)
Each keyframe can show a subtitle on the letterbox, in the style of Wuthering Waves cutscenes.

| Command | Hasil |
| --- | --- |
| `/rc k 1 Halo semuanya n` | keyframe 1: teks muncul fade in, lalu fade out |
| `/rc k 2 Rover\|Kita sudah sampai. t` | keyframe 2: nama "Rover" emas, dialog diketik, lalu fade out |
| `/rc k 2 n` / `/rc k 2 t` | ganti mode saja |
| `/rc k 2` | lihat teks keyframe 2 |
| `/rc k 2 hapus` | hapus teks |

`n` or `t` may also come first (`/rc k 1 t Halo`). Without it, new text uses mode `n`.

Formatting inside the text:
- `Nama|Dialog`: gold speaker name above the dialog. The name appears at once; only the dialog is typed.
- `\n`: a new line. Long lines wrap by themselves.
- `&0`-`&f`, `&#RRGGBB`: colour. `&l` bold, `&o` italic, `&k` obfuscated, `&r` reset.

In `config.yml`, add `text` and `mode` to a keyframe under `scene.frames`, then `/rc reload`. Keep the quotes around the text:

```yaml
scene:
  frames:
  - world: world
    # x, y, z, yaw, pitch, cut ...
    text: "Rover|Kita sudah sampai."
    mode: t
```

Timing and look, under `cutscene`:

| Key | Default | Meaning |
| --- | --- | --- |
| `caption-seconds` | `3.0` | time the text stays after it has fully appeared; `0` = until the next text |
| `caption-fade-ticks` | `10` | length of fade in and fade out |
| `typing-speed` | `30` | characters per second in mode `t` |
| `caption-size` | `medium` | `small`, `medium`, `large` |
| `caption-position` | `bottom` | `bottom` (on the bottom bar), `above` (just above it), `top` (on the top bar) |

If the next keyframe's text arrives early, the current one is sped up so it can still fade out. At the end of a shot the camera waits until the text has finished.

## Cinematic overlay
Letterbox, blinking eyelids and the final fade are drawn on the HUD. The plugin sends a title holding one glyph from the pack, and the pack's `rendertype_text` core shader stretches it over the screen.

- FOV, GUI scale and resolution do not change it. Bar thickness is `cutscene.overlay.letterbox-size`, set on the server only.
- Subtitles use their own smooth font (Source Sans 3, see `resourcepack/LICENSE-font.txt`), drawn in screen coordinates like the bars. `tools/generate_caption_font.py` rebuilds it.
- F1 (hide HUD) also hides the overlay.
- The shader is made for 1.21.11 only. Another pack that replaces `rendertype_text` will conflict.
- Java Edition only. Bedrock players through Geyser do not get the overlay.
- Mobile Java launchers depend on their renderer for shader support, so test with `/rc overlay`.

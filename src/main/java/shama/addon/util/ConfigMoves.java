package shama.addon.util;

import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtList;
import shama.addon.ShamaAddon;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;

/**
 * Carries saved settings over when a module becomes part of another one.
 *
 * Meteor stores settings by module, group and name, and quietly drops the ones it does not recognise. This runs before
 * Meteor reads its files and rewrites the entries of merged modules under their new home, along with whether they were
 * on. The file is copied first, and once the old entries are gone there is nothing left to do.
 */
public final class ConfigMoves {
    private ConfigMoves() {}

    /**
     * @param from    the module that was merged
     * @param to      the module it lives in now
     * @param master  the setting that switches it on there
     * @param key     the setting that holds its keybind there, or null
     * @param quiet   settings of the new home to switch off when only the merged module was in use
     * @param renamed old setting name to new one; an empty name leaves the setting behind
     */
    private record Move(String from, String to, String master, String key, List<String> quiet, Map<String, String> renamed) {}

    private static final List<Move> MOVES = List.of(
        new Move("sus-chunk-finder++", "chunk-finder++", null, null, List.of("main-finder", "chunk-scanner", "was-active"), Map.ofEntries(
            Map.entry("main-finder", "sus-chunks"), Map.entry("chat", "sus-chat"), Map.entry("chunk-delay", "sus-chunk-delay"),
            Map.entry("custom-thresholds", "sus-custom-thresholds"), Map.entry("fill-color", "sus-fill-color"), Map.entry("line-color", "sus-line-color"),
            Map.entry("min-column-height", "sus-min-column-height"), Map.entry("range", "sus-range"), Map.entry("scan-rate", "sus-scan-rate"),
            Map.entry("scan-zone-size", "sus-zone-size"), Map.entry("sensitivity", "sus-sensitivity"), Map.entry("shape-mode", "sus-shape-mode"),
            Map.entry("tracers", "sus-chunk-tracers"), Map.entry("instant-threshold", ""), Map.entry("instant-run", ""))),
        new Move("loaded-region-finder++", "active-chunk-detector++", "loaded-regions", null, List.of(), Map.of(
            "box-y", "region-box-y", "min-loaded-chunks", "")),
        new Move("render-method++", "anti-anti-esp++", "render-method", null, List.of(), Map.of("manual", "refresh-manual")),
        new Move("chunk-reloader++", "anti-anti-esp++", "chunk-reload", "chunk-reload-key", List.of(), Map.of(
            "method", "reload-method", "auto-disable", "reload-auto-disable", "client-reload", "client-redraw", "chat", "reload-chat", "loop", "reload-loop",
            "delay-ticks", "reload-delay-ticks", "random-jitter", "reload-random-jitter", "loop-cooldown", "reload-loop-cooldown")),
        new Move("y-level-spoof++", "anti-anti-esp++", "y-level-spoof (risky)", "y-level-spoof-key", List.of(), Map.of(
            "timing", "spoof-timing", "pattern", "spoof-pattern", "y-level", "spoof-y-level", "spread", "spoof-spread", "packets", "spoof-packets")),
        new Move("block-entity-debug++", "anti-anti-esp++", "block-entity-finder", null, List.of(), Map.of(
            "chat", "be-chat", "render-distance", "be-render-distance", "tracers", "be-tracers", "shape-mode", "be-shape-mode", "fill-color", "be-fill-color",
            "line-color", "be-line-color", "tracer-color", "be-tracer-color", "box-y", "be-box-y", "box-distance", "be-box-distance", "box-color", "be-box-color"))
    );

    /** The settings Meteor is about to read, and the ones in every saved profile. */
    public static void run() {
        move(new File(MeteorClient.FOLDER, "modules.nbt"));
        File[] profiles = new File(MeteorClient.FOLDER, "profiles").listFiles(File::isDirectory);
        if (profiles != null) for (File profile : profiles) move(new File(profile, "modules.nbt"));
    }

    public static void move(File file) {
        if (!file.isFile()) return;
        try {
            NbtCompound root = NbtIo.read(file.toPath());
            if (root == null) return;
            NbtList modules = root.getListOrEmpty("modules");
            boolean changed = false;
            for (Move m : MOVES) changed |= move(modules, m);
            if (!changed) return;
            Files.copy(file.toPath(), new File(file.getParentFile(), "modules.nbt.before-merge").toPath(), StandardCopyOption.REPLACE_EXISTING);
            NbtIo.write(root, file.toPath());
            ShamaAddon.LOG.info("Moved the settings of merged modules in {}", file);
        } catch (Exception e) {
            ShamaAddon.LOG.warn("Could not move the settings of merged modules in {}", file, e);
        }
    }

    private static boolean move(NbtList modules, Move m) {
        int at = find(modules, m.from());
        if (at < 0) return false;
        NbtCompound old = modules.getCompoundOrEmpty(at);
        modules.remove(at);
        Module home = Modules.get().get(m.to());
        if (home == null) return true;

        int to = find(modules, m.to());
        NbtCompound target = to >= 0 ? modules.getCompoundOrEmpty(to) : new NbtCompound();
        if (to < 0) { target.putString("name", m.to()); modules.add(target); }

        for (var group : old.getCompoundOrEmpty("settings").getListOrEmpty("groups")) {
            if (!(group instanceof NbtCompound g)) continue;
            for (var setting : g.getListOrEmpty("settings")) {
                if (!(setting instanceof NbtCompound s)) continue;
                String name = s.getString("name", "");
                String now = m.renamed().getOrDefault(name, name);
                if (now.isEmpty()) continue;
                NbtCompound copy = s.copy();
                copy.putString("name", now);
                put(target, home, now, copy);
            }
        }

        boolean wasOn = old.getBoolean("active", false), isOn = target.getBoolean("active", false);
        if (m.master() != null) put(target, home, m.master(), bool(m.master(), wasOn));
        else if (!wasOn && isOn) {
            // several switches of its own, all of them off while the module was off
            for (String s : List.of("sus-chunks", "sus-finder", "better-sus-chunk")) put(target, home, s, bool(s, false));
        }
        if (wasOn && !isOn) {
            target.putBoolean("active", true);
            for (String s : m.quiet()) put(target, home, s, bool(s, false));
        }
        if (m.key() != null && old.contains("keybind")) {
            NbtCompound key = new NbtCompound();
            key.putString("name", m.key());
            key.put("value", old.getCompoundOrEmpty("keybind").copy());
            put(target, home, m.key(), key);
        }
        return true;
    }

    private static NbtCompound bool(String name, boolean value) {
        NbtCompound tag = new NbtCompound();
        tag.putString("name", name);
        tag.putBoolean("value", value);
        return tag;
    }

    /** Put one saved setting into the group it belongs to in its new home. */
    private static void put(NbtCompound target, Module home, String name, NbtCompound value) {
        SettingGroup group = groupOf(home, name);
        if (group == null) return;
        NbtCompound settings = child(target, "settings");
        NbtList groups = list(settings, "groups");
        int g = find(groups, group.name);
        NbtCompound tag = g >= 0 ? groups.getCompoundOrEmpty(g) : new NbtCompound();
        if (g < 0) {
            tag.putString("name", group.name);
            tag.putBoolean("sectionExpanded", group.sectionExpanded);
            groups.add(tag);
        }
        NbtList saved = list(tag, "settings");
        int s = find(saved, name);
        if (s >= 0) saved.remove(s);
        saved.add(value);
    }

    private static SettingGroup groupOf(Module home, String name) {
        for (SettingGroup group : home.settings) for (Setting<?> setting : group) if (setting.name.equals(name)) return group;
        return null;
    }

    private static int find(NbtList list, String name) {
        for (int i = 0; i < list.size(); i++) if (list.getCompoundOrEmpty(i).getString("name", "").equals(name)) return i;
        return -1;
    }

    private static NbtCompound child(NbtCompound parent, String name) {
        if (!parent.contains(name)) parent.put(name, new NbtCompound());
        return parent.getCompoundOrEmpty(name);
    }

    private static NbtList list(NbtCompound parent, String name) {
        if (!parent.contains(name)) parent.put(name, new NbtList());
        return parent.getListOrEmpty(name);
    }
}

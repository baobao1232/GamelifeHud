package io.github.nacvark.hudengine.paper;

import ai.resourcepack.dialogs.api.DialogEngine;
import ai.resourcepack.dialogs.core.Engine;
import ai.resourcepack.dialogs.core.command.AdminCommand;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.server.PluginDisableEvent;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * The forked Dialog Engine runs INSIDE GamelifeHUD's plugin and classloader.
 * It does not require DialogEngine.jar, and its drawn resources are combined
 * with the HUD resource pack before GamelifeHUD publishes it.
 *
 * GPL-3.0 Dialog Engine source: https://github.com/baobao1232/dialog-engine
 */
final class EmbeddedDialogs implements Listener {
    private final HudEnginePlugin owner;
    private final Engine engine;

    private EmbeddedDialogs(HudEnginePlugin owner, Engine engine) {
        this.owner = owner;
        this.engine = engine;
    }

    static EmbeddedDialogs start(HudEnginePlugin owner) {
        try {
            // The upstream DialogEnginePlugin initializes this shared Drawn
            // runtime before constructing Engine. Our embedded entry point
            // must do the same, otherwise glyph/item rendering is incomplete.
            ai.resourcepack.dialogs.libs.dialogruntime.DialogHost.configure(
                    owner.getLogger(), "",
                    ai.resourcepack.dialogs.core.drawn.DrawnRuntime::headsSupported,
                    () -> org.bukkit.attribute.Attribute.MAX_HEALTH);
            Engine engine = new Engine(owner);
            String clicks = engine.listenForClicks();
            if (clicks == null) {
                owner.getLogger().severe("Dialog Engine yêu cầu Minecraft 1.21.7 trở lên.");
                engine.shutdown();
                return null;
            }
            // Engine.load disables independent DialogEngine pack delivery when
            // hosted by GamelifeHUD. The drawn assets go in HUDEngine.zip only.
            installStarterDialog(owner);
            engine.load();
            EmbeddedDialogs runtime = new EmbeddedDialogs(owner, engine);
            DialogEngine.set(engine);
            owner.getServer().getPluginManager().registerEvents(runtime, owner);

            PluginCommand click = owner.getCommand("dialogclick");
            if (click != null) {
                click.setExecutor((sender, command, alias, args) -> {
                    if (sender instanceof Player player) engine.drawnClick(player, args);
                    return true;
                });
                click.setTabCompleter((sender, command, alias, args) -> java.util.List.of());
            }
            PluginCommand adminCommand = owner.getCommand("dialogengine");
            if (adminCommand != null) {
                AdminCommand admin = new AdminCommand(engine);
                adminCommand.setExecutor((sender, command, alias, args) -> {
                    if (args.length > 0 && args[0].equalsIgnoreCase("create")) {
                        if (!sender.hasPermission("dialogengine.edit") || !sender.hasPermission("gamelifeshop.admin")) {
                            sender.sendMessage("Bạn không có quyền tạo cửa hàng.");
                            return true;
                        }
                        if (args.length != 2 || !args[1].matches("[a-z0-9_-]{1,32}")) {
                            sender.sendMessage("Cách dùng: /de create <ten> (a-z, 0-9, _ và -)");
                            return true;
                        }
                        return owner.getServer().dispatchCommand(sender, "gamelifehud:shop create " + args[1]);
                    }
                    return admin.onCommand(sender, command, alias, args);
                });
                adminCommand.setTabCompleter((sender, command, alias, args) -> {
                    var suggestions = new java.util.ArrayList<String>();
                    var original = admin.onTabComplete(sender, command, alias, args);
                    if (original != null) suggestions.addAll(original);
                    if (args.length == 1 && sender.hasPermission("dialogengine.edit") && sender.hasPermission("gamelifeshop.admin") && "create".startsWith(args[0].toLowerCase(java.util.Locale.ROOT))) suggestions.add("create");
                    return suggestions;
                });
            }
            owner.getLogger().info("Embedded Dialog Engine active (" + clicks
                    + "); no external DialogEngine.jar, one GamelifeHUD pack.");
            return runtime;
        } catch (Exception | LinkageError ex) {
            owner.getLogger().log(java.util.logging.Level.SEVERE, "Không thể khởi động Dialog Engine tích hợp", ex);
            DialogEngine.set(null);
            return null;
        }
    }

    private static void installStarterDialog(HudEnginePlugin owner) throws IOException {
        Path root = owner.getDataFolder().toPath().resolve("drawn").resolve("samples");
        Path marker = owner.getDataFolder().toPath().resolve(".starter-dialog-installed");
        Path picker = owner.getDataFolder().toPath().resolve("dialogs/samples/drawn.yml");
        if (!Files.exists(picker)) {
            Files.createDirectories(picker.getParent());
            try (var in = owner.getResource("dialogs/samples/drawn.yml")) {
                if (in == null) throw new IOException("Thiếu Dialog chọn người chơi mẫu");
                Files.copy(in, picker);
            }
        }
        if (Files.exists(marker)) return;
        try (var list = owner.getResource("drawn/samples/files.txt")) {
            if (list == null) throw new IOException("Bundled drawn sample manifest missing");
            for (String line : new String(list.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                String name = line.trim();
                if (!name.startsWith("punish/")) continue;
                Path target = root.resolve(name).normalize();
                if (!target.startsWith(root) || Files.exists(target)) continue;
                try (var in = owner.getResource("drawn/samples/" + name)) {
                    if (in == null) throw new IOException("Missing bundled sample: " + name);
                    Files.createDirectories(target.getParent());
                    Files.copy(in, target);
                }
            }
        }
        Files.writeString(marker, "samples:punish");
        owner.getLogger().info("Đã cài Dialog mẫu: samples:punish");
    }

    void close(Player player) {
        engine.close(player);
    }

    void reload() {
        engine.load();
    }

    void stop() {
        engine.shutdown();
        DialogEngine.set(null);
    }

    /**
     * Merge a drawn dialog's resource pack into the freshly staged HUD pack.
     * HUD's own metadata and graphics are preserved, with font glyph providers
     * and format overlays merged. Identical files are deduplicated.
     */
    void mergeInto(Path hudZip) throws IOException {
        byte[] drawnZip = engine.drawnPack.packBytes();
        if (drawnZip == null || drawnZip.length == 0) return;

        Map<String, byte[]> hud = readZip(Files.readAllBytes(hudZip));
        Map<String, byte[]> drawn = readZip(drawnZip);
        int conflicts = 0;
        for (var entry : drawn.entrySet()) {
            String path = entry.getKey();
            byte[] current = hud.get(path);
            if (current == null) {
                hud.put(path, entry.getValue());
            } else if (!Arrays.equals(current, entry.getValue())) {
                if (path.equals("pack.mcmeta")) {
                    hud.put(path, mergeMetadata(current, entry.getValue()));
                } else if (path.matches("assets/[^/]+/font/[^/]+\\.json")) {
                    hud.put(path, mergeFont(current, entry.getValue()));
                } else {
                    // A duplicate shader or sprite can affect HUD rendering.
                    // Preserve the original until it can be merged explicitly;
                    // report it rather than silently replacing the HUD asset.
                    conflicts++;
                    owner.getLogger().warning("Trùng tài nguyên Dialog (giữ tài nguyên HUD): " + path);
                }
            }
        }
        Path tmp = hudZip.resolveSibling(hudZip.getFileName() + ".merged");
        try {
            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(tmp))) {
                for (var entry : hud.entrySet()) {
                    ZipEntry file = new ZipEntry(entry.getKey());
                    file.setTime(0L);
                    zip.putNextEntry(file);
                    zip.write(entry.getValue());
                    zip.closeEntry();
                }
            }
            Files.move(tmp, hudZip, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
        }
        owner.getLogger().info("Merged drawn Dialog resources into one HUD pack ("
                + drawn.size() + " files, " + conflicts + " conflicting paths).");
    }

    private static Map<String, byte[]> readZip(byte[] bytes) throws IOException {
        Map<String, byte[]> files = new TreeMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            for (ZipEntry next; (next = zip.getNextEntry()) != null;) {
                if (next.isDirectory()) continue;
                if (next.getName().startsWith("/") || next.getName().contains("..")
                        || next.getName().contains("\\")) {
                    throw new IOException("Unsafe resource pack path: " + next.getName());
                }
                byte[] content = zip.readAllBytes();
                if (content.length > 32 * 1024 * 1024) {
                    throw new IOException("Oversized pack entry: " + next.getName());
                }
                files.put(next.getName(), content);
            }
        }
        return files;
    }

    private static byte[] mergeFont(byte[] ours, byte[] theirs) throws IOException {
        try {
            JsonObject base = JsonParser.parseString(new String(ours, StandardCharsets.UTF_8)).getAsJsonObject();
            JsonObject extra = JsonParser.parseString(new String(theirs, StandardCharsets.UTF_8)).getAsJsonObject();
            JsonArray a = base.getAsJsonArray("providers");
            JsonArray b = extra.getAsJsonArray("providers");
            if (a == null || b == null) throw new IllegalStateException("font lacks providers");
            for (JsonElement item : b) if (!a.contains(item)) a.add(item.deepCopy());
            return base.toString().getBytes(StandardCharsets.UTF_8);
        } catch (RuntimeException invalid) {
            throw new IOException("Cannot merge HUD/Dialog font definitions", invalid);
        }
    }

    private static byte[] mergeMetadata(byte[] ours, byte[] theirs) throws IOException {
        try {
            JsonObject base = JsonParser.parseString(new String(ours, StandardCharsets.UTF_8)).getAsJsonObject();
            JsonObject extra = JsonParser.parseString(new String(theirs, StandardCharsets.UTF_8)).getAsJsonObject();
            if (extra.has("overlays")) {
                JsonObject overlays = base.has("overlays") ? base.getAsJsonObject("overlays") : new JsonObject();
                JsonArray entries = overlays.has("entries") ? overlays.getAsJsonArray("entries") : new JsonArray();
                for (JsonElement e : extra.getAsJsonObject("overlays").getAsJsonArray("entries")) {
                    if (!entries.contains(e)) entries.add(e.deepCopy());
                }
                overlays.add("entries", entries);
                base.add("overlays", overlays);
            }
            return base.toString().getBytes(StandardCharsets.UTF_8);
        } catch (RuntimeException invalid) {
            throw new IOException("Cannot merge HUD/Dialog pack metadata", invalid);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void preLogin(org.bukkit.event.player.AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() == org.bukkit.event.player.AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            engine.quick.prepare(event.getUniqueId(), event.getName());
        }
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        engine.forget(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void inventory(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player player) engine.otherScreen(player);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void death(PlayerDeathEvent event) {
        engine.otherScreen(event.getEntity());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void world(PlayerChangedWorldEvent event) {
        engine.otherScreen(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void teleport(PlayerTeleportEvent event) {
        if (event.getTo() != null && event.getFrom().getWorld() != event.getTo().getWorld()) {
            engine.otherScreen(event.getPlayer());
        }
    }

    @EventHandler
    public void pluginDisable(PluginDisableEvent event) {
        if (event.getPlugin() != owner) engine.unregister(event.getPlugin());
    }
}

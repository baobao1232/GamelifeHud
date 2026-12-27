package io.github.nacvark.hudengine.paper;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import io.github.nacvark.hudengine.api.HudEngine;
import com.gamelife.healthbar.HealthBarService;
import com.gamelife.shop.ShopService;
import com.gamelife.healthbar.HealthBarAssets;
import io.github.nacvark.hudengine.api.event.HudsReloadedEvent;
import io.github.nacvark.hudengine.core.compile.Encoding;
import io.github.nacvark.hudengine.core.compile.HudPackCompiler;
import io.github.nacvark.hudengine.core.compile.VanillaHud;
import io.github.nacvark.hudengine.core.model.Compiled;
import io.github.nacvark.hudengine.core.model.ConfigurationException;
import net.kyori.adventure.text.Component;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.Locale;
import org.bukkit.entity.EntityType;

/**
 * Plugin entry point.
 *
 * Everything the engine needs lives in the plugin's own data folder: {@code huds/},
 * {@code layouts/}, {@code images/}, {@code texts/}, {@code heads/}, {@code compasses/},
 * {@code points/}, plus {@code assets/} and {@code fonts/}. Compiler output goes to {@code build/},
 * which is safe to delete and safe to leave out of version control.
 */
public final class HudEnginePlugin extends JavaPlugin {

    private static final String PACK_NAME = "HUDEngine.zip";

    private PluginLogger log;
    private Messages messages;
    private ValueRegistry values;
    private PlaceholderApiBridge placeholderApi;
    private CompassPoints compass;
    private SkinFaces skins;
    private HudService service;
    private PackDelivery delivery;
    private vn.gamelife.ui.GamelifeUI canvasUI;
    private ShopService shopService;
    private ItemModelManager itemModels;
    private BbModelManager bbModels;
    private BbModelRuntime bbModelRuntime;
    private MobBarService mobBarService;
    private HealthBarService kongHealthBars;
    private HudPackCompiler.MobBars lastMobBars;
    /** Where the last successful compile wrote the pack, so delivery can pick it up after a reload. */
    private Path lastPack;
    private boolean lastReloadSuccessful;

    @Override
    public void onEnable() {
        log = new PluginLogger(getComponentLogger());
        saveDefaultConfig();
        migrateStudioConfig();
        messages = Messages.load(this, getConfig().getString("language", "en"));

        if (!getConfig().getBoolean("enabled", true)) {
            log.info(messages.plain("console.disabled"));
            return;
        }
        // The TTF rasteriser goes through AWT, which must not try to reach a display on a server.
        System.setProperty("java.awt.headless", "true");
        try {
            Path itemAssets = dataFolder().resolve("item-model-assets").resolve("assets").resolve("gamelife");
            Files.createDirectories(itemAssets.resolve("items"));
            Files.createDirectories(itemAssets.resolve("models"));
            Files.createDirectories(itemAssets.resolve("textures"));
        } catch (IOException ex) {
            getLogger().log(java.util.logging.Level.WARNING, "Could not create item-model asset folders", ex);
        }

        if (getConfig().getBoolean("starter-hud", true)) {
            StarterHud.installIfMissing(this, dataFolder(), log, messages);
        }

        // Registered before anything can fail, so a server whose config does not compile can still
        // run /hudengine reload after fixing it instead of having to restart.
        registerCommand();
        canvasUI = new vn.gamelife.ui.GamelifeUI(this, () -> {reload();return lastReloadSuccessful;});
        try { canvasUI.start(); } catch(java.io.IOException ex) { getLogger().log(java.util.logging.Level.SEVERE,"Canvas UI startup failed",ex); return; }
        itemModels = new ItemModelManager(this);
        itemModels.start();
        bbModels = new BbModelManager(this, itemModels);
        bbModels.reload();
        bbModelRuntime = new BbModelRuntime(this, bbModels);
        bbModelRuntime.start();
        var glmodelCommand = getCommand("glmodel");
        if (glmodelCommand != null) {
            glmodelCommand.setExecutor(bbModels);
            glmodelCommand.setTabCompleter(bbModels);
        }
        var gluiCommand = getCommand("glui");
        if (gluiCommand != null) gluiCommand.setExecutor((sender, command, label, args) -> {
            if (itemModels.handle(sender, args)) return true;
            return canvasUI.onCommand(sender, command, label, args);
        });
        shopService = new ShopService(this,canvasUI);
        shopService.start();

        Compiled.Pack pack;
        try {
            pack = compile();
        } catch (ConfigurationException e) {
            // The individual problems were logged as they were found, and a stack trace would only
            // bury them: a typo in a YAML file is not a fault in the engine.
            log.error(messages.plain("console.compile-failed"), null);
            return;
        } catch (Exception e) {
            log.error(messages.plain("console.compile-failed"), e);
            return;
        }
        if (pack.huds().isEmpty()) {
            log.warn(messages.plain("console.no-huds"));
        }

        startEngine(pack);
    }

    /**
     * Brings the runtime up around a freshly compiled model.
     *
     * Also reached from {@link #reload()} when the first compile failed, so that fixing a broken
     * config and reloading actually starts the engine rather than needing a restart.
     */
    private void startEngine(Compiled.Pack pack) {
        compass = new CompassPoints(log, messages);
        applyCompassSettings();

        placeholderApi = PlaceholderApiBridge.detect(log, messages);
        values = new ValueRegistry(placeholderApi);
        skins = new SkinFaces(this, log, messages,
                getConfig().getBoolean("skins.enabled", true),
                Duration.ofSeconds(getConfig().getLong("skins.timeout-seconds", 5)));

        service = new HudService(this, log, messages, skins, values, compass,
                RunStyler.create(log, messages),
                pack, defaultHuds(pack),
                getConfig().getInt("huds.tick-period", 2),
                getConfig().getBoolean("huds.disable-for-bedrock", true));
        service.start();
        mobBarService = new MobBarService(this, log);
        mobBarService.start();
        kongHealthBars = new HealthBarService(this);
        kongHealthBars.start();
        applyMobBars();

        delivery = PackDelivery.create(this, log, messages, getConfig());
        if (delivery != null) {
            delivery.publish(lastPack);
            delivery.start();
        }

        // Registered only once compilation succeeded, so HudEngineProvider.find() being empty is a
        // reliable signal that the engine is not usable rather than merely late.
        getServer().getServicesManager()
                .register(HudEngine.class, new HudEngineImpl(this), this, ServicePriority.Normal);

        Metrics.start(this, () -> pack, placeholderApi.available());

        log.info(messages.plain("console.running", "huds", Messages.list(service.availableHuds())));
    }

    private void registerCommand() {
        HudCommand command = new HudCommand(this, messages);
        var registered = getCommand("hudengine");
        if (registered != null) {
            registered.setExecutor(command);
            registered.setTabCompleter(command);
        }
        var ghb = getCommand("gamelifehealthbar");
        if (ghb != null) {
            ghb.setExecutor((sender, cmd, label, args) -> {
                if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
                    if (!sender.hasPermission("gamelifehealthbar.admin")) {
                        sender.sendMessage(Component.text("Bạn không có quyền dùng lệnh này."));
                        return true;
                    }
                    reload().forEach(sender::sendMessage);
                    return true;
                }
                sender.sendMessage(Component.text("Sử dụng: /ghb reload"));
                return true;
            });
        }
    }

    @Override
    public void onDisable() {
        if (bbModelRuntime != null) bbModelRuntime.stop();
        if (shopService != null) shopService.stop();
        if (canvasUI != null) canvasUI.stop();
        if (delivery != null) {
            delivery.stop();
        }
        if (service != null) {
            service.stop();
        }
        if (skins != null) {
            skins.shutdown();
        }
        if (mobBarService != null) {
            mobBarService.stop();
        }
        if (kongHealthBars != null) {
            kongHealthBars.stop();
        }
    }

    public vn.gamelife.ui.GamelifeUI canvasUI() { return canvasUI; }

    /* ---------------- accessors ---------------- */

    /** The live HUD runtime, or null when the engine failed to start. */
    public HudService service() {
        return service;
    }

    /** Resource-pack delivery, or null when automatic delivery is disabled. */
    PackDelivery delivery() {
        return delivery;
    }

    /** Where other plugins publish values for HUD patterns. */
    public ValueRegistry values() {
        return values;
    }

    /** PlaceholderAPI bridge for the Studio's live expansion browser. */
    PlaceholderApiBridge placeholderApi() {
        return placeholderApi;
    }

    /** Fixed and moving compass points. */
    public CompassPoints compass() {
        return compass;
    }

    /* ---------------- compilation ---------------- */

    /**
     * Recompiles the configuration in place.
     *
     * The model is swapped live, so text and positions update at once. Clients only see new
     * textures, fonts or glyph positions after they receive the pack again, which means a reconnect.
     *
     * @return lines to show whoever asked for the reload
     */
    public List<Component> reload() {
        lastReloadSuccessful=false;
        reloadConfig();
        migrateStudioConfig();
        messages = Messages.load(this, getConfig().getString("language", "en"));
        if (compass != null) {
            applyCompassSettings();
        }
        try {
            if (shopService != null) shopService.reload();
            Compiled.Pack pack = compile();
            if (service == null) {
                // The engine never started, so this reload is what brings it up.
                startEngine(pack);
                lastReloadSuccessful=true;
                return List.of(messages.prefixed("command.reloaded"));
            }
            service.swap(pack, defaultHuds(pack));
            if (kongHealthBars != null) kongHealthBars.reloadSettings();
            applyMobBars();
            // Re-read delivery settings on reload, including recovery from a failed host startup.
            if (delivery != null) {
                delivery.stop();
                delivery = null;
            }
            delivery = PackDelivery.create(this, log, messages, getConfig());
            if (delivery != null) {
                delivery.start();
                delivery.publish(lastPack);
            } else {
                log.warn("Resource pack delivery is disabled or failed to start; pack was built but not sent.");
            }
            getServer().getPluginManager().callEvent(new HudsReloadedEvent(service.availableHuds()));
            lastReloadSuccessful=true;
            return List.of(messages.prefixed("command.reloaded"));
        } catch (ConfigurationException e) {
            log.error(messages.plain("console.reload-failed"), null);
            return List.of(messages.prefixed("command.reload-error",
                    "error", e.getMessage() + ". See the console for what to fix."));
        } catch (Exception e) {
            log.error(messages.plain("console.reload-failed"), e);
            return List.of(messages.prefixed("command.reload-error", "error", String.valueOf(e.getMessage())));
        }
    }

    /** Add missing Studio settings without replacing any existing server settings. */
    private void migrateStudioConfig() {
        FileConfiguration config = getConfig();
        boolean changed = false;
        if (!config.contains("studio.enabled", true)) {
            config.set("studio.enabled", false);
            changed = true;
        }
        if (!config.contains("studio.allow-insecure-http", true)) {
            config.set("studio.allow-insecure-http", false);
            changed = true;
        }
        String token = config.getString("studio.token", "");
        if (token == null || token.isBlank()) {
            byte[] secret = new byte[32];
            new java.security.SecureRandom().nextBytes(secret);
            config.set("studio.token", java.util.HexFormat.of().formatHex(secret));
            changed = true;
        }
        if (changed) {
            Path file = dataFolder().resolve("config.yml");
            try {
                Path backup = dataFolder().resolve("config.yml.before-studio");
                if (Files.isRegularFile(file) && Files.notExists(backup)) Files.copy(file, backup);
                Path temp = Files.createTempFile(dataFolder(), ".studio-config-", ".tmp");
                try {
                    config.save(temp.toFile());
                    try { Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
                    catch (java.nio.file.AtomicMoveNotSupportedException ex) { Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING); }
                } finally { Files.deleteIfExists(temp); }
                getLogger().info("Studio config migrated. Unique token saved in config.yml; enable Studio explicitly when needed.");
            } catch (java.io.IOException ex) {
                getLogger().log(java.util.logging.Level.WARNING, "Could not persist Studio configuration. Check file permissions.", ex);
                config.set("studio.enabled", false);
            }
        }
    }

    /**
     * Reloads model registries, rebuilds the complete resource pack, and republishes it.
     * In HOST mode this immediately serves the new archive and requests it from every online player.
     */
    List<Component> reloadModelsAndPublish() {
        try {
            itemModels.reload();
            if (bbModels != null) bbModels.reload();

            Compiled.Pack pack = compile();
            if (service == null) {
                startEngine(pack);
            } else {
                service.swap(pack, defaultHuds(pack));
                applyMobBars();
                if (delivery != null && delivery.servesLocalPack()) {
                    delivery.publish(lastPack);
                } else if (delivery != null) {
                    log.warn("Resource pack rebuilt, but resource-pack.delivery is URL; update the externally hosted ZIP before sending it to players.");
                } else {
                    log.warn("Resource pack was rebuilt, but delivery is disabled (resource-pack.delivery: none).");
                }
                getServer().getPluginManager().callEvent(new HudsReloadedEvent(service.availableHuds()));
            }

            int jsonCount = itemModels.size();
            int bbCount = bbModels == null ? 0 : bbModels.count();
            int bbFound = bbModels == null ? 0 : bbModels.discoveredCount();
            int bbFailed = bbModels == null ? 0 : bbModels.failedCount();
            String bbStatus = bbCount + "/" + bbFound + " BBModel (" + bbFailed + " lỗi; folder: "
                    + (bbModels == null ? dataFolder().resolve("models") : bbModels.directory()) + ")";
            if (delivery == null) {
                return List.of(Component.text("Đã nạp " + jsonCount + " item model JSON và " + bbStatus
                        + "; đã build pack nhưng delivery đang tắt."));
            }
            if (!delivery.servesLocalPack()) {
                return List.of(Component.text("Đã build lại pack với " + jsonCount + " item model JSON và "
                        + bbStatus + ". Delivery đang dùng URL ngoài: cần cập nhật ZIP trên host đó rồi mới gửi cho player."));
            }
            return List.of(Component.text("Đã reload " + jsonCount + " item model JSON và " + bbStatus
                    + "; đã build lại resource pack và gửi cho người chơi online."));
        } catch (Exception ex) {
            getLogger().log(java.util.logging.Level.SEVERE, "Model/resource-pack reload failed", ex);
            return List.of(Component.text("Reload model thất bại: " + ex.getMessage()));
        }
    }

    /** Publish without stopping the HTTP listener that serves the current request. */
    boolean publishStudio() {
        if(service==null||canvasUI==null||delivery==null)return false;
        try {
            Compiled.Pack pack=compile();
            service.swap(pack,defaultHuds(pack));
            applyMobBars();
            delivery.publish(lastPack);
            getServer().getPluginManager().callEvent(new HudsReloadedEvent(service.availableHuds()));
            return true;
        } catch(Exception ex){getLogger().log(java.util.logging.Level.WARNING,"Studio publish failed",ex);return false;}
    }

    private void applyCompassSettings() {
        compass.loadFixed(dataFolder().resolve("points"));
        compass.configure(getConfig().getBoolean("compass.height-aware", false),
                getConfig().getBoolean("compass.flat-radius", true));
    }

    private Compiled.Pack compile() throws Exception {
        FileConfiguration config = getConfig();
        Path data = dataFolder();
        Path build = data.resolve("build");
        Files.createDirectories(build);

        Path target = packTarget(config, build);
        Files.createDirectories(target.toAbsolutePath().getParent());
        Path staging = build.resolve(PACK_NAME + ".tmp");

        HudPackCompiler.Options defaults = HudPackCompiler.Options.defaults();
        HudPackCompiler.Options options = new HudPackCompiler.Options(
                config.getString("pack.namespace", defaults.namespace()),
                config.getString("pack.boss-bar-color", defaults.bossBarColor()),
                config.getString("pack.description", defaults.packDescription()),
                config.getInt("pack.min-format", defaults.minPackFormat()),
                config.getInt("pack.max-format", defaults.maxPackFormat()),
                config.getString("pack.extra-chars", defaults.extraChars()),
                hiddenVanillaElements(config),
                bossBarLine(config, defaults));

        long start = System.nanoTime();
        HudPackCompiler.Result result = HudPackCompiler.compile(new HudPackCompiler.Request(
                data,
                config.getBoolean("pack.write-tree", false) ? build.resolve("pack") : null,
                staging,
                config.getBoolean("pack.write-manifest", true) ? build.resolve("manifest.json") : null,
                options,
                null,
                log));

        // The server sends ONE pack: fold the internal Drawn Dialog resources
        // into the HUD zip before its atomic publish.
        if (canvasUI != null) canvasUI.compileInto(staging);
        if (config.getBoolean("kong-healthbar.enabled", true)) {
            HealthBarAssets.mergeInto(staging, data,
                    config.getInt("kong-healthbar.bar.frames", 10),
                    config.getInt("kong-healthbar.bar.ascent", 4),
                    getLogger());
        }
        mergeItemModelAssets(staging);
        if (itemModels != null) itemModels.reload();

        // Move into place only once the file is complete, so a web server can never hand a client
        // a half-written pack.
        Files.move(staging, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        lastPack = target;
        lastMobBars = result.mobBars();

        log.info(messages.plain("console.compiled",
                "ms", (System.nanoTime() - start) / 1_000_000,
                "path", target));
        // Compiler diagnostics stay in English: they carry embedded technical data and come from the
        // platform-independent core, which has no business knowing about server languages.
        result.report().forEach(line -> log.info("  " + line));
        return result.pack();
    }

    /**
     * Merges user-supplied item model resource-pack files into the single generated pack.
     * The input folder mirrors the resource-pack root: item-model-assets/assets/...
     * Existing generated entries always win, so this import cannot replace HUD or Shop assets.
     */
    private void mergeItemModelAssets(Path packZip) throws IOException {
        Path inputRoot = dataFolder().resolve("item-model-assets");
        Path assetsRoot = inputRoot.resolve("assets");
        Files.createDirectories(assetsRoot);

        List<Path> files;
        try (var walk = Files.walk(assetsRoot)) {
            files = walk.filter(Files::isRegularFile)
                    .filter(path -> !Files.isSymbolicLink(path))
                    .sorted()
                    .toList();
        }
        if (files.isEmpty()) {
            log.info("Item model assets: no files found in " + inputRoot);
            return;
        }

        Path tempZip = packZip.resolveSibling(packZip.getFileName() + ".models.tmp");
        Set<String> existing = new HashSet<>();
        int added = 0;
        int skipped = 0;
        try {
            try (ZipFile source = new ZipFile(packZip.toFile());
                 OutputStream fileOut = Files.newOutputStream(tempZip);
                 ZipOutputStream output = new ZipOutputStream(fileOut)) {
                var entries = source.entries();
                byte[] buffer = new byte[8192];
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    String name = entry.getName();
                    existing.add(name);
                    output.putNextEntry(new ZipEntry(name));
                    if (!entry.isDirectory()) {
                        try (InputStream input = source.getInputStream(entry)) {
                            int read;
                            while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
                        }
                    }
                    output.closeEntry();
                }

                for (Path file : files) {
                    String relative = assetsRoot.relativize(file).toString().replace('\\', '/');
                    String name = "assets/" + relative;
                    if (name.startsWith("/") || name.contains("../") || name.contains("/..")) {
                        log.warn("Skipping unsafe item model asset path: " + name);
                        skipped++;
                        continue;
                    }
                    if (!existing.add(name)) {
                        log.warn("Item model asset conflicts with an existing pack file; keeping generated file: " + name);
                        skipped++;
                        continue;
                    }
                    byte[] assetBytes = Files.readAllBytes(file);
                    if (relative.contains("/models/") && name.endsWith(".json")) {
                        assetBytes = addMissingParticleTexture(assetBytes, name);
                    }
                    output.putNextEntry(new ZipEntry(name));
                    output.write(assetBytes);
                    output.closeEntry();
                    added++;
                }
            }
            Files.move(tempZip, packZip, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tempZip);
        }
        log.info("Item model assets: imported " + added + " file(s), skipped " + skipped
                + " file(s) from " + inputRoot);
    }

    /**
     * Older hand-authored item models sometimes reference #particle without declaring it.
     * Use the first concrete texture as a safe particle fallback so the model still loads.
     */
    private byte[] addMissingParticleTexture(byte[] bytes, String packPath) {
        try {
            JsonElement parsed = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) return bytes;
            JsonObject model = parsed.getAsJsonObject();
            if (!model.has("textures") || !model.get("textures").isJsonObject()) return bytes;
            JsonObject textures = model.getAsJsonObject("textures");
            if (textures.has("particle")) return bytes;
            for (var entry : textures.entrySet()) {
                JsonElement value = entry.getValue();
                if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
                    String reference = value.getAsString();
                    if (!reference.isBlank() && !reference.startsWith("#")) {
                        textures.addProperty("particle", reference);
                        return new com.google.gson.GsonBuilder().setPrettyPrinting().create()
                                .toJson(model).getBytes(StandardCharsets.UTF_8);
                    }
                }
            }
        } catch (RuntimeException ex) {
            log.warn("Could not add particle texture fallback to " + packPath + ": " + ex.getMessage());
        }
        return bytes;
    }

    /**
     * Which boss bar line the HUD is drawn for.
     *
     * Out-of-range values are clamped rather than refused: a wrong number here moves the HUD, and
     * moving it is easier to notice and undo than a server that will not start.
     */
    private int bossBarLine(FileConfiguration config, HudPackCompiler.Options defaults) {
        int line = config.getInt("pack.boss-bar-line", defaults.bossBarLine());
        if (line < 1 || line > Encoding.MAX_BOSS_BAR_LINE) {
            log.warn(messages.plain("console.boss-bar-line-range",
                    "max", Encoding.MAX_BOSS_BAR_LINE,
                    "value", line,
                    "fallback", defaults.bossBarLine()));
            return defaults.bossBarLine();
        }
        return line;
    }

    /**
     * Which vanilla HUD elements the pack should blank out.
     *
     * An unknown key is reported rather than ignored: someone who wrote {@code hearts} instead of
     * {@code health} would otherwise see nothing happen and no reason why.
     */
    private Set<VanillaHud> hiddenVanillaElements(FileConfiguration config) {
        if (config.contains("pack.hide-vanilla-level-text")) {
            log.warn(messages.plain("console.level-text-moved"));
        }
        ConfigurationSection section = config.getConfigurationSection("hide-vanilla-hud");
        if (section == null) {
            return Set.of();
        }
        Set<VanillaHud> hidden = EnumSet.noneOf(VanillaHud.class);
        for (String key : section.getKeys(false)) {
            if (!section.getBoolean(key, false)) {
                continue;
            }
            VanillaHud element = VanillaHud.byConfigName(key);
            if (element == null) {
                log.warn(messages.plain("console.unknown-hidden-element",
                        "key", key,
                        "known", String.join(", ", VanillaHud.configNames())));
            } else {
                hidden.add(element);
            }
        }
        return hidden;
    }

    /** The plugin own jar, so the starter HUD can be read out of it. */
    Path jarFile() {
        return getFile().toPath();
    }

    private Path dataFolder() {
        return getDataFolder().toPath();
    }

    private Path packTarget(FileConfiguration config, Path build) {
        String configured = config.getString("pack.output", "");
        return configured == null || configured.isBlank()
                ? build.resolve(PACK_NAME)
                : Path.of(configured);
    }

    private List<String> defaultHuds(Compiled.Pack pack) {
        List<String> configured = getConfig().getStringList("huds.default");
        // An empty list means no HUD is shown automatically. Only explicitly configured
        // HUDs are treated as the player's main HUD set.
        if (configured.isEmpty()) {
            return List.of();
        }
        List<String> known = new ArrayList<>();
        for (String key : configured) {
            if (pack.huds().containsKey(key)) {
                known.add(key);
            } else {
                log.warn(messages.plain("console.unknown-default-hud", "hud", key));
            }
        }
        return known;
    }

    private void applyMobBars() {
        if (mobBarService == null) {
            return;
        }
        ConfigurationSection section = getConfig().getConfigurationSection("mob-bars");
        if (getConfig().getBoolean("kong-healthbar.enabled", true)
                || section == null || !section.getBoolean("enabled", true)) {
            mobBarService.configure(null, null, null);
            return;
        }
        Set<EntityType> blacklist = EnumSet.noneOf(EntityType.class);
        for (String name : section.getStringList("blacklist")) {
            try {
                blacklist.add(EntityType.valueOf(name.strip().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException e) {
                log.warn(messages.plain("console.mob-bar-bad-type", "type", name));
            }
        }

        String bar = section.getString("bar", "health");
        HudPackCompiler.MobBars pack = lastMobBars;
        boolean haveAny = pack != null && !pack.bars().isEmpty();
        if (haveAny && !pack.bars().containsKey(bar)) {
            log.warn(messages.plain("console.mob-bar-unknown",
                "bar", bar, "known", String.join(", ", pack.bars().keySet())));
        }
        // Không có mobbars/ hoặc bar sai tên: configure tự rơi về chế độ chữ.
        mobBarService.configure(pack, bar, new MobBarService.Settings(
            section.getBoolean("mobs", true),
            section.getBoolean("players", true),
            Math.max(1, section.getInt("show-seconds", 3) * 20),
            blacklist,
            section.getBoolean("look", true),
            section.getBoolean("text-only", false)));
    }
}

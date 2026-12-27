package io.github.nacvark.hudengine.paper;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Registry and in-game browser for modern Minecraft item_model component entries.
 * Legacy CustomModelData data is deliberately not read or modified here.
 */
final class ItemModelManager implements Listener {
    private static final String TITLE = "§8GameLifeHUD §7| §fItem Models";
    private static final int PAGE_SIZE = 45;
    private final JavaPlugin plugin;
    private final File file;
    private final Map<String, ModelEntry> entries = new LinkedHashMap<>();
    private final Map<Player, String> openCategory = new java.util.HashMap<>();

    private record ModelEntry(String id, String category, Material material, NamespacedKey itemModel) {}

    ItemModelManager(JavaPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "item-models.yml");
    }

    void start() {
        reload();
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    void reload() {
        entries.clear();
        discoverItemDefinitions();
        if (!file.exists()) {
            try {
                plugin.getDataFolder().mkdirs();
                plugin.saveResource("item-models.yml", false);
            } catch (Exception ex) {
                plugin.getLogger().warning("Cannot create item-models.yml: " + ex.getMessage());
                return;
            }
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection models = yaml.getConfigurationSection("models");
        if (models == null) {
            plugin.getLogger().info("Item models: discovered " + entries.size() + " item definition(s); no manual overrides configured.");
            return;
        }
        for (String id : models.getKeys(false)) {
            ConfigurationSection section = models.getConfigurationSection(id);
            if (section == null) continue;
            String category = section.getString("category", "misc").toLowerCase(Locale.ROOT);
            Material material = Material.matchMaterial(section.getString("material", "PAPER"));
            NamespacedKey key = NamespacedKey.fromString(section.getString("item-model", ""));
            if (!id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+") || material == null || material.isAir() || key == null) {
                plugin.getLogger().warning("Skipping invalid item model entry: " + id);
                continue;
            }
            // Explicit item-models.yml entries override auto-discovered definitions with the same ID.
            entries.put(id, new ModelEntry(id, category, material, key));
        }
        plugin.getLogger().info("Item models: loaded " + entries.size() + " definition(s) including automatic discovery.");
    }

    /**
     * Discovers modern item definitions from item-model-assets/assets/<namespace>/items/<path>.json.
     * The resource-pack item definition ID is also the item_model component value.
     */
    private void discoverItemDefinitions() {
        Path assets = plugin.getDataFolder().toPath().resolve("item-model-assets").resolve("assets");
        if (!Files.isDirectory(assets)) return;
        int discovered = 0;
        try (var namespaces = Files.list(assets)) {
            for (Path namespaceDir : namespaces.filter(Files::isDirectory).toList()) {
                String namespace = namespaceDir.getFileName().toString();
                if (!namespace.matches("[a-z0-9_.-]+")) continue;
                Path itemsDir = namespaceDir.resolve("items");
                if (!Files.isDirectory(itemsDir)) continue;
                try (var definitions = Files.walk(itemsDir)) {
                    for (Path definition : definitions
                            .filter(Files::isRegularFile)
                            .filter(path -> path.getFileName().toString().endsWith(".json"))
                            .filter(path -> !Files.isSymbolicLink(path))
                            .sorted()
                            .toList()) {
                        Path relative = itemsDir.relativize(definition);
                        String itemPath = relative.toString().replace('\\', '/');
                        itemPath = itemPath.substring(0, itemPath.length() - ".json".length());
                        String id = namespace + ":" + itemPath;
                        NamespacedKey key = NamespacedKey.fromString(id);
                        if (key == null || entries.containsKey(id)) continue;
                        Path parent = relative.getParent();
                        String category = parent == null ? "misc"
                                : parent.getName(0).toString().toLowerCase(Locale.ROOT);
                        // PAPER is only the carrier item; the item_model definition supplies the visual.
                        entries.put(id, new ModelEntry(id, category, Material.PAPER, key));
                        discovered++;
                    }
                }
            }
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not scan item model assets: " + ex.getMessage());
        }
        plugin.getLogger().info("Item models: auto-discovered " + discovered + " definition(s) from " + assets);
    }

    int size() { return entries.size(); }

    boolean handle(CommandSender sender, String[] args) {
        if (args.length < 1 || !args[0].equalsIgnoreCase("models")) return false;
        if (!sender.hasPermission("gamelifehud.models")) {
            sender.sendMessage(Component.text("Bạn không có quyền quản lý Item Models."));
            return true;
        }
        if (args.length == 2 && args[1].equalsIgnoreCase("reload")) {
            reload();
            sender.sendMessage(Component.text("Đã tải " + entries.size() + " item model."));
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Lệnh này chỉ dành cho người chơi."));
            return true;
        }
        String category = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "all";
        open(player, category);
        return true;
    }

    private void open(Player player, String category) {
        List<ModelEntry> visible = entries.values().stream()
                .filter(entry -> category.equals("all") || entry.category().equals(category))
                .sorted(Comparator.comparing(ModelEntry::category).thenComparing(ModelEntry::id))
                .toList();
        Inventory inventory = Bukkit.createInventory(null, 54, Component.text(TITLE));
        int slot = 0;
        for (ModelEntry entry : visible.stream().limit(PAGE_SIZE).toList()) {
            ItemStack icon = new ItemStack(entry.material());
            ItemMeta meta = icon.getItemMeta();
            meta.setItemModel(entry.itemModel());
            meta.displayName(Component.text("§f" + entry.id()));
            List<Component> lore = new ArrayList<>();
            lore.add(Component.text("§7Category: §f" + entry.category()));
            lore.add(Component.text("§7Base item: §f" + entry.material()));
            lore.add(Component.text("§7item_model: §f" + entry.itemModel()));
            lore.add(Component.text("§8────────────────"));
            lore.addAll(assetPathLore(entry));
            lore.add(Component.text("§eClick để nhận vật phẩm thử nghiệm"));
            meta.lore(lore);
            icon.setItemMeta(meta);
            inventory.setItem(slot++, icon);
        }
        List<String> categories = new ArrayList<>();
        categories.add("all");
        entries.values().stream().map(ModelEntry::category).distinct().sorted()
                .filter(value -> !value.equals("all")).limit(7).forEach(categories::add);
        for (int i = 0; i < categories.size(); i++) {
            ItemStack button = new ItemStack(i == 0 ? Material.COMPASS : Material.CHEST);
            ItemMeta buttonMeta = button.getItemMeta();
            buttonMeta.displayName(Component.text("§eCategory: " + categories.get(i)));
            buttonMeta.lore(List.of(Component.text("§7Click để lọc danh mục này")));
            button.setItemMeta(buttonMeta);
            inventory.setItem(45 + i, button);
        }
        ItemStack info = new ItemStack(Material.BOOK);
        ItemMeta infoMeta = info.getItemMeta();
        infoMeta.displayName(Component.text("§eItem Model Registry"));
        infoMeta.lore(List.of(
                Component.text("§7Đã đăng ký: §f" + entries.size()),
                Component.text("§7Danh mục: §fall"),
                Component.text("§8Dữ liệu: plugins/GamelifeHUD/item-models.yml"),
                Component.text("§8Dùng /glui models reload sau khi sửa file")
        ));
        info.setItemMeta(infoMeta);
        inventory.setItem(53, info);
        openCategory.put(player, category);
        player.openInventory(inventory);
    }

    /**
     * Adds concrete resource-pack paths behind an item definition to its browser lore.
     * The model and texture paths are resolved from JSON references.
     */
    private List<Component> assetPathLore(ModelEntry entry) {
        List<Component> lines = new ArrayList<>();
        Path assets = plugin.getDataFolder().toPath().resolve("item-model-assets").resolve("assets");
        String[] idParts = entry.id().split(":", 2);
        if (idParts.length != 2) return List.of(Component.text("§cItem definition: invalid ID"));

        Path itemJson = assets.resolve(idParts[0]).resolve("items")
                .resolve(idParts[1] + ".json").normalize();
        lines.add(Component.text("§7Item JSON: §f" + packPath(assets, itemJson)));
        if (!itemJson.startsWith(assets) || !Files.isRegularFile(itemJson)) {
            lines.add(Component.text("§cModel JSON: item definition not found"));
            return lines;
        }

        try {
            String definition = Files.readString(itemJson);
            Matcher modelMatcher = Pattern.compile("\"model\"\\s*:\\s*\"([^\"]+)\"").matcher(definition);
            if (!modelMatcher.find()) {
                lines.add(Component.text("§cModel JSON: no model reference"));
                return lines;
            }

            String[] modelParts = splitResourceLocation(modelMatcher.group(1));
            Path modelJson = assets.resolve(modelParts[0]).resolve("models")
                    .resolve(modelParts[1] + ".json").normalize();
            lines.add(Component.text("§7Model JSON: §f" + packPath(assets, modelJson)));
            if (!modelJson.startsWith(assets) || !Files.isRegularFile(modelJson)) {
                lines.add(Component.text("§cTexture: model file not found"));
                return lines;
            }

            String modelContent = Files.readString(modelJson);
            Matcher textureSection = Pattern.compile("\"textures\"\\s*:\\s*\\{([^}]*)}", Pattern.DOTALL)
                    .matcher(modelContent);
            Set<String> texturePaths = new LinkedHashSet<>();
            if (textureSection.find()) {
                Matcher textureValue = Pattern.compile(":\\s*\"([^\"]+)\"").matcher(textureSection.group(1));
                while (textureValue.find()) {
                    String textureRef = textureValue.group(1);
                    if (textureRef.startsWith("#")) continue;
                    String[] textureParts = splitResourceLocation(textureRef);
                    texturePaths.add("assets/" + textureParts[0] + "/textures/" + textureParts[1] + ".png");
                }
            }
            if (texturePaths.isEmpty()) {
                lines.add(Component.text("§7Texture: §8no direct texture references"));
            } else {
                for (String texturePath : texturePaths) {
                    lines.add(Component.text("§7Texture: §f" + texturePath));
                    Path textureFile = plugin.getDataFolder().toPath()
                            .resolve("item-model-assets").resolve(texturePath);
                    if (!Files.isRegularFile(textureFile)) {
                        lines.add(Component.text("§c  Missing file in item-model-assets"));
                    }
                }
            }
        } catch (IOException ex) {
            lines.add(Component.text("§cCannot read model assets: " + ex.getMessage()));
        }
        return lines;
    }

    private String[] splitResourceLocation(String value) {
        int separator = value.indexOf(':');
        return separator < 0
                ? new String[]{"minecraft", value}
                : new String[]{value.substring(0, separator), value.substring(separator + 1)};
    }

    private String packPath(Path assetsRoot, Path file) {
        return "assets/" + assetsRoot.relativize(file).toString().replace(File.separatorChar, '/');
    }

    @EventHandler
    public void click(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player) || !openCategory.containsKey(player)) return;
        if (!TITLE.equals(event.getView().getTitle())) return;
        event.setCancelled(true);
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType().isAir() || event.getRawSlot() >= event.getView().getTopInventory().getSize()) return;
        ItemMeta meta = clicked.getItemMeta();
        if (meta == null || meta.displayName() == null) return;
        String id = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                .serialize(meta.displayName()).replaceAll("(?i)§[0-9A-FK-ORX]", "").trim();
        if (id.startsWith("Category: ")) {
            open(player, id.substring("Category: ".length()).toLowerCase(Locale.ROOT));
            return;
        }
        ModelEntry entry = entries.get(id);
        if (entry == null) return;
        // Create the actual test item using the registered item_model component.
        ItemStack test = new ItemStack(entry.material());
        ItemMeta testMeta = test.getItemMeta();
        testMeta.setItemModel(entry.itemModel());
        testMeta.displayName(Component.text(entry.id()));
        test.setItemMeta(testMeta);

        Map<Integer, ItemStack> leftovers = player.getInventory().addItem(test);
        leftovers.values().forEach(item ->
                player.getWorld().dropItemNaturally(player.getLocation(), item));
        player.sendMessage(Component.text("Đã nhận vật phẩm: " + entry.id()));
    }

    @EventHandler
    public void drag(InventoryDragEvent event) {
        if (event.getWhoClicked() instanceof Player player && openCategory.containsKey(player)
                && TITLE.equals(event.getView().getTitle())) event.setCancelled(true);
    }

    @EventHandler
    public void close(org.bukkit.event.inventory.InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player player && TITLE.equals(event.getView().getTitle())) {
            openCategory.remove(player);
        }
    }
}

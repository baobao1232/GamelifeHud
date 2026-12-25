package com.gamelife.shop;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Admin-only content editor for Shop catalogs. The public shop remains a Dialog;
 * this inventory is only a management surface and never changes the Dialog layout.
 */
final class ShopEditorService implements Listener {
    private static final String PREFIX = "§8Shop Editor: ";
    private static final int PAGE_SIZE = 45;
    private final JavaPlugin plugin;
    private final Runnable reload;
    private final Map<UUID, EditorSession> sessions = new ConcurrentHashMap<>();

    ShopEditorService(JavaPlugin plugin, Runnable reload) {
        this.plugin = plugin;
        this.reload = reload;
    }

    void start() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    void stop() {
        for (UUID id : List.copyOf(sessions.keySet())) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) player.closeInventory();
        }
        sessions.clear();
        org.bukkit.event.HandlerList.unregisterAll(this);
    }

    void open(Player player, String shopId) {
        if (!player.hasPermission("gamelifeshop.admin")) {
            player.sendMessage("§cBạn không có quyền quản lý Shop.");
            return;
        }
        if (!shopId.matches("[a-z0-9_-]{1,32}")) {
            player.sendMessage("§cID cửa hàng không hợp lệ.");
            return;
        }
        Path file = shopFile(shopId);
        Path screen = plugin.getDataFolder().toPath().resolve("screens").resolve(shopId + ".yml");
        if (!Files.exists(file) && Files.isRegularFile(screen) && !Files.isSymbolicLink(screen)) {
            try (var input = plugin.getResource("shops/general.yml")) {
                if (input == null) throw new IOException("Thiếu mẫu shops/general.yml");
                String sample = new String(input.readAllBytes(), StandardCharsets.UTF_8)
                        .replaceFirst("(?m)^id: general$", "id: " + shopId)
                        .replaceFirst("(?m)^name: .*", "name: \"Cửa hàng " + shopId + "\"");
                Files.createDirectories(file.getParent());
                Files.writeString(file, sample, StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE_NEW);
                reload.run();
                player.sendMessage("§aĐã liên kết dữ liệu Shop với menu GLUI: " + shopId);
            } catch (Exception ex) {
                player.sendMessage("§cKhông khởi tạo được dữ liệu Shop: " + ex.getMessage());
                return;
            }
        }
        if (!Files.isRegularFile(file) || Files.isSymbolicLink(file)) {
            player.sendMessage("§cKhông tìm thấy Shop hoặc menu GLUI: " + shopId);
            return;
        }
        EditorSession session = new EditorSession(shopId);
        sessions.put(player.getUniqueId(), session);
        openCatalog(player, session);
    }

    @EventHandler
    public void click(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        EditorSession session = sessions.get(player.getUniqueId());
        if (session == null || event.getView().getTopInventory() != session.inventory) return;
        event.setCancelled(true);
        if (!player.hasPermission("gamelifeshop.admin")) {
            sessions.remove(player.getUniqueId());
            player.closeInventory();
            return;
        }
        int slot = event.getRawSlot();
        if (slot < 0 || slot >= session.inventory.getSize()) return;
        if (session.detail) {
            handleDetailClick(player, session, slot);
        } else {
            handleCatalogClick(player, session, slot);
        }
    }

    @EventHandler
    public void close(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        EditorSession session = sessions.get(player.getUniqueId());
        if (session != null && event.getInventory() == session.inventory && session.prompt == Prompt.NONE) {
            sessions.remove(player.getUniqueId());
        }
    }

    @EventHandler
    @SuppressWarnings("deprecation")
    public void chat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        EditorSession session = sessions.get(player.getUniqueId());
        if (session == null || session.prompt == Prompt.NONE) return;
        event.setCancelled(true);
        String message = event.getMessage().trim();
        Bukkit.getScheduler().runTask(plugin, () -> handlePrompt(player, session, message));
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        sessions.remove(event.getPlayer().getUniqueId());
    }

    private void handleCatalogClick(Player player, EditorSession session, int slot) {
        if (slot < PAGE_SIZE) {
            List<String> ids = productIds(session);
            int index = session.page * PAGE_SIZE + slot;
            if (index < ids.size()) {
                session.productId = ids.get(index);
                openDetails(player, session);
            }
            return;
        }
        if (slot == 45 && session.page > 0) {
            session.page--;
            openCatalog(player, session);
        } else if (slot == 49) {
            addFromHand(player, session);
        } else if (slot == 50) {
            cycleCategory(session);
            session.page = 0;
            openCatalog(player, session);
        } else if (slot == 53) {
            int pages = Math.max(1, (productIds(session).size() + PAGE_SIZE - 1) / PAGE_SIZE);
            if (session.page + 1 < pages) {
                session.page++;
                openCatalog(player, session);
            }
        } else if (slot == 48) {
            player.closeInventory();
        }
    }

    private void handleDetailClick(Player player, EditorSession session, int slot) {
        switch (slot) {
            case 11 -> prompt(player, session, Prompt.NAME, "Nhập tên hiển thị mới trong chat:");
            case 13 -> prompt(player, session, Prompt.BUY, "Nhập giá MUA (số >= 0; 0 để tắt):");
            case 15 -> prompt(player, session, Prompt.SELL, "Nhập giá BÁN (số >= 0; 0 để tắt):");
            case 17 -> replaceFromHand(player, session);
            case 22 -> removeProduct(player, session);
            case 26 -> openCatalog(player, session);
            default -> { }
        }
    }

    private void addFromHand(Player player, EditorSession session) {
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (hand.getType().isAir() || !hand.getType().isItem()) {
            player.sendMessage("§cCầm vật phẩm muốn thêm ở tay chính trước.");
            return;
        }
        YamlConfiguration config = read(session.shopId);
        String category = session.categoryId != null ? session.categoryId : firstCategory(config);
        if (category == null) {
            player.sendMessage("§cShop chưa có danh mục. Hãy tạo danh mục trong file shops trước.");
            return;
        }
        ItemStack stored = hand.clone();
        stored.setAmount(1);
        String base = stored.getType().name().toLowerCase(Locale.ROOT);
        String id = base;
        int suffix = 2;
        while (config.contains("categories." + category + ".items." + id)) id = base + "_" + suffix++;
        normalizeSlots(config, category);
        String path = "categories." + category + ".items." + id;
        config.set(path + ".slot", productIds(session, config).size());
        config.set(path + ".material", stored.getType().name());
        config.set(path + ".name", displayName(stored));
        config.set(path + ".buy-price", 0D);
        config.set(path + ".sell-price", 0D);
        config.set(path + ".item", stored);
        if (save(player, session.shopId, config)) {
            reload.run();
            session.productId = id;
            session.categoryId = category;
            player.sendMessage("§aĐã thêm " + id + ". Chỉnh giá trong bảng chi tiết.");
            openDetails(player, session);
        }
    }

    private void replaceFromHand(Player player, EditorSession session) {
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (hand.getType().isAir() || !hand.getType().isItem()) {
            player.sendMessage("§cCầm vật phẩm thay thế ở tay chính trước.");
            return;
        }
        YamlConfiguration config = read(session.shopId);
        String path = productPath(session, config);
        if (path == null) return;
        ItemStack stored = hand.clone();
        stored.setAmount(1);
        config.set(path + ".material", stored.getType().name());
        config.set(path + ".item", stored);
        if (save(player, session.shopId, config)) {
            reload.run();
            player.sendMessage("§aĐã thay vật phẩm trong slot.");
            openDetails(player, session);
        }
    }

    private void removeProduct(Player player, EditorSession session) {
        YamlConfiguration config = read(session.shopId);
        String path = productPath(session, config);
        if (path == null) return;
        config.set(path, null);
        normalizeSlots(config, session.categoryId);
        if (save(player, session.shopId, config)) {
            reload.run();
            player.sendMessage("§aĐã xóa sản phẩm.");
            session.productId = null;
            openCatalog(player, session);
        }
    }

    private void prompt(Player player, EditorSession session, Prompt prompt, String message) {
        session.prompt = prompt;
        player.closeInventory();
        player.sendMessage("§e[Shop Editor] " + message + " §7(gõ cancel để hủy)");
    }

    private void handlePrompt(Player player, EditorSession session, String value) {
        if (sessions.get(player.getUniqueId()) != session || !player.isOnline()) return;
        Prompt prompt = session.prompt;
        session.prompt = Prompt.NONE;
        if (value.equalsIgnoreCase("cancel")) {
            openDetails(player, session);
            return;
        }
        YamlConfiguration config = read(session.shopId);
        String path = productPath(session, config);
        if (path == null) {
            player.sendMessage("§cSản phẩm không còn tồn tại.");
            openCatalog(player, session);
            return;
        }
        if (prompt == Prompt.NAME) {
            if (value.isBlank() || value.length() > 64) {
                player.sendMessage("§cTên phải dài 1–64 ký tự.");
                prompt(player, session, Prompt.NAME, "Nhập tên hiển thị mới trong chat:");
                return;
            }
            config.set(path + ".name", value);
        } else {
            double price;
            try {
                price = Double.parseDouble(value.replace(",", ""));
            } catch (NumberFormatException ex) {
                player.sendMessage("§cGiá không hợp lệ.");
                prompt(player, session, prompt, "Nhập giá dạng số (>= 0):");
                return;
            }
            if (!Double.isFinite(price) || price < 0 || price > 1_000_000_000D) {
                player.sendMessage("§cGiá phải từ 0 đến 1.000.000.000.");
                prompt(player, session, prompt, "Nhập giá hợp lệ:");
                return;
            }
            config.set(path + (prompt == Prompt.BUY ? ".buy-price" : ".sell-price"), price);
        }
        if (save(player, session.shopId, config)) {
            reload.run();
            openDetails(player, session);
        }
    }

    private void openCatalog(Player player, EditorSession session) {
        YamlConfiguration config = read(session.shopId);
        List<String> ids = productIds(session, config);
        int pages = Math.max(1, (ids.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        session.page = Math.min(session.page, pages - 1);
        Inventory inventory = Bukkit.createInventory(null, 54, PREFIX + session.shopId + " §7(" + (session.page + 1) + "/" + pages + ")");
        int start = session.page * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE && start + i < ids.size(); i++) {
            String id = ids.get(start + i);
            String path = "categories." + session.categoryId + ".items." + id;
            ItemStack item = config.getItemStack(path + ".item");
            if (item == null) {
                Material material = Material.matchMaterial(config.getString(path + ".material", ""));
                if (material != null && material.isItem()) item = new ItemStack(material);
            }
            if (item == null || item.getType().isAir()) continue;
            item = item.clone();
            item.setAmount(Math.max(1, Math.min(item.getMaxStackSize(), item.getAmount())));
            ItemMeta meta = item.getItemMeta();
            List<net.kyori.adventure.text.Component> lore = new ArrayList<>();
            lore.add(net.kyori.adventure.text.Component.text("§7ID: " + id));
            lore.add(net.kyori.adventure.text.Component.text("§bStudio slot: " + config.getInt(path + ".slot", start + i)));
            lore.add(net.kyori.adventure.text.Component.text("§aMua: " + config.getDouble(path + ".buy-price", 0)));
            lore.add(net.kyori.adventure.text.Component.text("§eBán: " + config.getDouble(path + ".sell-price", 0)));
            meta.lore(lore);
            item.setItemMeta(meta);
            inventory.setItem(i, item);
        }
        inventory.setItem(45, button(Material.ARROW, "§eTrang trước"));
        inventory.setItem(48, button(Material.BARRIER, "§cĐóng"));
        inventory.setItem(49, button(Material.LIME_DYE, "§aThêm vật phẩm từ tay chính"));
        inventory.setItem(50, button(Material.PAPER, "§fDanh mục: " + config.getString("categories." + session.categoryId + ".name", session.categoryId) + " §7(click để đổi)"));
        inventory.setItem(53, button(Material.ARROW, "§eTrang sau"));
        session.detail = false;
        session.inventory = inventory;
        player.openInventory(inventory);
    }

    private void openDetails(Player player, EditorSession session) {
        YamlConfiguration config = read(session.shopId);
        String path = productPath(session, config);
        if (path == null) {
            openCatalog(player, session);
            return;
        }
        Inventory inventory = Bukkit.createInventory(null, 27, "§8Shop Item: " + session.productId);
        ItemStack item = config.getItemStack(path + ".item");
        if (item == null) {
            Material material = Material.matchMaterial(config.getString(path + ".material", ""));
            if (material != null) item = new ItemStack(material);
        }
        if (item != null) inventory.setItem(4, item);
        inventory.setItem(11, button(Material.NAME_TAG, "§fĐổi tên: §e" + config.getString(path + ".name", session.productId)));
        inventory.setItem(13, button(Material.GOLD_INGOT, "§aGiá mua: §f" + config.getDouble(path + ".buy-price", 0)));
        inventory.setItem(15, button(Material.EMERALD, "§eGiá bán: §f" + config.getDouble(path + ".sell-price", 0)));
        inventory.setItem(17, button(Material.ENDER_CHEST, "§bThay vật phẩm bằng tay chính"));
        inventory.setItem(22, button(Material.TNT, "§cXóa sản phẩm"));
        inventory.setItem(26, button(Material.ARROW, "§eQuay lại danh sách"));
        session.detail = true;
        session.inventory = inventory;
        player.openInventory(inventory);
    }

    private List<String> productIds(EditorSession session) {
        return productIds(session, read(session.shopId));
    }

    private List<String> productIds(EditorSession session, YamlConfiguration config) {
        if (session.categoryId == null || !config.isConfigurationSection("categories." + session.categoryId)) {
            session.categoryId = firstCategory(config);
        }
        if (session.categoryId == null) return List.of();
        var section = config.getConfigurationSection("categories." + session.categoryId + ".items");
        if (section == null) return List.of();
        return section.getKeys(false).stream().sorted(
                java.util.Comparator.comparingInt((String key) -> config.getInt("categories." + session.categoryId + ".items." + key + ".slot", Integer.MAX_VALUE))
                        .thenComparing(String::compareTo)).toList();
    }

    /** Keep catalog order contiguous: item index N is rendered in Studio ITEM_SLOT row-N. */
    private void normalizeSlots(YamlConfiguration config, String category) {
        var section = config.getConfigurationSection("categories." + category + ".items");
        if (section == null) return;
        List<String> ids = section.getKeys(false).stream().sorted(
                java.util.Comparator.comparingInt((String key) -> config.getInt("categories." + category + ".items." + key + ".slot", Integer.MAX_VALUE))
                        .thenComparing(String::compareTo)).toList();
        for (int i = 0; i < ids.size(); i++) config.set("categories." + category + ".items." + ids.get(i) + ".slot", i);
    }

    private void cycleCategory(EditorSession session) {
        YamlConfiguration config = read(session.shopId);
        var categories = config.getConfigurationSection("categories");
        if (categories == null || categories.getKeys(false).isEmpty()) return;
        List<String> ids = categories.getKeys(false).stream().sorted().toList();
        int current = ids.indexOf(session.categoryId);
        session.categoryId = ids.get((current + 1 + ids.size()) % ids.size());
    }

    private String firstCategory(YamlConfiguration config) {
        var categories = config.getConfigurationSection("categories");
        if (categories == null || categories.getKeys(false).isEmpty()) return null;
        return categories.getKeys(false).stream().sorted().findFirst().orElse(null);
    }

    private String productPath(EditorSession session, YamlConfiguration config) {
        if (session.categoryId == null || session.productId == null) return null;
        String path = "categories." + session.categoryId + ".items." + session.productId;
        return config.isConfigurationSection(path) ? path : null;
    }

    private YamlConfiguration read(String id) {
        return YamlConfiguration.loadConfiguration(shopFile(id).toFile());
    }

    private boolean save(Player player, String id, YamlConfiguration config) {
        Path file = shopFile(id);
        Path temp = null;
        try {
            if (!Files.isRegularFile(file) || Files.isSymbolicLink(file)) throw new IOException("Shop file không hợp lệ");
            temp = Files.createTempFile(file.getParent(), "shop-editor-", ".yml");
            config.save(temp.toFile());
            try {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (Exception ex) {
            plugin.getLogger().warning("Shop editor không lưu được " + id + ": " + ex.getMessage());
            player.sendMessage("§cKhông lưu được Shop: " + ex.getMessage());
            return false;
        } finally {
            if (temp != null) try { Files.deleteIfExists(temp); } catch (IOException ignored) { }
        }
    }

    private Path shopFile(String id) {
        return plugin.getDataFolder().toPath().resolve("shops").resolve(id + ".yml");
    }

    private static String displayName(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        return meta.hasDisplayName() ? meta.getDisplayName() : item.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    private static ItemStack button(Material material, String name) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(name);
        item.setItemMeta(meta);
        return item;
    }

    private enum Prompt { NONE, NAME, BUY, SELL }

    private static final class EditorSession {
        private final String shopId;
        private Inventory inventory;
        private String categoryId;
        private String productId;
        private int page;
        private boolean detail;
        private Prompt prompt = Prompt.NONE;
        private EditorSession(String shopId) { this.shopId = shopId; }
    }
}

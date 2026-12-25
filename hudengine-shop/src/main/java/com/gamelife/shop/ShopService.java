package com.gamelife.shop;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Shop V1: server-authoritative Vanilla item trades, Vault economy and a drawn Dialog UI.
 * One plugin, one resource pack. No inventory GUI or GLCanvas.
 */
public final class ShopService implements CommandExecutor, TabCompleter, Listener {
    private static final String DIALOG = "hud-shop";
    private static final int DEFAULT_PAGE_SIZE = 6;
    private static final int MAX_PAGE_SIZE = 45;
    private static final Set<Integer> QUANTITIES = Set.of(1, 10, 64);
    private static final String USE = "gamelifeshop.use";
    private static final String ADMIN = "gamelifeshop.admin";
    private final JavaPlugin plugin;
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();
    private final Set<UUID> trading = ConcurrentHashMap.newKeySet();
    private volatile Map<String, Store> stores = Map.of();
    private final vn.gamelife.ui.GamelifeUI dialogs;
    private ShopEditorService editor;

    public ShopService(JavaPlugin plugin,vn.gamelife.ui.GamelifeUI dialogs) {
        this.plugin=plugin;this.dialogs=dialogs;
    }

    public void start() {
        loadStores();
        editor = new ShopEditorService(plugin, this::reload);
        editor.start();
        PluginCommand command = plugin.getCommand("shop");
        if (command != null) {
            command.setExecutor(this);
            command.setTabCompleter(this);
        }
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        List<String> keys = new ArrayList<>(List.of("title","category","page","balance","selected","buy","sell","quantity","status"));
        for (int i = 0; i < MAX_PAGE_SIZE; i++) keys.add("row" + i);
        for (String key : keys) dialogs.playerData().register("shop_" + key, p -> placeholder(p, key));
    }

    public void reload() {
        loadStores();
        for (Player player : Bukkit.getOnlinePlayers()) {
            Session session = sessions.get(player.getUniqueId());
            if (session == null || dialogs == null) continue;
            if (!stores.containsKey(session.storeId)) {
                sessions.remove(player.getUniqueId());
                continue;
            }
            // Next click/open reads the reloaded catalog.
        }
    }

    public void stop() {
        sessions.clear();
        trading.clear();
        if (editor != null) editor.stop();
        org.bukkit.event.HandlerList.unregisterAll(this);

    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        sessions.remove(event.getPlayer().getUniqueId());
        trading.remove(event.getPlayer().getUniqueId());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("economy")) {
            if (!admin(sender)) return true;
            if (args.length == 1) {
                say(sender, "Economy: "+String.join(", ", availableEconomies()));
                say(sender, "/shop economy <shop> <vault|playerpoints|excellenteconomy> [currency]");
                return true;
            }
            if(args.length<3||args.length>4){say(sender,"/shop economy <shop> <provider> [currency]");return true;}
            String id=args[1].toLowerCase(Locale.ROOT),provider=args[2].toLowerCase(Locale.ROOT),currency=args.length==4?args[3].toLowerCase(Locale.ROOT):"";
            if(!stores.containsKey(id)||!id.matches("[a-z0-9_-]{1,32}")){say(sender,"Shop không tồn tại.");return true;}
            if(!availableEconomies().contains(provider.equals("excellenteconomy")?provider+":"+currency:provider)||(!provider.equals("excellenteconomy")&&!currency.isEmpty())){say(sender,"Economy hoặc currency chưa khả dụng.");return true;}
            Path folder=plugin.getDataFolder().toPath().resolve("shops");
            try(Stream<Path> files=Files.list(folder)){
                Path target=null;YamlConfiguration cfg=null;
                for(Path f:files.filter(p->p.getFileName().toString().endsWith(".yml")).toList()){
                    YamlConfiguration candidate=YamlConfiguration.loadConfiguration(f.toFile());
                    if(id.equalsIgnoreCase(candidate.getString("id",f.getFileName().toString().replaceFirst("\\.yml$","")))){
                        if(target!=null)throw new IOException("Shop ID trùng");
                        target=f;cfg=candidate;
                    }
                }
                if(target==null||Files.isSymbolicLink(target))throw new IOException("Shop file không hợp lệ");
                cfg.set("economy",provider);cfg.set("currency",currency.isEmpty()?null:currency);
                Path tmp=Files.createTempFile(folder,"economy-",".tmp");
                try{cfg.save(tmp.toFile());Files.move(tmp,target,java.nio.file.StandardCopyOption.REPLACE_EXISTING,java.nio.file.StandardCopyOption.ATOMIC_MOVE);}
                finally{Files.deleteIfExists(tmp);}
                // Close open sessions before switching currency to avoid stale prices.
                for(Player player:Bukkit.getOnlinePlayers()){
                    Session session=sessions.get(player.getUniqueId());
                    if(session!=null&&session.storeId.equals(id)){dialogs.close(plugin,player);sessions.remove(player.getUniqueId());}
                }
                reload();say(sender,"Đã đổi economy của "+id+" thành "+provider+(currency.isEmpty()?"":":"+currency));
            }catch(Exception ex){say(sender,"Không đổi được economy: "+ex.getMessage());}
            return true;
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            if (!admin(sender)) return true;
            reload();
            say(sender, "Đã tải lại " + stores.size() + " cửa hàng.");
            return true;
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("list")) {
            if (!sender.hasPermission(USE)) { say(sender, "Bạn không có quyền dùng cửa hàng."); return true; }
            say(sender, "Cửa hàng: " + String.join(", ", stores.keySet()));
            return true;
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("edit")) {
            if (!admin(sender)) return true;
            if (!(sender instanceof Player player)) { say(sender, "Hãy mở trình chỉnh sửa trong game."); return true; }
            String id = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "general";
            if (!id.matches("[a-z0-9_-]{1,32}")) { say(player, "ID Shop không hợp lệ."); return true; }
            // The catalog is created on demand by the editor. Do not require a
            // screens/<id>.yml file here: Studio's published screen may be in the
            // compiled menu cache even when the source file is stored elsewhere.
            editor.open(player, id);
            return true;
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("create")) {
            if (!admin(sender)) return true;
            if (args.length < 2 || !args[1].matches("[a-z0-9_-]{1,32}")) {
                say(sender, "Cách dùng: /shop create <id>, chỉ dùng a-z, 0-9, _ và -.");
                return true;
            }
            String id = args[1].toLowerCase(Locale.ROOT);
            Path file = plugin.getDataFolder().toPath().resolve("shops").resolve(id + ".yml");
            Path dir = plugin.getDataFolder().toPath().resolve("screens/shop-"+id+".yml");
            if (id.equals("main") || Files.exists(file) || Files.exists(dir)) { say(sender, "Cửa hàng hoặc Dialog đã tồn tại."); return true; }
            try {
                String sample = resourceText("shops/general.yml");
                sample = sample.replaceFirst("(?m)^id: general$", "id: " + id)
                        .replaceFirst("(?m)^name: .*", "name: \"Cửa hàng " + id + "\"");
                Files.createDirectories(file.getParent());
                Files.writeString(file, sample, StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE_NEW);
                Files.writeString(dir, resourceText("screens/hud-shop.yml").replaceFirst("(?m)^id: hud-shop$", "id: shop-"+id), StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE_NEW);
                loadStores();
                dialogs.publishMenus();
                say(sender, "Chỉnh giao diện shop-"+id+" trong Studio, rồi /glui publish.");
                say(sender, "Đã tạo shops/" + id + ".yml. Sử dụng /shop " + id + ".");
            } catch (Exception ex) {
                say(sender, "Không tạo được cửa hàng: " + ex.getMessage());
            }
            return true;
        }
        if (!(sender instanceof Player player)) { say(sender, "Lệnh này dành cho người chơi."); return true; }
        if (!player.hasPermission(USE)) { say(player, "Bạn không có quyền dùng cửa hàng."); return true; }
        if (dialogs == null) { say(player, "Canvas UI chưa sẵn sàng."); return true; }
        String id = args.length == 0 ? "general" : args[0].toLowerCase(Locale.ROOT);
        open(player, id);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            List<String> names = new ArrayList<>(stores.keySet());
            names.add("list");
            if (sender.hasPermission(ADMIN)) names.addAll(List.of("reload", "edit", "create", "economy"));
            return names.stream().filter(s -> s.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
        }
        if(args.length>=2&&args[0].equalsIgnoreCase("economy")&&sender.hasPermission(ADMIN)){
            List<String> options=switch(args.length){
                case 2 -> new ArrayList<>(stores.keySet());
                case 3 -> availableEconomies().stream().map(v->v.split(":",2)[0]).distinct().toList();
                case 4 -> args[2].equalsIgnoreCase("excellenteconomy")?availableEconomies().stream().filter(v->v.startsWith("excellenteconomy:")).map(v->v.substring("excellenteconomy:".length())).toList():List.of();
                default -> List.of();
            };
            return options.stream().filter(v->v.startsWith(args[args.length-1].toLowerCase(Locale.ROOT))).toList();
        }
        return List.of();
    }

    private boolean admin(CommandSender sender) {
        if (sender.hasPermission(ADMIN)) return true;
        say(sender, "Bạn không có quyền quản lý Shop.");
        return false;
    }

    private String dialogFor(String id) {
        // A Studio screen may use the exact same ID as the shop catalog (e.g. shop-vip).
        if (dialogs.hasScreen(id)) return id;
        String legacy = "shop-" + id;
        return dialogs.hasScreen(legacy) ? legacy : DIALOG;
    }
    private void refresh(Player player,Session session){
        dialogs.openControlled(player,dialogFor(session.storeId),action->handleAction(player,action),
                java.util.function.UnaryOperator.identity(),
                elementId->slotText(session,stores.get(session.storeId),elementId),
                elementId->slotIcon(session,stores.get(session.storeId),elementId));
    }

    private void open(Player player, String id) {
        Store store = stores.get(id);
        if (store == null) { say(player, "Không tìm thấy cửa hàng: " + id); return; }
        if (!store.permission.isBlank() && !player.hasPermission(store.permission)) {
            say(player, "Bạn không có quyền vào cửa hàng này.");
            return;
        }
        Session session = new Session(id);
        sessions.put(player.getUniqueId(), session);
        try{refresh(player,session);}catch(RuntimeException ex){sessions.remove(player.getUniqueId());say(player,"Không mở được Canvas Shop: "+ex.getMessage());}
    }

    private void handleAction(Player player,String action) {
        String argument=switch(action){
            case "cat-prev" -> "category prev";case "cat-next" -> "category next";
            case "prev" -> "page prev";case "next" -> "page next";case "exit" -> "close";
            default -> action.startsWith("row-")?"select "+action.substring(4):action.startsWith("qty-")?"quantity "+action.substring(4):action;
        };
        if (!player.hasPermission(USE)) return;
        Session session = sessions.get(player.getUniqueId());
        if (session == null || !dialogs.isOpen(player,dialogFor(session.storeId))) return;
        Store store = stores.get(session.storeId);
        if (store == null || (!store.permission.isBlank() && !player.hasPermission(store.permission))) {
            dialogs.close(plugin,player);
            sessions.remove(player.getUniqueId());
            return;
        }
        String[] parts = argument.toLowerCase(Locale.ROOT).trim().split("\\s+");
        String op = parts.length > 0 ? parts[0] : "";
        String value = parts.length > 1 ? parts[1] : "";
        Category category = category(store, session);
        if (category == null) { session.status = "Cửa hàng chưa có hàng."; refresh(player,session); return; }
        switch (op) {
            case "category" -> {
                session.category = Math.floorMod(session.category + ("next".equals(value) ? 1 : -1), store.categories.size());
                session.page = 0;
                session.selected = 0;
                session.status = "";
            }
            case "page" -> {
                int pages = Math.max(1, (category.products.size() + store.pageSize - 1) / store.pageSize);
                session.page = Math.floorMod(session.page + ("next".equals(value) ? 1 : -1), pages);
                session.selected = session.page * store.pageSize;
                session.status = "";
            }
            case "select" -> {
                try {
                    int offset = Integer.parseInt(value);
                    int index = session.page * store.pageSize + offset;
                    if (offset >= 0 && offset < store.pageSize && index < category.products.size()) {
                        session.selected = index;
                        session.status = "";
                    }
                } catch (NumberFormatException ignored) { return; }
            }
            case "quantity" -> {
                try {
                    int qty = Integer.parseInt(value);
                    if (!QUANTITIES.contains(qty)) return;
                    session.quantity = qty;
                    session.status = "";
                } catch (NumberFormatException ignored) { return; }
            }
            case "buy", "sell" -> {
                if (!trading.add(player.getUniqueId())) return;
                try { trade(player, store, session, "buy".equals(op)); }
                finally { trading.remove(player.getUniqueId()); }
            }
            case "close" -> { sessions.remove(player.getUniqueId()); dialogs.close(plugin,player); return; }
            default -> { return; }
        }
        refresh(player,session);
    }

    private void trade(Player player, Store store, Session session, boolean buying) {
        if (!player.hasPermission(USE) || (!store.permission.isBlank() && !player.hasPermission(store.permission))) {
            session.status = "Bạn không có quyền giao dịch.";
            return;
        }
        Product product = selected(store, session);
        if (product == null) { session.status = "Vui lòng chọn vật phẩm."; return; }
        int qty = session.quantity;
        double price = buying ? product.buy : product.sell;
        double total = price * qty;
        if (!QUANTITIES.contains(qty) || !(price > 0) || !Double.isFinite(total) || total > 1_000_000_000D) {
            session.status = "Vật phẩm này không hỗ trợ giao dịch.";
            return;
        }
        Economy vault = economy(store);
        if (vault == null) { session.status = "Economy của cửa hàng chưa khả dụng."; return; }
        if (!vault.allowed(player) || !vault.validAmount(total)) { session.status = "Số tiền không hợp lệ với loại tiền này."; return; }
        PlayerInventory inv = player.getInventory();
        ItemStack stack = product.item.clone();
        stack.setAmount(qty);
        if (buying) {
            if (!spaceFor(inv, stack, qty)) { session.status = "Túi đồ không đủ chỗ."; return; }
            if (vault.balance(player) + 1e-7 < total) { session.status = "Bạn không đủ tiền."; return; }
            ItemStack[] before = snapshot(inv);
            if (!vault.withdraw(player, total)) { session.status = "Trừ tiền thất bại."; return; }
            try {
                Map<Integer, ItemStack> leftover = inv.addItem(stack);
                if (!leftover.isEmpty()) {
                    inv.setStorageContents(before);
                    if (!vault.deposit(player, total)) plugin.getLogger().severe("SHOP: KHÔNG HOÀN TIỀN ĐƯỢC cho " + player.getName() + ": " + total);
                    session.status = "Túi đồ không đủ chỗ. Đã hoàn tiền nếu Economy cho phép.";
                    return;
                }
                session.status = "Đã mua " + qty + " " + product.name + " với " + money(total) + ".";
            } catch (Exception ex) {
                inv.setStorageContents(before);
                if (!vault.deposit(player, total)) plugin.getLogger().severe("SHOP: KHÔNG HOÀN TIỀN ĐƯỢC cho " + player.getName() + ": " + total);
                session.status = "Lỗi giao dịch mua. Kiểm tra console.";
                plugin.getLogger().warning("Shop mua thất bại: " + ex.getMessage());
            }
        } else {
            if (count(inv, stack) < qty) { session.status = "Bạn không có đủ vật phẩm thường để bán."; return; }
            ItemStack[] before = snapshot(inv);
            Map<Integer, ItemStack> notRemoved = inv.removeItem(stack);
            if (!notRemoved.isEmpty()) {
                inv.setStorageContents(before);
                session.status = "Không thể lấy đủ vật phẩm.";
                return;
            }
            if (!vault.deposit(player, total)) {
                inv.setStorageContents(before);
                session.status = "Cộng tiền thất bại. Đã trả lại vật phẩm.";
                return;
            }
            session.status = "Đã bán " + qty + " " + product.name + " nhận " + money(total) + ".";
        }
    }

    private static ItemStack[] snapshot(PlayerInventory inv) {
        ItemStack[] original = inv.getStorageContents();
        ItemStack[] copy = new ItemStack[original.length];
        for (int i = 0; i < original.length; i++) copy[i] = original[i] == null ? null : original[i].clone();
        return copy;
    }

    private static int count(PlayerInventory inv, ItemStack sample) {
        int total = 0;
        for (ItemStack stack : inv.getStorageContents()) {
            if (stack != null && stack.isSimilar(sample)) total += stack.getAmount();
        }
        return total;
    }

    private static boolean spaceFor(PlayerInventory inv, ItemStack sample, int needed) {
        for (ItemStack stack : inv.getStorageContents()) {
            if (stack == null || stack.getType() == Material.AIR) needed -= sample.getMaxStackSize();
            else if (stack.isSimilar(sample)) needed -= Math.max(0, stack.getMaxStackSize() - stack.getAmount());
            if (needed <= 0) return true;
        }
        return false;
    }

    private static Product productForElement(Session session,Store store,String elementId,String prefix){
        if(session==null||store==null||elementId==null||!elementId.matches(prefix+"-[0-9]{1,2}"))return null;
        int slot;
        try{slot=Integer.parseInt(elementId.substring(prefix.length()+1));}catch(NumberFormatException ex){return null;}
        if(slot<0||slot>=store.pageSize)return null;
        Category category=category(store,session);if(category==null)return null;
        int index=session.page*store.pageSize+slot;
        return index>=0&&index<category.products.size()?category.products.get(index):null;
    }
    private static String slotText(Session session,Store store,String elementId){
        if(elementId!=null&&elementId.startsWith("itemname-")){
            Product product=productForElement(session,store,elementId,"itemname");return product==null?"":product.name;
        }
        if(elementId!=null&&elementId.startsWith("price-")){
            Product product=productForElement(session,store,elementId,"price");
            return product==null||product.buy<=0?"—":money(product.buy)+(store.currency.isBlank()?"":" "+store.currency);
        }
        return "";
    }
    private static String slotIcon(Session session,Store store,String elementId){
        Product product=productForElement(session,store,elementId,"icon");
        return product==null?"":product.item.getType().name();
    }

    private String placeholder(Player player, String key) {
        Session session = sessions.get(player.getUniqueId());
        if (session == null) return "";
        Store store = stores.get(session.storeId);
        if (store == null) return "";
        Category category = category(store, session);
        Product current = selected(store, session);
        if (key.startsWith("row")) {
            try {
                int slot = Integer.parseInt(key.substring(3));
                if (slot < 0 || slot >= store.pageSize || category == null) return "";
                int pos = session.page * store.pageSize + slot;
                if (pos >= category.products.size()) return "—";
                Product p = category.products.get(pos);
                return (session.selected == pos ? "▶ " : "  ") + p.name + "  [M " + money(p.buy) + " / B " + money(p.sell) + "]";
            } catch (NumberFormatException ignored) { return ""; }
        }
        return switch (key) {
            case "title" -> store.name;
            case "category" -> category == null ? "Trống" : category.name;
            case "page" -> category == null ? "1/1" : (session.page + 1) + "/" + Math.max(1, (category.products.size() + store.pageSize - 1) / store.pageSize);
            case "balance" -> {
                Economy vault = economy(store);
                yield vault == null || !vault.allowed(player) ? "Economy chưa khả dụng" : money(vault.balance(player)) + (store.currency.isBlank() ? "" : " "+store.currency);
            }
            case "selected" -> current == null ? "Chưa chọn" : current.name;
            case "buy" -> current == null || current.buy <= 0 ? "Không bán" : money(current.buy * session.quantity);
            case "sell" -> current == null || current.sell <= 0 ? "Không thu mua" : money(current.sell * session.quantity);
            case "quantity" -> String.valueOf(session.quantity);
            case "status" -> session.status.isBlank() ? "Chọn món rồi bấm MUA hoặc BÁN." : session.status;
            default -> "";
        };
    }

    private static Category category(Store store, Session state) {
        if (store.categories.isEmpty()) return null;
        return store.categories.get(Math.floorMod(state.category, store.categories.size()));
    }

    private static Product selected(Store store, Session state) {
        Category cat = category(store, state);
        return cat != null && state.selected >= 0 && state.selected < cat.products.size() ? cat.products.get(state.selected) : null;
    }

    private void loadStores() {
        Map<String, Store> loaded = new LinkedHashMap<>();
        Path folder = plugin.getDataFolder().toPath().resolve("shops");
        try {
            Files.createDirectories(folder);
            Path sample = folder.resolve("general.yml");
            if (!Files.exists(sample)) Files.writeString(sample, resourceText("shops/general.yml"), StandardCharsets.UTF_8);
            try (Stream<Path> files = Files.list(folder)) {
                for (Path file : files.filter(p -> p.getFileName().toString().endsWith(".yml")).sorted(Comparator.naturalOrder()).toList()) {
                    try {
                        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(file.toFile());
                        String id = cfg.getString("id", file.getFileName().toString().replaceFirst("\\.yml$", "")).toLowerCase(Locale.ROOT);
                        if (!id.matches("[a-z0-9_-]{1,32}") || loaded.containsKey(id)) {
                            plugin.getLogger().warning("Shop ID sai hoặc trùng: " + file);
                            continue;
                        }
                        List<Category> categories = new ArrayList<>();
                        ConfigurationSection sections = cfg.getConfigurationSection("categories");
                        if (sections != null) for (String catId : sections.getKeys(false).stream().sorted().toList()) {
                            ConfigurationSection section = sections.getConfigurationSection(catId);
                            if (section == null) continue;
                            List<Product> products = new ArrayList<>();
                            ConfigurationSection itemSection = section.getConfigurationSection("items");
                            if (itemSection != null) for (String itemId : itemSection.getKeys(false).stream().sorted(
                                    Comparator.comparingInt((String key) -> itemSection.getInt(key + ".slot", Integer.MAX_VALUE))
                                            .thenComparing(String::compareTo)).toList()) {
                                ConfigurationSection item = itemSection.getConfigurationSection(itemId);
                                if (item == null) continue;
                                ItemStack stack = item.getItemStack("item");
                                if (stack == null) {
                                    Material material = Material.matchMaterial(item.getString("material", ""));
                                    if (material != null && material.isItem() && !material.isAir()) stack = new ItemStack(material);
                                }
                                double buy = item.getDouble("buy-price", 0), sell = item.getDouble("sell-price", 0);
                                if (stack == null || stack.getType().isAir() || !stack.getType().isItem()
                                        || !validPrice(buy) || !validPrice(sell)) {
                                    plugin.getLogger().warning("Bỏ qua vật phẩm Shop không hợp lệ: " + id + "/" + itemId);
                                    continue;
                                }
                                stack = stack.clone();
                                stack.setAmount(1);
                                products.add(new Product(stack, item.getString("name", itemId), buy, sell));
                            }
                            categories.add(new Category(section.getString("name", catId), List.copyOf(products)));
                        }
                        loaded.put(id, new Store(id, cfg.getString("name", id),
                                cfg.getString("permission", ""), cfg.getString("economy", "vault").toLowerCase(Locale.ROOT),
                                cfg.getString("currency", "").toLowerCase(Locale.ROOT), List.copyOf(categories), screenSlotCount(id)));
                    } catch (Exception ex) {
                        plugin.getLogger().warning("Lỗi đọc cửa hàng " + file + ": " + ex.getMessage());
                    }
                }
            }
        } catch (IOException ex) {
            plugin.getLogger().severe("Không thể đọc thư mục shops/: " + ex.getMessage());
        }
        stores = java.util.Collections.unmodifiableMap(loaded);
    }

    /**
     * ITEM_SLOT controls in the Studio screen define how many products are shown
     * per page. Their actions must be row-0, row-1, ...; legacy screens keep six.
     */
    private int screenSlotCount(String shopId) {
        Path screens = plugin.getDataFolder().toPath().resolve("screens");
        Path exact = screens.resolve(shopId + ".yml");
        Path legacy = screens.resolve("shop-" + shopId + ".yml");
        Path fallback = screens.resolve(DIALOG + ".yml");
        Path file = Files.isRegularFile(exact) && !Files.isSymbolicLink(exact) ? exact
                : Files.isRegularFile(legacy) && !Files.isSymbolicLink(legacy) ? legacy : fallback;
        if (!Files.isRegularFile(file) || Files.isSymbolicLink(file)) return DEFAULT_PAGE_SIZE;

        YamlConfiguration screen = YamlConfiguration.loadConfiguration(file.toFile());
        ConfigurationSection elements = screen.getConfigurationSection("elements");
        if (elements == null) return DEFAULT_PAGE_SIZE;

        int highest = -1;
        for (String elementId : elements.getKeys(false)) {
            ConfigurationSection element = elements.getConfigurationSection(elementId);
            if (element == null || !element.getString("type", "").equalsIgnoreCase("ITEM_SLOT")) continue;
            String action = element.getString("action", "");
            if (!action.matches("row-[0-9]{1,2}")) continue;
            int index = Integer.parseInt(action.substring(4));
            if (index < MAX_PAGE_SIZE) highest = Math.max(highest, index);
        }
        return highest < 0 ? DEFAULT_PAGE_SIZE : highest + 1;
    }

    static boolean validPrice(double price) {
        return price >= 0 && Double.isFinite(price) && price <= 1_000_000_000D;
    }

    private String resourceText(String path) throws IOException {
        try (InputStream in = plugin.getResource(path)) {
            if (in == null) throw new IOException("Resource thiếu: " + path);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String money(double value) {
        return String.format(Locale.US, "%,.2f", value);
    }

    private static void say(CommandSender sender, String text) {
        sender.sendMessage(Component.text("[Shop] " + text));
    }

    private record Product(ItemStack item, String name, double buy, double sell) {}
    private record Category(String name, List<Product> products) {}
    private record Store(String id, String name, String permission, String economy, String currency, List<Category> categories, int pageSize) {}

    private static final class Session {
        private final String storeId;
        private int category;
        private int page;
        private int selected;
        private int quantity = 1;
        private String status = "";
        private Session(String storeId) { this.storeId = storeId; }
    }

    /**
     * Dynamically discovers Vault to avoid a hard dependency on an external
     * artifact at build time. All money operations run in the player's click context.
     */

    /** Main-thread discovery, shared by command completion and Studio. */
    @SuppressWarnings({"rawtypes","unchecked"})
    public static List<String> availableEconomies(){
        List<String> result=new ArrayList<>();
        if(Vault.detect()!=null)result.add("vault");
        if(Points.detect()!=null)result.add("playerpoints");
        var plugin=Bukkit.getPluginManager().getPlugin("ExcellentEconomy");
        if(plugin!=null&&plugin.isEnabled())try{
            Class<?> type=Class.forName("su.nightexpress.excellenteconomy.api.ExcellentEconomyAPI",true,plugin.getClass().getClassLoader());
            var reg=Bukkit.getServicesManager().getRegistration((Class)type);
            if(reg!=null){
                var currencies=(Iterable<?>)type.getMethod("getCurrencies").invoke(reg.getProvider());
                Class<?> currencyType=type.getMethod("getCurrency",String.class).getReturnType();
                for(Object currency:currencies){
                    String id=(String)currencyType.getMethod("getId").invoke(currency);
                    if(id!=null&&id.matches("[a-z0-9_-]{1,64}")&&Excellent.detect(id)!=null)result.add("excellenteconomy:"+id);
                }
            }
        }catch(ReflectiveOperationException|RuntimeException|LinkageError ignored){}
        return result.stream().distinct().sorted().toList();
    }
    private interface Economy {
        double balance(Player player);
        boolean withdraw(Player player,double amount);
        boolean deposit(Player player,double amount);
        default boolean allowed(Player player){return true;}
        default boolean validAmount(double amount){return Double.isFinite(amount)&&amount>0;}
    }
    private static Economy economy(Store store){
        return switch(store.economy){
            case "vault" -> Vault.detect();
            case "playerpoints" -> Points.detect();
            case "excellenteconomy" -> Excellent.detect(store.currency);
            default -> null;
        };
    }
    /** PlayerPoints amounts are integers; reject fractional prices instead of rounding. */

    private static final class Excellent implements Economy {
        private final Object api, currency;
        private final String id;
        private final Method balance, withdraw, deposit, allowed, integer, limit, operations;
        private Excellent(Class<?> type,Object api,String id)throws ReflectiveOperationException{
            this.api=api;this.id=id;
            currency=type.getMethod("getCurrency",String.class).invoke(api,id);
            if(currency==null)throw new IllegalArgumentException("Unknown currency");
            Class<?> c=type.getMethod("getCurrency",String.class).getReturnType();
            allowed=c.getMethod("hasPermission",Player.class);
            integer=c.getMethod("isInteger");
            limit=c.getMethod("isUnderLimit",double.class);
            operations=type.getMethod("canPerformOperations");
            balance=type.getMethod("getBalance",Player.class,String.class);
            withdraw=type.getMethod("withdraw",Player.class,String.class,double.class);
            deposit=type.getMethod("deposit",Player.class,String.class,double.class);
        }
        @SuppressWarnings({"rawtypes","unchecked"})
        static Excellent detect(String id){
            var plugin=Bukkit.getPluginManager().getPlugin("ExcellentEconomy");
            if(plugin==null||!plugin.isEnabled()||id.isBlank())return null;
            try{
                Class<?> type=Class.forName("su.nightexpress.excellenteconomy.api.ExcellentEconomyAPI",true,plugin.getClass().getClassLoader());
                var reg=Bukkit.getServicesManager().getRegistration((Class)type);
                return reg==null?null:new Excellent(type,reg.getProvider(),id);
            }catch(ReflectiveOperationException|RuntimeException|LinkageError ex){return null;}
        }
        public boolean allowed(Player p){
            try{return Boolean.TRUE.equals(allowed.invoke(currency,p))&&Boolean.TRUE.equals(operations.invoke(api));}
            catch(ReflectiveOperationException|RuntimeException ex){return false;}
        }
        public boolean validAmount(double amount){
            try{return Economy.super.validAmount(amount)&&(!Boolean.TRUE.equals(integer.invoke(currency))||amount==Math.rint(amount));}
            catch(ReflectiveOperationException|RuntimeException ex){return false;}
        }
        public double balance(Player p){
            try{return ((Number)balance.invoke(api,p,id)).doubleValue();}
            catch(ReflectiveOperationException|RuntimeException ex){return 0;}
        }
        private boolean transact(Method method,Player p,double amount){
            if(!allowed(p)||!validAmount(amount))return false;
            try{
                if(method==deposit&&!Boolean.TRUE.equals(limit.invoke(currency,balance(p)+amount)))return false;
                return Boolean.TRUE.equals(method.invoke(api,p,id,amount));
            }catch(ReflectiveOperationException|RuntimeException ex){return false;}
        }
        public boolean withdraw(Player p,double amount){return transact(withdraw,p,amount);}
        public boolean deposit(Player p,double amount){return transact(deposit,p,amount);}
    }

    private static final class Points implements Economy {
        private final Object api;
        private final Method look,take,give;
        private Points(Object api)throws ReflectiveOperationException{
            this.api=api;
            Class<?> type=api.getClass();
            look=type.getMethod("look",UUID.class);
            take=type.getMethod("take",UUID.class,int.class);
            give=type.getMethod("give",UUID.class,int.class);
        }
        static Points detect(){
            var plugin=Bukkit.getPluginManager().getPlugin("PlayerPoints");
            if(plugin==null||!plugin.isEnabled())return null;
            try{return new Points(plugin.getClass().getMethod("getAPI").invoke(plugin));}
            catch(ReflectiveOperationException|RuntimeException|LinkageError ex){return null;}
        }
        public boolean validAmount(double amount){return Double.isFinite(amount)&&amount>0&&amount<=Integer.MAX_VALUE&&amount==Math.rint(amount);}
        public double balance(Player player){
            try{return ((Number)look.invoke(api,player.getUniqueId())).doubleValue();}
            catch(ReflectiveOperationException|RuntimeException ex){return 0;}
        }
        private boolean transact(Method method,Player player,double amount){
            if(!validAmount(amount))return false;
            try{return Boolean.TRUE.equals(method.invoke(api,player.getUniqueId(),(int)amount));}
            catch(ReflectiveOperationException|RuntimeException ex){return false;}
        }
        public boolean withdraw(Player player,double amount){return transact(take,player,amount);}
        public boolean deposit(Player player,double amount){return transact(give,player,amount);}
    }

    private static final class Vault implements Economy {
        private final Object economy;
        private final Method balance;
        private final Method withdraw;
        private final Method deposit;
        private final Method success;

        private Vault(Object economy, Class<?> type) throws ReflectiveOperationException {
            this.economy = economy;
            balance = type.getMethod("getBalance", OfflinePlayer.class);
            withdraw = type.getMethod("withdrawPlayer", OfflinePlayer.class, double.class);
            deposit = type.getMethod("depositPlayer", OfflinePlayer.class, double.class);
            Class<?> response = Class.forName("net.milkbowl.vault.economy.EconomyResponse");
            success = response.getMethod("transactionSuccess");
        }

        @SuppressWarnings({"rawtypes", "unchecked"})
        static Vault detect() {
            try {
                Class<?> type = Class.forName("net.milkbowl.vault.economy.Economy");
                RegisteredServiceProvider registration = Bukkit.getServicesManager().getRegistration((Class) type);
                return registration == null ? null : new Vault(registration.getProvider(), type);
            } catch (ReflectiveOperationException | LinkageError ex) {
                return null;
            }
        }

        public double balance(Player player) {
            try { return ((Number) balance.invoke(economy, player)).doubleValue(); }
            catch (Exception ex) { return 0D; }
        }

        public boolean withdraw(Player player, double amount) { return transact(withdraw, player, amount); }
        public boolean deposit(Player player, double amount) { return transact(deposit, player, amount); }

        private boolean transact(Method method, Player player, double amount) {
            try { return Boolean.TRUE.equals(success.invoke(method.invoke(economy, player, amount))); }
            catch (Exception ex) { return false; }
        }
    }
}

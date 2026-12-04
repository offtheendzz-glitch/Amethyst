
package site.hynel.token;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.ChatColor;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.command.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.util.*;

public final class HynelToken extends JavaPlugin
        implements Listener, CommandExecutor, TabCompleter {

    private YamlConfiguration data, shop, exchange, messages;
    private File dataFile;
    private Economy economy;

    private final Map<UUID, Long> victimCooldowns = new HashMap<>();
    private final Map<UUID, Integer> dailyEarned = new HashMap<>();

    private LocalDate rewardDate = LocalDate.now();

    private final Map<UUID, String> openCategory = new HashMap<>();

    // FIX: Lưu slot theo từng UUID người chơi
    private final Map<UUID, Map<Integer, String>> slotItems = new HashMap<>();

    private static final String MAIN_TITLE = "§8§lENDMC TOKEN";
    private static final String SHOP_TITLE = "§8§lENDMC SHOP";

    @Override
    public void onEnable() {

        saveDefaultConfig();

        saveIfMissing("shop.yml");
        saveIfMissing("exchange.yml");
        saveIfMissing("messages.yml");

        dataFile = new File(getDataFolder(), "playerdata.yml");

        migrateOldData();

        data = YamlConfiguration.loadConfiguration(dataFile);

        reloadFiles();
        loadRewardState();

        Objects.requireNonNull(getCommand("token")).setExecutor(this);
        Objects.requireNonNull(getCommand("token")).setTabCompleter(this);

        Bukkit.getPluginManager().registerEvents(this, this);

        if (Bukkit.getPluginManager().getPlugin("Vault") != null) {
            RegisteredServiceProvider<Economy> rsp =
                    Bukkit.getServicesManager().getRegistration(Economy.class);

            if (rsp != null) {
                economy = rsp.getProvider();
            }
        }

        if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null) {
            new TokenExpansion(this).register();
        }

        getLogger().info("ENDMC Token Premium 2.0 enabled.");
    }

    private void saveIfMissing(String name) {
        File f = new File(getDataFolder(), name);

        if (!f.exists()) {
            saveResource(name, false);
        }
    }

    private void migrateOldData() {

        if (dataFile.exists()) return;

        File old = new File(
                getDataFolder().getParentFile(),
                "HynelToken/playerdata.yml"
        );

        if (old.isFile()) {
            try {
                java.nio.file.Files.copy(
                        old.toPath(),
                        dataFile.toPath()
                );

                getLogger().info("Migrated old HynelToken playerdata.yml");

            } catch (IOException e) {
                getLogger().severe(
                        "Could not migrate old player data: " + e.getMessage()
                );
            }
        }
    }

    private void reloadFiles() {

        reloadConfig();

        shop = YamlConfiguration.loadConfiguration(
                new File(getDataFolder(), "shop.yml")
        );

        exchange = YamlConfiguration.loadConfiguration(
                new File(getDataFolder(), "exchange.yml")
        );

        messages = YamlConfiguration.loadConfiguration(
                new File(getDataFolder(), "messages.yml")
        );
    }

    private String color(String s) {
        return ChatColor.translateAlternateColorCodes(
                '&',
                s == null ? "" : s
        );
    }

    private String msg(String key) {
        return color(
                messages.getString("prefix", "")
                        + messages.getString(
                        key,
                        "&cMissing message: " + key
                )
        );
    }

    private void send(CommandSender s, String key) {
        s.sendMessage(msg(key));
    }

    private String path(UUID id) {
        return "players." + id + ".tokens";
    }

    private double balance(UUID id) {
        return data.getDouble(
                path(id),
                getConfig().getDouble("settings.starting-balance", 0)
        );
    }

    public double getTokenBalance(OfflinePlayer p) {
        return p == null ? 0 : balance(p.getUniqueId());
    }

    public void setTokenBalance(OfflinePlayer p, double amount) {

        if (p == null || !Double.isFinite(amount)) return;

        data.set(
                path(p.getUniqueId()),
                Math.max(0, amount)
        );

        saveData();
    }

    public void giveToken(OfflinePlayer p, double amount) {

        if (p == null || !Double.isFinite(amount) || amount <= 0) return;

        setTokenBalance(
                p,
                balance(p.getUniqueId()) + amount
        );
    }

    private void saveData() {

        try {
            data.save(dataFile);

        } catch (IOException e) {
            getLogger().severe(
                    "Could not save playerdata.yml: " + e.getMessage()
            );
        }
    }

    // =========================
    // KILL REWARD DATA
    // =========================

    private void loadRewardState() {

        String today = LocalDate.now().toString();

        if (!today.equals(
                data.getString("reward-state.daily-date", today)
        )) {

            data.set("reward-state.daily-date", today);
            data.set("reward-state.daily-earned", null);
        }

        rewardDate = LocalDate.now();

        ConfigurationSection daily =
                data.getConfigurationSection("reward-state.daily-earned");

        if (daily != null) {

            for (String id : daily.getKeys(false)) {

                try {
                    dailyEarned.put(
                            UUID.fromString(id),
                            daily.getInt(id)
                    );

                } catch (IllegalArgumentException ignored) {}
            }
        }

        ConfigurationSection cooldown =
                data.getConfigurationSection("reward-state.victim-cooldowns");

        if (cooldown != null) {

            for (String id : cooldown.getKeys(false)) {

                try {
                    victimCooldowns.put(
                            UUID.fromString(id),
                            cooldown.getLong(id)
                    );

                } catch (IllegalArgumentException ignored) {}
            }
        }
    }

    private void saveRewardState() {

        data.set("reward-state.daily-date", rewardDate.toString());

        // Xóa dữ liệu cũ trước khi ghi lại
        data.set("reward-state.daily-earned", null);

        for (var e : dailyEarned.entrySet()) {

            data.set(
                    "reward-state.daily-earned." + e.getKey(),
                    e.getValue()
            );
        }

        for (var e : victimCooldowns.entrySet()) {

            data.set(
                    "reward-state.victim-cooldowns." + e.getKey(),
                    e.getValue()
            );
        }

        saveData();
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {

        if (!getConfig().getBoolean("kill-reward.enabled", true)) return;

        Player victim = event.getEntity();
        Player killer = victim.getKiller();

        if (killer == null || killer.equals(victim)) return;

        if (getConfig().getBoolean(
                "kill-reward.same-world-only", true
        ) && !killer.getWorld().equals(victim.getWorld())) return;

        if (getConfig().getStringList(
                "kill-reward.deny-worlds"
        ).contains(killer.getWorld().getName())) return;

        LocalDate today = LocalDate.now();

        if (!today.equals(rewardDate)) {

            rewardDate = today;
            dailyEarned.clear();
        }

        long now = System.currentTimeMillis();

        long cooldown = getConfig().getLong(
                "kill-reward.same-victim-cooldown-seconds",
                300
        ) * 1000L;

        if (now - victimCooldowns.getOrDefault(
                victim.getUniqueId(), 0L
        ) < cooldown) return;

        int reward = getConfig().getInt("kill-reward.tokens", 10);
        int cap = getConfig().getInt("kill-reward.daily-limit", 500);

        int earned = dailyEarned.getOrDefault(
                killer.getUniqueId(), 0
        );

        int actual = Math.min(
                reward,
                Math.max(0, cap - earned)
        );

        if (actual <= 0) return;

        giveToken(killer, actual);

        dailyEarned.put(
                killer.getUniqueId(),
                earned + actual
        );

        victimCooldowns.put(
                victim.getUniqueId(),
                now
        );

        saveRewardState();

        killer.sendMessage(
                color(
                        messages.getString("prefix", "")
                                + messages.getString("kill-reward")
                                .replace("%tokens%", String.valueOf(actual))
                                .replace("%victim%", victim.getName())
                )
        );
    }

    // =========================
    // COMMANDS
    // =========================

    @Override
    public boolean onCommand(
            CommandSender sender,
            Command command,
            String label,
            String[] args
    ) {

        if (args.length == 0 ||
                args[0].equalsIgnoreCase("help")) {

            help(sender);
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {

            case "balance" -> {

                if (args.length >= 2 &&
                        sender.hasPermission("endmctoken.admin")) {

                    OfflinePlayer target = Bukkit.getOfflinePlayer(args[1]);

                    sender.sendMessage(
                            color(
                                    messages.getString("prefix", "")
                                            + messages.getString("balance-other")
                                            .replace(
                                                    "%player%",
                                                    target.getName() == null
                                                            ? args[1]
                                                            : target.getName()
                                            )
                                            .replace(
                                                    "%tokens%",
                                                    fmt(getTokenBalance(target))
                                            )
                            )
                    );

                } else if (sender instanceof Player p) {

                    sender.sendMessage(
                            color(
                                    messages.getString("prefix", "")
                                            + messages.getString("balance")
                                            .replace(
                                                    "%tokens%",
                                                    fmt(balance(p.getUniqueId()))
                                            )
                            )
                    );

                } else {

                    sender.sendMessage(
                            "Use /token balance <player> as admin."
                    );
                }
            }

            case "shop" -> {

                if (sender instanceof Player p) {
                    openMain(p);
                } else {
                    sender.sendMessage("Players only.");
                }
            }

            case "exchange" -> {

                if (sender instanceof Player p) {
                    doExchange(p);
                } else {
                    sender.sendMessage("Players only.");
                }
            }

            case "top" -> showTop(sender);

            case "pay" -> {

                if (!(sender instanceof Player p)) return true;

                if (args.length < 3) {
                    p.sendMessage("§cUsage: /token pay <player> <amount>");
                    return true;
                }

                Player target = Bukkit.getPlayerExact(args[1]);
                double amount = parseAmount(args[2]);

                if (target == null ||
                        target.equals(p) ||
                        amount <= 0) {

                    p.sendMessage("§cNgười chơi hoặc số Token không hợp lệ.");
                    return true;
                }

                if (balance(p.getUniqueId()) < amount) {
                    send(p, "not-enough-token");
                    return true;
                }

                setTokenBalance(
                        p,
                        balance(p.getUniqueId()) - amount
                );

                giveToken(target, amount);

                p.sendMessage(
                        "§aĐã chuyển " + fmt(amount)
                                + " Token cho " + target.getName() + "."
                );

                target.sendMessage(
                        "§aBạn nhận được " + fmt(amount)
                                + " Token từ " + p.getName() + "."
                );
            }

            case "admin" -> {
                return admin(sender, args);
            }

            default -> help(sender);
        }

        return true;
    }

    private boolean admin(CommandSender s, String[] a) {

        if (!s.hasPermission("endmctoken.admin")) {
            send(s, "no-permission");
            return true;
        }

        if (a.length < 2) {
            s.sendMessage("§e/token admin <give|take|set|reload>");
            return true;
        }

        if (a[1].equalsIgnoreCase("reload")) {

            reloadFiles();

            s.sendMessage(msg("reloaded"));
            return true;
        }

        if (a.length < 4) {

            s.sendMessage(
                    "§e/token admin " + a[1] + " <player> <amount>"
            );

            return true;
        }

        OfflinePlayer target = Bukkit.getOfflinePlayer(a[2]);

        double amount = parseAmount(a[3]);

        if (amount < 0 || !Double.isFinite(amount)) {
            s.sendMessage("§cSố lượng không hợp lệ.");
            return true;
        }

        double before = getTokenBalance(target);

        switch (a[1].toLowerCase(Locale.ROOT)) {

            case "give" ->
                    setTokenBalance(target, before + amount);

            case "take" ->
                    setTokenBalance(target, Math.max(0, before - amount));

            case "set" ->
                    setTokenBalance(target, amount);

            default -> {
                s.sendMessage("§cLệnh không hợp lệ.");
                return true;
            }
        }

        s.sendMessage(
                color(
                        messages.getString("prefix", "")
                                + messages.getString("admin-updated")
                                .replace(
                                        "%player%",
                                        target.getName() == null
                                                ? a[2]
                                                : target.getName()
                                )
                )
        );

        return true;
    }

    private double parseAmount(String s) {

        try {

            double d = Double.parseDouble(s);

            return Double.isFinite(d) ? d : -1;

        } catch (Exception e) {

            return -1;
        }
    }

    private String fmt(double d) {
        return String.format(Locale.US, "%,.0f", d);
    }

    private void help(CommandSender s) {

        s.sendMessage(
                color(
                        messages.getString("prefix", "")
                                + messages.getString(
                                "help-header",
                                "&6ENDMC TOKEN"
                        )
                )
        );

        s.sendMessage("§e/token balance §7- Xem số dư");
        s.sendMessage("§e/token shop §7- Mở cửa hàng");
        s.sendMessage("§e/token exchange §7- Đổi Token sang tiền");
        s.sendMessage("§e/token top §7- Bảng xếp hạng");
        s.sendMessage("§e/token pay <player> <amount> §7- Chuyển Token");

        if (s.hasPermission("endmctoken.admin")) {
            s.sendMessage(
                    "§c/token admin <give|take|set|reload> ... §7- Quản trị"
            );
        }
    }

    private void showTop(CommandSender s) {

        ConfigurationSection players =
                data.getConfigurationSection("players");

        s.sendMessage(
                color(
                        messages.getString("prefix", "")
                                + messages.getString("top-header")
                )
        );

        if (players == null) return;

        List<Map.Entry<String, Double>> list = new ArrayList<>();

        for (String id : players.getKeys(false)) {

            list.add(
                    Map.entry(
                            id,
                            data.getDouble("players." + id + ".tokens")
                    )
            );
        }

        list.sort(
                Map.Entry.<String, Double>comparingByValue().reversed()
        );

        int limit = Math.min(
                getConfig().getInt("settings.top-size", 10),
                list.size()
        );

        for (int i = 0; i < limit; i++) {

            var e = list.get(i);

            String name;

            try {

                name = Optional.ofNullable(
                        Bukkit.getOfflinePlayer(
                                UUID.fromString(e.getKey())
                        ).getName()
                ).orElse(e.getKey());

            } catch (Exception ex) {

                name = e.getKey();
            }

            s.sendMessage(
                    color(
                            messages.getString("top-line")
                                    .replace("%rank%", String.valueOf(i + 1))
                                    .replace("%player%", name)
                                    .replace("%tokens%", fmt(e.getValue()))
                    )
            );
        }
    }

    // =========================
    // VAULT EXCHANGE
    // =========================

    private void doExchange(Player p) {

        if (!exchange.getBoolean("enabled", true)) {
            send(p, "exchange-disabled");
            return;
        }

        if (economy == null) {
            send(p, "vault-unavailable");
            return;
        }

        double cost = exchange.getDouble("token-cost", 100);
        double money = exchange.getDouble("vault-amount", 10000);

        if (cost <= 0 ||
                money <= 0 ||
                balance(p.getUniqueId()) < cost) {

            send(p, "not-enough-token");
            return;
        }

        setTokenBalance(
                p,
                balance(p.getUniqueId()) - cost
        );

        economy.depositPlayer(p, money);

        p.sendMessage(
                color(
                        messages.getString("prefix", "")
                                + messages.getString("exchange-success")
                                .replace("%tokens%", fmt(cost))
                                .replace("%money%", fmt(money))
                )
        );
    }

    // =========================
    // SHOP GUI
    // =========================

    private ItemStack item(
            Material material,
            String name,
            List<String> lore
    ) {

        ItemStack stack = new ItemStack(material);

        ItemMeta meta = stack.getItemMeta();

        if (meta != null) {

            if (name != null) {
                meta.setDisplayName(color(name));
            }

            if (lore != null) {
                meta.setLore(
                        lore.stream().map(this::color).toList()
                );
            }

            stack.setItemMeta(meta);
        }

        return stack;
    }

    private void openMain(Player p) {

        Inventory inv = Bukkit.createInventory(
                null,
                27,
                MAIN_TITLE
        );

        int slot = 10;

        ConfigurationSection cats =
                shop.getConfigurationSection("categories");

        if (cats != null) {

            for (String id : cats.getKeys(false)) {

                Material icon = Material.matchMaterial(
                        cats.getString(id + ".icon", "CHEST")
                );

                if (icon == null) icon = Material.CHEST;

                inv.setItem(
                        slot,
                        item(
                                icon,
                                cats.getString(id + ".name", id),
                                List.of(
                                        "&7Nhấn để mở danh mục",
                                        "&8" + id
                                )
                        )
                );

                slot = slot >= 16 ? slot + 2 : slot + 1;
            }
        }

        inv.setItem(
                22,
                item(
                        Material.SUNFLOWER,
                        "&6Số dư Token",
                        List.of(
                                "&f" + fmt(balance(p.getUniqueId())) + " Token"
                        )
                )
        );

        p.openInventory(inv);

        p.playSound(
                p.getLocation(),
                Sound.BLOCK_AMETHYST_BLOCK_RESONATE,
                0.7f,
                1.2f
        );
    }

    private void openCategory(Player p, String category) {

        Inventory inv = Bukkit.createInventory(
                null,
                54,
                SHOP_TITLE + " " + category
        );

        openCategory.put(p.getUniqueId(), category);

        // Chỉ xóa dữ liệu của người đang mở shop
        Map<Integer, String> playerItems = new HashMap<>();

        ConfigurationSection items =
                shop.getConfigurationSection("items");

        int slot = 0;

        if (items != null) {

            for (String id : items.getKeys(false)) {

                ConfigurationSection sec =
                        items.getConfigurationSection(id);

                if (sec == null) continue;

                if (!sec.getString(
                        "category",
                        "special"
                ).equalsIgnoreCase(category)) continue;

                Material mat = Material.matchMaterial(
                        sec.getString("material", "STONE")
                );

                if (mat == null) continue;

                List<String> lore =
                        new ArrayList<>(sec.getStringList("lore"));

                lore.add("");
                lore.add("&6Giá: &e" + fmt(sec.getDouble("price")) + " Token");
                lore.add("&aNhấn để mua");

                inv.setItem(
                        slot,
                        item(
                                mat,
                                sec.getString("name", id),
                                lore
                        )
                );

                playerItems.put(slot, id);

                if (++slot >= 45) break;
            }
        }

        slotItems.put(p.getUniqueId(), playerItems);

        inv.setItem(
                49,
                item(
                        Material.ARROW,
                        "&eQuay lại",
                        List.of("&7Về danh mục")
                )
        );

        p.openInventory(inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {

        if (!(e.getWhoClicked() instanceof Player p)) return;

        String title = e.getView().getTitle();

        if (title.equals(MAIN_TITLE)) {

            e.setCancelled(true);

            if (e.getRawSlot() < 0 ||
                    e.getRawSlot() >= e.getInventory().getSize()) return;

            ItemStack clicked = e.getCurrentItem();

            if (clicked == null || !clicked.hasItemMeta()) return;

            String category = ChatColor.stripColor(
                    clicked.getItemMeta().getLore() == null ||
                            clicked.getItemMeta().getLore().size() < 2
                            ? ""
                            : clicked.getItemMeta().getLore().get(1)
            );

            if (!category.isBlank() &&
                    shop.isConfigurationSection("categories." + category)) {

                openCategory(p, category);
            }

            return;
        }

        if (title.startsWith(SHOP_TITLE)) {

            e.setCancelled(true);

            if (e.getRawSlot() < 0 ||
                    e.getRawSlot() >= e.getInventory().getSize()) return;

            if (e.getRawSlot() == 49) {

                openMain(p);
                return;
            }

            Map<Integer, String> playerItems =
                    slotItems.get(p.getUniqueId());

            if (playerItems == null) return;

            String id = playerItems.get(e.getRawSlot());

            if (id != null) {
                buy(p, id);
            }
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {

        String title = e.getView().getTitle();

        if (title.equals(MAIN_TITLE) ||
                title.startsWith(SHOP_TITLE)) {

            e.setCancelled(true);
        }
    }

    // =========================
    // PURCHASE
    // =========================

    private void buy(Player p, String id) {

        ConfigurationSection sec =
                shop.getConfigurationSection("items." + id);

        if (sec == null) return;

        double price = sec.getDouble("price", -1);

        if (price < 0 || !Double.isFinite(price)) return;

        if (balance(p.getUniqueId()) < price) {

            send(p, "not-enough-token");
            return;
        }

        String command = sec.getString(
                "give-command",
                ""
        ).trim();

        if (!command.isEmpty()) {

            if (command.toLowerCase(Locale.ROOT)
                    .startsWith("amethysttools") &&
                    Bukkit.getPluginManager().getPlugin(
                            "AmethystTools"
                    ) == null) {

                p.sendMessage(
                        "§cAmethystTools chưa được cài hoặc chưa bật."
                );

                return;
            }

            setTokenBalance(
                    p,
                    balance(p.getUniqueId()) - price
            );

            Bukkit.dispatchCommand(
                    Bukkit.getConsoleSender(),
                    command.replace("%player%", p.getName())
            );

        } else {

            Material mat = Material.matchMaterial(
                    sec.getString("material", "STONE")
            );

            if (mat == null) {

                p.sendMessage(
                        "§cMaterial không hợp lệ trong shop.yml: " + id
                );

                return;
            }

            int amount = Math.max(
                    1,
                    sec.getInt("amount", 1)
            );

            ItemStack stack = new ItemStack(
                    mat,
                    Math.min(amount, mat.getMaxStackSize())
            );

            ItemMeta meta = stack.getItemMeta();

            if (meta != null) {

                meta.setDisplayName(
                        color(sec.getString("name", id))
                );

                List<String> lore = sec.getStringList("lore");

                if (!lore.isEmpty()) {

                    meta.setLore(
                            lore.stream().map(this::color).toList()
                    );
                }

                ConfigurationSection ench =
                        sec.getConfigurationSection("enchants");

                if (ench != null) {

                    for (String key : ench.getKeys(false)) {

                        try {

                            Enchantment enchant =
                                    Enchantment.getByName(
                                            key.toUpperCase(Locale.ROOT)
                                    );

                            if (enchant != null) {

                                meta.addEnchant(
                                        enchant,
                                        ench.getInt(key),
                                        true
                                );
                            }

                        } catch (Exception ignored) {}
                    }
                }

                stack.setItemMeta(meta);
            }

            if (p.getInventory().firstEmpty() == -1) {

                send(p, "not-enough-space");
                return;
            }

            setTokenBalance(
                    p,
                    balance(p.getUniqueId()) - price
            );

            p.getInventory().addItem(stack);
        }

        p.sendMessage(
                color(
                        messages.getString("prefix", "")
                                + messages.getString("bought")
                                .replace(
                                        "%item%",
                                        sec.getString("name", id)
                                )
                                .replace(
                                        "%price%",
                                        fmt(price)
                                )
                )
        );

        p.playSound(
                p.getLocation(),
                Sound.ENTITY_EXPERIENCE_ORB_PICKUP,
                0.8f,
                1.3f
        );
    }

    // =========================
    // TAB COMPLETE
    // =========================

    @Override
    public List<String> onTabComplete(
            CommandSender sender,
            Command command,
            String alias,
            String[] args
    ) {

        if (args.length == 1) {

            return starts(
                    List.of(
                            "balance",
                            "shop",
                            "exchange",
                            "top",
                            "pay",
                            "help",
                            "admin"
                    ),
                    args[0]
            );
        }

        if (args[0].equalsIgnoreCase("admin")) {

            if (!sender.hasPermission("endmctoken.admin")) {
                return List.of();
            }

            if (args.length == 2) {

                return starts(
                        List.of("give", "take", "set", "reload"),
                        args[1]
                );
            }

            if (args.length == 3 &&
                    !args[1].equalsIgnoreCase("reload")) {

                return null;
            }
        }

        if (args[0].equalsIgnoreCase("pay") &&
                args.length == 2) {

            return null;
        }

        if (args[0].equalsIgnoreCase("balance") &&
                args.length == 2 &&
                sender.hasPermission("endmctoken.admin")) {

            return null;
        }

        return List.of();
    }

    private List<String> starts(
            List<String> options,
            String prefix
    ) {

        return options.stream()
                .filter(s -> s.toLowerCase(Locale.ROOT)
                        .startsWith(prefix.toLowerCase(Locale.ROOT)))
                .toList();
    }

    // =========================
    // PLACEHOLDER API
    // =========================

    public static final class TokenExpansion
            extends PlaceholderExpansion {

        private final HynelToken plugin;

        TokenExpansion(HynelToken plugin) {
            this.plugin = plugin;
        }

        @Override
        public String getIdentifier() {
            return "hyneltoken";
        }

        @Override
        public String getAuthor() {
            return "ENDMC";
        }

        @Override
        public String getVersion() {
            return plugin.getDescription().getVersion();
        }

        @Override
        public boolean persist() {
            return true;
        }

        @Override
        public String onRequest(
                OfflinePlayer player,
                String params
        ) {

            if (player == null) return "0";

            if (params.equalsIgnoreCase("balance")) {

                return plugin.fmt(
                        plugin.getTokenBalance(player)
                );
            }

            return null;
        }
    }
}

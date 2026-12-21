package fun.bonusbox.bases;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

public final class BonusBases extends JavaPlugin implements TabExecutor {

    public static final int GRID = 1000;
    public static final String PREFIX = "&#B987F5[База] &f";
    private static final LegacyComponentSerializer LEG =
            LegacyComponentSerializer.builder().character('&').hexColors().build();

    public static BonusBases I;

    public World world;
    public int spacing = 256;
    public int baseY = 100;
    public final Map<UUID, Base> bases = new HashMap<>();
    public final Map<Integer, Base> bySlot = new HashMap<>();
    public int nextSlot = 0;
    public boolean dirty = false;

    public Island island;
    public Raids raids;
    public Menus menus;
    public Holos holos;

    public NamespacedKey KEY_CORE, KEY_MASTER, KEY_SELLER, KEY_RAIDKEY, KEY_HOLO, KEY_BASECOIN, KEY_DYNAMITE, KEY_LOCKCHEST;

    private File dataFile;
    private final Map<UUID, Object[]> invites = new HashMap<>(); // target -> {ownerUUID, "guest"/"party", expireMs}

    // ---------- utils ----------
    public static Component c(String s) {
        return LEG.deserialize(s);
    }

    public static Component noItalic(String s) {
        return LEG.deserialize(s).decoration(TextDecoration.ITALIC, false);
    }

    public static void msg(CommandSender s, String text) {
        s.sendMessage(c(PREFIX + text));
    }

    public static String num(double d) {
        return String.valueOf((long) d);
    }

    public String today() {
        return LocalDate.now().toString();
    }

    public Location mainSpawn() {
        return Bukkit.getWorlds().get(0).getSpawnLocation();
    }

    // ---------- lifecycle ----------
    @Override
    public void onLoad() {
        saveDefaultConfig();
        dataFile = new File(getDataFolder(), "data.yml");
        if (!dataFile.exists()) {
            // вайп: нет данных -> удаляем старый мир баз
            File wf = new File(Bukkit.getWorldContainer(), getConfig().getString("world", "bases"));
            if (wf.exists()) {
                deleteRecursive(wf.toPath());
                getLogger().info("data.yml не найден: мир баз удалён (вайп).");
            }
        }
    }

    @Override
    public void onEnable() {
        I = this;
        KEY_CORE = new NamespacedKey(this, "core");
        KEY_MASTER = new NamespacedKey(this, "master");
        KEY_SELLER = new NamespacedKey(this, "seller");
        KEY_RAIDKEY = new NamespacedKey(this, "raidkey");
        KEY_HOLO = new NamespacedKey(this, "holo");
        KEY_BASECOIN = new NamespacedKey(this, "basecoin");
        KEY_DYNAMITE = new NamespacedKey(this, "dynamite");
        KEY_LOCKCHEST = new NamespacedKey(this, "lockchest");
        spacing = getConfig().getInt("spacing", 256);
        baseY = getConfig().getInt("base-y", 100);

        island = new Island(this);
        raids = new Raids(this);
        menus = new Menus(this);
        holos = new Holos(this);

        load();
        createWorld();
        saveNow();

        Bukkit.getPluginManager().registerEvents(new Listeners(this), this);
        getCommand("base").setExecutor(this);
        getCommand("base").setTabCompleter(this);

        Bukkit.getScheduler().runTaskTimer(this, () -> {
            if (dirty) saveNow();
        }, 600L, 600L);
        Bukkit.getScheduler().runTaskTimer(this, this::mineTick, 20L, 20L);
        Bukkit.getScheduler().runTaskTimer(this, () -> holos.tick(), 20L, 20L);
        Bukkit.getScheduler().runTaskTimer(this, () -> raids.tick(), 20L, 20L);
        Bukkit.getScheduler().runTaskTimer(this, () -> menus.refreshOpen(), 20L, 20L);
    }

    @Override
    public void onDisable() {
        if (raids != null) raids.endAll();
        saveNow();
    }

    private void createWorld() {
        String name = getConfig().getString("world", "bases");
        world = new WorldCreator(name).generator(new VoidGen()).createWorld();
        if (world != null) world.setSpawnLocation(spacing / 2, baseY + 1, spacing / 2);
    }

    // ---------- data ----------
    private void load() {
        bases.clear();
        bySlot.clear();
        if (!dataFile.exists()) {
            nextSlot = 0;
            return;
        }
        YamlConfiguration y = YamlConfiguration.loadConfiguration(dataFile);
        nextSlot = y.getInt("next-slot", 0);
        ConfigurationSection sec = y.getConfigurationSection("bases");
        if (sec == null) return;
        for (String k : sec.getKeys(false)) {
            UUID id;
            try {
                id = UUID.fromString(k);
            } catch (Exception ex) {
                continue;
            }
            ConfigurationSection s = sec.getConfigurationSection(k);
            if (s == null) continue;
            Base b = new Base(id);
            b.ownerName = s.getString("name", "?");
            b.slot = s.getInt("slot");
            b.core = s.getInt("core", 1);
            b.gate = s.getInt("gate", 1);
            b.prot = s.getInt("prot", 1);
            b.size = s.getInt("size", 1);
            for (int m = 0; m < 3; m++) {
                b.mine[m] = s.getInt("mine" + m + ".level", 1);
                b.refills[m] = s.getInt("mine" + m + ".refills", 0);
                b.refillDay[m] = s.getString("mine" + m + ".day", "");
                b.empty[m] = s.getBoolean("mine" + m + ".empty", false);
                b.emptyAt[m] = s.getLong("mine" + m + ".emptyAt", 0L);
            }
            b.extra = s.getInt("extra", 0);
            b.extraDay = s.getString("extraDay", "");
            b.coins = s.getDouble("coins", 0);
            b.vault = s.getDouble("vault", 0);
            b.vaultAt = s.getLong("vaultAt", 0L);
            b.shield = s.getLong("shield", 0L);
            b.boost = s.getLong("boost", 0L);
            b.raidLog = s.getString("raidLog", "");
            b.gateHp = s.getDouble("gateHp", -1);
            b.coreHp = s.getDouble("coreHp", -1);
            b.gateDown = s.getBoolean("gateDown", false);
            b.coreDown = s.getBoolean("coreDown", false);
            for (String u : s.getStringList("party")) {
                try {
                    b.party.add(UUID.fromString(u));
                } catch (Exception ignored) {
                }
            }
            bases.put(id, b);
            bySlot.put(b.slot, b);
        }
    }

    public void saveNow() {
        dirty = false;
        YamlConfiguration y = new YamlConfiguration();
        y.set("next-slot", nextSlot);
        for (Base b : bases.values()) {
            String p = "bases." + b.owner;
            y.set(p + ".name", b.ownerName);
            y.set(p + ".slot", b.slot);
            y.set(p + ".core", b.core);
            y.set(p + ".gate", b.gate);
            y.set(p + ".prot", b.prot);
            y.set(p + ".size", b.size);
            for (int m = 0; m < 3; m++) {
                y.set(p + ".mine" + m + ".level", b.mine[m]);
                y.set(p + ".mine" + m + ".refills", b.refills[m]);
                y.set(p + ".mine" + m + ".day", b.refillDay[m]);
                y.set(p + ".mine" + m + ".empty", b.empty[m]);
                y.set(p + ".mine" + m + ".emptyAt", b.emptyAt[m]);
            }
            y.set(p + ".extra", b.extra);
            y.set(p + ".extraDay", b.extraDay);
            y.set(p + ".coins", b.coins);
            y.set(p + ".vault", b.vault);
            y.set(p + ".vaultAt", b.vaultAt);
            y.set(p + ".shield", b.shield);
            y.set(p + ".boost", b.boost);
            y.set(p + ".raidLog", b.raidLog);
            y.set(p + ".gateHp", b.gateHp);
            y.set(p + ".coreHp", b.coreHp);
            y.set(p + ".gateDown", b.gateDown);
            y.set(p + ".coreDown", b.coreDown);
            List<String> party = new ArrayList<>();
            for (UUID u : b.party) party.add(u.toString());
            y.set(p + ".party", party);
        }
        try {
            getDataFolder().mkdirs();
            y.save(dataFile);
        } catch (IOException ex) {
            getLogger().warning("Не удалось сохранить data.yml: " + ex.getMessage());
        }
    }

    private static void deleteRecursive(Path path) {
        try (Stream<Path> s = Files.walk(path)) {
            s.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
    }

    // ---------- lookup ----------
    public Base baseAt(Location l) {
        if (l == null || world == null || !l.getWorld().equals(world)) return null;
        int x = l.getBlockX(), z = l.getBlockZ();
        if (x < 0 || z < 0) return null;
        int gx = Math.floorDiv(x, spacing), gz = Math.floorDiv(z, spacing);
        if (gx >= GRID) return null;
        return bySlot.get(gz * GRID + gx);
    }

    public Base findBase(String name) {
        for (Base b : bases.values()) {
            if (b.ownerName.equalsIgnoreCase(name)) return b;
        }
        return null;
    }

    public boolean canEnter(Player pl, Base b) {
        if (b.isMember(pl.getUniqueId()) || b.guests.contains(pl.getUniqueId())) return true;
        Raids.Raid r = raids.byRaider.get(pl.getUniqueId());
        return r != null && r.target == b;
    }

    // ---------- config helpers ----------
    public double cost(String path, int level) {
        List<Double> l = getConfig().getDoubleList(path);
        if (level - 1 < 0 || level - 1 >= l.size()) return -1;
        return l.get(level - 1);
    }

    public double listVal(String path, int level) {
        List<Double> l = getConfig().getDoubleList(path);
        if (l.isEmpty()) return 0;
        int i = Math.max(0, Math.min(level, l.size()) - 1);
        return l.get(i);
    }

    public Material mat(String name, Material def) {
        Material m = name == null ? null : Material.matchMaterial(name);
        return m == null ? def : m;
    }

    public void accrue(Base b) {
        long now = System.currentTimeMillis();
        if (b.vaultAt == 0L) {
            b.vaultAt = now;
            dirty = true;
            return;
        }
        if (b.coreDown) { // ядро разрушено — ничего не копится
            b.vaultAt = now;
            return;
        }
        double perDay = listVal("core.daily-coins", b.core);
        double rate = perDay * (now < b.boost ? 2.0 : 1.0);
        double cap = perDay * getConfig().getDouble("core.vault-days", 1);
        double add = rate * ((now - b.vaultAt) / 86400000.0);
        b.vault = Math.min(cap, b.vault + add);
        b.vaultAt = now;
        dirty = true;
    }

    /** Множитель выплаты: чем меньше накоплено (от потолка), тем меньше платят. 1.0 = хранилище полное. */
    public double collectMult(Base b) {
        double min = getConfig().getDouble("core.collect-min-mult", 0.6);
        double cap = listVal("core.daily-coins", b.core) * getConfig().getDouble("core.vault-days", 1);
        double fill = cap <= 0 ? 1.0 : Math.max(0.0, Math.min(1.0, b.vault / cap));
        return min + (1.0 - min) * fill;
    }

    public int refillLimit(Base b) {
        int lim = getConfig().getInt("mines.refills-per-day", 3);
        if (today().equals(b.extraDay)) lim += b.extra;
        return lim;
    }

    public int refillsUsed(Base b, int m) {
        return today().equals(b.refillDay[m]) ? b.refills[m] : 0;
    }

    // ---------- items ----------
    public ItemStack raidKey(int amount) {
        ItemStack it = new ItemStack(Material.PAPER, Math.max(1, amount));
        ItemMeta meta = it.getItemMeta();
        meta.displayName(noItalic("&#FF6B6B⚔ Рейд-ключ"));
        List<Component> lore = new ArrayList<>();
        lore.add(noItalic("&7Найдёт случайную базу для рейда."));
        lore.add(noItalic("&7Сломай ворота, затем ядро."));
        lore.add(noItalic("&aПКМ, чтобы начать рейд"));
        meta.lore(lore);
        NamespacedKey model = NamespacedKey.fromString(getConfig().getString("raid.key-model", "ghostcandy:raid_key"));
        if (model != null) meta.setItemModel(model);
        meta.getPersistentDataContainer().set(KEY_RAIDKEY, PersistentDataType.BYTE, (byte) 1);
        it.setItemMeta(meta);
        return it;
    }

    public boolean isRaidKey(ItemStack it) {
        if (it == null || it.getType() == Material.AIR || !it.hasItemMeta()) return false;
        return it.getItemMeta().getPersistentDataContainer().has(KEY_RAIDKEY, PersistentDataType.BYTE);
    }

    public ItemStack coreItem(Base b) {
        List<String> models = getConfig().getStringList("core.models");
        List<Integer> from = getConfig().getIntegerList("core.model-from-level");
        String chosen = models.isEmpty() ? null : models.get(0);
        for (int i = 0; i < models.size() && i < from.size(); i++) {
            if (b.core >= from.get(i)) chosen = models.get(i);
        }
        ItemStack it = new ItemStack(Material.PAPER);
        ItemMeta meta = it.getItemMeta();
        NamespacedKey k = chosen == null ? null : NamespacedKey.fromString(chosen);
        if (k != null) meta.setItemModel(k);
        it.setItemMeta(meta);
        return it;
    }

    /** Сундук с замком: рейдер открывает его долгим удержанием клика. */
    public ItemStack lockChest(int amount) {
        ItemStack it = new ItemStack(Material.CHEST, Math.max(1, amount));
        ItemMeta meta = it.getItemMeta();
        meta.displayName(noItalic("&6Сундук с замком"));
        List<Component> lore = new ArrayList<>();
        lore.add(noItalic("&7Рейдер открывает его, удерживая клик"));
        lore.add(noItalic("&f" + getConfig().getInt("chest.lock-seconds", 10) + " &7секунд."));
        meta.lore(lore);
        meta.getPersistentDataContainer().set(KEY_LOCKCHEST, PersistentDataType.BYTE, (byte) 1);
        it.setItemMeta(meta);
        return it;
    }

    public boolean isLockChest(ItemStack it) {
        if (it == null || !it.hasItemMeta()) return false;
        return it.getItemMeta().getPersistentDataContainer().has(KEY_LOCKCHEST, PersistentDataType.BYTE);
    }

    /** Динамит типа 1..4. */
    public ItemStack dynamite(int type, int amount) {
        List<String> names = getConfig().getStringList("dynamite.names");
        List<String> models = getConfig().getStringList("dynamite.models");
        List<Double> dmg = getConfig().getDoubleList("dynamite.damage");
        int i = Math.max(0, Math.min(type, 4) - 1);
        ItemStack it = new ItemStack(Material.PAPER, Math.max(1, amount));
        ItemMeta meta = it.getItemMeta();
        meta.displayName(noItalic(i < names.size() ? names.get(i) : "&cДинамит"));
        List<Component> lore = new ArrayList<>();
        lore.add(noItalic("&7Урон по воротам или ядру: &c" + (i < dmg.size() ? (long) (double) dmg.get(i) : 0)));
        lore.add(noItalic("&7Применяется только при рейде:"));
        lore.add(noItalic("&aПКМ по воротам или ядру"));
        meta.lore(lore);
        NamespacedKey model = i < models.size() ? NamespacedKey.fromString(models.get(i)) : null;
        if (model != null) meta.setItemModel(model);
        meta.getPersistentDataContainer().set(KEY_DYNAMITE, PersistentDataType.INTEGER, type);
        it.setItemMeta(meta);
        return it;
    }

    /** Тип динамита (1..4) или 0, если предмет не динамит. */
    public int dynamiteType(ItemStack it) {
        if (it == null || it.getType() == Material.AIR || !it.hasItemMeta()) return 0;
        Integer t = it.getItemMeta().getPersistentDataContainer().get(KEY_DYNAMITE, PersistentDataType.INTEGER);
        return t == null ? 0 : t;
    }

    public double dynamiteDamage(int type) {
        List<Double> dmg = getConfig().getDoubleList("dynamite.damage");
        int i = type - 1;
        return i >= 0 && i < dmg.size() ? dmg.get(i) : 0;
    }

    /** Забрать один рейд-ключ из инвентаря. */
    public boolean takeRaidKey(Player pl) {
        ItemStack[] cont = pl.getInventory().getContents();
        for (int i = 0; i < cont.length; i++) {
            ItemStack it = cont[i];
            if (!isRaidKey(it)) continue;
            if (it.getAmount() <= 1) pl.getInventory().setItem(i, null);
            else {
                it.setAmount(it.getAmount() - 1);
                pl.getInventory().setItem(i, it);
            }
            return true;
        }
        return false;
    }

    public ItemStack baseCoin(int amount) {
        ItemStack it = new ItemStack(Material.PAPER, Math.max(1, amount));
        ItemMeta meta = it.getItemMeta();
        meta.displayName(noItalic("&#FFC83A◆ Монета базы"));
        List<Component> lore = new ArrayList<>();
        lore.add(noItalic("&7Обменяй у Продавца баз"));
        lore.add(noItalic("&7на свой летающий остров."));
        meta.lore(lore);
        NamespacedKey model = NamespacedKey.fromString(getConfig().getString("buy.coin-model", "ghostcandy:base_coin"));
        if (model != null) meta.setItemModel(model);
        meta.getPersistentDataContainer().set(KEY_BASECOIN, PersistentDataType.BYTE, (byte) 1);
        it.setItemMeta(meta);
        return it;
    }

    private boolean isBaseCoin(ItemStack it) {
        if (it == null || it.getType() == Material.AIR || !it.hasItemMeta()) return false;
        return it.getItemMeta().getPersistentDataContainer().has(KEY_BASECOIN, PersistentDataType.BYTE);
    }

    public int countBaseCoins(Player pl) {
        int n = 0;
        for (ItemStack it : pl.getInventory().getContents()) {
            if (isBaseCoin(it)) n += it.getAmount();
        }
        return n;
    }

    public boolean takeBaseCoins(Player pl, int amount) {
        if (countBaseCoins(pl) < amount) return false;
        int left = amount;
        ItemStack[] cont = pl.getInventory().getContents();
        for (int i = 0; i < cont.length && left > 0; i++) {
            ItemStack it = cont[i];
            if (!isBaseCoin(it)) continue;
            int take = Math.min(left, it.getAmount());
            it.setAmount(it.getAmount() - take);
            pl.getInventory().setItem(i, it.getAmount() <= 0 ? null : it);
            left -= take;
        }
        return true;
    }

    /** Списать поинты (PlayerPoints). */
    public boolean payPoints(Player pl, int cost) {
        int bal = Eco.look(pl.getUniqueId());
        if (bal < 0) {
            msg(pl, "&cPlayerPoints недоступен, сообщи администратору.");
            return false;
        }
        if (bal < cost) {
            msg(pl, "Не хватает поинтов: нужно &6" + cost + "&f, у тебя &6" + bal);
            return false;
        }
        return Eco.take(pl.getUniqueId(), cost);
    }

    public void give(Player pl, ItemStack it) {
        Map<Integer, ItemStack> left = pl.getInventory().addItem(it);
        for (ItemStack r : left.values()) pl.getWorld().dropItem(pl.getLocation(), r);
    }

    // ---------- bases ----------
    public Base createBase(Player pl) {
        if (bases.containsKey(pl.getUniqueId())) return bases.get(pl.getUniqueId());
        Base b = new Base(pl.getUniqueId());
        b.ownerName = pl.getName();
        b.slot = nextSlot++;
        b.vaultAt = System.currentTimeMillis();
        bases.put(b.owner, b);
        bySlot.put(b.slot, b);
        island.build(b);
        saveNow();
        return b;
    }

    public void teleportHome(Player pl, Base b) {
        pl.teleport(island.home(b));
    }

    // ---------- mines ----------
    private void mineTick() {
        if (world == null) return;
        long now = System.currentTimeMillis();
        String today = today();
        long delay = getConfig().getLong("mines.refill-delay-seconds", 300) * 1000L;
        List<Integer> unlock = getConfig().getIntegerList("mines.unlock-core-level");
        for (Base b : new ArrayList<>(bases.values())) {
            for (int m = 0; m < 3; m++) {
                int need = m < unlock.size() ? unlock.get(m) : 1;
                if (b.core < need || !b.empty[m]) continue;
                if (now < b.emptyAt[m] + delay) continue;
                if (!island.chunkLoaded(b)) continue;
                if (!today.equals(b.refillDay[m])) {
                    b.refillDay[m] = today;
                    b.refills[m] = 0;
                }
                if (b.refills[m] >= refillLimit(b)) continue;
                island.fillMine(b, m);
                b.refills[m]++;
                b.empty[m] = false;
                dirty = true;
            }
        }
    }

    // ---------- invites ----------
    private void invite(Player owner, Player target, String type) {
        invites.put(target.getUniqueId(), new Object[]{owner.getUniqueId(), type,
                System.currentTimeMillis() + getConfig().getLong("invite-seconds", 60) * 1000L});
        msg(target, "&#B987F5" + owner.getName() + " &fприглашает тебя "
                + ("party".equals(type) ? "в &eкоманду базы" : "&eв гости на базу") + "&f. Напиши &a/base accept");
        msg(owner, "Приглашение отправлено игроку &f" + target.getName());
    }

    // ---------- commands ----------
    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        boolean admin = s.hasPermission("bonusbases.admin");
        if (a.length > 0 && admin && handleAdmin(s, a)) return true;
        if (!(s instanceof Player pl)) {
            msg(s, "Только для игроков (админ-команды: /base give|shield|boost|refills|reload|wipe)");
            return true;
        }
        Base own = bases.get(pl.getUniqueId());
        String sub = a.length == 0 ? "home" : a[0].toLowerCase();
        switch (sub) {
            case "home" -> {
                if (own == null) {
                    msg(pl, "У тебя нет базы. Купи её у жителя на спавне.");
                    return true;
                }
                if (raids.byRaider.containsKey(pl.getUniqueId())) {
                    msg(pl, "Во время рейда нельзя.");
                    return true;
                }
                teleportHome(pl, own);
            }
            case "menu" -> {
                if (own == null) {
                    msg(pl, "У тебя нет базы.");
                    return true;
                }
                menus.openMaster(pl, own);
            }
            case "invite" -> {
                if (own == null || a.length < 2) {
                    msg(pl, "Использование: /base invite <ник>");
                    return true;
                }
                Player t = Bukkit.getPlayerExact(a[1]);
                if (t == null || t.equals(pl)) {
                    msg(pl, "Игрок не найден.");
                    return true;
                }
                invite(pl, t, "guest");
            }
            case "party" -> {
                if (own == null || a.length < 2) {
                    msg(pl, "Использование: /base party add|remove|list <ник>");
                    return true;
                }
                String act = a[1].toLowerCase();
                if (act.equals("list")) {
                    List<String> names = new ArrayList<>();
                    for (UUID u : own.party) {
                        names.add(Bukkit.getOfflinePlayer(u).getName() == null ? u.toString() : Bukkit.getOfflinePlayer(u).getName());
                    }
                    msg(pl, "Команда базы (" + own.party.size() + "/" + getConfig().getInt("party.max", 3) + "): &f" + String.join(", ", names));
                } else if (act.equals("add") && a.length >= 3) {
                    Player t = Bukkit.getPlayerExact(a[2]);
                    if (t == null || t.equals(pl)) {
                        msg(pl, "Игрок не найден.");
                        return true;
                    }
                    if (own.party.size() >= getConfig().getInt("party.max", 3)) {
                        msg(pl, "Команда заполнена.");
                        return true;
                    }
                    if (own.party.contains(t.getUniqueId())) {
                        msg(pl, "Он уже в команде.");
                        return true;
                    }
                    invite(pl, t, "party");
                } else if (act.equals("remove") && a.length >= 3) {
                    UUID rem = null;
                    for (UUID u : own.party) {
                        String n = Bukkit.getOfflinePlayer(u).getName();
                        if (n != null && n.equalsIgnoreCase(a[2])) rem = u;
                    }
                    if (rem == null) {
                        msg(pl, "Такого игрока нет в команде.");
                        return true;
                    }
                    own.party.remove(rem);
                    dirty = true;
                    msg(pl, "Игрок убран из команды.");
                    Player rp = Bukkit.getPlayer(rem);
                    if (rp != null) {
                        msg(rp, "Тебя убрали из команды базы &f" + own.ownerName);
                        if (baseAt(rp.getLocation()) == own) rp.teleport(mainSpawn());
                    }
                } else {
                    msg(pl, "Использование: /base party add|remove|list <ник>");
                }
            }
            case "accept" -> {
                Object[] inv = invites.remove(pl.getUniqueId());
                if (inv == null || System.currentTimeMillis() > (Long) inv[2]) {
                    msg(pl, "Нет активных приглашений.");
                    return true;
                }
                Base ob = bases.get((UUID) inv[0]);
                if (ob == null) return true;
                if ("party".equals(inv[1])) {
                    if (ob.party.size() >= getConfig().getInt("party.max", 3)) {
                        msg(pl, "Команда уже заполнена.");
                        return true;
                    }
                    if (!ob.party.contains(pl.getUniqueId())) ob.party.add(pl.getUniqueId());
                    dirty = true;
                    msg(pl, "Ты в команде базы &f" + ob.ownerName + "&f! Телепорт: &a/base visit " + ob.ownerName);
                    Player o = Bukkit.getPlayer(ob.owner);
                    if (o != null) msg(o, pl.getName() + " принял приглашение в команду.");
                } else {
                    ob.guests.add(pl.getUniqueId());
                    pl.teleport(island.home(ob));
                    msg(pl, "Ты в гостях у &f" + ob.ownerName + "&f. Ничего трогать нельзя. Уйдёшь — вернуться только по новому приглашению.");
                }
            }
            case "visit" -> {
                if (a.length < 2) {
                    msg(pl, "Использование: /base visit <владелец>");
                    return true;
                }
                Base t = findBase(a[1]);
                if (t == null || !t.isMember(pl.getUniqueId())) {
                    msg(pl, "Ты не в команде этой базы.");
                    return true;
                }
                teleportHome(pl, t);
            }
            case "kick" -> {
                if (own == null || a.length < 2) return true;
                Player t = Bukkit.getPlayerExact(a[1]);
                if (t == null) return true;
                own.guests.remove(t.getUniqueId());
                if (baseAt(t.getLocation()) == own && !own.isMember(t.getUniqueId())) t.teleport(mainSpawn());
                msg(pl, "Гость удалён.");
            }
            case "leave" -> {
                for (Base b : bases.values()) {
                    if (b.party.remove(pl.getUniqueId())) {
                        dirty = true;
                        msg(pl, "Ты вышел из команды базы &f" + b.ownerName);
                        if (baseAt(pl.getLocation()) == b) pl.teleport(mainSpawn());
                    }
                }
            }
            case "back" -> {
                Raids.Raid r = raids.byRaider.get(pl.getUniqueId());
                if (r == null) msg(pl, "Ты не в рейде.");
                else if (!r.waiting) msg(pl, "Ты уже на рейде. Возвращаться нужно только после смерти.");
                else if (System.currentTimeMillis() < r.backAt) {
                    msg(pl, "Подожди ещё &f" + ((r.backAt - System.currentTimeMillis() + 999) / 1000) + " &fсек.");
                } else {
                    r.waiting = false;
                    pl.teleport(island.raidSpawn(r.target));
                    msg(pl, "Ты снова на рейде. Осталось попыток: &f"
                            + (getConfig().getInt("raid.max-deaths", 3) - r.deaths));
                }
            }
            case "raid" -> {
                if (a.length > 1 && a[1].equalsIgnoreCase("cancel")) {
                    Raids.Raid r = raids.byRaider.get(pl.getUniqueId());
                    if (r == null) msg(pl, "Ты не в рейде.");
                    else raids.end(r, false);
                } else {
                    msg(pl, "Рейд начинается правым кликом по &cРейд-ключу&f. Отмена: /base raid cancel");
                }
            }
            default -> {
                msg(pl, "Команды: &a/base&f, &a/base menu&f, &a/base invite <ник>&f, &a/base party add|remove|list&f, &a/base accept&f, &a/base visit <владелец>&f, &a/base kick <ник>&f, &a/base leave&f, &a/base back &7(вернуться на рейд после смерти)");
            }
        }
        return true;
    }

    private boolean handleAdmin(CommandSender s, String[] a) {
        String sub = a[0].toLowerCase();
        switch (sub) {
            case "give" -> {
                if (a.length < 3) {
                    msg(s, "/base give <ник> raidkey|basecoin [кол-во] или dynamite <1-4> [кол-во]");
                    return true;
                }
                Player t = Bukkit.getPlayerExact(a[1]);
                if (t == null) {
                    msg(s, "Игрок не в сети.");
                    return true;
                }
                int n = a.length > 3 ? parseInt(a[3], 1) : 1;
                if (a[2].equalsIgnoreCase("dynamite")) {
                    int type = a.length > 3 ? parseInt(a[3], 1) : 1;
                    int cnt = a.length > 4 ? parseInt(a[4], 1) : 1;
                    give(t, dynamite(type, cnt));
                    msg(s, "Выдан динамит типа " + type + " x" + cnt);
                } else if (a[2].equalsIgnoreCase("raidkey")) {
                    give(t, raidKey(n));
                    msg(s, "Выдано рейд-ключей: " + n);
                } else if (a[2].equalsIgnoreCase("basecoin")) {
                    give(t, baseCoin(n));
                    msg(s, "Выдано монет базы: " + n);
                } else {
                    msg(s, "/base give <ник> raidkey|basecoin [кол-во] или dynamite <1-4> [кол-во]");
                }
                return true;
            }
            case "shield", "boost", "refills" -> {
                if (a.length < 3) {
                    msg(s, "/base " + sub + " <ник> <число>");
                    return true;
                }
                Base b = findBase(a[1]);
                if (b == null) {
                    msg(s, "У игрока нет базы.");
                    return true;
                }
                long v = parseInt(a[2], 0);
                long now = System.currentTimeMillis();
                switch (sub) {
                    case "shield" -> b.shield = Math.max(now, b.shield) + v * 3600000L;
                    case "boost" -> b.boost = Math.max(now, b.boost) + v * 3600000L;
                    case "refills" -> {
                        if (!today().equals(b.extraDay)) {
                            b.extraDay = today();
                            b.extra = 0;
                        }
                        b.extra += (int) v;
                    }
                    default -> {
                    }
                }
                dirty = true;
                msg(s, "Готово: " + sub + " " + v + " для " + b.ownerName);
                return true;
            }
            case "info" -> {
                if (a.length < 2) return true;
                Base b = findBase(a[1]);
                if (b == null) {
                    msg(s, "Базы нет.");
                    return true;
                }
                accrue(b);
                msg(s, b.ownerName + ": ядро " + b.core + ", ворота " + b.gate + ", защита " + b.prot + ", размер " + b.size
                        + ", в ядре " + num(b.vault) + ", слот " + b.slot);
                return true;
            }
            case "rebuild" -> {
                if (a.length < 2) {
                    msg(s, "/base rebuild <ник|all> — пересобрать барьеры (убрать старые лишние)");
                    return true;
                }
                if (a[1].equalsIgnoreCase("all")) {
                    for (Base bb : bases.values()) island.rebuildBarriers(bb);
                    msg(s, "Пересборка барьеров запущена для всех баз (займёт несколько секунд).");
                } else {
                    Base bb = findBase(a[1]);
                    if (bb == null) {
                        msg(s, "Базы нет.");
                        return true;
                    }
                    island.rebuildBarriers(bb);
                    msg(s, "Пересборка барьеров запущена.");
                }
                return true;
            }
            case "setseller" -> {
                if (!(s instanceof Player pl)) return true;
                Location l = pl.getLocation();
                l.getWorld().spawn(l, Villager.class, v -> {
                    v.setAI(false);
                    v.setInvulnerable(true);
                    v.setSilent(true);
                    v.setPersistent(true);
                    v.setRemoveWhenFarAway(false);
                    v.setProfession(Villager.Profession.CARTOGRAPHER);
                    v.customName(c("&#FFC83A⛰ Продавец баз"));
                    v.setCustomNameVisible(true);
                    v.getPersistentDataContainer().set(KEY_SELLER, PersistentDataType.BYTE, (byte) 1);
                });
                msg(s, "Продавец баз создан. Чтобы убрать: убей его командой /kill @e[type=villager,limit=1,sort=nearest]");
                return true;
            }
            case "reload" -> {
                reloadConfig();
                spacing = getConfig().getInt("spacing", 256);
                baseY = getConfig().getInt("base-y", 100);
                msg(s, "Конфиг перезагружен.");
                return true;
            }
            case "wipe" -> {
                if (a.length < 2 || !a[1].equalsIgnoreCase("confirm")) {
                    msg(s, "&cЭто удалит ВСЕ базы и данные. Подтверди: /base wipe confirm");
                    return true;
                }
                wipe();
                msg(s, "Вайп завершён.");
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    private void wipe() {
        raids.endAll();
        Location sp = mainSpawn();
        for (Player p : world.getPlayers()) p.teleport(sp);
        String name = world.getName();
        Bukkit.unloadWorld(world, false);
        deleteRecursive(new File(Bukkit.getWorldContainer(), name).toPath());
        bases.clear();
        bySlot.clear();
        invites.clear();
        nextSlot = 0;
        if (dataFile.exists()) dataFile.delete();
        createWorld();
        saveNow();
    }

    private static int parseInt(String s, int def) {
        try {
            return Integer.parseInt(s);
        } catch (Exception e) {
            return def;
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String label, String[] a) {
        if (a.length == 1) {
            List<String> l = new ArrayList<>(List.of("menu", "invite", "party", "accept", "visit", "kick", "leave", "raid", "back"));
            if (s.hasPermission("bonusbases.admin"))
                l.addAll(List.of("give", "shield", "boost", "refills", "info", "setseller", "reload", "wipe", "rebuild"));
            return l;
        }
        if (a.length == 2 && a[0].equalsIgnoreCase("party")) return List.of("add", "remove", "list");
        return null;
    }

    /** Удобно для других классов. */
    public static boolean hasTag(Entity e, NamespacedKey k) {
        return e.getPersistentDataContainer().has(k, PersistentDataType.STRING)
                || e.getPersistentDataContainer().has(k, PersistentDataType.BYTE);
    }
}

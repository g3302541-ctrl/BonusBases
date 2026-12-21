package fun.bonusbox.bases;

import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.Bukkit;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class Menus {

    public static final class MenuHolder implements InventoryHolder {
        public final String type;
        public final UUID base;
        public Inventory inv;
        public List<UUID> list = new ArrayList<>();

        public MenuHolder(String type, UUID base) {
            this.type = type;
            this.base = base;
        }

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    private final BonusBases p;

    public Menus(BonusBases p) {
        this.p = p;
    }

    private ItemStack icon(Material m, String name, List<String> lore) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(BonusBases.noItalic(name));
        List<Component> l = new ArrayList<>();
        for (String s : lore) l.add(BonusBases.noItalic(s));
        meta.lore(l);
        it.setItemMeta(meta);
        return it;
    }

    private ItemStack decorate(ItemStack it, String name, List<String> lore) {
        ItemMeta meta = it.getItemMeta();
        meta.displayName(BonusBases.noItalic(name));
        List<Component> l = new ArrayList<>();
        for (String s : lore) l.add(BonusBases.noItalic(s));
        meta.lore(l);
        it.setItemMeta(meta);
        return it;
    }

    private List<String> costLines(String path, int level) {
        List<String> l = new ArrayList<>();
        double c = p.cost(path, level);
        if (c < 0) {
            l.add("&aМаксимальный уровень");
        } else {
            l.add("&7Улучшение: &6" + BonusBases.num(c) + " поинтов");
            l.add("&aНажмите, чтобы улучшить");
        }
        return l;
    }

    // ---------- главное меню базы ----------
    public void openMaster(Player pl, Base b) {
        MenuHolder h = new MenuHolder("master", b.owner);
        Inventory inv = Bukkit.createInventory(h, 54, BonusBases.c("&#B987F5База: &f" + b.ownerName));
        h.inv = inv;
        fillMaster(inv, pl, b);
        pl.openInventory(inv);
    }

    /** Раз в секунду обновляет открытые меню мастера (таймеры, поинты, состояние). */
    public void refreshOpen() {
        for (Player pl : Bukkit.getOnlinePlayers()) {
            Inventory top = pl.getOpenInventory().getTopInventory();
            if (top.getHolder() instanceof MenuHolder h && h.type.equals("master")) {
                Base b = p.bases.get(h.base);
                if (b != null) fillMaster(top, pl, b);
            }
        }
    }

    private void fillMaster(Inventory inv, Player pl, Base b) {
        p.accrue(b);

        List<String> info = new ArrayList<>();
        info.add("&7Твои поинты: &6" + Math.max(0, Eco.look(pl.getUniqueId())));
        info.add("&7Команда: &f" + b.party.size() + "/" + p.getConfig().getInt("party.max", 3));
        long now = System.currentTimeMillis();
        if (b.shield > now) info.add("&7Щит: &b" + ((b.shield - now) / 60000) + " мин");
        if (b.boost > now) info.add("&7Ускорение ядра: &a" + ((b.boost - now) / 60000) + " мин");
        inv.setItem(4, icon(Material.PAPER, "&#B987F5Твоя база", info));

        // ядро
        List<String> core = new ArrayList<>();
        core.add("&7Уровень: &f" + b.core);
        core.add("&7Поинтов в сутки: &6" + BonusBases.num(p.listVal("core.daily-coins", b.core)));
        core.addAll(costLines("core.upgrade-cost", b.core));
        inv.setItem(10, decorate(p.coreItem(b), "&dЯдро", core));

        // ворота
        List<String> gate = new ArrayList<>();
        gate.add("&7Уровень: &f" + b.gate + "&7/5");
        gate.add("&7Прочность: &f" + BonusBases.num(p.listVal("gate.hp", b.gate)));
        gate.addAll(costLines("gate.upgrade-cost", b.gate));
        inv.setItem(11, icon(p.island.gateMat(b.gate), "&6Ворота", gate));

        // защита ядра
        List<String> prot = new ArrayList<>();
        prot.add("&7Уровень: &f" + b.prot + "&7/5");
        prot.add("&7Прочность ядра: &f" + BonusBases.num(p.listVal("protection.core-hp", b.prot)));
        prot.add("&7Восстановление: &f" + BonusBases.num(p.listVal("protection.regen-per-minute", b.prot)) + "/мин");
        prot.addAll(costLines("protection.upgrade-cost", b.prot));
        inv.setItem(12, icon(Material.SHIELD, "&bЗащита ядра", prot));

        // ремонт ворот
        List<String> rg = new ArrayList<>();
        double gmax = p.raids.gateMax(b);
        rg.add(b.gateDown ? "&cВорота разрушены" : "&7Прочность: &f" + (long) p.raids.gateHp(b) + "&7/&f" + (long) gmax);
        rg.add("&7Починка: &a+" + (long) p.getConfig().getDouble("gate.repair-hp", 1000) + " HP &7за &6"
                + BonusBases.num(p.getConfig().getDouble("gate.repair-cost", 5000)) + " поинтов");
        long cdLeft = Math.max(0, (b.gateRepairAt + p.getConfig().getLong("gate.repair-cooldown-seconds", 60) * 1000L
                - System.currentTimeMillis() + 999) / 1000);
        rg.add(cdLeft > 0 ? "&7Следующая починка через: &f" + cdLeft + " сек" : "&aМожно чинить прямо сейчас");
        inv.setItem(14, icon(Material.ANVIL, "&6Починить ворота", rg));

        // восстановление ядра
        List<String> rc = new ArrayList<>();
        if (b.coreDown) {
            rc.add("&cЯдро разрушено! Доход не копится.");
            double rcost = p.cost("core.restore-cost", b.core);
            rc.add("&7Цена восстановления: &6" + BonusBases.num(rcost < 0 ? 0 : rcost) + " поинтов");
            rc.add("&aНажмите, чтобы восстановить");
        } else {
            rc.add("&aЯдро цело.");
            rc.add("&7Прочность: &f" + (long) p.raids.coreHp(b) + "&7/&f" + (long) p.raids.coreMax(b));
            rc.add("&7Восстанавливается само.");
        }
        inv.setItem(15, icon(Material.BEACON, "&dСостояние ядра", rc));

        // размер
        List<String> size = new ArrayList<>();
        size.add("&7Уровень: &f" + b.size + "&7/5");
        size.add("&7Радиус острова: &f" + p.island.radius(b));
        size.addAll(costLines("size.upgrade-cost", b.size));
        inv.setItem(13, icon(Material.GRASS_BLOCK, "&aРазмер острова", size));

        // шахты
        int[] slots = {19, 20, 21};
        for (int m = 0; m < 3; m++) {
            List<String> ml = new ArrayList<>();
            if (b.core < p.island.unlockLevel(m)) {
                ml.add("&cЗакрыта");
                ml.add("&7Откроется на ядре уровня &f" + p.island.unlockLevel(m));
                inv.setItem(slots[m], icon(Material.BARRIER, "&7Шахта " + (m + 1), ml));
                continue;
            }
            ml.add("&7Уровень: &f" + b.mine[m] + "&7/4");
            ml.add("&7Руда: &f" + p.island.oreMat(b.mine[m]).name());
            ml.add("&7Блоков за раз: &f" + p.island.mineCount(b.mine[m]));
            int left = p.refillLimit(b) - p.refillsUsed(b, m);
            ml.add("&7Обновлений сегодня: &f" + Math.max(0, left) + "&7/" + p.refillLimit(b));
            ml.addAll(costLines("mines.upgrade-cost", b.mine[m]));
            inv.setItem(slots[m], icon(p.island.oreMat(b.mine[m]), "&eШахта " + (m + 1), ml));
        }

        // сбор монет ядра
        List<String> v = new ArrayList<>();
        p.accrue(b);
        double mult = p.collectMult(b);
        v.add("&7Накоплено поинтов: &6" + BonusBases.num(b.vault));
        v.add("&7Множитель выплаты: &e×" + String.format(java.util.Locale.US, "%.2f", mult));
        v.add("&7Вы получите: &6" + BonusBases.num(Math.floor(b.vault * mult)));
        v.add("&8Чем дольше копится, тем выгоднее забирать");
        v.add("&8(но полное хранилище можно отрейдить)");
        v.add("&aНажмите, чтобы забрать");
        inv.setItem(29, icon(Material.GOLD_INGOT, "&6Монеты ядра", v));

        // рейд-ключ
        List<String> k = new ArrayList<>();
        k.add("&7Найдёт случайную базу для рейда");
        k.add("&7Цена: &6" + BonusBases.num(p.getConfig().getDouble("raid.key-cost", 10000)) + " поинтов");
        k.add("&aНажмите, чтобы купить");
        inv.setItem(31, decorate(p.raidKey(1), "&cРейд-ключ", k));

        // сундуки
        List<String> c1 = new ArrayList<>();
        c1.add("&7Обычный сундук для базы.");
        c1.add("&7Цена: &6" + BonusBases.num(p.getConfig().getDouble("chest.cost", 500)) + " поинтов");
        c1.add("&aНажмите, чтобы купить");
        inv.setItem(33, icon(Material.CHEST, "&eСундук", c1));
        List<String> c2 = new ArrayList<>();
        c2.add("&7Рейдер открывает его, удерживая клик");
        c2.add("&f" + p.getConfig().getInt("chest.lock-seconds", 10) + " &7секунд — рейд дольше.");
        c2.add("&7Цена: &6" + BonusBases.num(p.getConfig().getDouble("chest.lock-cost", 1000)) + " поинтов");
        c2.add("&aНажмите, чтобы купить");
        inv.setItem(34, decorate(p.lockChest(1), "&6Сундук с замком", c2));

        // динамит для рейдов
        List<Double> dcost = p.getConfig().getDoubleList("dynamite.cost");
        for (int t = 1; t <= 3; t++) {
            List<String> dl = new ArrayList<>();
            dl.add("&7Урон по воротам/ядру: &c" + (long) p.dynamiteDamage(t));
            dl.add("&7Цена: &6" + (t - 1 < dcost.size() ? (long) (double) dcost.get(t - 1) : 0) + " поинтов");
            dl.add("&7Работает только во время рейда.");
            dl.add("&aНажмите, чтобы купить");
            inv.setItem(36 + t, decorate(p.dynamite(t, 1), p.getConfig().getStringList("dynamite.names").get(t - 1), dl));
        }

    }

    public void clickMaster(Player pl, Base b, int slot) {
        if (!b.owner.equals(pl.getUniqueId())) {
            BonusBases.msg(pl, "Улучшать может только владелец.");
            return;
        }
        switch (slot) {
            case 10 -> upgrade(pl, b, "core");
            case 11 -> upgrade(pl, b, "gate");
            case 12 -> upgrade(pl, b, "prot");
            case 13 -> upgrade(pl, b, "size");
            case 14 -> repairGate(pl, b);
            case 15 -> restoreCore(pl, b);
            case 19 -> upgradeMine(pl, b, 0);
            case 20 -> upgradeMine(pl, b, 1);
            case 21 -> upgradeMine(pl, b, 2);
            case 29 -> {
                if (b.coreDown) {
                    BonusBases.msg(pl, "Ядро разрушено. Сначала восстанови его.");
                    openMaster(pl, b);
                    return;
                }
                p.accrue(b);
                double mult = p.collectMult(b);
                double take = Math.floor(b.vault * mult);
                if (take < 1) {
                    BonusBases.msg(pl, "В ядре пока пусто.");
                } else {
                    if (Eco.give(pl.getUniqueId(), (int) take)) {
                        b.vault = 0;
                        p.dirty = true;
                        BonusBases.msg(pl, "Получено поинтов: &6" + BonusBases.num(take)
                                + " &7(множитель ×" + String.format(java.util.Locale.US, "%.2f", mult) + ")");
                    } else {
                        BonusBases.msg(pl, "&cНе удалось выдать поинты (PlayerPoints).");
                    }
                }
            }
            case 31 -> {
                double c = p.getConfig().getDouble("raid.key-cost", 10000);
                if (p.payPoints(pl, (int) c)) {
                    p.give(pl, p.raidKey(1));
                    BonusBases.msg(pl, "Куплен рейд-ключ.");
                }
            }
            case 33 -> {
                if (p.payPoints(pl, (int) p.getConfig().getDouble("chest.cost", 500))) {
                    p.give(pl, new ItemStack(Material.CHEST));
                    BonusBases.msg(pl, "Куплен сундук.");
                }
            }
            case 34 -> {
                if (p.payPoints(pl, (int) p.getConfig().getDouble("chest.lock-cost", 1000))) {
                    p.give(pl, p.lockChest(1));
                    BonusBases.msg(pl, "Куплен сундук с замком.");
                }
            }
            case 37, 38, 39 -> {
                int t = slot - 36;
                List<Double> dcost = p.getConfig().getDoubleList("dynamite.cost");
                int c = t - 1 < dcost.size() ? (int) (double) dcost.get(t - 1) : 0;
                if (p.payPoints(pl, c)) {
                    p.give(pl, p.dynamite(t, 1));
                    BonusBases.msg(pl, "Куплен динамит.");
                }
            }
            default -> {
                return;
            }
        }
        openMaster(pl, b);
    }

    private boolean pay(Player pl, Base b, double c) {
        if (c < 0) {
            BonusBases.msg(pl, "Уже максимальный уровень.");
            return false;
        }
        return p.payPoints(pl, (int) c);
    }

    private void upgrade(Player pl, Base b, String what) {
        switch (what) {
            case "core" -> {
                if (b.coreDown) {
                    BonusBases.msg(pl, "Сначала восстанови ядро.");
                    return;
                }
                if (!pay(pl, b, p.cost("core.upgrade-cost", b.core))) return;
                b.core++;
                for (int m = 0; m < 3; m++) {
                    if (b.core == p.island.unlockLevel(m)) {
                        p.island.drawMineFrame(b, m);
                        p.island.fillMine(b, m);
                        b.empty[m] = false;
                    }
                }
                p.island.placeCore(b);
                BonusBases.msg(pl, "Ядро улучшено до уровня &f" + b.core);
            }
            case "gate" -> {
                if (b.raider != null) {
                    BonusBases.msg(pl, "Во время рейда нельзя.");
                    return;
                }
                if (!pay(pl, b, p.cost("gate.upgrade-cost", b.gate))) return;
                b.gate++;
                b.gateHp = -1;
                b.gateDown = false;
                p.island.buildGate(b);
                BonusBases.msg(pl, "Ворота улучшены до уровня &f" + b.gate);
            }
            case "prot" -> {
                if (b.raider != null) {
                    BonusBases.msg(pl, "Во время рейда нельзя.");
                    return;
                }
                if (!pay(pl, b, p.cost("protection.upgrade-cost", b.prot))) return;
                b.prot++;
                if (!b.coreDown) b.coreHp = -1;
                BonusBases.msg(pl, "Защита ядра улучшена до уровня &f" + b.prot);
            }
            case "size" -> {
                if (b.raider != null) {
                    BonusBases.msg(pl, "Во время рейда нельзя.");
                    return;
                }
                if (!pay(pl, b, p.cost("size.upgrade-cost", b.size))) return;
                int oldR = p.island.radius(b);
                b.size++;
                p.island.scheduleRebuild(b, oldR);
                BonusBases.msg(pl, "Остров увеличен! Радиус: &f" + p.island.radius(b));
            }
            default -> {
            }
        }
    }

    private void repairGate(Player pl, Base b) {
        Raids.Raid rd = b.raider == null ? null : p.raids.byRaider.get(b.raider);
        if (rd != null && rd.coreBroken) {
            BonusBases.msg(pl, "Тебя сейчас грабят, чинить поздно.");
            return;
        }
        double max = p.raids.gateMax(b), cur = p.raids.gateHp(b);
        if (!b.gateDown && cur >= max - 0.5) {
            BonusBases.msg(pl, "Ворота целы.");
            return;
        }
        long now = System.currentTimeMillis();
        long cd = p.getConfig().getLong("gate.repair-cooldown-seconds", 60) * 1000L;
        if (now < b.gateRepairAt + cd) {
            BonusBases.msg(pl, "Подожди ещё &f" + ((b.gateRepairAt + cd - now + 999) / 1000) + " &fсек.");
            return;
        }
        int cost = (int) p.getConfig().getDouble("gate.repair-cost", 5000);
        if (!p.payPoints(pl, cost)) return;
        boolean wasDown = b.gateDown;
        b.gateHp = Math.min(max, cur + p.getConfig().getDouble("gate.repair-hp", 1000));
        if (b.gateHp >= max) b.gateHp = -1;
        b.gateDown = false;
        b.gateRepairAt = now;
        p.dirty = true;
        if (wasDown) {
            p.island.buildGate(b);
            if (rd != null) {
                Player rp = Bukkit.getPlayer(rd.raider);
                if (rp != null && rp.getWorld().equals(p.world) && rp.getLocation().getZ() >= p.island.cz(b) + Island.GATE_DZ) {
                    rp.teleport(p.island.raidSpawn(b));
                    BonusBases.msg(rp, "&cЗащитник починил ворота, тебя выкинуло наружу!");
                }
            }
        }
        BonusBases.msg(pl, "Ворота починены: &f" + (long) p.raids.gateHp(b) + "&f/" + (long) max);
    }

    private void restoreCore(Player pl, Base b) {
        if (!b.coreDown) {
            BonusBases.msg(pl, "Ядро цело.");
            return;
        }
        if (b.raider != null) {
            BonusBases.msg(pl, "Во время рейда нельзя.");
            return;
        }
        double c = p.cost("core.restore-cost", b.core);
        if (c < 0) c = 0;
        if (!p.payPoints(pl, (int) c)) return;
        b.coreDown = false;
        b.coreHp = -1;
        b.vaultAt = System.currentTimeMillis();
        p.island.placeCore(b);
        p.dirty = true;
        BonusBases.msg(pl, "Ядро восстановлено! Доход снова копится.");
    }

    private void upgradeMine(Player pl, Base b, int m) {
        if (b.core < p.island.unlockLevel(m)) {
            BonusBases.msg(pl, "Шахта ещё закрыта.");
            return;
        }
        if (!pay(pl, b, p.cost("mines.upgrade-cost", b.mine[m]))) return;
        b.mine[m]++;
        p.island.fillMine(b, m);
        b.empty[m] = false;
        BonusBases.msg(pl, "Шахта " + (m + 1) + " улучшена до уровня &f" + b.mine[m]);
    }

    // ---------- продавец баз ----------
    public void openSeller(Player pl) {
        MenuHolder h = new MenuHolder("seller", null);
        Inventory inv = Bukkit.createInventory(h, 27, BonusBases.c("&#FFC83A⛰ Продавец баз"));
        h.inv = inv;
        Base own = p.bases.get(pl.getUniqueId());
        if (own != null) {
            List<String> l = new ArrayList<>();
            l.add("&7У тебя уже есть база.");
            l.add("&aНажмите, чтобы телепортироваться");
            inv.setItem(13, icon(Material.ENDER_PEARL, "&dНа мою базу", l));
        } else {
            List<String> l = new ArrayList<>();
            l.add("&7Твой личный летающий остров:");
            l.add("&7ядро, шахты, ворота и рейды.");
            l.add("&7Цена: &6" + p.getConfig().getInt("buy.amount", 1) + " Монета базы");
            l.add("&aНажмите, чтобы купить");
            inv.setItem(13, icon(Material.GRASS_BLOCK, "&aКупить базу", l));
        }
        pl.openInventory(inv);
    }

    public void clickSeller(Player pl, int slot) {
        if (slot != 13) return;
        Base own = p.bases.get(pl.getUniqueId());
        if (own != null) {
            pl.closeInventory();
            p.teleportHome(pl, own);
            return;
        }
        int price = p.getConfig().getInt("buy.amount", 1);
        if (!p.takeBaseCoins(pl, price)) {
            BonusBases.msg(pl, "&cНужна Монета базы: " + price + " шт.");
            return;
        }
        pl.closeInventory();
        Base b = p.createBase(pl);
        p.teleportHome(pl, b);
        BonusBases.msg(pl, "&aБаза куплена! Открой меню улучшений: &f/base menu &aили жителя на острове.");
    }

    // ---------- выбор базы для рейда ----------
    public boolean hasRaidKey(Player pl) {
        for (ItemStack it : pl.getInventory().getContents()) {
            if (p.isRaidKey(it)) return true;
        }
        return false;
    }

    public void openRaid(Player pl) {
        Base me = p.bases.get(pl.getUniqueId());
        if (me == null) {
            BonusBases.msg(pl, "Для рейда нужна своя база.");
            return;
        }
        if (p.raids.byRaider.containsKey(pl.getUniqueId())) {
            BonusBases.msg(pl, "Ты уже в рейде.");
            return;
        }
        long cd = p.raids.cooldownLeft(pl);
        if (cd > 0) {
            BonusBases.msg(pl, "Следующий рейд через &f" + (cd / 60) + " мин " + (cd % 60) + " с");
            return;
        }
        List<Base> cand = p.raids.candidates(pl, 5);
        if (cand.isEmpty()) {
            BonusBases.msg(pl, "Пока нет подходящих баз для рейда. Загляни позже. Ключ не потрачен.");
            return;
        }
        MenuHolder h = new MenuHolder("raid", null);
        Inventory inv = Bukkit.createInventory(h, 27, BonusBases.c("&cРейд: выбери базу"));
        h.inv = inv;
        int[] slots = {11, 12, 13, 14, 15};
        for (int i = 0; i < cand.size(); i++) {
            Base t = cand.get(i);
            h.list.add(t.owner);
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            SkullMeta sm = (SkullMeta) head.getItemMeta();
            sm.setOwningPlayer(Bukkit.getOfflinePlayer(t.owner));
            head.setItemMeta(sm);
            List<String> l = new ArrayList<>();
            l.add("&7Ядро: &fур. " + t.core + " &7| Ворота: &fур. " + t.gate + " &7| Защита: &fур. " + t.prot);
            l.add("&7Прочность ворот: &c" + (long) p.listVal("gate.hp", t.gate)
                    + " &7| ядра: &c" + (long) p.listVal("protection.core-hp", t.prot));
            l.add("&7Награда поинтами: ~&6" + (long) p.raids.expectedLoot(t));
            l.add("&7+ часть руды из его шахт");
            l.add(Bukkit.getPlayer(t.owner) != null ? "&aВладелец в сети" : "&8Владелец не в сети");
            l.add("&cНажмите, чтобы напасть");
            inv.setItem(slots[i], decorate(head, "&f" + t.ownerName, l));
        }
        List<String> rl = new ArrayList<>();
        rl.add("&7Бесплатно. Подберёт другие базы.");
        inv.setItem(22, icon(Material.COMPASS, "&eОбновить список", rl));
        pl.openInventory(inv);
    }

    public void clickRaid(Player pl, MenuHolder h, int slot) {
        if (slot == 22) {
            openRaid(pl);
            return;
        }
        int idx = slot - 11;
        if (idx < 0 || idx >= h.list.size()) return;
        Base t = p.bases.get(h.list.get(idx));
        if (t == null) return;
        if (!hasRaidKey(pl)) {
            BonusBases.msg(pl, "Нужен рейд-ключ.");
            pl.closeInventory();
            return;
        }
        pl.closeInventory();
        if (p.raids.start(pl, t)) p.takeRaidKey(pl);
    }
}

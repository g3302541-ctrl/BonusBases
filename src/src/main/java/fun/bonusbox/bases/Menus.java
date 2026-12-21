package fun.bonusbox.bases;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class Menus {

    public static final class MenuHolder implements InventoryHolder {
        public final String type;
        public final UUID base;
        public Inventory inv;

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

    private List<String> costLines(String path, int level) {
        List<String> l = new ArrayList<>();
        double c = p.cost(path, level);
        if (c < 0) {
            l.add("&aМаксимальный уровень");
        } else {
            l.add("&7Улучшение: &6" + BonusBases.num(c) + " монет");
            l.add("&aНажмите, чтобы улучшить");
        }
        return l;
    }

    // ---------- главное меню базы ----------
    public void openMaster(Player pl, Base b) {
        p.accrue(b);
        MenuHolder h = new MenuHolder("master", b.owner);
        Inventory inv = Bukkit.createInventory(h, 54, BonusBases.c("&#B987F5База: &f" + b.ownerName));
        h.inv = inv;

        List<String> info = new ArrayList<>();
        info.add("&7Монеты базы: &6" + BonusBases.num(b.coins));
        info.add("&7Команда: &f" + b.party.size() + "/" + p.getConfig().getInt("party.max", 3));
        long now = System.currentTimeMillis();
        if (b.shield > now) info.add("&7Щит: &b" + ((b.shield - now) / 60000) + " мин");
        if (b.boost > now) info.add("&7Ускорение ядра: &a" + ((b.boost - now) / 60000) + " мин");
        inv.setItem(4, icon(Material.PAPER, "&#B987F5Твоя база", info));

        // ядро
        List<String> core = new ArrayList<>();
        core.add("&7Уровень: &f" + b.core);
        core.add("&7Монет в сутки: &6" + BonusBases.num(p.listVal("core.daily-coins", b.core)));
        core.addAll(costLines("core.upgrade-cost", b.core));
        inv.setItem(10, icon(Material.BEACON, "&dЯдро", core));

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
        v.add("&7Накоплено: &6" + BonusBases.num(b.vault));
        v.add("&aНажмите, чтобы забрать");
        inv.setItem(29, icon(Material.GOLD_INGOT, "&6Монеты ядра", v));

        // рейд-ключ
        List<String> k = new ArrayList<>();
        k.add("&7Найдёт случайную базу для рейда");
        k.add("&7Цена: &6" + BonusBases.num(p.getConfig().getDouble("raid.key-cost", 5000)) + " монет");
        k.add("&aНажмите, чтобы купить");
        inv.setItem(31, icon(Material.TRIPWIRE_HOOK, "&cРейд-ключ", k));

        pl.openInventory(inv);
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
            case 19 -> upgradeMine(pl, b, 0);
            case 20 -> upgradeMine(pl, b, 1);
            case 21 -> upgradeMine(pl, b, 2);
            case 29 -> {
                p.accrue(b);
                double take = Math.floor(b.vault);
                if (take < 1) {
                    BonusBases.msg(pl, "В ядре пока пусто.");
                } else {
                    b.vault -= take;
                    b.coins += take;
                    p.dirty = true;
                    BonusBases.msg(pl, "Забрано монет: &6" + BonusBases.num(take));
                }
            }
            case 31 -> {
                double c = p.getConfig().getDouble("raid.key-cost", 5000);
                if (b.coins < c) {
                    BonusBases.msg(pl, "Не хватает монет базы.");
                } else {
                    b.coins -= c;
                    p.give(pl, p.raidKey(1));
                    p.dirty = true;
                    BonusBases.msg(pl, "Куплен рейд-ключ.");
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
        if (b.coins < c) {
            BonusBases.msg(pl, "Не хватает монет базы: нужно &6" + BonusBases.num(c));
            return false;
        }
        b.coins -= c;
        p.dirty = true;
        return true;
    }

    private void upgrade(Player pl, Base b, String what) {
        switch (what) {
            case "core" -> {
                if (!pay(pl, b, p.cost("core.upgrade-cost", b.core))) return;
                b.core++;
                for (int m = 0; m < 3; m++) {
                    if (b.core == p.island.unlockLevel(m)) {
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
                p.island.buildGate(b);
                BonusBases.msg(pl, "Ворота улучшены до уровня &f" + b.gate);
            }
            case "prot" -> {
                if (!pay(pl, b, p.cost("protection.upgrade-cost", b.prot))) return;
                b.prot++;
                BonusBases.msg(pl, "Защита ядра улучшена до уровня &f" + b.prot);
            }
            case "size" -> {
                if (b.raider != null) {
                    BonusBases.msg(pl, "Во время рейда нельзя.");
                    return;
                }
                if (!pay(pl, b, p.cost("size.upgrade-cost", b.size))) return;
                b.size++;
                p.island.buildPlatform(b, false);
                p.island.buildGate(b);
                BonusBases.msg(pl, "Остров увеличен! Радиус: &f" + p.island.radius(b));
            }
            default -> {
            }
        }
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
            l.add("&7Цена: &6" + p.getConfig().getInt("buy.amount", 1) + " Призрачная монета");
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
        if (!p.takeGhostCoins(pl, price)) {
            BonusBases.msg(pl, "&cНужна Призрачная монета: " + price + " шт.");
            return;
        }
        pl.closeInventory();
        Base b = p.createBase(pl);
        p.teleportHome(pl, b);
        BonusBases.msg(pl, "&aБаза куплена! Открой меню улучшений: &f/base menu &aили жителя на острове.");
    }
}

package fun.bonusbox.bases;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/** Рейды: ворота -> ядро. */
public final class Raids {

    public static final class Raid {
        public final UUID raider;
        public final Base target;
        public double gateHp, gateMax, coreHp, coreMax, regen;
        public boolean gateOpen;
        public long endAt;
        public long lastHit;
        public BossBar bar;
        public Location origin;

        Raid(UUID raider, Base target) {
            this.raider = raider;
            this.target = target;
        }
    }

    private final BonusBases p;
    private final Random rnd = new Random();
    public final Map<UUID, Raid> byRaider = new HashMap<>();

    public Raids(BonusBases p) {
        this.p = p;
    }

    public boolean start(Player pl) {
        Base me = p.bases.get(pl.getUniqueId());
        if (me == null) {
            BonusBases.msg(pl, "Для рейда нужна своя база.");
            return false;
        }
        if (byRaider.containsKey(pl.getUniqueId())) {
            BonusBases.msg(pl, "Ты уже в рейде.");
            return false;
        }
        long now = System.currentTimeMillis();
        int range = p.getConfig().getInt("raid.level-range", 2);
        double minVault = p.getConfig().getDouble("raid.min-vault", 50);
        boolean needOnline = p.getConfig().getBoolean("raid.require-owner-online", false);
        List<Base> cand = new ArrayList<>();
        for (Base t : p.bases.values()) {
            if (t == me || t.isMember(pl.getUniqueId())) continue;
            if (t.shield > now || t.raider != null) continue;
            if (Math.abs(t.core - me.core) > range) continue;
            if (needOnline && Bukkit.getPlayer(t.owner) == null) continue;
            p.accrue(t);
            if (t.vault < minVault) continue;
            cand.add(t);
        }
        if (cand.isEmpty()) {
            BonusBases.msg(pl, "Подходящих баз для рейда сейчас нет. Ключ не потрачен.");
            return false;
        }
        Base t = cand.get(rnd.nextInt(cand.size()));
        Raid r = new Raid(pl.getUniqueId(), t);
        r.gateMax = p.listVal("gate.hp", t.gate);
        r.gateHp = r.gateMax;
        r.coreMax = p.listVal("protection.core-hp", t.prot);
        r.coreHp = r.coreMax;
        r.regen = p.listVal("protection.regen-per-minute", t.prot);
        r.endAt = now + p.getConfig().getLong("raid.duration-minutes", 10) * 60000L;
        r.origin = pl.getLocation().clone();
        r.bar = Bukkit.createBossBar("§cВорота", BarColor.RED, BarStyle.SOLID);
        r.bar.addPlayer(pl);
        t.raider = pl.getUniqueId();
        byRaider.put(pl.getUniqueId(), r);
        p.island.buildGate(t);

        for (UUID u : membersOf(t)) {
            Player mp = Bukkit.getPlayer(u);
            if (mp != null) {
                r.bar.addPlayer(mp);
                BonusBases.msg(mp, "&c⚠ Твою базу рейдит &f" + pl.getName() + "&c! Защищай ядро!");
            }
        }
        pl.teleport(p.island.raidSpawn(t));
        BonusBases.msg(pl, "Рейд начался! Сломай &eворота&f, затем &eядро&f. Время: "
                + p.getConfig().getLong("raid.duration-minutes", 10) + " мин.");
        updateBar(r);
        return true;
    }

    private List<UUID> membersOf(Base t) {
        List<UUID> l = new ArrayList<>();
        l.add(t.owner);
        l.addAll(t.party);
        return l;
    }

    public int damageOf(Player pl) {
        Material m = pl.getInventory().getItemInMainHand().getType();
        String n = m.name();
        String key = "hand";
        if (n.startsWith("NETHERITE_")) key = "netherite";
        else if (n.startsWith("DIAMOND_")) key = "diamond";
        else if (n.startsWith("IRON_")) key = "iron";
        else if (n.startsWith("GOLDEN_")) key = "golden";
        else if (n.startsWith("STONE_")) key = "stone";
        else if (n.startsWith("WOODEN_")) key = "wooden";
        return p.getConfig().getInt("raid.damage." + key, 2);
    }

    /** true если удар обработан (кулдаун пройден). */
    private boolean cooldown(Raid r) {
        long now = System.currentTimeMillis();
        if (now - r.lastHit < 250) return false;
        r.lastHit = now;
        return true;
    }

    public void hitGate(Raid r, Player pl) {
        if (r.gateOpen || !cooldown(r)) return;
        r.gateHp -= damageOf(pl);
        pl.playSound(pl.getLocation(), Sound.BLOCK_ANVIL_HIT, 0.4f, 1.3f);
        if (r.gateHp <= 0) {
            r.gateOpen = true;
            p.island.openGate(r.target);
            pl.playSound(pl.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, 0.7f, 1f);
            BonusBases.msg(pl, "&aВорота пробиты! Теперь ядро!");
        }
        updateBar(r);
    }

    public void hitCore(Raid r, Player pl) {
        if (!r.gateOpen) {
            BonusBases.msg(pl, "Сначала сломай ворота.");
            return;
        }
        if (!cooldown(r)) return;
        r.coreHp -= damageOf(pl);
        pl.playSound(pl.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_HIT, 0.8f, 0.8f);
        if (r.coreHp <= 0) {
            end(r, true);
            return;
        }
        updateBar(r);
    }

    private void updateBar(Raid r) {
        if (!r.gateOpen) {
            r.bar.setTitle("§cВорота: " + (long) Math.max(0, r.gateHp) + " / " + (long) r.gateMax);
            r.bar.setColor(BarColor.RED);
            r.bar.setProgress(Math.max(0, Math.min(1, r.gateHp / r.gateMax)));
        } else {
            r.bar.setTitle("§dЯдро: " + (long) Math.max(0, r.coreHp) + " / " + (long) r.coreMax);
            r.bar.setColor(BarColor.PURPLE);
            r.bar.setProgress(Math.max(0, Math.min(1, r.coreHp / r.coreMax)));
        }
    }

    public void tick() {
        if (byRaider.isEmpty()) return;
        long now = System.currentTimeMillis();
        for (Raid r : new ArrayList<>(byRaider.values())) {
            Player pl = Bukkit.getPlayer(r.raider);
            if (pl == null || !pl.isOnline() || now > r.endAt) {
                end(r, false);
                continue;
            }
            if (r.gateOpen && r.coreHp < r.coreMax) {
                r.coreHp = Math.min(r.coreMax, r.coreHp + r.regen / 3.0);
            }
            updateBar(r);
        }
    }

    public void endAll() {
        for (Raid r : new ArrayList<>(byRaider.values())) end(r, false);
    }

    public void end(Raid r, boolean success) {
        if (byRaider.remove(r.raider) == null) return;
        r.target.raider = null;
        r.bar.removeAll();
        p.island.buildGate(r.target);
        Player pl = Bukkit.getPlayer(r.raider);
        Base me = p.bases.get(r.raider);
        String raiderName = pl != null ? pl.getName() : (me != null ? me.ownerName : "?");

        if (success) {
            p.accrue(r.target);
            double pct = p.getConfig().getDouble("raid.loot-percent", 0.15);
            double max = p.getConfig().getDouble("raid.loot-max", 50000);
            double loot = Math.min(max, Math.floor(r.target.vault * pct));
            r.target.vault -= loot;
            if (pl != null && loot > 0) Eco.give(pl.getUniqueId(), (int) loot);
            long hours = p.getConfig().getLong("raid.shield-hours", 6);
            r.target.shield = System.currentTimeMillis() + hours * 3600000L;
            String log = "&cТвою базу разграбил(а) &f" + raiderName + "&c: потеряно &f"
                    + BonusBases.num(loot) + " &cпоинтов. Щит на " + hours + " ч.";
            boolean told = false;
            for (UUID u : membersOf(r.target)) {
                Player mp = Bukkit.getPlayer(u);
                if (mp != null) {
                    BonusBases.msg(mp, log);
                    if (u.equals(r.target.owner)) told = true;
                }
            }
            r.target.raidLog = told ? "" : log;
            if (pl != null) {
                BonusBases.msg(pl, "&aРейд успешен! Получено поинтов: &6" + BonusBases.num(loot));
                pl.playSound(pl.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
            }
        } else if (pl != null) {
            BonusBases.msg(pl, "&cРейд провален.");
        }

        if (pl != null && !pl.isDead()) {
            Location back = r.origin != null ? r.origin : p.mainSpawn();
            pl.teleport(back);
        }
        p.dirty = true;
    }

    /** Удаляет ключ из основной руки после успешного старта. */
    public void consumeKey(Player pl) {
        ItemStack it = pl.getInventory().getItemInMainHand();
        if (!p.isRaidKey(it)) return;
        if (it.getAmount() <= 1) pl.getInventory().setItemInMainHand(null);
        else {
            it.setAmount(it.getAmount() - 1);
            pl.getInventory().setItemInMainHand(it);
        }
    }
}

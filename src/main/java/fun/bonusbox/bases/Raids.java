package fun.bonusbox.bases;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Рейды: ворота -> ядро -> разграбление базы. Динамит, попытки (смерти), возврат командой /base back. */
public final class Raids {

    public static final class Raid {
        public final UUID raider;
        public final Base target;
        public int deaths;
        public long endAt;
        public long lastHit;
        public BossBar bar;
        public Location origin;
        /** ядро разрушено — рейдер может грабить базу */
        public boolean coreBroken;
        /** поинты из ядра уже забраны */
        public boolean looted;
        /** рейдер погиб и ждёт /base back */
        public boolean waiting;
        /** когда можно вернуться командой /base back */
        public long backAt;
        /** взлом сундука с замком: игрок -> блок и время */
        public org.bukkit.scheduler.BukkitTask hackTask;
        public java.util.Set<org.bukkit.block.Block> unlocked = new java.util.HashSet<>();
        public int oreTaken;
        public double lootPoints;

        Raid(UUID raider, Base target) {
            this.raider = raider;
            this.target = target;
        }
    }

    private final BonusBases p;
    public final Map<UUID, Raid> byRaider = new HashMap<>();
    private final Map<UUID, Long> cooldown = new HashMap<>();

    public Raids(BonusBases p) {
        this.p = p;
    }

    // ---------- состояние обороны ----------
    public double gateMax(Base t) {
        return p.listVal("gate.hp", t.gate);
    }

    public double coreMax(Base t) {
        return p.listVal("protection.core-hp", t.prot);
    }

    public double gateHp(Base t) {
        if (t.gateDown) return 0;
        return t.gateHp < 0 ? gateMax(t) : Math.min(t.gateHp, gateMax(t));
    }

    public double coreHp(Base t) {
        if (t.coreDown) return 0;
        return t.coreHp < 0 ? coreMax(t) : Math.min(t.coreHp, coreMax(t));
    }

    // ---------- подбор целей ----------
    /** Остаток кулдауна в секундах (0 = можно). */
    public long cooldownLeft(Player pl) {
        Long t = cooldown.get(pl.getUniqueId());
        if (t == null) return 0;
        return Math.max(0, (t - System.currentTimeMillis() + 999) / 1000);
    }

    public List<Base> candidates(Player pl, int max) {
        Base me = p.bases.get(pl.getUniqueId());
        List<Base> cand = new ArrayList<>();
        if (me == null) return cand;
        long now = System.currentTimeMillis();
        int range = p.getConfig().getInt("raid.level-range", 2);
        double minVault = p.getConfig().getDouble("raid.min-vault", 0);
        boolean needOnline = p.getConfig().getBoolean("raid.require-owner-online", false);
        for (Base t : p.bases.values()) {
            if (t == me || t.isMember(pl.getUniqueId())) continue;
            if (t.shield > now || t.raider != null || t.coreDown) continue;
            if (Math.abs(t.core - me.core) > range) continue;
            if (needOnline && Bukkit.getPlayer(t.owner) == null) continue;
            p.accrue(t);
            if (t.vault < minVault) continue;
            cand.add(t);
        }
        Collections.shuffle(cand);
        if (cand.size() > max) return new ArrayList<>(cand.subList(0, max));
        return cand;
    }

    public double expectedLoot(Base t) {
        p.accrue(t);
        double pct = p.getConfig().getDouble("raid.loot-percent", 0.4);
        double max = p.getConfig().getDouble("raid.loot-max", 100000);
        return Math.min(max, Math.floor(t.vault * pct));
    }

    // ---------- старт ----------
    public boolean start(Player pl, Base t) {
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
        if (t.shield > now || t.raider != null || t.coreDown) {
            BonusBases.msg(pl, "Эта база сейчас недоступна. Выбери другую.");
            return false;
        }
        Raid r = new Raid(pl.getUniqueId(), t);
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
                BonusBases.msg(mp, "&c⚠ Йоу! Тебя рейдит игрок &f" + pl.getName() + "&c! Беги защищать ядро! Ворота можно чинить у мастера.");
                mp.playSound(mp.getLocation(), Sound.ENTITY_WITHER_SPAWN, 0.6f, 1.2f);
                mp.sendTitle("§c⚠ РЕЙД!", "§f" + pl.getName() + " рейдит твою базу", 5, 50, 10);
            }
        }
        pl.teleport(p.island.raidSpawn(t));
        BonusBases.msg(pl, "Рейд на базу &f" + t.ownerName + "&f начался! Сломай &eворота&f динамитом, затем &eядро&f. Время: "
                + p.getConfig().getLong("raid.duration-minutes", 10) + " мин, попыток: "
                + p.getConfig().getInt("raid.max-deaths", 3));
        updateBar(r);
        return true;
    }

    private List<UUID> membersOf(Base t) {
        List<UUID> l = new ArrayList<>();
        l.add(t.owner);
        l.addAll(t.party);
        return l;
    }

    private void tellDefenders(Base t, String text) {
        for (UUID u : membersOf(t)) {
            Player mp = Bukkit.getPlayer(u);
            if (mp != null) BonusBases.msg(mp, text);
        }
    }

    // ---------- урон ----------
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
        return p.getConfig().getInt("raid.damage." + key, 1);
    }

    private boolean cooldownOk(Raid r) {
        long now = System.currentTimeMillis();
        if (now - r.lastHit < p.getConfig().getLong("raid.hit-cooldown-ms", 1000)) return false;
        r.lastHit = now;
        return true;
    }

    private void damageGate(Raid r, Player pl, double dmg) {
        Base t = r.target;
        t.gateHp = gateHp(t) - dmg;
        p.dirty = true;
        if (t.gateHp <= 0) {
            t.gateHp = 0;
            t.gateDown = true;
            p.island.openGate(t);
            pl.playSound(pl.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, 0.7f, 1f);
            BonusBases.msg(pl, "&aВорота пробиты! Теперь ядро!");
            tellDefenders(t, "&cВорота пробиты! Почини их у мастера или защищай ядро!");
        }
        updateBar(r);
    }

    private void damageCore(Raid r, Player pl, double dmg) {
        Base t = r.target;
        t.coreHp = coreHp(t) - dmg;
        p.dirty = true;
        if (t.coreHp <= 0) {
            t.coreHp = 0;
            t.coreDown = true;
            coreBroken(r, pl);
        }
        updateBar(r);
    }

    private void coreBroken(Raid r, Player pl) {
        Base t = r.target;
        r.coreBroken = true;
        p.island.hideCoreDisplay(t);
        long now = System.currentTimeMillis();
        r.endAt = Math.max(r.endAt, now + p.getConfig().getLong("raid.loot-minutes", 5) * 60000L);
        pl.playSound(pl.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.8f);
        pl.playSound(pl.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
        BonusBases.msg(pl, "&aЯдро разрушено! Правый клик по ядру — забрать поинты, лутай сундуки и добывай руду в шахтах. Время: "
                + p.getConfig().getLong("raid.loot-minutes", 5) + " мин. Выйти: /base raid cancel");
        tellDefenders(t, "&4Ядро разрушено! Тебя грабят. После рейда восстанови ядро и ворота у мастера.");
    }

    public void hitGate(Raid r, Player pl) {
        if (r.target.gateDown || !cooldownOk(r)) return;
        pl.playSound(pl.getLocation(), Sound.BLOCK_ANVIL_HIT, 0.4f, 1.3f);
        damageGate(r, pl, damageOf(pl));
    }

    public void hitCore(Raid r, Player pl) {
        if (r.coreBroken) {
            takeVault(r, pl);
            return;
        }
        if (!r.target.gateDown) {
            BonusBases.msg(pl, "Сначала сломай ворота.");
            return;
        }
        if (!cooldownOk(r)) return;
        pl.playSound(pl.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_HIT, 0.8f, 0.8f);
        damageCore(r, pl, damageOf(pl));
    }

    /** Правый клик по разрушенному ядру: забрать долю накопленных поинтов. */
    public void takeVault(Raid r, Player pl) {
        if (!r.coreBroken) return;
        if (r.looted) {
            BonusBases.msg(pl, "Поинты из ядра ты уже забрал.");
            return;
        }
        double loot = expectedLoot(r.target);
        r.looted = true;
        if (loot < 1) {
            BonusBases.msg(pl, "В ядре пусто.");
            return;
        }
        if (Eco.give(pl.getUniqueId(), (int) loot)) {
            r.target.vault -= loot;
            r.lootPoints = loot;
            p.dirty = true;
            BonusBases.msg(pl, "&aТы забрал из ядра &6" + BonusBases.num(loot) + " &aпоинтов!");
            pl.playSound(pl.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1f);
        } else {
            r.looted = false;
            BonusBases.msg(pl, "&cНе удалось выдать поинты (PlayerPoints).");
        }
    }

    /** Динамит по воротам (onGate=true) или по ядру. */
    public void useDynamite(Raid r, Player pl, int type, boolean onGate) {
        if (onGate && r.target.gateDown) {
            BonusBases.msg(pl, "Ворота уже сломаны. Взрывай ядро!");
            return;
        }
        if (!onGate && r.coreBroken) {
            takeVault(r, pl);
            return;
        }
        if (!onGate && !r.target.gateDown) {
            BonusBases.msg(pl, "Сначала взорви ворота.");
            return;
        }
        ItemStack hand = pl.getInventory().getItemInMainHand();
        if (p.dynamiteType(hand) != type) return;
        if (hand.getAmount() <= 1) pl.getInventory().setItemInMainHand(null);
        else {
            hand.setAmount(hand.getAmount() - 1);
            pl.getInventory().setItemInMainHand(hand);
        }
        double dmg = p.dynamiteDamage(type);
        Location at = onGate
                ? new Location(p.world, p.island.cx(r.target) + 0.5, p.island.y() + 2.5, p.island.cz(r.target) + Island.GATE_DZ + 0.5)
                : new Location(p.world, p.island.cx(r.target) + 0.5, p.island.y() + 1.5, p.island.cz(r.target) + 0.5);
        p.world.spawnParticle(Particle.EXPLOSION_EMITTER, at, 1);
        p.world.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1.2f, 0.9f);
        BonusBases.msg(pl, "&cБУМ! &fУрон: &c" + (long) dmg);
        if (onGate) damageGate(r, pl, dmg);
        else damageCore(r, pl, dmg);
    }

    // ---------- плашка / тик ----------
    private void updateBar(Raid r) {
        Base t = r.target;
        if (r.coreBroken) {
            long left = Math.max(0, (r.endAt - System.currentTimeMillis()) / 1000);
            r.bar.setTitle("§aЯдро разрушено — грабь! Осталось: " + String.format("%d:%02d", left / 60, left % 60));
            r.bar.setColor(BarColor.GREEN);
            double total = p.getConfig().getLong("raid.loot-minutes", 5) * 60.0;
            r.bar.setProgress(Math.max(0, Math.min(1, left / Math.max(1.0, total))));
        } else if (!t.gateDown) {
            r.bar.setTitle("§cВорота: " + (long) gateHp(t) + " / " + (long) gateMax(t));
            r.bar.setColor(BarColor.RED);
            r.bar.setProgress(Math.max(0, Math.min(1, gateHp(t) / Math.max(1.0, gateMax(t)))));
        } else {
            r.bar.setTitle("§dЯдро: " + (long) coreHp(t) + " / " + (long) coreMax(t));
            r.bar.setColor(BarColor.PURPLE);
            r.bar.setProgress(Math.max(0, Math.min(1, coreHp(t) / Math.max(1.0, coreMax(t)))));
        }
    }

    public void tick() {
        // автоматическое восстановление прочности ядра (ворота чинятся за поинты у мастера)
        for (Base b : p.bases.values()) {
            if (b.coreDown) continue;
            double max = coreMax(b);
            if (b.coreHp >= 0 && b.coreHp < max) {
                b.coreHp = Math.min(max, b.coreHp + p.listVal("protection.regen-per-minute", b.prot) / 3.0);
                if (b.coreHp >= max) b.coreHp = -1;
                p.dirty = true;
            }
        }
        if (byRaider.isEmpty()) return;
        long now = System.currentTimeMillis();
        for (Raid r : new ArrayList<>(byRaider.values())) {
            Player pl = Bukkit.getPlayer(r.raider);
            if (pl == null || !pl.isOnline() || now > r.endAt) {
                end(r, false);
                continue;
            }
            updateBar(r);
        }
    }

    public void endAll() {
        for (Raid r : new ArrayList<>(byRaider.values())) end(r, false);
    }

    // ---------- конец ----------
    public void end(Raid r, boolean ignored) {
        if (byRaider.remove(r.raider) == null) return;
        Base t = r.target;
        t.raider = null;
        if (r.hackTask != null) r.hackTask.cancel();
        r.bar.removeAll();
        p.island.buildGate(t);
        Player pl = Bukkit.getPlayer(r.raider);
        Base me = p.bases.get(r.raider);
        String raiderName = pl != null ? pl.getName() : (me != null ? me.ownerName : "?");
        cooldown.put(r.raider, System.currentTimeMillis()
                + p.getConfig().getLong("raid.cooldown-minutes", 20) * 60000L);

        if (r.coreBroken) {
            long hours = p.getConfig().getLong("raid.shield-hours", 1);
            t.shield = System.currentTimeMillis() + hours * 3600000L;
            String log = "&cТвою базу разграбил(а) &f" + raiderName + "&c: забрано &f" + BonusBases.num(r.lootPoints)
                    + " &cпоинтов" + (r.oreTaken > 0 ? " и &f" + r.oreTaken + " &cблоков руды" : "")
                    + ". Восстанови &eядро&c и &eворота&c у мастера базы. Щит: &f" + hours + " ч.";
            boolean told = false;
            for (UUID u : membersOf(t)) {
                Player m2 = Bukkit.getPlayer(u);
                if (m2 != null) {
                    BonusBases.msg(m2, log);
                    if (u.equals(t.owner)) told = true;
                }
            }
            t.raidLog = told ? "" : log;
            if (pl != null) {
                BonusBases.msg(pl, "&aРейд завершён. Поинты: &6" + BonusBases.num(r.lootPoints)
                        + (r.oreTaken > 0 ? "&a, руды: &f" + r.oreTaken : ""));
            }
        } else {
            if (pl != null) BonusBases.msg(pl, "&cРейд завершён: ядро не разрушено.");
            if (t.gateDown) tellDefenders(t, "&eРейд окончен, ворота разрушены. Почини их у мастера базы.");
        }

        if (pl != null && !pl.isDead()) {
            Location back = r.origin != null ? r.origin : p.mainSpawn();
            pl.teleport(back);
        }
        p.dirty = true;
    }
}

package fun.bonusbox.bases;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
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

/** Рейды: ворота -> ядро. Динамит, попытки, лут из шахт. */
public final class Raids {

    public static final class Raid {
        public final UUID raider;
        public final Base target;
        public double gateHp, gateMax, coreHp, coreMax, regen;
        public boolean gateOpen;
        public int deaths;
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
    public final Map<UUID, Raid> byRaider = new HashMap<>();
    private final Map<UUID, Long> cooldown = new HashMap<>();

    public Raids(BonusBases p) {
        this.p = p;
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
        double minVault = p.getConfig().getDouble("raid.min-vault", 2000);
        boolean needOnline = p.getConfig().getBoolean("raid.require-owner-online", false);
        for (Base t : p.bases.values()) {
            if (t == me || t.isMember(pl.getUniqueId())) continue;
            if (t.shield > now || t.raider != null) continue;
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
        if (t.shield > now || t.raider != null) {
            BonusBases.msg(pl, "Эта база сейчас недоступна. Выбери другую.");
            return false;
        }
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
                BonusBases.msg(mp, "&c⚠ Йоу! Тебя рейдит игрок &f" + pl.getName() + "&c! Беги защищать ядро!");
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
        r.gateHp -= dmg;
        if (r.gateHp <= 0) {
            r.gateOpen = true;
            p.island.openGate(r.target);
            pl.playSound(pl.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, 0.7f, 1f);
            BonusBases.msg(pl, "&aВорота пробиты! Теперь ядро!");
        }
        updateBar(r);
    }

    private void damageCore(Raid r, Player pl, double dmg) {
        r.coreHp -= dmg;
        if (r.coreHp <= 0) {
            end(r, true);
            return;
        }
        updateBar(r);
    }

    public void hitGate(Raid r, Player pl) {
        if (r.gateOpen || !cooldownOk(r)) return;
        pl.playSound(pl.getLocation(), Sound.BLOCK_ANVIL_HIT, 0.4f, 1.3f);
        damageGate(r, pl, damageOf(pl));
    }

    public void hitCore(Raid r, Player pl) {
        if (!r.gateOpen) {
            BonusBases.msg(pl, "Сначала сломай ворота.");
            return;
        }
        if (!cooldownOk(r)) return;
        pl.playSound(pl.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_HIT, 0.8f, 0.8f);
        damageCore(r, pl, damageOf(pl));
    }

    /** Динамит по воротам (onGate=true) или по ядру. */
    public void useDynamite(Raid r, Player pl, int type, boolean onGate) {
        if (onGate && r.gateOpen) {
            BonusBases.msg(pl, "Ворота уже сломаны. Взрывай ядро!");
            return;
        }
        if (!onGate && !r.gateOpen) {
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

    // ---------- конец ----------
    public void end(Raid r, boolean success) {
        if (byRaider.remove(r.raider) == null) return;
        r.target.raider = null;
        r.bar.removeAll();
        p.island.buildGate(r.target);
        Player pl = Bukkit.getPlayer(r.raider);
        Base me = p.bases.get(r.raider);
        String raiderName = pl != null ? pl.getName() : (me != null ? me.ownerName : "?");
        cooldown.put(r.raider, System.currentTimeMillis()
                + p.getConfig().getLong("raid.cooldown-minutes", 20) * 60000L);

        if (success) {
            p.accrue(r.target);
            double loot = expectedLoot(r.target);
            r.target.vault -= loot;
            if (pl != null && loot > 0) Eco.give(pl.getUniqueId(), (int) loot);

            // лут из шахт
            StringBuilder mineLoot = new StringBuilder();
            double mp = p.getConfig().getDouble("raid.loot-mine-percent", 0.3);
            for (int m = 0; m < 3; m++) {
                if (r.target.core < p.island.unlockLevel(m) || r.target.empty[m]) continue;
                int left = p.island.mineRemaining(r.target, m);
                int take = (int) Math.floor(left * mp);
                if (take <= 0) continue;
                Material ore = p.island.oreMat(r.target.mine[m]);
                List<int[]> pos = p.island.positions(m, p.island.mineCount(r.target.mine[m]));
                int removed = 0;
                for (int i = pos.size() - 1; i >= 0 && removed < take; i--) {
                    int[] d = pos.get(i);
                    Block blk = p.world.getBlockAt(p.island.cx(r.target) + d[0], p.island.y() + 1 + d[1], p.island.cz(r.target) + d[2]);
                    if (blk.getType() == ore) {
                        blk.setType(Material.AIR, false);
                        removed++;
                    }
                }
                if (removed > 0 && pl != null) {
                    p.give(pl, new ItemStack(ore, removed));
                    mineLoot.append(removed).append("x ").append(ore.name()).append(" ");
                }
                if (p.island.mineRemaining(r.target, m) == 0) {
                    r.target.empty[m] = true;
                    r.target.emptyAt[m] = System.currentTimeMillis();
                }
            }

            long hours = p.getConfig().getLong("raid.shield-hours", 6);
            r.target.shield = System.currentTimeMillis() + hours * 3600000L;
            String log = "&cТвою базу разграбил(а) &f" + raiderName + "&c: потеряно &f"
                    + BonusBases.num(loot) + " &cпоинтов"
                    + (mineLoot.length() > 0 ? " и руда из шахт" : "") + ". Щит на " + hours + " ч.";
            boolean told = false;
            for (UUID u : membersOf(r.target)) {
                Player m2 = Bukkit.getPlayer(u);
                if (m2 != null) {
                    BonusBases.msg(m2, log);
                    if (u.equals(r.target.owner)) told = true;
                }
            }
            r.target.raidLog = told ? "" : log;
            if (pl != null) {
                BonusBases.msg(pl, "&aРейд успешен! Поинты: &6" + BonusBases.num(loot)
                        + (mineLoot.length() > 0 ? "&a, руда: &f" + mineLoot : ""));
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
}

package fun.bonusbox.bases;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class Listeners implements Listener {

    private final BonusBases p;

    public Listeners(BonusBases p) {
        this.p = p;
    }

    private boolean inWorld(Entity e) {
        return p.world != null && e.getWorld().equals(p.world);
    }

    private Base baseFromTag(Entity e, org.bukkit.NamespacedKey key) {
        String s = e.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (s == null) return null;
        try {
            return p.bases.get(UUID.fromString(s));
        } catch (Exception ex) {
            return null;
        }
    }

    // ---------- рейд-ключ ----------
    @EventHandler(priority = EventPriority.HIGH)
    public void onKey(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack it = e.getPlayer().getInventory().getItemInMainHand();
        if (!p.isRaidKey(it)) return;
        e.setCancelled(true);
        p.menus.openRaid(e.getPlayer());
    }

    // ---------- блоки ----------
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Player pl = e.getPlayer();
        if (p.world == null || !e.getBlock().getWorld().equals(p.world)) return;
        if (pl.hasPermission("bonusbases.admin") && pl.getGameMode() == org.bukkit.GameMode.CREATIVE) return;
        Base b = p.baseAt(e.getBlock().getLocation());
        Raids.Raid rr = p.raids.byRaider.get(pl.getUniqueId());
        if (b == null) {
            e.setCancelled(true);
            return;
        }
        Block blk = e.getBlock();
        if (rr != null) {
            // рейдер после разрушения ядра может добывать руду в шахтах цели
            int rm = p.island.mineAt(b, blk);
            if (rr.target != b || !rr.coreBroken || rm < 0) {
                e.setCancelled(true);
                return;
            }
            rr.oreTaken++;
            final int rmine = rm;
            Bukkit.getScheduler().runTask(p, () -> checkMineEmpty(null, b, rmine));
            return;
        }
        if (!b.isMember(pl.getUniqueId())) {
            e.setCancelled(true);
            return;
        }
        if (p.island.isWallBlock(b, blk) || p.island.isCoreBlock(b, blk)) {
            e.setCancelled(true);
            return;
        }
        if (blk.getState() instanceof org.bukkit.block.Chest ch
                && ch.getPersistentDataContainer().has(p.KEY_LOCKCHEST, PersistentDataType.BYTE)) {
            e.setDropItems(false);
            blk.getWorld().dropItemNaturally(blk.getLocation().add(0.5, 0.5, 0.5), p.lockChest(1));
        }
        int m = p.island.mineAt(b, blk);
        if (m < 0 && p.island.inMineZone(b, blk)) {
            e.setCancelled(true);
            return;
        }
        if (m >= 0) {
            // обычная добыча: блок ломается как любой другой (дальше работает ваша автопродажа)
            final int mine = m;
            Bukkit.getScheduler().runTask(p, () -> checkMineEmpty(pl, b, mine));
        }
    }

    private List<Block> chestBlocks(org.bukkit.inventory.InventoryHolder h) {
        List<Block> l = new java.util.ArrayList<>();
        if (h instanceof org.bukkit.block.Chest c) l.add(c.getBlock());
        else if (h instanceof org.bukkit.block.DoubleChest dc) {
            if (dc.getLeftSide() instanceof org.bukkit.block.Chest c1) l.add(c1.getBlock());
            if (dc.getRightSide() instanceof org.bukkit.block.Chest c2) l.add(c2.getBlock());
        }
        return l;
    }

    private boolean isLocked(List<Block> halves) {
        for (Block bl : halves) {
            if (bl.getState() instanceof org.bukkit.block.Chest ch
                    && ch.getPersistentDataContainer().has(p.KEY_LOCKCHEST, PersistentDataType.BYTE)) return true;
        }
        return false;
    }

    private boolean isUnlocked(Raids.Raid r, List<Block> halves) {
        for (Block bl : halves) if (r.unlocked.contains(bl)) return true;
        return false;
    }

    /** Любое открытие запертого сундука рейдером без взлома — отменяем. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onOpen(org.bukkit.event.inventory.InventoryOpenEvent e) {
        if (!(e.getPlayer() instanceof Player pl)) return;
        if (pl.hasPermission("bonusbases.admin") && pl.getGameMode() == org.bukkit.GameMode.CREATIVE) return;
        Raids.Raid r = p.raids.byRaider.get(pl.getUniqueId());
        if (r == null) return;
        List<Block> halves = chestBlocks(e.getInventory().getHolder());
        if (halves.isEmpty()) return;
        if (isLocked(halves) && !isUnlocked(r, halves)) e.setCancelled(true);
    }

    /** Взлом сундука с замком: один клик запускает взлом, нужно N секунд стоять рядом и смотреть на сундук. */
    private void hackChest(Raids.Raid r, Player pl, List<Block> halves) {
        if (r.hackTask != null) return;
        final long need = p.getConfig().getInt("chest.lock-seconds", 10) * 1000L;
        final long start = System.currentTimeMillis();
        final Location startLoc = pl.getLocation().clone();
        BonusBases.msg(pl, "Взлом замка начат. Стой рядом и смотри на сундук &f" + (need / 1000) + " &fсек.");
        r.hackTask = new org.bukkit.scheduler.BukkitRunnable() {
            @Override
            public void run() {
                if (!pl.isOnline() || p.raids.byRaider.get(pl.getUniqueId()) != r) {
                    r.hackTask = null;
                    cancel();
                    return;
                }
                Block tb = pl.getTargetBlockExact(6);
                boolean same = tb != null && halves.contains(tb);
                if (!same || pl.getLocation().distanceSquared(startLoc) > 9) {
                    r.hackTask = null;
                    cancel();
                    pl.sendActionBar(BonusBases.c("&cВзлом прерван"));
                    return;
                }
                long done = System.currentTimeMillis() - start;
                if (done >= need) {
                    r.unlocked.addAll(halves);
                    r.hackTask = null;
                    cancel();
                    pl.sendActionBar(BonusBases.c("&aЗамок взломан!"));
                    if (halves.get(0).getState() instanceof org.bukkit.block.Container cont) pl.openInventory(cont.getInventory());
                    return;
                }
                int total = 20, filled = (int) (total * done / need);
                pl.sendActionBar(BonusBases.c("&6Взлом: &a" + "█".repeat(filled) + "&7" + "█".repeat(total - filled)
                        + " &f" + ((need - done + 999) / 1000) + " с"));
            }
        }.runTaskTimer(p, 0L, 4L);
    }

    private void checkMineEmpty(Player pl, Base b, int m) {
        if (p.island.mineRemaining(b, m) > 0) return;
        b.empty[m] = true;
        b.emptyAt[m] = System.currentTimeMillis();
        p.dirty = true;
        if (pl == null) return;
        int left = p.refillLimit(b) - p.refillsUsed(b, m);
        if (left > 0) {
            BonusBases.msg(pl, "Шахта " + (m + 1) + " обновится через &f"
                    + (p.getConfig().getLong("mines.refill-delay-seconds", 300) / 60) + " мин&f. Осталось обновлений: &f" + left);
        } else {
            BonusBases.msg(pl, "Шахта " + (m + 1) + " исчерпана на сегодня. Новые обновления завтра.");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        // замок ставим всегда, даже если игрок админ в креативе
        if (p.world != null && e.getBlock().getWorld().equals(p.world) && p.isLockChest(e.getItemInHand())
                && e.getBlockPlaced().getState() instanceof org.bukkit.block.Chest lc) {
            lc.getPersistentDataContainer().set(p.KEY_LOCKCHEST, PersistentDataType.BYTE, (byte) 1);
            lc.update(true, false);
        }
        Player pl = e.getPlayer();
        if (p.world == null || !e.getBlock().getWorld().equals(p.world)) return;
        if (pl.hasPermission("bonusbases.admin") && pl.getGameMode() == org.bukkit.GameMode.CREATIVE) return;
        Base b = p.baseAt(e.getBlock().getLocation());
        if (b == null || p.raids.byRaider.containsKey(pl.getUniqueId()) || !b.isMember(pl.getUniqueId())) {
            e.setCancelled(true);
            return;
        }
        Block blk = e.getBlock();
        if (p.island.isWallBlock(b, blk) || p.island.isCoreBlock(b, blk) || p.island.inMineZone(b, blk)) {
            e.setCancelled(true);
            return;
        }

    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent e) {
        Player pl = e.getPlayer();
        if (!inWorld(pl)) return;
        if (pl.hasPermission("bonusbases.admin") && pl.getGameMode() == org.bukkit.GameMode.CREATIVE) return;
        Action a = e.getAction();
        Raids.Raid r = p.raids.byRaider.get(pl.getUniqueId());
        if (r != null) {
            // рейдер только бьёт ворота / ядро
            int dt = p.dynamiteType(pl.getInventory().getItemInMainHand());
            if (dt > 0 && a == Action.RIGHT_CLICK_BLOCK && e.getClickedBlock() != null && e.getHand() == EquipmentSlot.HAND) {
                Block cb = e.getClickedBlock();
                if (p.island.isGateBlock(r.target, cb)) p.raids.useDynamite(r, pl, dt, true);
                else if (p.island.isCoreBlock(r.target, cb)) p.raids.useDynamite(r, pl, dt, false);
            }
            if (a == Action.LEFT_CLICK_BLOCK && e.getClickedBlock() != null) {
                Block blk = e.getClickedBlock();
                if (p.island.isGateBlock(r.target, blk) && !r.target.gateDown) p.raids.hitGate(r, pl);
                else if (p.island.isCoreBlock(r.target, blk)) p.raids.hitCore(r, pl);
            }
            if (r.coreBroken && a == Action.LEFT_CLICK_BLOCK && e.getClickedBlock() != null
                    && p.baseAt(e.getClickedBlock().getLocation()) == r.target
                    && p.island.mineAt(r.target, e.getClickedBlock()) >= 0) {
                return; // руду в шахтах цели ломать можно
            }
            if (r.coreBroken && a == Action.RIGHT_CLICK_BLOCK && e.getClickedBlock() != null) {
                Block cb2 = e.getClickedBlock();
                if (p.island.isCoreBlock(r.target, cb2)) {
                    p.raids.takeVault(r, pl);
                    e.setCancelled(true);
                    return;
                }
                if (p.baseAt(cb2.getLocation()) == r.target && cb2.getState() instanceof org.bukkit.block.Container cont) {
                    List<Block> halves = chestBlocks(cont.getInventory().getHolder());
                    if (halves.isEmpty()) halves = List.of(cb2);
                    if (!isLocked(halves) || isUnlocked(r, halves)) return; // обычные сундуки открываются сразу
                    e.setCancelled(true);
                    hackChest(r, pl, halves);
                    return;
                }
            }
            if (a != Action.PHYSICAL) e.setCancelled(true);
            return;
        }
        Base b = p.baseAt(pl.getLocation());
        if (b == null || !b.isMember(pl.getUniqueId())) {
            if (a != Action.PHYSICAL) e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        Player pl = e.getPlayer();
        Entity t = e.getRightClicked();

        // продавец баз (в любом мире)
        if (t instanceof Villager && t.getPersistentDataContainer().has(p.KEY_SELLER, PersistentDataType.BYTE)) {
            e.setCancelled(true);
            p.menus.openSeller(pl);
            return;
        }
        if (!inWorld(t)) return;

        if (t instanceof Villager) {
            Base b = baseFromTag(t, p.KEY_MASTER);
            if (b != null) {
                e.setCancelled(true);
                if (!b.isMember(pl.getUniqueId())) {
                    BonusBases.msg(pl, "Это не твоя база.");
                    return;
                }
                if (p.raids.byRaider.containsKey(pl.getUniqueId())) return;
                p.menus.openMaster(pl, b);
                return;
            }
        }
        if (t instanceof Interaction) {
            Base b = baseFromTag(t, p.KEY_CORE);
            if (b != null) {
                e.setCancelled(true);
                Raids.Raid rr = p.raids.byRaider.get(pl.getUniqueId());
                if (rr != null && rr.target == b) {
                    if (rr.coreBroken) {
                        p.raids.takeVault(rr, pl);
                        return;
                    }
                    int dt = p.dynamiteType(pl.getInventory().getItemInMainHand());
                    if (dt > 0) p.raids.useDynamite(rr, pl, dt, false);
                    return;
                }
                if (b.isMember(pl.getUniqueId())) {
                    p.accrue(b);
                    BonusBases.msg(pl, "Ядро: уровень &f" + b.core + "&f. В ядре накоплено &6" + BonusBases.num(b.vault)
                            + "&f монет. Забрать — у жителя-мастера или &a/base menu");
                }
                return;
            }
        }
        if (!pl.hasPermission("bonusbases.admin")) {
            Base b = p.baseAt(t.getLocation());
            if (b == null || !b.isMember(pl.getUniqueId())) e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        Entity victim = e.getEntity();
        Entity dmg = e.getDamager();
        // удар по ядру
        if (victim instanceof Interaction && inWorld(victim)) {
            Base b = baseFromTag(victim, p.KEY_CORE);
            if (b != null) {
                e.setCancelled(true);
                if (dmg instanceof Player pl) {
                    Raids.Raid r = p.raids.byRaider.get(pl.getUniqueId());
                    if (r != null && r.target == b) p.raids.hitCore(r, pl);
                }
                return;
            }
        }
        if (!inWorld(victim)) return;
        if (victim instanceof Villager) {
            e.setCancelled(true);
            return;
        }
        if (victim instanceof Player vp && dmg instanceof Player dp) {
            // PvP только рейдер <-> защитник во время рейда
            Raids.Raid r1 = p.raids.byRaider.get(dp.getUniqueId());
            Raids.Raid r2 = p.raids.byRaider.get(vp.getUniqueId());
            boolean ok = (r1 != null && r1.target.isMember(vp.getUniqueId()))
                    || (r2 != null && r2.target.isMember(dp.getUniqueId()));
            if (!ok) e.setCancelled(true);
        }
    }

    // ---------- защита мира ----------
    @EventHandler(ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) {
        if (inWorld(e.getEntity())) e.blockList().clear();
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        if (p.world != null && e.getBlock().getWorld().equals(p.world)) e.blockList().clear();
    }

    @EventHandler(ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent e) {
        if (!inWorld(e.getEntity())) return;
        CreatureSpawnEvent.SpawnReason r = e.getSpawnReason();
        if (r == CreatureSpawnEvent.SpawnReason.NATURAL || r == CreatureSpawnEvent.SpawnReason.CHUNK_GEN
                || r == CreatureSpawnEvent.SpawnReason.REINFORCEMENTS || r == CreatureSpawnEvent.SpawnReason.PATROL) {
            e.setCancelled(true);
        }
    }

    // ---------- движение / телепорт ----------
    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Location from = e.getFrom(), to = e.getTo();
        if (to == null || p.world == null || !to.getWorld().equals(p.world)) return;
        if (from.getBlockX() == to.getBlockX() && from.getBlockY() == to.getBlockY() && from.getBlockZ() == to.getBlockZ())
            return;
        Player pl = e.getPlayer();
        if (pl.hasPermission("bonusbases.admin") && pl.getGameMode() == org.bukkit.GameMode.CREATIVE) return;
        Base b = p.baseAt(to);
        Raids.Raid r = p.raids.byRaider.get(pl.getUniqueId());

        boolean falling = to.getY() < p.baseY - 40;
        if (b == null || !p.canEnter(pl, b)) {
            if (r != null) p.raids.end(r, false);
            else pl.teleport(p.mainSpawn());
            return;
        }
        if (falling) {
            if (r != null) {
                p.raids.end(r, false);
                return;
            }
            if (b.isMember(pl.getUniqueId())) {
                pl.teleport(p.island.home(b));
            } else {
                b.guests.remove(pl.getUniqueId());
                pl.teleport(p.mainSpawn());
            }
            return;
        }
        if (r != null && r.target == b && !r.target.gateDown) {
            if (to.getZ() >= p.island.cz(b) + Island.GATE_DZ) e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        Location to = e.getTo();
        if (to == null || p.world == null || !to.getWorld().equals(p.world)) return;
        Player pl = e.getPlayer();
        if (pl.hasPermission("bonusbases.admin")) return;
        Base b = p.baseAt(to);
        if (b == null || !p.canEnter(pl, b)) {
            e.setCancelled(true);
            BonusBases.msg(pl, "Туда нельзя. Чужие базы доступны только по приглашению.");
        }
    }

    // ---------- меню ----------
    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Menus.MenuHolder h)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player pl)) return;
        if (e.getClickedInventory() == null || e.getClickedInventory() != e.getInventory()) return;
        if (h.type.equals("seller")) {
            p.menus.clickSeller(pl, e.getSlot());
        } else if (h.type.equals("raid")) {
            p.menus.clickRaid(pl, h, e.getSlot());
        } else if (h.type.equals("master")) {
            Base b = p.bases.get(h.base);
            if (b != null) p.menus.clickMaster(pl, b, e.getSlot());
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Menus.MenuHolder) e.setCancelled(true);
    }

    // ---------- вход / выход / смерть ----------
    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Base b = p.bases.get(e.getPlayer().getUniqueId());
        if (b == null) return;
        if (!e.getPlayer().getName().equals(b.ownerName)) {
            b.ownerName = e.getPlayer().getName();
            p.dirty = true;
        }
        if (!b.raidLog.isEmpty()) {
            final String log = b.raidLog;
            b.raidLog = "";
            p.dirty = true;
            Bukkit.getScheduler().runTaskLater(p, () -> BonusBases.msg(e.getPlayer(), log), 40L);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player pl = e.getPlayer();
        Raids.Raid r = p.raids.byRaider.get(pl.getUniqueId());
        if (r != null) p.raids.end(r, false);
        for (Base b : p.bases.values()) b.guests.remove(pl.getUniqueId());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        Player pl = e.getEntity();
        Raids.Raid r = p.raids.byRaider.get(pl.getUniqueId());
        if (r == null) return;
        // инвентарь НЕ сохраняется: вещи падают как обычно
        r.deaths++;
        int max = p.getConfig().getInt("raid.max-deaths", 3);
        if (r.deaths >= max) {
            BonusBases.msg(pl, "&cТы потерял все попытки на этой базе.");
            p.raids.end(r, false);
        } else {
            r.waiting = true;
            r.backAt = System.currentTimeMillis() + p.getConfig().getLong("raid.back-delay-seconds", 20) * 1000L;
        }
    }

    @EventHandler
    public void onRespawn(org.bukkit.event.player.PlayerRespawnEvent e) {
        Raids.Raid r = p.raids.byRaider.get(e.getPlayer().getUniqueId());
        if (r == null) return;
        e.setRespawnLocation(r.origin != null ? r.origin : p.mainSpawn());
        int left = p.getConfig().getInt("raid.max-deaths", 3) - r.deaths;
        Bukkit.getScheduler().runTaskLater(p, () -> BonusBases.msg(e.getPlayer(),
                "Ты погиб. Осталось попыток: &f" + left + "&f. Вернуться на рейд через &f"
                + p.getConfig().getLong("raid.back-delay-seconds", 20) + " &fсек: &a/base back"), 5L);
    }
}

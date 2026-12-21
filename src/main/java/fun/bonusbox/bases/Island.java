package fun.bonusbox.bases;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Villager;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import org.bukkit.scheduler.BukkitRunnable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Построение и разметка острова. */
public final class Island {
    /** Стена с воротами стоит на cz + GATE_DZ. Севернее — зона высадки рейдеров. */
    public static final int GATE_DZ = -8;

    private final BonusBases p;

    public Island(BonusBases p) {
        this.p = p;
    }

    public int cx(Base b) {
        return (b.slot % BonusBases.GRID) * p.spacing + p.spacing / 2;
    }

    public int cz(Base b) {
        return (b.slot / BonusBases.GRID) * p.spacing + p.spacing / 2;
    }

    public int y() {
        return p.baseY;
    }

    public int radius(Base b) {
        List<Integer> l = p.getConfig().getIntegerList("size.radius");
        if (l.isEmpty()) return 12;
        return l.get(Math.max(0, Math.min(b.size, l.size()) - 1));
    }

    public Location home(Base b) {
        return new Location(p.world, cx(b) + 0.5, y() + 1, cz(b) - 2.5, 0f, 0f);
    }

    public Location raidSpawn(Base b) {
        return new Location(p.world, cx(b) + 0.5, y() + 1, cz(b) + GATE_DZ - 1.5, 0f, 0f);
    }

    public boolean chunkLoaded(Base b) {
        return p.world.isChunkLoaded((cx(b) + 6) >> 4, cz(b) >> 4);
    }

    // ---------- полная постройка ----------
    public void build(Base b) {
        buildPlatform(b, true);
        buildGate(b);
        buildBarrier(b);
        placeCore(b);
        for (int m = 0; m < 3; m++) {
            if (b.core >= unlockLevel(m)) {
                drawMineFrame(b, m);
                fillMine(b, m);
            }
        }
        spawnMaster(b);
    }

    private int depthOf(int r0) {
        return (int) (r0 * 0.7);
    }

    /** Летающий остров в виде перевёрнутого конуса. fresh=false — только дозаполнить воздух/барьеры. */
    public void buildPlatform(Base b, boolean fresh) {
        int depth = depthOf(radius(b));
        for (int dy = 0; dy <= depth; dy++) platformLevel(b, dy, fresh);
    }

    /** Один слой конуса (dy = глубина от поверхности). */
    public void platformLevel(Base b, int dy, boolean fresh) {
        int cx = cx(b), cz = cz(b), y = y(), r0 = radius(b);
        World w = p.world;
        int depth = depthOf(r0);
        double r = r0 * (1.0 - (double) dy / (depth + 1));
        int ri = (int) Math.ceil(r);
        Material m = dy == 0 ? Material.GRASS_BLOCK : (dy <= 2 ? Material.DIRT : Material.STONE);
        for (int dx = -ri; dx <= ri; dx++) {
            for (int dz = -ri; dz <= ri; dz++) {
                if (dx * dx + dz * dz > r * r) continue;
                Block blk = w.getBlockAt(cx + dx, y - dy, cz + dz);
                Material t = blk.getType();
                if (fresh || t == Material.AIR || t == Material.BARRIER) blk.setType(m, false);
            }
        }
    }

    // ---------- ворота ----------
    public int chord(Base b) {
        return chordOf(radius(b));
    }

    public int chordOf(int r) {
        int v = r * r - GATE_DZ * GATE_DZ;
        return v <= 0 ? 0 : (int) Math.floor(Math.sqrt(v));
    }

    public Material gateMat(int level) {
        List<String> l = p.getConfig().getStringList("gate.materials");
        if (l.isEmpty()) return Material.IRON_BLOCK;
        return p.mat(l.get(Math.max(0, Math.min(level, l.size()) - 1)), Material.IRON_BLOCK);
    }

    /** Стена острова + ворота выбранного уровня (закрытые). */
    public void buildGate(Base b) {
        int cx = cx(b), z = cz(b) + GATE_DZ, y = y(), ch = chord(b);
        Material wall = p.mat(p.getConfig().getString("gate.wall-material", "STONE_BRICKS"), Material.STONE_BRICKS);
        Material g = gateMat(b.gate);
        for (int dx = -ch; dx <= ch; dx++) {
            for (int dy = 1; dy <= 3; dy++) {
                p.world.getBlockAt(cx + dx, y + dy, z).setType(Math.abs(dx) <= 1 ? (b.gateDown ? Material.AIR : g) : wall, false);
            }
        }
    }

    public void openGate(Base b) {
        int cx = cx(b), z = cz(b) + GATE_DZ, y = y();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = 1; dy <= 3; dy++) {
                p.world.getBlockAt(cx + dx, y + dy, z).setType(Material.AIR, false);
            }
        }
    }

    public boolean isGateBlock(Base b, Block blk) {
        return blk.getZ() == cz(b) + GATE_DZ && Math.abs(blk.getX() - cx(b)) <= 1
                && blk.getY() >= y() + 1 && blk.getY() <= y() + 3;
    }

    public boolean isWallBlock(Base b, Block blk) {
        return blk.getZ() == cz(b) + GATE_DZ && Math.abs(blk.getX() - cx(b)) <= chord(b)
                && blk.getY() >= y() + 1 && blk.getY() <= y() + 3;
    }

    public boolean isCoreBlock(Base b, Block blk) {
        return blk.getX() == cx(b) && blk.getZ() == cz(b) && blk.getY() == y() + 1;
    }

    // ---------- ядро ----------
    public void placeCore(Base b) {
        int cx = cx(b), cz = cz(b), y = y();
        World w = p.world;
        boolean disp = p.getConfig().getBoolean("core.use-display", true);
        Material coreMat = p.mat(p.getConfig().getString("core.block", "BEACON"), Material.BEACON);
        w.getBlockAt(cx, y + 1, cz).setType(disp ? Material.BARRIER : coreMat, false);

        Location center = new Location(w, cx + 0.5, y + 1.5, cz + 0.5);
        for (Entity e : w.getNearbyEntities(center, 1.5, 1.5, 1.5)) {
            if (e.getPersistentDataContainer().has(p.KEY_CORE, PersistentDataType.STRING)) e.remove();
        }
        final String owner = b.owner.toString();
        w.spawn(new Location(w, cx + 0.5, y + 1, cz + 0.5), Interaction.class, e -> {
            e.setInteractionWidth(1.1f);
            e.setInteractionHeight(1.1f);
            e.getPersistentDataContainer().set(p.KEY_CORE, PersistentDataType.STRING, owner);
        });
        if (disp) {
            final ItemStack item = p.coreItem(b);
            final float s = (float) p.getConfig().getDouble("core.display-scale", 1.0);
            w.spawn(center, ItemDisplay.class, d -> {
                d.setItemStack(item);
                d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
                d.setTransformation(new Transformation(new Vector3f(0f, 0f, 0f), new AxisAngle4f(),
                        new Vector3f(s, s, s), new AxisAngle4f()));
                d.getPersistentDataContainer().set(p.KEY_CORE, PersistentDataType.STRING, owner);
            });
        }
    }

    // ---------- житель-мастер ----------
    public void spawnMaster(Base b) {
        World w = p.world;
        Location l = new Location(w, cx(b) + 5.5, y() + 1, cz(b) + 5.5, 135f, 0f);
        for (Entity e : w.getNearbyEntities(l, 1.5, 2, 1.5)) {
            if (e.getPersistentDataContainer().has(p.KEY_MASTER, PersistentDataType.STRING)) e.remove();
        }
        final String owner = b.owner.toString();
        w.spawn(l, Villager.class, v -> {
            v.setAI(false);
            v.setInvulnerable(true);
            v.setSilent(true);
            v.setPersistent(true);
            v.setRemoveWhenFarAway(false);
            v.setProfession(Villager.Profession.LIBRARIAN);
            v.customName(BonusBases.c("&#B987F5Мастер базы"));
            v.setCustomNameVisible(true);
            v.getPersistentDataContainer().set(p.KEY_MASTER, PersistentDataType.STRING, owner);
        });
    }

    // ---------- барьеры вокруг базы ----------
    /** Входит ли клетка в тонкую оболочку барьера вокруг острова радиуса r0 (стенка толщиной 2, повторяет конус). */
    private boolean inShell(int r0, int dy, double d2) {
        int depth = depthOf(r0);
        if (dy == 11) return d2 < (r0 + 2.0) * (r0 + 2.0);
        if (dy > 11 || dy < -depth - 2) return false;
        double isl;
        if (dy > 0) isl = r0;
        else if (-dy <= depth) isl = r0 * (1.0 - (double) (-dy) / (depth + 1));
        else return d2 < 16; // донышко под остриём конуса
        return d2 > isl * isl && d2 < (isl + 2.0) * (isl + 2.0);
    }

    /** place=true — поставить оболочку на слое dy (только в воздух); false — убрать барьеры старой оболочки, кроме клеток новой (keepR0). */
    private void shellLevel(Base b, int r0, int dy, boolean place, int keepR0) {
        int cx = cx(b), cz = cz(b), y = y();
        int r = r0 + 3;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                double d2 = dx * dx + dz * dz;
                if (!inShell(r0, dy, d2)) continue;
                if (!place && keepR0 >= 0 && inShell(keepR0, dy, d2)) continue;
                Block blk = p.world.getBlockAt(cx + dx, y + dy, cz + dz);
                if (place) {
                    if (blk.getType() == Material.AIR) blk.setType(Material.BARRIER, false);
                } else if (blk.getType() == Material.BARRIER && !(dx == 0 && dz == 0 && dy == 1)) {
                    blk.setType(Material.AIR, false);
                }
            }
        }
    }

    /** Линия барьеров над стеной с воротами. */
    private void wallLine(Base b, int r0) {
        int cx = cx(b), z = cz(b) + GATE_DZ, y = y(), ch = chordOf(r0);
        for (int dx = -(ch + 3); dx <= ch + 3; dx++) {
            int from = Math.abs(dx) <= ch ? 4 : 1;
            for (int dy = from; dy <= 10; dy++) {
                Block blk = p.world.getBlockAt(cx + dx, y + dy, z);
                if (blk.getType() == Material.AIR) blk.setType(Material.BARRIER, false);
            }
        }
    }

    /** Полная постройка оболочки сразу (при покупке базы). */
    public void buildBarrier(Base b) {
        int r0 = radius(b);
        for (int dy = 11; dy >= -depthOf(r0) - 2; dy--) shellLevel(b, r0, dy, true, -1);
        wallLine(b, r0);
    }

    private final Map<UUID, org.bukkit.scheduler.BukkitTask> tasks = new HashMap<>();
    private final Map<UUID, Set<Integer>> pendingOld = new HashMap<>();

    private void runSteps(Base b, List<Runnable> steps) {
        org.bukkit.scheduler.BukkitTask old = tasks.remove(b.owner);
        if (old != null) old.cancel();
        final Deque<Runnable> q = new ArrayDeque<>(steps);
        final UUID id = b.owner;
        tasks.put(id, new BukkitRunnable() {
            @Override
            public void run() {
                for (int i = 0; i < 3 && !q.isEmpty(); i++) q.poll().run();
                if (q.isEmpty()) {
                    cancel();
                    tasks.remove(id);
                }
            }
        }.runTaskTimer(p, 1L, 1L));
    }

    /** Растянутая по тикам перестройка после увеличения острова (без лагов). oldR — радиус до апгрейда. */
    public void scheduleRebuild(Base b, int oldR) {
        Set<Integer> olds = pendingOld.computeIfAbsent(b.owner, k -> new HashSet<>());
        final int r0 = radius(b);
        if (oldR != r0) olds.add(oldR);
        List<Runnable> st = new ArrayList<>();
        int depth = depthOf(r0);
        for (int dy = 0; dy <= depth; dy++) {
            final int d = dy;
            st.add(() -> platformLevel(b, d, false));
        }
        st.add(() -> buildGate(b));
        for (int dy = 11; dy >= -depth - 2; dy--) {
            final int d = dy;
            st.add(() -> shellLevel(b, r0, d, true, -1));
        }
        st.add(() -> wallLine(b, r0));
        for (int old : new ArrayList<>(olds)) {
            for (int dy = 11; dy >= -depthOf(old) - 2; dy--) {
                final int d = dy, o = old;
                st.add(() -> shellLevel(b, o, d, false, r0));
            }
        }
        st.add(() -> pendingOld.remove(b.owner));
        runSteps(b, st);
    }

    /** Админская пересборка: убирает старые барьеры любой формы и ставит тонкую оболочку (растянуто по тикам). */
    public void rebuildBarriers(Base b) {
        final int r0 = radius(b);
        final int cx = cx(b), cz = cz(b), y = y(), rr = r0 + 6;
        List<Runnable> st = new ArrayList<>();
        for (int dx = -rr; dx <= rr; dx++) {
            final int fdx = dx;
            st.add(() -> {
                for (int dz = -rr; dz <= rr; dz++) {
                    for (int dy = -60; dy <= 12; dy++) {
                        Block blk = p.world.getBlockAt(cx + fdx, y + dy, cz + dz);
                        if (blk.getType() != Material.BARRIER) continue;
                        if (fdx == 0 && dz == 0 && dy == 1) continue;
                        blk.setType(Material.AIR, false);
                    }
                }
            });
        }
        st.add(() -> buildPlatform(b, false));
        for (int dy = 11; dy >= -depthOf(r0) - 2; dy--) {
            final int d = dy;
            st.add(() -> shellLevel(b, r0, d, true, -1));
        }
        st.add(() -> wallLine(b, r0));
        runSteps(b, st);
    }

    /** Убрать только визуал ядра (ItemDisplay) — ядро разрушено. */
    public void hideCoreDisplay(Base b) {
        Location center = new Location(p.world, cx(b) + 0.5, y() + 1.5, cz(b) + 0.5);
        for (Entity e : p.world.getNearbyEntities(center, 1.5, 1.5, 1.5)) {
            if (e instanceof ItemDisplay && e.getPersistentDataContainer().has(p.KEY_CORE, PersistentDataType.STRING)) e.remove();
        }
        // на месте ядра — угольный блок (вместо невидимого барьера)
        p.world.getBlockAt(cx(b), y() + 1, cz(b)).setType(Material.COAL_BLOCK, false);
    }

    // ---------- шахты ----------
    /** Левый-верхний угол площадки 4x4 каждой шахты (dx, dz от центра). */
    private static final int[][] PAD = {{4, -2}, {-7, -2}, {-2, 4}};

    public int unlockLevel(int m) {
        List<Integer> l = p.getConfig().getIntegerList("mines.unlock-core-level");
        return m < l.size() ? l.get(m) : 1;
    }

    public Material oreMat(int level) {
        List<String> l = p.getConfig().getStringList("mines.ores");
        if (l.isEmpty()) return Material.DIAMOND_BLOCK;
        return p.mat(l.get(Math.max(0, Math.min(level, l.size()) - 1)), Material.DIAMOND_BLOCK);
    }

    public int mineCount(int level) {
        List<Integer> l = p.getConfig().getIntegerList("mines.counts");
        if (l.isEmpty()) return 4;
        return l.get(Math.max(0, Math.min(level, l.size()) - 1));
    }

    /** Позиции блоков {dx,dy,dz} (dy от 0) компактной фигурой, по центру площадки 4x4. */
    public List<int[]> positions(int m, int count) {
        int wx, wz, h;
        if (count <= 4) {
            wx = 2; wz = 2; h = 1;
        } else if (count <= 8) {
            wx = 2; wz = 2; h = 2;
        } else if (count <= 16) {
            wx = 4; wz = 2; h = 2;
        } else {
            wx = 4; wz = 4; h = 2;
        }
        int ox = PAD[m][0] + (4 - wx) / 2, oz = PAD[m][1] + (4 - wz) / 2;
        List<int[]> r = new ArrayList<>();
        for (int dy = 0; dy < h; dy++)
            for (int dz = 0; dz < wz; dz++)
                for (int dx = 0; dx < wx; dx++) r.add(new int[]{ox + dx, dy, oz + dz});
        return r;
    }

    /** Центр площадки для голограммы. */
    public Location mineCenter(Base b, int m) {
        return new Location(p.world, cx(b) + PAD[m][0] + 2.0, y() + 3.4, cz(b) + PAD[m][1] + 2.0);
    }

    /** Красная рамка вокруг площадки. */
    public void drawMineFrame(Base b, int m) {
        int x0 = cx(b) + PAD[m][0], z0 = cz(b) + PAD[m][1];
        for (int dx = -1; dx <= 4; dx++) {
            for (int dz = -1; dz <= 4; dz++) {
                boolean edge = dx == -1 || dx == 4 || dz == -1 || dz == 4;
                if (edge) p.world.getBlockAt(x0 + dx, y(), z0 + dz).setType(Material.RED_CONCRETE, false);
            }
        }
    }

    /** Очищает объём площадки и ставит руду заново. */
    public void fillMine(Base b, int m) {
        if (b.core < unlockLevel(m)) return;
        int x0 = cx(b) + PAD[m][0], z0 = cz(b) + PAD[m][1];
        for (int dx = 0; dx < 4; dx++)
            for (int dz = 0; dz < 4; dz++)
                for (int dy = 1; dy <= 2; dy++) p.world.getBlockAt(x0 + dx, y() + dy, z0 + dz).setType(Material.AIR, false);
        Material ore = oreMat(b.mine[m]);
        for (int[] d : positions(m, mineCount(b.mine[m]))) {
            p.world.getBlockAt(cx(b) + d[0], y() + 1 + d[1], cz(b) + d[2]).setType(ore, false);
        }
    }

    /** Номер шахты, которой принадлежит рудный блок, или -1. */
    public int mineAt(Base b, Block blk) {
        int dy = blk.getY() - (y() + 1);
        if (dy < 0 || dy > 1) return -1;
        int dx = blk.getX() - cx(b), dz = blk.getZ() - cz(b);
        for (int m = 0; m < 3; m++) {
            if (b.core < unlockLevel(m)) continue;
            for (int[] d : positions(m, mineCount(b.mine[m]))) {
                if (d[0] == dx && d[1] == dy && d[2] == dz) return blk.getType() == oreMat(b.mine[m]) ? m : -1;
            }
        }
        return -1;
    }

    public int mineRemaining(Base b, int m) {
        Material ore = oreMat(b.mine[m]);
        int left = 0;
        for (int[] d : positions(m, mineCount(b.mine[m]))) {
            if (p.world.getBlockAt(cx(b) + d[0], y() + 1 + d[1], cz(b) + d[2]).getType() == ore) left++;
        }
        return left;
    }

    /** Блок внутри площадки шахты или её рамки (там ничего нельзя ставить/ломать, кроме руды). */
    public boolean inMineZone(Base b, Block blk) {
        int dy = blk.getY() - y();
        if (dy < 0 || dy > 3) return false;
        int dx = blk.getX() - cx(b), dz = blk.getZ() - cz(b);
        for (int m = 0; m < 3; m++) {
            if (dx >= PAD[m][0] - 1 && dx <= PAD[m][0] + 4 && dz >= PAD[m][1] - 1 && dz <= PAD[m][1] + 4) return true;
        }
        return false;
    }
}

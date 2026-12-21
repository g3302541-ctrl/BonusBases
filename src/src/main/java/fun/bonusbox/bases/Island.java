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

import java.util.ArrayList;
import java.util.List;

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
        placeCore(b);
        for (int m = 0; m < 3; m++) fillMine(b, m);
        spawnMaster(b);
    }

    /** Летающий остров в виде перевёрнутого конуса. fresh=false — только дозаполнить воздух. */
    public void buildPlatform(Base b, boolean fresh) {
        int cx = cx(b), cz = cz(b), y = y(), r0 = radius(b);
        World w = p.world;
        int depth = (int) (r0 * 0.7);
        for (int dy = 0; dy <= depth; dy++) {
            double r = r0 * (1.0 - (double) dy / (depth + 1));
            int ri = (int) Math.ceil(r);
            Material m = dy == 0 ? Material.GRASS_BLOCK : (dy <= 2 ? Material.DIRT : Material.STONE);
            for (int dx = -ri; dx <= ri; dx++) {
                for (int dz = -ri; dz <= ri; dz++) {
                    if (dx * dx + dz * dz > r * r) continue;
                    Block blk = w.getBlockAt(cx + dx, y - dy, cz + dz);
                    if (fresh || blk.getType() == Material.AIR) blk.setType(m, false);
                }
            }
        }
    }

    // ---------- ворота ----------
    public int chord(Base b) {
        int r = radius(b);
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
                p.world.getBlockAt(cx + dx, y + dy, z).setType(Math.abs(dx) <= 1 ? g : wall, false);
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

    // ---------- шахты ----------
    /** Позиции (dx,dz) блоков шахты m относительно центра. */
    public List<int[]> positions(int m) {
        List<int[]> r = new ArrayList<>();
        if (m == 0) {
            for (int dz = -2; dz <= 1; dz++) for (int dx = 3; dx <= 10; dx++) r.add(new int[]{dx, dz});
        } else if (m == 1) {
            for (int dz = -2; dz <= 1; dz++) for (int dx = -10; dx <= -3; dx++) r.add(new int[]{dx, dz});
        } else {
            for (int dx = -2; dx <= 1; dx++) for (int dz = 3; dz <= 10; dz++) r.add(new int[]{dx, dz});
        }
        return r;
    }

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

    public void fillMine(Base b, int m) {
        if (b.core < unlockLevel(m)) return;
        Material ore = oreMat(b.mine[m]);
        int n = mineCount(b.mine[m]);
        List<int[]> pos = positions(m);
        for (int i = 0; i < pos.size() && i < n; i++) {
            int[] d = pos.get(i);
            p.world.getBlockAt(cx(b) + d[0], y() + 1, cz(b) + d[1]).setType(ore, false);
        }
    }

    /** Номер шахты, которой принадлежит рудный блок, или -1. */
    public int mineAt(Base b, Block blk) {
        if (blk.getY() != y() + 1) return -1;
        int dx = blk.getX() - cx(b), dz = blk.getZ() - cz(b);
        for (int m = 0; m < 3; m++) {
            if (b.core < unlockLevel(m)) continue;
            List<int[]> pos = positions(m);
            int n = Math.min(mineCount(b.mine[m]), pos.size());
            for (int i = 0; i < n; i++) {
                int[] d = pos.get(i);
                if (d[0] == dx && d[1] == dz) return blk.getType() == oreMat(b.mine[m]) ? m : -1;
            }
        }
        return -1;
    }

    public int mineRemaining(Base b, int m) {
        List<int[]> pos = positions(m);
        int n = Math.min(mineCount(b.mine[m]), pos.size());
        Material ore = oreMat(b.mine[m]);
        int left = 0;
        for (int i = 0; i < n; i++) {
            int[] d = pos.get(i);
            if (p.world.getBlockAt(cx(b) + d[0], y() + 1, cz(b) + d[1]).getType() == ore) left++;
        }
        return left;
    }
}

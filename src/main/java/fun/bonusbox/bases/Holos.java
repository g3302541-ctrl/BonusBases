package fun.bonusbox.bases;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.persistence.PersistentDataType;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Голограммы: таймеры шахт, прочность ворот (с двух сторон), здоровье ядра. */
public final class Holos {

    private final BonusBases p;
    private final Map<String, UUID> cache = new HashMap<>();

    public Holos(BonusBases p) {
        this.p = p;
    }

    public void tick() {
        if (p.world == null) return;
        Set<Base> active = new HashSet<>();
        for (Player pl : p.world.getPlayers()) {
            Base b = p.baseAt(pl.getLocation());
            if (b != null) active.add(b);
        }
        for (Base b : active) update(b);
    }

    private void set(Base b, String kind, Location loc, String text) {
        String key = b.owner + ":" + kind;
        TextDisplay d = null;
        UUID id = cache.get(key);
        if (id != null) {
            Entity e = Bukkit.getEntity(id);
            if (e instanceof TextDisplay td && td.isValid()) d = td;
        }
        if (d == null) {
            for (Entity e : p.world.getNearbyEntities(loc, 1.5, 1.5, 1.5)) {
                if (e instanceof TextDisplay td && key.equals(
                        td.getPersistentDataContainer().get(p.KEY_HOLO, PersistentDataType.STRING))) {
                    d = td;
                    break;
                }
            }
        }
        if (text == null) {
            if (d != null) d.remove();
            cache.remove(key);
            return;
        }
        if (d == null) {
            d = p.world.spawn(loc, TextDisplay.class, t -> {
                t.setBillboard(Display.Billboard.CENTER);
                t.setViewRange(0.6f);
                t.getPersistentDataContainer().set(p.KEY_HOLO, PersistentDataType.STRING, key);
            });
        }
        cache.put(key, d.getUniqueId());
        Component c = BonusBases.c(text);
        if (!c.equals(d.text())) d.text(c);
    }

    private void update(Base b) {
        Island is = p.island;
        int cx = is.cx(b), cz = is.cz(b), y = is.y();

        // ядро
        double coreMax = p.raids.coreMax(b);
        String ct = b.coreDown ? "&c☠ Ядро разрушено\n&7Нужен ремонт у мастера"
                : "&dЯдро &7ур. &f" + b.core + "\n&c❤ &f" + (long) p.raids.coreHp(b) + "&7/&f" + (long) coreMax;
        set(b, "core", new Location(p.world, cx + 0.5, y + 2.8, cz + 0.5), ct);

        // ворота, обе стороны
        double gateMax = p.raids.gateMax(b);
        String gt = b.gateDown ? "&6Ворота &7ур. &f" + b.gate + "\n&cразрушены"
                : "&6Ворота &7ур. &f" + b.gate + "\n&c🛡 &f" + (long) p.raids.gateHp(b) + "&7/&f" + (long) gateMax;
        int gz = cz + Island.GATE_DZ;
        set(b, "gateN", new Location(p.world, cx + 0.5, y + 2.5, gz - 0.4), gt);
        set(b, "gateS", new Location(p.world, cx + 0.5, y + 2.5, gz + 1.4), gt);

        // шахты
        long now = System.currentTimeMillis();
        long delay = p.getConfig().getLong("mines.refill-delay-seconds", 300) * 1000L;
        for (int m = 0; m < 3; m++) {
            Location loc = is.mineCenter(b, m);
            if (b.core < is.unlockLevel(m)) {
                set(b, "mine" + m, loc, "&cШахта " + (m + 1) + " закрыта\n&7Ядро ур. &f" + is.unlockLevel(m));
                continue;
            }
            int left = Math.max(0, p.refillLimit(b) - p.refillsUsed(b, m));
            String head = "&eШахта " + (m + 1) + " &7ур. &f" + b.mine[m];
            if (!b.empty[m]) {
                int total = Math.min(is.mineCount(b.mine[m]), 99);
                int rem = is.chunkLoaded(b) ? is.mineRemaining(b, m) : total;
                set(b, "mine" + m, loc, head + "\n&aБлоков: &f" + rem + "&7/&f" + total
                        + "\n&7Осталось обновлений: &f" + left);
            } else if (left <= 0) {
                set(b, "mine" + m, loc, head + "\n&cЛимит на сегодня исчерпан\n&7Обновление завтра");
            } else {
                long sec = Math.max(0, (b.emptyAt[m] + delay - now + 999) / 1000);
                String t = String.format("%02d:%02d", sec / 60, sec % 60);
                set(b, "mine" + m, loc, head + "\n&6Обновится через: &f" + t
                        + "\n&7Осталось обновлений: &f" + left);
            }
        }
    }
}

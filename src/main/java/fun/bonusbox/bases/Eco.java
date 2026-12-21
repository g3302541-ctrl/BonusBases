package fun.bonusbox.bases;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.UUID;

/** Мост к PlayerPoints через рефлексию (без зависимости при сборке). */
public final class Eco {
    private Eco() {
    }

    private static Object api() throws Exception {
        Plugin pp = Bukkit.getPluginManager().getPlugin("PlayerPoints");
        if (pp == null) throw new IllegalStateException("PlayerPoints not found");
        Method g = pp.getClass().getMethod("getAPI");
        return g.invoke(pp);
    }

    /** Баланс игрока, либо -1 если PlayerPoints недоступен. */
    public static int look(UUID u) {
        try {
            Object api = api();
            Method m = api.getClass().getMethod("look", UUID.class);
            return (Integer) m.invoke(api, u);
        } catch (Exception e) {
            return -1;
        }
    }

    public static boolean give(UUID u, int amount) {
        try {
            Object api = api();
            Method m = api.getClass().getMethod("give", UUID.class, int.class);
            return (Boolean) m.invoke(api, u, amount);
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean take(UUID u, int amount) {
        try {
            Object api = api();
            Method m = api.getClass().getMethod("take", UUID.class, int.class);
            return (Boolean) m.invoke(api, u, amount);
        } catch (Exception e) {
            return false;
        }
    }
}

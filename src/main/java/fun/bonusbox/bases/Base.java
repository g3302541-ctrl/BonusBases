package fun.bonusbox.bases;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public class Base {
    public final UUID owner;
    public String ownerName = "?";
    public int slot;
    public int core = 1, gate = 1, prot = 1, size = 1;
    public int[] mine = {1, 1, 1};
    public int[] refills = new int[3];
    public String[] refillDay = {"", "", ""};
    public boolean[] empty = new boolean[3];
    public long[] emptyAt = new long[3];
    public int extra;
    public String extraDay = "";
    public double coins, vault;
    public long vaultAt, shield, boost;
    public List<UUID> party = new ArrayList<>();
    public String raidLog = "";
    /** Состояние обороны (сохраняется). hp < 0 = полное. */
    public double gateHp = -1, coreHp = -1;
    public boolean gateDown, coreDown;
    public long gateRepairAt;

    // runtime only
    public UUID raider;
    public final Set<UUID> guests = new HashSet<>();

    public Base(UUID owner) {
        this.owner = owner;
    }

    public boolean isMember(UUID u) {
        return owner.equals(u) || party.contains(u);
    }
}

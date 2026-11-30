package fr.citizen.patron;

import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/** Le joueur peut-il aménager ce bloc ? Oui s'il est dans un bâtiment de son entreprise (patron/gérant, ou employé si autorisé). */
public final class Access {

    public static boolean canBuild(ServerPlayer player, int x, int y, int z) {
        if (player == null || player.isSpectator()) return false;
        String dim = player.level().dimension().location().toString();
        List<Zone> zones = ZoneStore.at(dim, x, y, z);
        if (zones.isEmpty()) return false;
        for (Zone zone : zones) if (allowed(player, zone)) return true;
        return false;
    }

    public static boolean allowed(ServerPlayer player, Zone zone) {
        int role = Economy.roleIn(player.getUUID(), zone.company);
        return role >= Economy.MANAGER || (zone.employees && role >= Economy.EMPLOYEE);
    }

    private Access() { }
}

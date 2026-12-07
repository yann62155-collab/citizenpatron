package fr.citizen.patron;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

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

    /** Blocs utilisables par tout le monde malgré WorldGuard (poste de travail, pas de la construction) : la table de boucher de Citizen Chasse. */
    public static boolean freeUse(Level level, BlockPos pos) {
        var key = BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock());
        return key.getNamespace().equals("citizenchasse") && key.getPath().equals("butcher_table");
    }

    public static boolean allowed(ServerPlayer player, Zone zone) {
        int role = Economy.roleIn(player.getUUID(), zone.company);
        return role >= Economy.MANAGER || (zone.employees && role >= Economy.EMPLOYEE);
    }

    private Access() { }
}

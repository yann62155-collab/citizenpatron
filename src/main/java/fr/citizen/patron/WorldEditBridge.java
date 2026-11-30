package fr.citizen.patron;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.lang.reflect.Method;

/**
 * Lit la sélection WorldEdit d'un joueur (//wand, //pos1, //pos2, //expand…), par réflexion.
 * Marche avec WorldEdit en plugin Bukkit (serveur hybride) ou en mod NeoForge. Sans WorldEdit : null.
 */
public final class WorldEditBridge {

    /** Résultat : les deux coins, et si la sélection n'était pas un cube (on prend alors le pavé qui l'englobe). */
    public record Selection(BlockPos min, BlockPos max, boolean notCuboid) { }

    public static boolean present() { return loader() != null; }

    /** Sélection WorldEdit du joueur, ou null si WorldEdit est absent ou la sélection incomplète. */
    public static Selection selectionOf(ServerPlayer player) {
        ClassLoader cl = loader();
        if (cl == null) return null;
        try {
            Class<?> we = Class.forName("com.sk89q.worldedit.WorldEdit", true, cl);
            Object instance = we.getMethod("getInstance").invoke(null);
            Object sessions = instance.getClass().getMethod("getSessionManager").invoke(instance);
            Object session = sessions.getClass().getMethod("findByName", String.class).invoke(sessions, player.getGameProfile().getName());
            if (session == null) return null;
            Object world = session.getClass().getMethod("getSelectionWorld").invoke(session);
            if (world == null) return null;
            Method getSel = null;
            for (Method m : session.getClass().getMethods())
                if (m.getName().equals("getSelection") && m.getParameterCount() == 1) { getSel = m; break; }
            if (getSel == null) return null;
            Object region;
            try { region = getSel.invoke(session, world); }
            catch (java.lang.reflect.InvocationTargetException incomplete) { return null; } // IncompleteRegionException
            if (region == null) return null;
            BlockPos min = toPos(region.getClass().getMethod("getMinimumPoint").invoke(region));
            BlockPos max = toPos(region.getClass().getMethod("getMaximumPoint").invoke(region));
            if (min == null || max == null) return null;
            boolean cuboid = region.getClass().getSimpleName().equals("CuboidRegion");
            return new Selection(min, max, !cuboid);
        } catch (Throwable t) {
            CitizenPatron.LOGGER.warn("Citizen Patron : lecture de la sélection WorldEdit impossible ({})", t.toString());
            return null;
        }
    }

    private static BlockPos toPos(Object v) {
        Integer x = coord(v, "x", "getBlockX", "getX"), y = coord(v, "y", "getBlockY", "getY"), z = coord(v, "z", "getBlockZ", "getZ");
        return x == null || y == null || z == null ? null : new BlockPos(x, y, z);
    }

    private static Integer coord(Object v, String... names) {
        for (String n : names) {
            try {
                Object r = v.getClass().getMethod(n).invoke(v);
                if (r instanceof Number num) return num.intValue();
            } catch (Throwable ignored) { }
        }
        return null;
    }

    private static volatile ClassLoader cached;
    private static volatile boolean searched;

    private static ClassLoader loader() {
        if (searched) return cached;
        ClassLoader found = null;
        // 1) WorldEdit en mod NeoForge (ou visible directement)
        ClassLoader[] direct = {WorldEditBridge.class.getClassLoader(), Thread.currentThread().getContextClassLoader(), MinecraftServer.class.getClassLoader()};
        for (ClassLoader cl : direct) {
            if (cl == null) continue;
            try { Class.forName("com.sk89q.worldedit.WorldEdit", false, cl); found = cl; break; } catch (Throwable ignored) { }
        }
        // 2) WorldEdit (ou FastAsyncWorldEdit) en plugin Bukkit
        if (found == null) {
            for (ClassLoader cl : direct) {
                if (cl == null) continue;
                try {
                    Class<?> bukkit = Class.forName("org.bukkit.Bukkit", true, cl);
                    Object pm = bukkit.getMethod("getPluginManager").invoke(null);
                    for (String name : new String[]{"WorldEdit", "FastAsyncWorldEdit"}) {
                        Object plugin = pm.getClass().getMethod("getPlugin", String.class).invoke(pm, name);
                        if (plugin != null) { found = plugin.getClass().getClassLoader(); break; }
                    }
                    if (found != null) break;
                } catch (Throwable ignored) { }
            }
        }
        cached = found;
        // On ne mémorise l'absence qu'une fois le serveur démarré (les plugins se chargent tard).
        searched = found != null;
        return found;
    }

    private WorldEditBridge() { }
}

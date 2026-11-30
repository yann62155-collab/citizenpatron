package fr.citizen.patron;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Contour des bâtiments en particules dorées, visible seulement par le joueur qui l'a demandé (15 s). */
public final class ZoneDisplay {
    private static final DustParticleOptions GOLD = new DustParticleOptions(new Vector3f(1.0f, 0.78f, 0.2f), 1.2f);
    private static final DustParticleOptions RED = new DustParticleOptions(new Vector3f(0.85f, 0.1f, 0.1f), 1.2f);

    public record Box(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, boolean selection) { }

    private record Show(List<Box> boxes, int[] ticksLeft) { }

    private static final Map<UUID, Show> SHOWS = new ConcurrentHashMap<>();

    public static void show(ServerPlayer p, List<Box> boxes) {
        if (boxes.isEmpty()) return;
        SHOWS.put(p.getUUID(), new Show(new ArrayList<>(boxes), new int[]{15 * 20}));
    }

    public static Box of(Zone z) { return new Box(z.minX, z.minY, z.minZ, z.maxX, z.maxY, z.maxZ, false); }

    public static void stop(UUID id) { SHOWS.remove(id); }

    static void tick(MinecraftServer server) {
        if (SHOWS.isEmpty()) return;
        boolean draw = server.getTickCount() % 10 == 0;
        SHOWS.entrySet().removeIf(en -> {
            Show s = en.getValue();
            s.ticksLeft()[0]--;
            if (s.ticksLeft()[0] <= 0) return true;
            if (!draw) return false;
            ServerPlayer p = server.getPlayerList().getPlayer(en.getKey());
            if (p == null) return true;
            for (Box b : s.boxes()) drawBox(p, b);
            return false;
        });
    }

    private static void drawBox(ServerPlayer p, Box b) {
        ServerLevel level = p.serverLevel();
        double x0 = b.minX(), y0 = b.minY(), z0 = b.minZ(), x1 = b.maxX() + 1, y1 = b.maxY() + 1, z1 = b.maxZ() + 1;
        DustParticleOptions dust = b.selection() ? RED : GOLD;
        double[][] corners = {{x0, y0, z0}, {x1, y0, z0}, {x0, y1, z0}, {x0, y0, z1}, {x1, y1, z0}, {x1, y0, z1}, {x0, y1, z1}, {x1, y1, z1}};
        int[][] edges = {{0, 1}, {0, 2}, {0, 3}, {1, 4}, {1, 5}, {2, 4}, {2, 6}, {3, 5}, {3, 6}, {4, 7}, {5, 7}, {6, 7}};
        for (int[] e : edges) {
            double[] a = corners[e[0]], c = corners[e[1]];
            double len = Math.abs(c[0] - a[0]) + Math.abs(c[1] - a[1]) + Math.abs(c[2] - a[2]);
            int steps = (int) Math.min(120, Math.max(1, Math.ceil(len / 0.5)));
            for (int i = 0; i <= steps; i++) {
                double t = (double) i / steps;
                double x = a[0] + (c[0] - a[0]) * t, y = a[1] + (c[1] - a[1]) * t, z = a[2] + (c[2] - a[2]) * t;
                if (p.distanceToSqr(x, y, z) > 96 * 96) continue;
                level.sendParticles(p, dust, true, x, y, z, 1, 0, 0, 0, 0);
            }
        }
    }

    private ZoneDisplay() { }
}

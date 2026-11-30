package fr.citizen.patron;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Zones enregistrées dans le monde : world/citizenpatron/zones.json */
public final class ZoneStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static volatile List<Zone> zones = List.of();
    private static Path file;

    public static void load(MinecraftServer server) {
        file = server.getWorldPath(LevelResource.ROOT).resolve("citizenpatron").resolve("zones.json");
        List<Zone> list = new ArrayList<>();
        if (Files.exists(file)) {
            try {
                List<Zone> read = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), new TypeToken<List<Zone>>() { }.getType());
                if (read != null) for (Zone z : read) if (z != null && z.name != null && z.dimension != null && z.company != null) list.add(z);
            } catch (Exception e) {
                CitizenPatron.LOGGER.error("Citizen Patron : impossible de lire {}", file, e);
            }
        }
        zones = List.copyOf(list);
        CitizenPatron.LOGGER.info("Citizen Patron : {} bâtiment(s) chargé(s)", zones.size());
    }

    public static List<Zone> all() { return zones; }

    public static Zone byName(String name) {
        for (Zone z : zones) if (z.name.equalsIgnoreCase(name)) return z;
        return null;
    }

    public static List<Zone> at(String dim, int x, int y, int z) {
        List<Zone> out = new ArrayList<>(1);
        for (Zone zone : zones) if (zone.contains(dim, x, y, z)) out.add(zone);
        return out;
    }

    public static synchronized void add(Zone z) {
        List<Zone> list = new ArrayList<>(zones);
        list.add(z);
        zones = List.copyOf(list);
        save();
    }

    public static synchronized boolean remove(String name) {
        List<Zone> list = new ArrayList<>(zones);
        boolean ok = list.removeIf(z -> z.name.equalsIgnoreCase(name));
        if (ok) { zones = List.copyOf(list); save(); }
        return ok;
    }

    /** À appeler après avoir modifié une zone existante. */
    public static synchronized void save() {
        if (file == null) return;
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("zones.json.tmp");
            Files.writeString(tmp, GSON.toJson(zones), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            CitizenPatron.LOGGER.error("Citizen Patron : impossible d'enregistrer {}", file, e);
        }
    }

    public static boolean validName(String s) {
        return s.toLowerCase(Locale.ROOT).matches("[a-z0-9_\\-]{1,32}");
    }

    private ZoneStore() { }
}

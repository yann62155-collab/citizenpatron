package fr.citizen.patron;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Lecture des entreprises de Citizen Economy, par réflexion (Citizen Patron se charge même sans Citizen Economy).
 * Rôles d'un joueur mis en cache 30 s.
 */
public final class Economy {
    public static final int EMPLOYEE = 1, MANAGER = 2, OWNER = 3;

    /** Une entreprise vue par Citizen Patron. */
    public record Company(String matricule, String name, String status, UUID owner, UUID manager) { }

    private record Entry(Map<String, Integer> roles, long at) { }

    private static final long MAX_AGE_MS = 30_000;
    private static final Map<UUID, Entry> CACHE = new ConcurrentHashMap<>();
    private static final java.util.Set<UUID> LOADING = ConcurrentHashMap.newKeySet();

    /** Rôle du joueur dans l'entreprise (matricule) : 0 = aucun. Seules les entreprises ACTIVES comptent. */
    public static int roleIn(UUID player, String matricule) {
        Entry e = CACHE.get(player);
        if (e == null) {
            // Première lecture : la base SQLite répond vite, on attend un court instant.
            try { e = load(player).get(400, TimeUnit.MILLISECONDS); }
            catch (Exception ex) { refresh(player); return 0; }
            if (e == null) return 0;
        } else if (System.currentTimeMillis() - e.at > MAX_AGE_MS) {
            refresh(player);
        }
        Integer r = e.roles.get(matricule.toUpperCase(Locale.ROOT));
        return r == null ? 0 : r;
    }

    public static void refresh(UUID player) {
        if (!LOADING.add(player)) return;
        load(player).whenComplete((r, t) -> LOADING.remove(player));
    }

    public static void forget(UUID player) { CACHE.remove(player); }
    public static void clearAll() { CACHE.clear(); }

    private static CompletableFuture<Entry> load(UUID player) {
        try {
            Object cm = companyManager();
            if (cm == null) return CompletableFuture.completedFuture(null);
            Method m = cm.getClass().getMethod("companiesOf", UUID.class);
            CompletableFuture<?> f = (CompletableFuture<?>) m.invoke(cm, player);
            return f.thenApply(list -> {
                Map<String, Integer> roles = new HashMap<>();
                for (Object o : (List<?>) list) {
                    Company c = toCompany(o);
                    if (!"ACTIVE".equals(c.status())) continue;
                    int role = player.equals(c.owner()) ? OWNER : player.equals(c.manager()) ? MANAGER : EMPLOYEE;
                    roles.merge(c.matricule().toUpperCase(Locale.ROOT), role, Math::max);
                }
                Entry e = new Entry(Map.copyOf(roles), System.currentTimeMillis());
                CACHE.put(player, e);
                return e;
            });
        } catch (Throwable t) {
            return CompletableFuture.failedFuture(t);
        }
    }

    /** Toutes les entreprises (vue Conseil royal) ; null si Citizen Economy est absent. */
    public static CompletableFuture<List<Company>> allCompanies() {
        try {
            Object cm = companyManager();
            if (cm == null) return CompletableFuture.completedFuture(null);
            Class<?> actor = Class.forName("fr.citizen.economy.domain.Actor");
            Object council = actor.getMethod("council").invoke(null);
            Method m = null;
            for (Method x : cm.getClass().getMethods()) if (x.getName().equals("listAll") && x.getParameterCount() == 1) { m = x; break; }
            if (m == null) return CompletableFuture.failedFuture(new IllegalStateException("listAll introuvable"));
            CompletableFuture<?> f = (CompletableFuture<?>) m.invoke(cm, council);
            return f.thenApply(list -> {
                List<Company> out = new ArrayList<>();
                for (Object o : (List<?>) list) out.add(toCompany(o));
                return out;
            });
        } catch (Throwable t) {
            return CompletableFuture.failedFuture(t);
        }
    }

    /** Trouve une entreprise par matricule (E-0003, e3, 3) ou par nom exact. */
    public static Company find(List<Company> list, String query) {
        String q = query.trim();
        String mat = parseMatricule(q);
        if (mat != null) for (Company c : list) if (mat.equalsIgnoreCase(c.matricule())) return c;
        for (Company c : list) if (c.name().equalsIgnoreCase(q)) return c;
        return null;
    }

    static String parseMatricule(String s) {
        String t = s.trim().toUpperCase(Locale.ROOT);
        if (t.startsWith("E-")) t = t.substring(2); else if (t.startsWith("E")) t = t.substring(1);
        if (t.isEmpty() || t.length() > 9 || !t.chars().allMatch(ch -> ch >= '0' && ch <= '9')) return null;
        return String.format("E-%04d", Long.parseLong(t));
    }

    public static boolean available() {
        try { return companyManager() != null; } catch (Throwable t) { return false; }
    }

    private static Company toCompany(Object o) {
        return new Company(String.valueOf(call(o, "matricule")), String.valueOf(call(o, "name")),
                Objects.toString(call(o, "status"), ""), uuid(call(o, "owner")), uuid(call(o, "manager")));
    }

    private static UUID uuid(Object o) { return o instanceof UUID u ? u : null; }

    private static Object call(Object o, String method) {
        try { return o.getClass().getMethod(method).invoke(o); } catch (Exception e) { return null; }
    }

    private static Object companyManager() throws Exception {
        Class<?> rt;
        try { rt = Class.forName("fr.citizen.economy.platform.EconomyRuntime"); }
        catch (ClassNotFoundException e) { return null; }
        Object cur = rt.getMethod("current").invoke(null);
        if (cur == null) return null;
        Object eco = rt.getMethod("economy").invoke(cur);
        return eco.getClass().getField("companies").get(eco);
    }

    private Economy() { }
}

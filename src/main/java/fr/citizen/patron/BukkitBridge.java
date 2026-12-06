package fr.citizen.patron;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.function.Consumer;

/**
 * Serveur hybride (NeoForge + plugins Bukkit : Arclight, Mohist, Youer…) : WorldGuard annule les événements Bukkit
 * (BlockPlaceEvent, BlockBreakEvent, PlayerInteractEvent, seaux). On écoute ces événements en priorité HIGHEST,
 * c'est-à-dire APRÈS WorldGuard, et on lève l'annulation quand le joueur est patron/gérant du bâtiment.
 * Tout passe par réflexion : sans Bukkit, cette classe ne fait rien.
 */
final class BukkitBridge {
    private static boolean registered;
    private static volatile String status = "pas encore initialisé";

    /** État lisible des écouteurs Bukkit (pour /patron test). */
    static String status() { return status; }

    static void tryRegister() {
        if (registered) return;
        ClassLoader cl = findBukkitLoader();
        if (cl == null) {
            status = "aucun Bukkit détecté : seul le mode NeoForge est actif (si WorldGuard est un plugin, ce serveur ne l'expose pas)";
            CitizenPatron.LOGGER.info("Citizen Patron : pas de plugins Bukkit détectés, protection NeoForge uniquement.");
            return;
        }
        try {
            Class<?> bukkit = Class.forName("org.bukkit.Bukkit", true, cl);
            Object pm = bukkit.getMethod("getPluginManager").invoke(null);
            Object plugin = pickPlugin(pm);
            if (plugin == null) {
                status = "Bukkit présent mais aucun plugin actif pour accrocher les écouteurs";
                CitizenPatron.LOGGER.warn("Citizen Patron : aucun plugin Bukkit actif pour accrocher l'écouteur (WorldGuard absent ?).");
                return;
            }
            Class<?> listenerI = Class.forName("org.bukkit.event.Listener", true, cl);
            Class<?> executorI = Class.forName("org.bukkit.plugin.EventExecutor", true, cl);
            Class<?> priorityE = Class.forName("org.bukkit.event.EventPriority", true, cl);
            Class<?> pluginI = Class.forName("org.bukkit.plugin.Plugin", true, cl);
            Object highest = enumValue(priorityE, "HIGHEST");
            Object listener = Proxy.newProxyInstance(cl, new Class<?>[]{listenerI}, BukkitBridge::objectMethods);
            Method register = pm.getClass().getMethod("registerEvent", Class.class, listenerI, priorityE, executorI, pluginI, boolean.class);

            int n = 0;
            n += hook(cl, register, pm, listener, highest, executorI, plugin, "org.bukkit.event.block.BlockBreakEvent", BukkitBridge::onBreak);
            n += hook(cl, register, pm, listener, highest, executorI, plugin, "org.bukkit.event.block.BlockPlaceEvent", BukkitBridge::onPlace);
            n += hook(cl, register, pm, listener, highest, executorI, plugin, "org.bukkit.event.player.PlayerInteractEvent", BukkitBridge::onInteract);
            n += hook(cl, register, pm, listener, highest, executorI, plugin, "org.bukkit.event.player.PlayerBucketEmptyEvent", BukkitBridge::onBucket);
            n += hook(cl, register, pm, listener, highest, executorI, plugin, "org.bukkit.event.player.PlayerBucketFillEvent", BukkitBridge::onBucket);
            registered = n > 0;
            status = n + "/5 écouteur(s) Bukkit actifs via le plugin " + call(plugin, "getName");
            CitizenPatron.LOGGER.info("Citizen Patron : {} écouteur(s) Bukkit actifs (après WorldGuard), via le plugin {}.",
                    n, call(plugin, "getName"));
        } catch (Throwable t) {
            status = "ERREUR d'accrochage Bukkit : " + t;
            CitizenPatron.LOGGER.error("Citizen Patron : impossible de s'accrocher aux événements Bukkit", t);
        }
    }

    private static int hook(ClassLoader cl, Method register, Object pm, Object listener, Object priority, Class<?> executorI,
                            Object plugin, String eventClass, Consumer<Object> handler) {
        try {
            Class<?> ev = Class.forName(eventClass, true, cl);
            InvocationHandler h = (proxy, m, args) -> {
                if (m.getName().equals("execute") && args != null && args.length == 2) {
                    Object event = args[1];
                    if (ev.isInstance(event)) {
                        try { handler.accept(event); }
                        catch (Throwable t) { CitizenPatron.LOGGER.warn("Citizen Patron : erreur sur {}", eventClass, t); }
                    }
                    return null;
                }
                return objectMethods(proxy, m, args);
            };
            Object executor = Proxy.newProxyInstance(cl, new Class<?>[]{executorI}, h);
            register.invoke(pm, ev, listener, priority, executor, plugin, false);
            return 1;
        } catch (Throwable t) {
            CitizenPatron.LOGGER.warn("Citizen Patron : événement {} non accroché ({})", eventClass, t.toString());
            return 0;
        }
    }

    // ---------------------------------------------------------------- gestionnaires

    private static void onBreak(Object e) {
        if (!cancelled(e)) return;
        if (allowed(call(e, "getPlayer"), call(e, "getBlock"))) setCancelled(e, false);
    }

    private static void onPlace(Object e) {
        if (!cancelled(e) && !Boolean.FALSE.equals(call(e, "canBuild"))) return;
        Object player = call(e, "getPlayer");
        Object block = call(e, "getBlockPlaced");
        if (block == null) block = call(e, "getBlock");
        // BlockMultiPlaceEvent (lit, porte…) : tous les blocs doivent être dans le bâtiment.
        Object states = call(e, "getReplacedBlockStates");
        if (states instanceof Iterable<?> it) {
            for (Object st : it) {
                Object b = call(st, "getBlock");
                if (b != null && !allowed(player, b)) return;
            }
        }
        if (!allowed(player, block)) return;
        setCancelled(e, false);
        invoke(e, "setBuild", boolean.class, true);
    }

    private static void onInteract(Object e) {
        String action = String.valueOf(call(e, "getAction"));
        boolean right = "RIGHT_CLICK_BLOCK".equals(action), left = "LEFT_CLICK_BLOCK".equals(action);
        if (!right && !left) return;
        boolean blocked = cancelled(e) || "DENY".equals(String.valueOf(call(e, "useItemInHand")))
                || "DENY".equals(String.valueOf(call(e, "useInteractedBlock")));
        if (!blocked) return;
        Object player = call(e, "getPlayer");
        Object clicked = call(e, "getClickedBlock");
        if (clicked == null) return;
        if (allowed(player, clicked)) {
            setCancelled(e, false);
            setResult(e, "setUseInteractedBlock", "DEFAULT");
            setResult(e, "setUseItemInHand", "DEFAULT");
            return;
        }
        if (right && Boolean.TRUE.equals(call(e, "hasItem"))) {
            Object face = call(e, "getBlockFace");
            Object next = face == null ? null : invoke(clicked, "getRelative", face.getClass(), face);
            if (next != null && allowed(player, next)) {
                // Clic sur un mur hors zone pour poser à l'intérieur : on n'ouvre pas le bloc cliqué, on utilise l'objet.
                setCancelled(e, false);
                setResult(e, "setUseInteractedBlock", "DENY");
                setResult(e, "setUseItemInHand", "ALLOW");
            }
        }
    }

    private static void onBucket(Object e) {
        if (!cancelled(e)) return;
        Object clicked = call(e, "getBlockClicked");
        Object face = call(e, "getBlockFace");
        Object target = clicked == null || face == null ? clicked : invoke(clicked, "getRelative", face.getClass(), face);
        if (target != null && allowed(call(e, "getPlayer"), target)) setCancelled(e, false);
    }

    // ---------------------------------------------------------------- outils

    private static boolean allowed(Object bukkitPlayer, Object block) {
        if (bukkitPlayer == null || block == null) return false;
        Object handle = call(bukkitPlayer, "getHandle");
        if (!(handle instanceof ServerPlayer sp)) return false;
        Object x = call(block, "getX"), y = call(block, "getY"), z = call(block, "getZ");
        if (!(x instanceof Integer bx) || !(y instanceof Integer by) || !(z instanceof Integer bz)) return false;
        return Access.canBuild(sp, bx, by, bz);
    }

    private static boolean cancelled(Object e) { return Boolean.TRUE.equals(call(e, "isCancelled")); }

    private static void setCancelled(Object e, boolean v) { invoke(e, "setCancelled", boolean.class, v); }

    private static void setResult(Object e, String setter, String value) {
        try {
            for (Method m : e.getClass().getMethods()) {
                if (m.getName().equals(setter) && m.getParameterCount() == 1 && m.getParameterTypes()[0].isEnum()) {
                    m.invoke(e, enumValue(m.getParameterTypes()[0], value));
                    return;
                }
            }
        } catch (Throwable ignored) { }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object enumValue(Class<?> type, String name) { return Enum.valueOf((Class) type, name); }

    private static Object call(Object o, String method) {
        if (o == null) return null;
        try { return o.getClass().getMethod(method).invoke(o); } catch (Throwable t) { return null; }
    }

    private static Object invoke(Object o, String method, Class<?> argType, Object arg) {
        if (o == null) return null;
        try {
            for (Method m : o.getClass().getMethods()) {
                if (m.getName().equals(method) && m.getParameterCount() == 1 && m.getParameterTypes()[0].isAssignableFrom(argType))
                    return m.invoke(o, arg);
            }
        } catch (Throwable ignored) { }
        return null;
    }

    private static Object pickPlugin(Object pm) {
        Object wg = invoke(pm, "getPlugin", String.class, "WorldGuard");
        if (wg != null && Boolean.TRUE.equals(call(wg, "isEnabled"))) return wg;
        Object arr = call(pm, "getPlugins");
        if (arr instanceof Object[] plugins) for (Object p : plugins) if (Boolean.TRUE.equals(call(p, "isEnabled"))) return p;
        return null;
    }

    private static ClassLoader findBukkitLoader() {
        ClassLoader[] candidates = {BukkitBridge.class.getClassLoader(), Thread.currentThread().getContextClassLoader(),
                MinecraftServer.class.getClassLoader(), ClassLoader.getSystemClassLoader()};
        for (ClassLoader cl : candidates) {
            if (cl == null) continue;
            try { Class.forName("org.bukkit.Bukkit", false, cl); return cl; } catch (Throwable ignored) { }
        }
        return null;
    }

    private static Object objectMethods(Object proxy, Method m, Object[] args) {
        return switch (m.getName()) {
            case "equals" -> proxy == args[0];
            case "hashCode" -> System.identityHashCode(proxy);
            case "toString" -> "CitizenPatronListener";
            default -> null;
        };
    }

    private BukkitBridge() { }
}

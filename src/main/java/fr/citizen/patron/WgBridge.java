package fr.citizen.patron;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;

import java.util.Set;
import java.util.function.Consumer;

/**
 * Port NeoForge de WorldGuard (de.kuro.worldguard) : il publie « ProtectionDecisionEvent » AVANT d'appliquer sa décision,
 * et ses écouteurs annulent l'action si la décision finale est « refusé ». On s'y accroche (par réflexion, le mod est
 * optionnel) en dernier et on passe la décision à « autorisé » quand le joueur est patron/gérant et que le bloc est dans son bâtiment.
 */
final class WgBridge {
    private static final String EVENT = "de.kuro.worldguard.api.ProtectionDecisionEvent";
    private static final Set<String> BLOCK_ACTIONS = Set.of("BREAK", "PLACE", "USE", "INVENTORY", "ITEM_ON_BLOCK",
            "BUCKET_FILL", "BUCKET_EMPTY", "BONE_MEAL");
    private static volatile String status = "pas encore initialisé";
    private static volatile boolean registered;
    private static volatile long overrides;

    static String status() { return status + (overrides > 0 ? " · " + overrides + " refus levé(s) depuis le démarrage" : ""); }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static void tryRegister() {
        if (registered) return;
        Class<?> ev = find();
        if (ev == null) {
            status = "ProtectionDecisionEvent introuvable (port WorldGuard absent ou version trop ancienne)";
            CitizenPatron.LOGGER.info("Citizen Patron : {}", status);
            return;
        }
        try {
            Consumer handler = (Consumer<Object>) WgBridge::onDecision;
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, true, (Class) ev, handler);
            registered = true;
            status = "accroché à ProtectionDecisionEvent du port WorldGuard";
            CitizenPatron.LOGGER.info("Citizen Patron : {}", status);
        } catch (Throwable t) {
            status = "ERREUR d'accrochage à ProtectionDecisionEvent : " + t;
            CitizenPatron.LOGGER.error("Citizen Patron : impossible de s'accrocher au port WorldGuard", t);
        }
    }

    private static Class<?> find() {
        ClassLoader[] loaders = {WgBridge.class.getClassLoader(), Thread.currentThread().getContextClassLoader(), ClassLoader.getSystemClassLoader()};
        for (ClassLoader cl : loaders) {
            if (cl == null) continue;
            try { return Class.forName(EVENT, false, cl); } catch (Throwable ignored) { }
        }
        return null;
    }

    private static void onDecision(Object e) {
        try {
            if (Boolean.TRUE.equals(call(e, "isAllowed"))) return;
            String action = String.valueOf(call(e, "getAction"));
            if (!BLOCK_ACTIONS.contains(action)) return;
            if (!(call(e, "getActor") instanceof ServerPlayer sp) || !(call(e, "getPos") instanceof BlockPos pos)) return;
            boolean use = action.equals("USE") || action.equals("INVENTORY") || action.equals("ITEM_ON_BLOCK");
            boolean free = use && call(e, "getLevel") instanceof net.minecraft.world.level.Level lv && Access.freeUse(lv, pos);
            if (!free && !Access.canBuild(sp, pos.getX(), pos.getY(), pos.getZ())) return;
            e.getClass().getMethod("setAllowed", boolean.class).invoke(e, true);
            overrides++;
        } catch (Throwable t) {
            CitizenPatron.LOGGER.warn("Citizen Patron : erreur sur ProtectionDecisionEvent", t);
        }
    }

    private static Object call(Object o, String m) throws Exception { return o.getClass().getMethod(m).invoke(o); }

    private WgBridge() { }
}

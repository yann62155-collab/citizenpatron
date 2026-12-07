package fr.citizen.patron;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Côté NeoForge : ces gestionnaires passent EN DERNIER (priorité LOWEST) et reçoivent aussi les actions déjà
 * annulées par une protection (WorldGuard via un serveur hybride, claims, autre mod…). Si le joueur est
 * patron/gérant du bâtiment et que le bloc est dedans, l'annulation est levée. Rien d'autre n'est touché.
 */
@EventBusSubscriber(modid = CitizenPatron.MODID)
public final class NeoEvents {

    @SubscribeEvent
    public static void onServerStarting(ServerStartingEvent e) {
        ZoneStore.load(e.getServer());
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent e) {
        BukkitBridge.tryRegister();
        WgBridge.tryRegister();
    }

    @SubscribeEvent
    public static void onCommands(RegisterCommandsEvent e) {
        PatronCommands.register(e.getDispatcher());
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent e) {
        Economy.refresh(e.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        Economy.forget(e.getEntity().getUUID());
        ZoneDisplay.stop(e.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post e) {
        ZoneDisplay.tick(e.getServer());
    }

    // ---- Casser ----
    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onBreak(BlockEvent.BreakEvent e) {
        if (!e.isCanceled() || e.getLevel().isClientSide()) return;
        if (e.getPlayer() instanceof ServerPlayer sp && can(sp, e.getPos())) e.setCanceled(false);
    }

    // ---- Poser (un ou plusieurs blocs : lit, porte…) ----
    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onPlace(BlockEvent.EntityPlaceEvent e) {
        if (!e.isCanceled() || e.getLevel().isClientSide()) return;
        if (!(e.getEntity() instanceof ServerPlayer sp)) return;
        if (e instanceof BlockEvent.EntityMultiPlaceEvent multi) {
            for (BlockSnapshot s : multi.getReplacedBlockSnapshots()) if (!can(sp, s.getPos())) return;
        } else if (!can(sp, e.getPos())) return;
        e.setCanceled(false);
    }

    // ---- Clic droit : utiliser un bloc / poser contre un bloc ----
    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onRightClick(PlayerInteractEvent.RightClickBlock e) {
        if (e.getLevel().isClientSide() || !(e.getEntity() instanceof ServerPlayer sp)) return;
        boolean blocked = e.isCanceled() || e.getUseBlock() == TriState.FALSE || e.getUseItem() == TriState.FALSE;
        if (!blocked) return;
        BlockPos pos = e.getPos();
        if (Access.freeUse(e.getLevel(), pos)) {
            e.setCanceled(false);
            e.setUseBlock(TriState.DEFAULT);
            e.setUseItem(TriState.DEFAULT);
        } else if (can(sp, pos)) {
            e.setCanceled(false);
            e.setUseBlock(TriState.DEFAULT);
            e.setUseItem(TriState.DEFAULT);
        } else if (e.getFace() != null && !sp.getItemInHand(e.getHand()).isEmpty() && can(sp, pos.relative(e.getFace()))) {
            // Clic sur un mur (hors zone) pour poser un bloc à l'intérieur : on autorise l'objet, pas le bloc cliqué.
            e.setCanceled(false);
            e.setUseBlock(TriState.FALSE);
            e.setUseItem(TriState.TRUE);
        }
    }

    // ---- Clic gauche : commencer à casser ----
    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onLeftClick(PlayerInteractEvent.LeftClickBlock e) {
        if (e.getLevel().isClientSide() || !(e.getEntity() instanceof ServerPlayer sp)) return;
        if (!e.isCanceled() && e.getUseBlock() != TriState.FALSE && e.getUseItem() != TriState.FALSE) return;
        if (can(sp, e.getPos())) {
            e.setCanceled(false);
            e.setUseBlock(TriState.DEFAULT);
            e.setUseItem(TriState.DEFAULT);
        }
    }

    private static boolean can(ServerPlayer sp, BlockPos pos) {
        return Access.canBuild(sp, pos.getX(), pos.getY(), pos.getZ());
    }

    private NeoEvents() { }
}

package fr.citizen.patron;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * /patron            → (tout le monde) tes bâtiments, et si tu es dedans
 * /patron voir       → contour de tes bâtiments proches
 * Admin (OP niveau 2) :
 * Sélection : WorldEdit (//wand, //pos1, //pos2, //expand…) ou /patron pos1|pos2 (coin visé ou sous tes pieds)
 * /patron creer &lt;nom&gt; &lt;entreprise&gt;   (matricule E-0003 ou nom exact)
 * /patron redefinir &lt;nom&gt;  /patron supprimer &lt;nom&gt;  /patron liste  /patron info
 * /patron employes &lt;nom&gt; &lt;true|false&gt;  /patron recharger
 */
public final class PatronCommands {
    private record Selection(String dim, BlockPos a, BlockPos b) { }

    private static final Map<UUID, Selection> SELECTIONS = new ConcurrentHashMap<>();

    private static final SuggestionProvider<CommandSourceStack> ZONES = (ctx, b) ->
            SharedSuggestionProvider.suggest(ZoneStore.all().stream().map(z -> z.name), b);

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("patron")
                .executes(PatronCommands::mine)
                .then(Commands.literal("voir").executes(PatronCommands::see))
                .then(Commands.literal("test").executes(PatronCommands::test))
                .then(Commands.literal("pos1").requires(PatronCommands::admin).executes(c -> pos(c, true)))
                .then(Commands.literal("pos2").requires(PatronCommands::admin).executes(c -> pos(c, false)))
                .then(Commands.literal("creer").requires(PatronCommands::admin)
                        .then(Commands.argument("nom", StringArgumentType.word())
                                .then(Commands.argument("entreprise", StringArgumentType.greedyString()).executes(PatronCommands::create))))
                .then(Commands.literal("redefinir").requires(PatronCommands::admin)
                        .then(Commands.argument("nom", StringArgumentType.word()).suggests(ZONES).executes(PatronCommands::redefine)))
                .then(Commands.literal("supprimer").requires(PatronCommands::admin)
                        .then(Commands.argument("nom", StringArgumentType.word()).suggests(ZONES).executes(PatronCommands::delete)))
                .then(Commands.literal("employes").requires(PatronCommands::admin)
                        .then(Commands.argument("nom", StringArgumentType.word()).suggests(ZONES)
                                .then(Commands.argument("autoriser", BoolArgumentType.bool()).executes(PatronCommands::employees))))
                .then(Commands.literal("liste").requires(PatronCommands::admin).executes(PatronCommands::list))
                .then(Commands.literal("info").requires(PatronCommands::admin).executes(PatronCommands::info))
                .then(Commands.literal("recharger").requires(PatronCommands::admin).executes(PatronCommands::reload)));
    }

    private static boolean admin(CommandSourceStack s) { return s.hasPermission(2); }

    // ------------------------------------------------------------------ joueurs

    private static int mine(CommandContext<CommandSourceStack> c) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        Economy.forget(p.getUUID());
        List<Zone> mine = new ArrayList<>();
        for (Zone z : ZoneStore.all()) if (Access.allowed(p, z)) mine.add(z);
        send(c, title("Mes bâtiments"));
        if (mine.isEmpty()) {
            send(c, txt("Tu ne peux aménager aucun bâtiment. Il faut être patron ou gérant d'une entreprise active, "
                    + "et qu'un admin ait délimité son bâtiment.", ChatFormatting.GRAY));
            return 0;
        }
        String dim = p.level().dimension().location().toString();
        BlockPos at = p.blockPosition();
        for (Zone z : mine) {
            boolean inside = z.contains(dim, at.getX(), at.getY(), at.getZ());
            send(c, txt("• ", ChatFormatting.GOLD).append(txt(z.companyName + " (" + z.company + ")", ChatFormatting.YELLOW))
                    .append(txt(" — " + z.boxText(), ChatFormatting.GRAY))
                    .append(inside ? txt("  ✔ tu es dedans", ChatFormatting.GREEN) : txt("", ChatFormatting.RESET)));
        }
        send(c, txt("Dans ces bâtiments tu peux poser, casser et utiliser les blocs. ", ChatFormatting.GRAY)
                .append(button("[voir le contour]", "/patron voir", "Affiche le contour pendant 15 secondes")));
        return mine.size();
    }

    /** Diagnostic : pourquoi le joueur peut (ou non) aménager à l'endroit où il se trouve. */
    private static int test(CommandContext<CommandSourceStack> c) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        Economy.forget(p.getUUID());
        String dim = p.level().dimension().location().toString();
        BlockPos at = p.blockPosition();
        send(c, title("Diagnostic Citizen Patron"));
        send(c, txt("Citizen Economy lisible : " + (Economy.available() ? "oui" : "NON (le rôle sera toujours 0)"), Economy.available() ? ChatFormatting.GREEN : ChatFormatting.RED));
        send(c, txt("Port WorldGuard NeoForge : " + WgBridge.status(), ChatFormatting.GRAY));
        send(c, txt("WorldGuard / Bukkit : " + BukkitBridge.status(), ChatFormatting.GRAY));
        send(c, txt("Bâtiments enregistrés : " + ZoneStore.all().size() + " · dimension : " + dim + " · position : " + at.getX() + " " + at.getY() + " " + at.getZ(), ChatFormatting.GRAY));
        List<Zone> here = ZoneStore.at(dim, at.getX(), at.getY(), at.getZ());
        if (here.isEmpty()) {
            send(c, txt("Tu n'es dans AUCUN bâtiment à cet endroit (vérifie avec /patron voir ; les bâtiments d'autres dimensions ne comptent pas).", ChatFormatting.RED));
            return 0;
        }
        for (Zone z : here) {
            int role = Economy.roleIn(p.getUUID(), z.company);
            String r = role == Economy.OWNER ? "patron" : role == Economy.MANAGER ? "gérant" : role == Economy.EMPLOYEE ? "employé" : "AUCUN rôle (entreprise inactive, ou matricule différent)";
            send(c, txt("• " + z.name + " → " + z.companyName + " (" + z.company + ") : ton rôle = " + r
                    + " · employés autorisés = " + z.employees + " → " + (Access.allowed(p, z) ? "AUTORISÉ" : "refusé"),
                    Access.allowed(p, z) ? ChatFormatting.GREEN : ChatFormatting.RED));
        }
        return here.size();
    }

    private static int see(CommandContext<CommandSourceStack> c) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        boolean isAdmin = admin(c.getSource());
        String dim = p.level().dimension().location().toString();
        List<ZoneDisplay.Box> boxes = new ArrayList<>();
        for (Zone z : ZoneStore.all()) {
            if (!z.dimension.equals(dim) || z.distanceSqTo(p.getX(), p.getY(), p.getZ()) > 128 * 128) continue;
            if (isAdmin || Access.allowed(p, z)) boxes.add(ZoneDisplay.of(z));
        }
        if (isAdmin) {
            Selection s = peekSelection(p);
            if (s != null && s.dim().equals(dim)) boxes.add(selectionBox(s));
        }
        if (boxes.isEmpty()) {
            c.getSource().sendFailure(Component.literal("Aucun bâtiment à toi à moins de 128 blocs."));
            return 0;
        }
        ZoneDisplay.show(p, boxes);
        send(c, txt("Contour affiché pendant 15 secondes (doré = bâtiment" + (isAdmin ? ", rouge = ta sélection" : "") + ").", ChatFormatting.GOLD));
        return boxes.size();
    }

    // ------------------------------------------------------------------ admin

    private static int pos(CommandContext<CommandSourceStack> c, boolean first) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        HitResult hit = p.pick(6.0, 1.0f, false);
        BlockPos pos = hit instanceof BlockHitResult bh && hit.getType() == HitResult.Type.BLOCK ? bh.getBlockPos() : p.blockPosition();
        String dim = p.level().dimension().location().toString();
        Selection old = SELECTIONS.get(p.getUUID());
        if (old != null && !old.dim().equals(dim)) old = null;
        Selection s = first ? new Selection(dim, pos, old == null ? null : old.b()) : new Selection(dim, old == null ? null : old.a(), pos);
        SELECTIONS.put(p.getUUID(), s);
        send(c, txt("Coin " + (first ? "1" : "2") + " : " + pos.getX() + ", " + pos.getY() + ", " + pos.getZ(), ChatFormatting.GOLD));
        if (s.a() != null && s.b() != null) {
            Zone tmp = new Zone("tmp", dim, s.a(), s.b(), "", "");
            send(c, txt("Sélection : " + tmp.boxText() + " — " + tmp.volume() + " blocs. ", ChatFormatting.GRAY)
                    .append(button("[créer le bâtiment]", "/patron creer ", "Tape le nom puis le matricule de l'entreprise", true)));
            ZoneDisplay.show(p, List.of(selectionBox(s)));
        } else {
            send(c, txt("Sélectionne maintenant l'autre coin avec /patron " + (first ? "pos2" : "pos1") + ".", ChatFormatting.GRAY));
        }
        return 1;
    }

    private static int create(CommandContext<CommandSourceStack> c) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        String name = StringArgumentType.getString(c, "nom");
        String query = StringArgumentType.getString(c, "entreprise");
        Selection s = selection(c, p);
        if (s == null) return 0;
        if (!ZoneStore.validName(name)) {
            c.getSource().sendFailure(Component.literal("Nom invalide : lettres, chiffres, - et _ seulement (32 max)."));
            return 0;
        }
        if (ZoneStore.byName(name) != null) {
            c.getSource().sendFailure(Component.literal("Un bâtiment s'appelle déjà « " + name + " »."));
            return 0;
        }
        withCompany(c, query, co -> {
            Zone z = new Zone(name, s.dim(), s.a(), s.b(), co.matricule(), co.name());
            ZoneStore.add(z);
            SELECTIONS.remove(p.getUUID());
            Economy.clearAll();
            send(c, txt("✔ Bâtiment « " + name + " » créé pour ", ChatFormatting.GREEN)
                    .append(txt(co.name() + " (" + co.matricule() + ")", ChatFormatting.YELLOW))
                    .append(txt(" : " + z.boxText() + ", " + z.volume() + " blocs.", ChatFormatting.GREEN)));
            send(c, txt("Le patron et le gérant peuvent maintenant y poser, casser et utiliser les blocs, même avec WorldGuard.", ChatFormatting.GRAY));
            ZoneDisplay.show(p, List.of(ZoneDisplay.of(z)));
        });
        return 1;
    }

    private static int redefine(CommandContext<CommandSourceStack> c) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        Zone z = zone(c);
        if (z == null) return 0;
        Selection s = selection(c, p);
        if (s == null) return 0;
        z.dimension = s.dim();
        z.setBox(s.a(), s.b());
        ZoneStore.save();
        SELECTIONS.remove(p.getUUID());
        send(c, txt("✔ « " + z.name + " » redéfini : " + z.boxText() + ".", ChatFormatting.GREEN));
        ZoneDisplay.show(p, List.of(ZoneDisplay.of(z)));
        return 1;
    }

    private static int delete(CommandContext<CommandSourceStack> c) {
        String name = StringArgumentType.getString(c, "nom");
        if (!ZoneStore.remove(name)) {
            c.getSource().sendFailure(Component.literal("Aucun bâtiment nommé « " + name + " »."));
            return 0;
        }
        send(c, txt("✔ Bâtiment « " + name + " » supprimé.", ChatFormatting.GREEN));
        return 1;
    }

    private static int employees(CommandContext<CommandSourceStack> c) {
        Zone z = zone(c);
        if (z == null) return 0;
        z.employees = BoolArgumentType.getBool(c, "autoriser");
        ZoneStore.save();
        send(c, txt("✔ « " + z.name + " » : " + (z.employees ? "les employés peuvent aussi aménager." : "seuls le patron et le gérant peuvent aménager."),
                ChatFormatting.GREEN));
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> c) {
        List<Zone> all = ZoneStore.all();
        send(c, title("Bâtiments d'entreprise — " + all.size()));
        if (all.isEmpty()) send(c, txt("Aucun. Sélectionne l'intérieur avec WorldEdit (ou /patron pos1 et pos2), puis /patron creer <nom> <entreprise>.", ChatFormatting.GRAY));
        for (Zone z : all) send(c, line(z));
        return all.size();
    }

    private static int info(CommandContext<CommandSourceStack> c) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        BlockPos at = p.blockPosition();
        List<Zone> here = ZoneStore.at(p.level().dimension().location().toString(), at.getX(), at.getY(), at.getZ());
        if (here.isEmpty()) { send(c, txt("Tu n'es dans aucun bâtiment d'entreprise.", ChatFormatting.GRAY)); return 0; }
        for (Zone z : here) send(c, line(z));
        return here.size();
    }

    private static int reload(CommandContext<CommandSourceStack> c) {
        ZoneStore.load(c.getSource().getServer());
        Economy.clearAll();
        send(c, txt("✔ Bâtiments rechargés (" + ZoneStore.all().size() + "), rôles des entreprises relus.", ChatFormatting.GREEN));
        return 1;
    }

    // ------------------------------------------------------------------ outils

    /**
     * Sélection à utiliser : /patron pos1 + pos2 si elle est en cours, sinon celle de WorldEdit (//wand, //pos1, //pos2…).
     * La sélection /patron est effacée après chaque création, pour que WorldEdit reprenne la main.
     * Prévient l'admin de la source utilisée. null (avec message d'erreur) si aucune sélection.
     */
    private static Selection selection(CommandContext<CommandSourceStack> c, ServerPlayer p) {
        String dim = p.level().dimension().location().toString();
        Selection own = SELECTIONS.get(p.getUUID());
        if (own != null && own.a() != null && own.b() != null && own.dim().equals(dim)) return own;
        WorldEditBridge.Selection we = WorldEditBridge.selectionOf(p);
        if (we != null) {
            send(c, txt("Sélection WorldEdit utilisée.", ChatFormatting.GRAY));
            if (we.notCuboid())
                send(c, txt("⚠ Ta sélection WorldEdit n'est pas un cube : le bâtiment prend le pavé qui l'englobe.", ChatFormatting.YELLOW));
            return new Selection(dim, we.min(), we.max());
        }
        c.getSource().sendFailure(Component.literal(WorldEditBridge.present()
                ? "Sélectionne d'abord l'intérieur du bâtiment avec WorldEdit (//wand, ou //pos1 et //pos2), ou avec /patron pos1 et /patron pos2."
                : "Sélectionne d'abord les deux coins de l'intérieur avec /patron pos1 et /patron pos2."));
        return null;
    }

    /** Même chose sans message (pour l'affichage du contour). */
    private static Selection peekSelection(ServerPlayer p) {
        Selection s = SELECTIONS.get(p.getUUID());
        if (s != null && s.a() != null && s.b() != null) return s;
        WorldEditBridge.Selection we = WorldEditBridge.selectionOf(p);
        return we == null ? null : new Selection(p.level().dimension().location().toString(), we.min(), we.max());
    }

    private static void withCompany(CommandContext<CommandSourceStack> c, String query, java.util.function.Consumer<Economy.Company> then) {
        MinecraftServer server = c.getSource().getServer();
        if (!Economy.available()) {
            c.getSource().sendFailure(Component.literal("Citizen Economy n'est pas chargé : impossible de lier le bâtiment à une entreprise."));
            return;
        }
        Economy.allCompanies().whenComplete((list, err) -> server.execute(() -> {
            if (err != null || list == null) {
                c.getSource().sendFailure(Component.literal("Impossible de lire les entreprises" + (err == null ? "." : " : " + err.getMessage())));
                return;
            }
            Economy.Company co = Economy.find(list, query);
            if (co == null) {
                c.getSource().sendFailure(Component.literal("Entreprise « " + query + " » introuvable. Donne son matricule (ex. E-0003) ou son nom exact."));
                return;
            }
            if (!"ACTIVE".equals(co.status()))
                send(c, txt("⚠ Cette entreprise n'est pas active (" + co.status() + ") : personne ne pourra aménager tant qu'elle ne l'est pas.",
                        ChatFormatting.YELLOW));
            then.accept(co);
        }));
    }

    private static Zone zone(CommandContext<CommandSourceStack> c) {
        String name = StringArgumentType.getString(c, "nom");
        Zone z = ZoneStore.byName(name);
        if (z == null) c.getSource().sendFailure(Component.literal("Aucun bâtiment nommé « " + name + " »."));
        return z;
    }

    private static ZoneDisplay.Box selectionBox(Selection s) {
        Zone t = new Zone("tmp", s.dim(), s.a(), s.b(), "", "");
        return new ZoneDisplay.Box(t.minX, t.minY, t.minZ, t.maxX, t.maxY, t.maxZ, true);
    }

    private static MutableComponent line(Zone z) {
        return txt("• " + z.name, ChatFormatting.GOLD)
                .append(txt(" → " + z.companyName + " (" + z.company + ")", ChatFormatting.YELLOW))
                .append(txt(" " + z.dimension.replace("minecraft:", "") + " " + z.boxText() + (z.employees ? " · employés autorisés" : ""), ChatFormatting.GRAY))
                .append(txt(" ", ChatFormatting.RESET))
                .append(button("[tp]", "/tp @s " + (z.minX + z.maxX) / 2 + " " + z.minY + " " + (z.minZ + z.maxZ) / 2, "Se téléporter au bâtiment"))
                .append(txt(" ", ChatFormatting.RESET))
                .append(button("[supprimer]", "/patron supprimer " + z.name, "Supprimer ce bâtiment", true));
    }

    private static MutableComponent title(String s) { return Component.literal("✦ " + s + " ✦").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD); }
    private static MutableComponent txt(String s, ChatFormatting f) { return Component.literal(s).withStyle(f); }
    private static MutableComponent button(String label, String cmd, String hover) { return button(label, cmd, hover, false); }
    private static MutableComponent button(String label, String cmd, String hover, boolean suggest) {
        return Component.literal(label).withStyle(st -> st.withColor(ChatFormatting.AQUA)
                .withClickEvent(new ClickEvent(suggest ? ClickEvent.Action.SUGGEST_COMMAND : ClickEvent.Action.RUN_COMMAND, cmd))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(hover))));
    }
    private static void send(CommandContext<CommandSourceStack> c, Component m) { c.getSource().sendSuccess(() -> m, false); }

    private PatronCommands() { }
}

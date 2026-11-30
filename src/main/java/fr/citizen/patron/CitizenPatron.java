package fr.citizen.patron;

import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;

/**
 * Citizen Patron : le patron et le gérant d'une entreprise Citizen Economy peuvent aménager
 * l'intérieur de leur bâtiment (zone définie par un admin), même dans une région WorldGuard.
 * Mod serveur : rien à installer chez les joueurs.
 */
@Mod(CitizenPatron.MODID)
public final class CitizenPatron {
    public static final String MODID = "citizenpatron";
    public static final Logger LOGGER = LogUtils.getLogger();

    public CitizenPatron(IEventBus modBus) {
        LOGGER.info("Citizen Patron chargé");
    }
}

# Citizen Patron (citizenpatron)

Le **patron** et le **gérant** d'une entreprise Citizen Economy peuvent aménager l'intérieur de leur bâtiment
(poser, casser, utiliser les blocs, seaux), **même dans une région WorldGuard**. Uniquement à l'intérieur de la
zone tracée par un admin ; partout ailleurs WorldGuard protège normalement.

- Minecraft 1.21.1 · NeoForge 21.1.215 · Java 21
- **Mod serveur uniquement** : rien à installer chez les joueurs (marche aussi pour les joueurs console).
- Lit les entreprises dans Citizen Economy (patron = `owner`, gérant = `manager`, entreprise **ACTIVE**).

## Commandes

Joueurs :
- `/patron` : tes bâtiments, et si tu es dedans
- `/patron voir` : contour doré de tes bâtiments pendant 15 s
- `/patron test` : diagnostic (Economy lisible ? WorldGuard accroché ? ton rôle dans le bâtiment où tu es)

Admins (OP niveau 2) :
- Sélection de l'intérieur : **WorldEdit** (`//wand`, `//pos1`, `//pos2`, `//expand`…, plugin Bukkit ou mod NeoForge,
  FastAsyncWorldEdit aussi), ou `/patron pos1` et `/patron pos2` (bloc visé, sinon sous tes pieds).
  Si tu utilises `/patron pos1/pos2`, cette sélection passe avant celle de WorldEdit jusqu'à la création.
- `/patron creer <nom> <entreprise>` : entreprise = matricule (`E-0003`) ou nom exact
- `/patron redefinir <nom>` : nouvelle zone à partir de la sélection (WorldEdit ou /patron)
- `/patron employes <nom> true|false` : autoriser aussi les simples employés
- `/patron liste`, `/patron info`, `/patron supprimer <nom>`, `/patron recharger`

Sélectionne **l'intérieur** (sol, murs intérieurs, plafond) pour que le gérant ne puisse pas casser la façade.

Les zones sont enregistrées dans `world/citizenpatron/zones.json`.

## Comment il passe au-dessus de WorldGuard

0. **Port NeoForge de WorldGuard (de.kuro.worldguard)** : accroché à `ProtectionDecisionEvent` (API publique du port) ; le refus est levé avant que WorldGuard annule l'action.
1. **Serveur hybride (plugins Bukkit)** : écouteurs Bukkit en priorité `HIGHEST` (après WorldGuard) sur
   `BlockPlaceEvent`, `BlockBreakEvent`, `PlayerInteractEvent`, `PlayerBucketEmpty/FillEvent`. Si le bloc est dans
   le bâtiment du joueur, l'annulation de WorldGuard est levée.
2. **NeoForge** : mêmes contrôles sur `BlockEvent.BreakEvent`, `EntityPlaceEvent`, `RightClickBlock`,
   `LeftClickBlock` en priorité `LOWEST` avec `receiveCanceled = true`.

WorldGuard peut encore afficher son message « Hey! Sorry… » : l'action passe quand même.

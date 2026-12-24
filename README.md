# Hue Musique

Appli Android qui fait danser les ampoules **Philips Hue** au rythme de la musique.

## Principe
- Le téléphone **écoute la musique avec son micro** (Spotify, radio, télé, enceinte… peu importe la source).
- Une **FFT** découpe le son en basses / médiums / aigus ; un **battement** est détecté quand les basses dépassent nettement leur moyenne de la dernière seconde.
- Les couleurs sont envoyées au **pont Hue** sur le Wi-Fi (API v1, ~10 ordres par seconde maximum, sinon le pont sature).

## Nouveautés v3.16.1 — correction du plantage au lancement
- Les variables de la TV étaient déclarées après le bloc `init` de `Model.kt`, qui s'en servait déjà. Elles sont maintenant avant.
- **Test de démarrage** (`LaunchTest.kt`) : le robot ouvre l'appli dans un Android simulé ; si elle plante, rien n'est publié.

## Nouveautés v3.16.0 — l'Ambilight de la TV danse avec les ampoules
- **Réglages → TV Philips (Ambilight)** : association par code (TV allumée, une seule fois), interrupteur « La TV danse aussi », bouton « Tester », « Oublier cette TV ».
- **Fonctionne écran éteint (TV en veille)** : l'appli n'envoie jamais d'ordre d'allumage. En veille, une seule couleur pour tout le tour (`FOLLOW_COLOR` / `MANUAL_HUE`, ~3 par seconde), car les couleurs directes (`ambilight/cached`) y laissent les LED noires. TV allumée : une couleur par côté, ~5 par seconde.
- `PhilipsTv.kt` = l'API locale de la TV (https, port 1926) ; `TvLight.kt` = le fil qui recopie les couleurs du moteur ; `ScreenTv.kt` = la fenêtre d'association.
- À l'arrêt, le réglage d'Ambilight habituel est remis. Limite : une TV en veille profonde ne répond plus au réseau (l'allumer puis l'éteindre).
- Dialogue testé contre une fausse TV ; reste à valider sur la vraie 55OLED910.

## Nouveautés v3.15.2 — publication
- Le robot envoie chaque version en **test interne**, puis la **promeut vers le test fermé** (`.github/scripts/promouvoir_test_ferme.py`, étape « Copier la version vers le test fermé »). Les deux pistes ont donc toujours la même version. L'étape ne bloque pas la publication si Google la refuse.
- Aucun changement dans l'appli. Avant cette version, le test fermé était resté à la 3.7.0 (dernier envoi direct).

## Nouveautés v3.15.1
- Écran Matériel : toucher une ampoule (tableau « Comparer » ou fiches) la fait « respirer » une fois pour la repérer dans la pièce (`Model.identify`, commande Hue `"alert": "select"`, retour automatique à l'état d'avant). Sans effet pendant que les lampes dansent en mode fluide (le flux garde la main).

## Nouveautés v3.15.0 — comparatif du matériel
- **Séparateurs par pièce** dans le tableau « Comparer » (nom de la pièce, nombre d'ampoules, filet), dans l'ordre de l'onglet Maison ; le tri s'applique à l'intérieur de chaque pièce.
- **Note de performance sur 10** par ampoule (`DeviceInfo.score` dans `ScreenDevices.kt`) : couleurs 2 (1,5 hors gamme C), blancs réglables 1, effets 1, dégradé 1, compatible fluide 2, lumens jusqu'à 3 (plein à 1 600 lm). Colonne « Note », tri par défaut, meilleures notes en couleur chaude.
- **Classement des modèles** (`ModelRanking`) au-dessus du tableau : ampoules identiques regroupées, modèles rangés du plus au moins performant, étiquette « Le plus performant », points forts en clair.
- La note est un indicateur maison tiré des déclarations du pont, pas une mesure.

## Nouveautés v3.14.1
- **Entrer dans l'onglet DJ ne change plus du tout la lumière** (retour du 5 déc. : léger changement en passant de Maison à DJ). Cause : en mode fluide, la séance « DJ seul » ouvrait le flux dès l'arrivée, et le flux prend la main sur les lampes avec des couleurs approchées. Désormais rien n'est lancé à l'arrivée : la séance démarre au premier geste (`DjKeys.wake` → `Model.launchDjOnly`), et la touche qui l'a réveillée produit bien son effet (`Dj.restamp`).
- Contrepartie : la toute première touche réagit avec un petit délai (le temps d'ouvrir le flux), les suivantes sont immédiates.

## Nouveautés v3.14.0 — fluide + lampes hors zone, comparatif du matériel
Retour du 5 déc. : en mode fluide, 2 lampes de la pièce ne réagissaient pas (elles ne sont pas dans la zone de divertissement).
- **Mode fluide « hybride »** (`ShowEngine.show2`) : en fluide, les autres lampes à intensité réglable des pièces de la zone sont pilotées en parallèle par un second `LightShow` en mode classique (même musique, mêmes touches, numérotées après celles de la zone pour le solo et les beats via `indexOffset`). Elles sont photographiées et remises en état à l'arrêt comme les autres.
- **Écran Matériel** (`ScreenDevices.kt`) : filtres (Couleur, Blanc seulement, Dans la zone fluide, Hors zone fluide, Avec effets, Mise à jour prête, Non joignables, Accessoires) et **tableau comparatif** « Comparer » (une ligne par ampoule, ✓/✕ par capacité, lumens, tri en touchant un titre de colonne, fiche dépliable sous la ligne).
- Fiches : nouvelle ligne « Dans une zone de divertissement » (nom de la zone, ou conseil de l'ajouter dans l'appli Philips Hue) ; « Mode fluide » renommé « Compatible mode fluide ».
- Non testé sur le pont : seulement compilé. À surveiller : les lampes hors zone restent en mode classique (moins réactives, une par une hors ordres de groupe).

## Nouveautés v3.13.0 — DJ sans lancer la musique
- **Séance « DJ seul »** : ouvrir l'onglet DJ suffit, plus besoin de lancer la musique. Le moteur démarre sans micro ni notification (`ShowEngine.start(djOnly = true)`, `Model.launchDjOnly`) ; un fil « dj-seul » le fait tourner à vide 40 fois par seconde.
- **La lumière ne bouge pas à l'entrée** : la « lumière de base » de chaque lampe est sa lumière d'origine (`ShowEngine.baseOf` → `LightShow.setIdleBase`), marquée comme déjà envoyée ; rien ne part vers le pont avant la première touche. Après un effet, la lampe revient à cette base.
- **Synchro musique** réglable dans l'onglet DJ (puce en haut à droite, touche ⌫) : oui = lance la musique-lumière, les touches s'ajoutent ; non = arrête la musique, **remet la lumière d'origine** et reprend en DJ seul.
- Quitter l'onglet DJ termine la séance DJ seul et remet la lumière d'origine (toujours, même si « Remettre comme avant à l'arrêt » est décoché) ; une musique en cours continue.
- Limites connues : la base est une approximation teinte/saturation des couleurs d'origine (légère dérive possible après un premier effet, corrigée à l'arrêt) ; en mode fluide le flux prend la main sur les lampes de la zone dès l'ouverture.
- Le mode « Sans la musique » de la 3.9 est remplacé par ce mécanisme.

## Nouveautés v3.12.0 — fin de l'« effet mémoire », tablette refondue
Retour du 5 déc. : les lampes réagissaient jusqu'à 4 s après l'appui (ordres rejoués en retard).
- **Cause** : en mode classique, trop d'ordres envoyés au pont (10 lampes/s + ordres de groupe pour le strobo). Le pont les met en file d'attente et les exécute en retard.
- **Correctifs mode classique** (`LightShow.sendLoop`) : 8 ordres/s, un ordre de groupe au plus toutes les 500 ms, pause automatique quand le pont met plus de 200 ms à répondre, strobo ramené à 1 flash/s. Le classique reste lent par nature.
- **Mode fluide automatique** (`Model.autoFluid`) : à la première lecture du pont, si une zone de divertissement existe et que rien n'est choisi, la plus grande est sélectionnée et le mode fluide activé (une seule fois par installation). Bandeau d'avertissement dans l'onglet DJ quand on est en classique.
- **Tablette refondue selon les gabarits Android** (`MainActivity.App`) :
  - ≥ 600 dp : rail de navigation à gauche (`Rail`) au lieu de la barre du bas
  - ≥ 840 dp : deux volets liste + détail (`TwoPane`) pour Maison (pièces | pièce ouverte) et Programmes (liste | éditeur) ; Musique en deux colonnes (scène + Lancer | réglages) ; DJ pad + clavier
  - téléphone : inchangé
- Non testé sur tablette ni sur le pont : seulement compilé. Ne pas faire danser deux appareils en même temps (téléphone + tablette, ou Hue Musique + Hue essai) : ils saturent le pont à eux deux.

## Nouveautés v3.11.0 — clavier à l'écran refait, lumière figée
- **Clavier dessiné refait** (`KeyboardPanel`, `MainBlock`, `NumBlock` dans `ScreenDj.kt`) : disposé comme le vrai clavier (bloc principal à gauche, pavé numérique à droite), sans titres de sections ; sur tablette il remplit toute la hauteur sans défilement, touches larges avec leur effet écrit dessous ; sur téléphone les deux blocs s'empilent et défilent.
- Tablette en paysage : pad 36 % / clavier 64 %, bouton « Clavier seul » pour donner tout l'écran au clavier.
- **Barre d'espace = figer la lumière** (`Dj.freeze`) : un appui fige les lampes dans leur état du moment, un autre relance ; les autres touches agissent par-dessus. Le strobo reste sur le 8 du pavé. Puce « Figer » dans l'onglet DJ.
- Retour utilisateur (photo tablette, 5 déc.) : l'ancienne vue clavier était une longue liste étirée, peu lisible.

## Nouveautés v3.10.0 — tablette
- **Orientation** : portrait verrouillé sur téléphone seulement (`MainActivity.onCreate`, petit côté < 600 dp) ; sur tablette l'appli tourne librement (verrou retiré du manifeste).
- **Largeur** : les écrans Musique, Maison, Programmes, pièce, réglages, matériel et accueil sont limités à 720 dp et centrés (`Centered` dans `MainActivity.kt`).
- **DJ en deux colonnes** dès 840 dp de large (tablette en paysage) : pad à gauche (`DjPad`), clavier dessiné jouable au doigt à droite (`KeyboardPanel`), visibles ensemble.
- Non testé sur tablette (Samsung SM-X510 de l'utilisateur) : seulement compilé.

## Nouveautés v3.9.0 — réactivité et synchronisation
Retour du 5 déc. : latence, Entrée pas simultanée, strobo lent, solo qui s'éteint lampe par lampe. Cause principale : en **mode classique**, le moteur envoyait une lampe à la fois (10 ordres/s), donc 8 lampes = presque 1 s pour toutes les changer.
- **Ordres de groupe en mode classique** : au lancement, l'appli crée/actualise un groupe technique du pont « Hue Musique danse » (`HueBridge.danceGroup`, type LightGroup, invisible dans l'appli Philips Hue). Quand toutes les lampes doivent faire la même chose en urgence (flash, noir, strobo, impact, flash de couleur), `LightShow.sendLoop` envoie UN ordre au groupe : toutes réagissent ensemble.
- **Vrai noir en classique** : les lampes sont éteintes (`on:false`) au lieu de rester à 1 % ; solo : tout le groupe s'éteint d'un coup puis la lampe jouée se rallume ; fin de noir : rallumage groupé.
- **Strobo** : 12,5 flashs/s en fluide (40/40 ms) ; ~3/s en classique mais synchronisé (ordres de groupe).
- **Touches de la vue Clavier jouables au doigt** (`DjKeys.touch`).
- **Beat** (rangée du bas W X C V B N , ; : !) : un coup sec sur UNE lampe, à 100 % absolu (ignore le réglage de luminosité maximum), retombée en 260 ms, relancé à chaque appui pour battre le rythme à la main (`Dj.beatAt`).
- **Mode « Sans la musique »** (puce dans l'onglet DJ et la vue Clavier, touche Retour arrière) : la musique est ignorée, veilleuse fixe à ~6 % dans les couleurs de la palette, seules les commandes DJ agissent (`Dj.manual`). Se coupe en quittant l'onglet DJ.
- À vérifier sur place : débit accepté par le pont pour les ordres de groupe (150 ms entre deux) ; la variante « Hue essai » a ses propres réglages, penser à y choisir la zone de divertissement pour le mode fluide.

## Nouveautés v3.8.0 — DJ au clavier, retours du premier essai (le clavier MX Keys S fonctionne)
- **Touches de couleur** : appui bref = flash franc de la couleur (180 ms, `Dj.hitHue/hitUntil`) ; touche tenue = les lampes prennent la teinte **en gardant le rythme** (`Dj.keyHue/keyHue2` n'imposent que la teinte, plus la luminosité).
- **Entrée = Impact** : toutes les lampes claquent ensemble (éclat blanc de 60 ms puis une couleur au hasard) et retombent en 0,5 s (`Dj.impactAt/impactHue`). Le tempo passe sur **Tab**.
- **Espace = Strobo** (en plus du 8 du pavé), et strobo plus puissant en mode fluide : 80 ms allumé / 80 ms éteint au lieu de 35 / 55 (le pont ne relaie que 25 ordres/s, les flashs trop courts se perdaient).
- **Solo** : la lampe jouée s'allume à fond.
- Rappel de la dernière touche plus gros sous le tempo ; vue Clavier mise à jour.

## Nouveautés v3.7.3
- **Vue « clavier »** dans l'onglet DJ (bouton « Clavier ») : le clavier dessiné à l'écran, chaque touche avec son effet ; une touche tapée s'allume et son effet s'affiche en clair (« NUMPAD 7 → Flash »). Indique aussi si Android voit un clavier relié, et lequel. Remplace l'ancienne boîte de dialogue (une boîte de dialogue est une autre fenêtre : elle captait les touches à la place du mode DJ).
- Rappel de la dernière touche sous l'en-tête de l'onglet DJ.
- Seuls les claviers complets sont écoutés (`InputDevice.KEYBOARD_TYPE_ALPHABETIC`), pas les boutons du téléphone.
- Retour utilisateur du 5 déc. : « le clavier ne fonctionne pas » en 3.7.2, cause non identifiée ; cette vue sert de diagnostic (clavier vu ou non, touches reçues ou non).

## Nouveautés v3.7.2 — variante « essai »
- **Hue essai** : la même appli sous un autre identifiant (`com.svaug.huemusique.essai`, type de build `essai` dans `app/build.gradle.kts`). Elle s'installe **à côté** de la version Google Play, depuis un fichier APK publié sur GitHub environ 4 minutes après chaque envoi sur `main`, sans attendre Google.
  - lien fixe : https://github.com/svaug12345/Hue_perso/releases/latest/download/HueMusique-essai.apk
  - réglages séparés : refaire l'association au pont une fois dans la variante
  - Réglages → « Chercher une mise à jour » : dans la variante, compare avec la dernière release GitHub et ouvre le téléchargement (`Updates.checkGithub`) ; dans la version normale, passe toujours par Google Play
- La version Google Play (piste Test interne) reste la version stable.

## Nouveautés v3.7.1
- Publication : le robot envoie désormais sur la piste **Test interne** de Google Play (pas de validation, disponible en général en quelques minutes) au lieu du test fermé. Pour pousser une version au test fermé : Play Console → Tests internes → « Promouvoir la release ». Réglable par la variable `PLAY_TRACK` du dépôt (`internal`, `alpha`, `production`).
- Aucun changement dans l'appli.

## Nouveautés v3.7.0
- **DJ au clavier d'ordinateur** (Bluetooth, ex. Logitech MX Keys S) : rien à régler, il suffit que le clavier soit appairé au téléphone et que l'onglet DJ soit ouvert. Bouton « Clavier » dans l'onglet DJ = aide-mémoire.
  - pavé numérique : 7 Flash · 8 Strobo · 9 Noir · 4 Vague · 5 Arc-en-ciel · 6 Éclairs · 1 Cœur · 2 Sirène · 0 Flash · Entrée = tempo · + / − = luminosité · point = tout relâcher
  - rangée A Z E R T Y U I O P : dix couleurs (deux touches = deux couleurs)
  - rangée Q S D F G H J K L M : **solo**, jouer les lampes une par une (`Dj.solo`, un bit par lampe)
  - chiffres 1 à 9 : ambiances fournies ; Espace = Flash ; ↑ ↓ luminosité ; ← → effet ; Échap = tout relâcher
  - touches reconnues par leur position (scan code), donc indépendantes d'AZERTY/QWERTY : `DjKeyboard.kt`, branché dans `MainActivity.dispatchKeyEvent`
- **Chercher une mise à jour** (Réglages → L'application) : interroge Google Play (bibliothèque `com.google.android.play:app-update`) et lance son écran d'installation ; ne marche que si l'appli vient de Google Play. `Updates.kt`.
- Non testé sur téléphone, clavier ni pont : seulement compilé. Points à vérifier : lettres AZERTY, nombre de touches simultanées, réponse de Google Play en test fermé.
- Pistes notées pour un contrôleur à pads sans fil (Bluetooth MIDI) : M-VAVE SMC-PAD, ou boîtier ESP32 + NeoTrellis ; pas codé.

## Nouveautés v3.6.0
- **Écran « Matériel »** (Réglages → Les lampes → Matériel) : une fiche par ampoule et par accessoire, à déplier au toucher
  - génération estimée d'après le numéro de modèle (ex. LCT001 = 1re génération, LCA… = génération Bluetooth) ou, à défaut, d'après la gamme de couleurs (A, B, C)
  - ce que l'appareil sait faire ou non (✓ / ✕) : variation, blanc chaud ↔ froid (plage en kelvins), couleurs, effets spéciaux, dégradé, mode fluide, danse ; pour un accessoire : boutons, molette, mouvement, luminosité, température, réglable dans l'appli
  - caractéristiques : modèle, fabricant, flux lumineux max, forme, certification, logiciel (point orangé si une mise à jour attend), pile, dernière utilisation
- Lecture seule : `HueBridge.devices()` (lampes, pièces, capteurs en API classique + effets/dégradé en v2), `ScreenDevices.kt`.
- Non testé sur téléphone ni sur le pont : seulement compilé.

## Nouveautés v3.5.0
- **Renommer une scène** : dans une pièce, « Organiser » puis toucher le nom (le nom change aussi dans l'appli Philips Hue)
- **DJ plus joueur** :
  - **deux doigts** sur le pad = deux couleurs en même temps (une lampe sur deux suit chaque doigt)
  - **huit touches** : Flash, Strobo, Noir, Vague + **Arc-en-ciel** (teintes qui tournent), **Éclairs** (noir avec éclairs blancs), **Cœur** (double pulsation rouge calée sur le tempo), **Sirène** (rouge/bleu)
  - réglage « Touches : restent enfoncées » (un toucher enfonce, un autre relâche)
  - **secouer le téléphone = flash** (accéléromètre, désactivable ; écouté seulement sur l'onglet DJ)
- **Lampes blanches dans la danse** : les lampes qui ne font que du blanc participent, très tamisées (≈ 30 % max), en respirant avec le volume, chacune à son rythme, avec un blanc qui glisse du neutre au chaud (`LightShow.whiteLamps`). Mode classique uniquement (une zone de divertissement ne contient que des lampes couleur).
- Non testé sur téléphone ni sur le pont : seulement compilé.

## Nouveautés v3.4.1
- **Animations qui bougent vraiment** : après avoir lancé l'animation sur le pont, l'appli **vérifie** que le pont anime les lampes (état `dynamics.status` de chaque lampe). Si ce n'est pas le cas, **le téléphone prend le relais** et envoie lui-même les couleurs en fondu continu — tant que l'appli reste ouverte ; la ligne « En cours » l'indique (« par le téléphone »). Un message dit lequel des deux anime
- **Vitesse des animations** : un curseur (comme la luminosité), appliqué en direct à l'animation en cours

## Nouveautés v3.4.0
- **Animations corrigées** : le pont refusait la scène d'animation (« Light action targets not matching lights in referenced group ») parce qu'elle ne visait que les lampes joignables. Elle vise maintenant **toutes** les lampes de la pièce, chacune ne recevant que ce qu'elle sait faire
- **Boutons des interrupteurs variateurs** (fiche d'un accessoire → « Régler les boutons ici ») : pièce commandée, bouton I (rallumer comme avant, lumière crème ou une scène), bouton O (éteindre ou une scène), boutons du milieu = luminosité
  - Des « règles » nommées `HM<capteur>:…` sont écrites dans le pont ; le réglage fait dans l'appli Philips Hue est **mis en pause, pas effacé**. Éteindre « Régler les boutons ici » retire les règles et le rétablit
  - Limite connue : un interrupteur réglé il y a longtemps par d'anciennes règles Philips pourrait répondre deux fois
- **Accessoires par pièce** : la fiche d'un accessoire permet de le ranger dans une pièce ; dans une pièce, « + Ajouter un interrupteur à cette pièce »
- **Organiser les scènes et les animations** (bouton « Organiser » dans une pièce) : changer l'ordre, supprimer. Supprimer une scène l'efface du pont (donc aussi de l'appli Philips Hue) ; les animations sont une liste propre à l'appli, avec « Rétablir les animations d'origine »
- Une animation inventée par l'IA devient une tuile, qu'on peut relancer, déplacer ou supprimer
- Lampe injoignable : simplement « Injoignable »

## Nouveautés v3.3.0
- **Scènes en tuiles** : chaque scène du pont est une tuile à ses couleurs (plus de simples textes). Interrupteur **Animées** : le pont fait varier lentement les couleurs de la scène entre les lampes
- **Animations** : des couleurs qui varient doucement dans une pièce (Noël, Feu, Coucher de soleil, Océan, Forêt…), trois vitesses, et **✨ Décrire** : l'IA invente les couleurs (« ambiance Noël », « aurore boréale »). C'est le **pont** qui exécute l'animation (une scène « Animation : … » par pièce y est enregistrée et réécrite à chaque fois) : elle continue téléphone éteint, et « Arrêter » la fige
- **Accessoires** (interrupteurs, détecteurs) : dans chaque pièce et en bas de la liste Maison — niveau de pile, dernier appui, modèle, renommage. Ce que fait chaque bouton se règle encore dans l'appli Philips Hue
- **Séparateurs entre les pièces** : en mode « Organiser », le trait à droite d'une pièce ajoute ou retire un séparateur au-dessus d'elle ; on peut lui donner un titre (« Étage »…)
- **Sélecteur de pièce** : pour ranger une lampe dans une autre pièce, et pour le « Où » d'un automatisme. Partout où l'on choisit une pièce (y compris « Qui danse ? »), l'ordre et les séparateurs sont ceux de la liste Maison
- « Tout en crème » est retiré ; « Tout éteindre » passe à droite du titre (visible seulement si quelque chose est allumé)

Technique : couleurs des scènes, animations et accessoires passent par l'API « v2 » du pont (lue sur un fil à part, au plus toutes les 30 s).

## Nouveautés v3.2.0 — l'onglet Maison refait
Inspiré des fonctions de l'appli Philips Hue (pas de son dessin : l'appli garde la charte SV).
- **Liste des pièces** : une ligne par pièce ; la carte d'une pièce allumée **prend la teinte de ses lampes**. Toucher une pièce l'ouvre en grand
- **Pièce en grand** : interrupteur et luminosité, raccourcis de teinte, **scènes du pont** (celles créées dans l'appli Philips Hue : Veilleuse, Concentration…), puis les lampes une par une
- **Roue des couleurs** (plein écran) : deux roues, Couleurs et Blancs. Chaque lampe est une pastille posée sur la roue ; on règle toute la pièce, ou seulement les lampes qu'on coche. La couleur ne rallume pas les lampes éteintes (sauf si tout est éteint)
- **Options d'une lampe** (« ⋮ ») : la **renommer**, la **changer de pièce**, lancer ses **effets spéciaux** (bougie, feu de cheminée, scintillement… seulement sur les lampes qui en ont)
- **Renommer une pièce** : toucher son nom
- **Ordre des pièces** : bouton « Organiser » dans la liste, flèches monter / descendre (l'ordre est retenu sur le téléphone)
- Les pastilles de couleur des lampes sont plus petites que les raccourcis de la pièce

Technique : la couleur de chaque lampe est lue sur le pont (teinte / saturation ou température de blanc) ; les effets passent par l'API « v2 » du pont, le reste par l'API « v1 ».

## Nouveautés v3.1.1
- **Maison plus compacte** : une pièce éteinte tient sur une ligne ; le curseur de luminosité n'apparaît que quand c'est allumé, et le pourcentage se lit sous le nom (« 70 % · 3 lampes sur 9 »). Lampes sur une ligne chacune, avec un interrupteur plus petit que celui de la pièce
- **Curseurs fins partout** (Maison, Musique, Réglages, Programmation) : un trait de 4 dp et une petite poignée ronde, à la place des grosses barres

## Nouveautés v3.1.0
- **Nouvel onglet Programmation** : des automatismes à heure fixe — **réveil en douceur** (la lumière monte pendant 10, 20 ou 30 min et elle est complète à l'heure choisie), **allumer**, **éteindre** (d'un coup ou en baissant). Jours au choix, pièce au choix, teinte et luminosité. Bouton **Essayer** : joue l'automatisme en 8 secondes
  - Les automatismes sont enregistrés **dans le pont Hue** (ses « schedules ») : c'est lui qui les déclenche, même téléphone éteint. Rien n'est stocké sur le téléphone : on les retrouve après réinstallation et sur le téléphone des autres. Ils n'apparaissent pas dans l'appli Philips Hue
  - Le pont doit connaître son fuseau horaire (c'est le cas dès qu'il a été installé avec l'appli Philips Hue)
- **Maison repensée** : une pièce = une carte (pastille dorée et liseré quand elle est allumée, nom, interrupteur, variateur) ; ses lampes sont dans un encart sombre à l'intérieur, qu'on déplie en touchant la pièce. Nouveau variateur (barre qui se remplit, pourcentage à droite), teintes sans défilement, lampes injoignables sans commandes inutiles, l'interrupteur de la pièce suit ses lampes
- **Musique sans défilement de côté** : ambiances, effets et couleurs en grilles sur une page qui défile de haut en bas ; la **luminosité** revient sur cette page ; Lancer / Crème restent fixes en bas
- DJ : pastilles et effets sans défilement de côté
- **Crème** et l'aperçu des couleurs fonctionnent aussi avec une zone du mode fluide
- Tempo tapé : faire défiler la page en partant de la scène ne compte plus comme une tape
- Réglages : les puces non choisies sont de nouveau visibles sur les cartes

## Nouveautés v3.0.0 — l'appli repensée
Même moteur (écoute, effets, mode fluide, arrière-plan), interface entièrement refaite :
- **Onglets** : **Musique** (la soirée), **DJ** (jouer de la lumière au doigt), **Maison** (les lumières à la main, pièce par pièce)
- **La scène** : un halo par lampe, aux couleurs que les lampes affichent vraiment. À l'arrêt, elle montre les couleurs choisies. Pendant le spectacle, **on tape dessus en rythme** pour caler le tempo (−1 / +1 / retour à l'auto)
- **Ambiances** : une carte = un effet + des couleurs + une luminosité, en un geste (Fête, Club, Disco, Néon, Tropical, Dîner, Détente, Coin du feu, Noël). « Garder celle-ci » enregistre les réglages du moment comme une ambiance à soi (appui long pour la supprimer)
- **Effet** et **Couleurs** en rangées à faire défiler ; « Enchaîner » fait tourner les effets tout seul
- **Lancer / Arrêter** et **Crème** toujours sous le pouce
- **Qui danse ?** : le bandeau sous le titre ouvre le choix des pièces et des lampes (pris en compte tout de suite), avec le mode fluide en bas
- **Réglages** (roue) : luminosité, sensibilité, vitesse ½ / ×2, source du son, retard, pont, clé IA — tout ce qu'on règle une fois
- **Accueil** pas à pas pour connecter le pont, avec compte à rebours
- **✨ Décrire** (IA, discrète) : une phrase au clavier ou à la voix, avec des idées à toucher
- Retirés : l'aperçu texte long de chaque effet, les cases à cocher éparpillées, les fenêtres de dialogue en cascade

Technique : l'interface est écrite en **Jetpack Compose** (plus de fichiers XML de mise en page).

## Nouveautés v2.3.2
- Préparation Google Play : fichier .aab, envoi automatique (secret PLAY_SERVICE_ACCOUNT_JSON), fiche et visuels dans `play-store/`

## Nouveautés v2.3.1
- Retrait de l'option « couleurs selon le morceau » : elle demandait l'accès aux notifications,
  ce qui fait bloquer l'installation hors Play Store par Google Play Protect

## Nouveautés v2.3.0
- **✨ IA (discrète)**, avec ta clé API Claude (appui long sur ✨ pour la changer) :
  - ambiance à la demande, au clavier ou **à la voix** (« soirée tropicale », « plus calme », « strobo ! ») → palette inventée, effet, luminosité, sensibilité, tempo
  - option **couleurs adaptées à chaque morceau** (Deezer, Spotify…) : nécessite « Accès aux notifications »
- Page **💡 Pièces** : chaque pièce avec interrupteur, luminosité, pastilles crème / blanc / froid / couleurs, et le détail lampe par lampe ; « Tout éteindre » et « Tout en crème »

## Nouveautés v2.2.0
- Bouton **Stop · lumière crème tamisée** (aussi dans la notification) : arrête et passe en blanc chaud doux
- Tempo tapé : bouton **✕ Annuler** plus clair, ou appui long sur le gros bouton

## Nouveautés v2.1.0
- Plus rien de caché sous la barre d'état ni sous les boutons de navigation (Android 15/16)
- Tempo : **½ / Normal / ×2** (double tempo = un battement de plus au milieu de chaque temps)
- Barre de luminosité min/max dessinée comme les autres barres

## Nouveautés v2.0.0
- **Tempo affiché** (BPM détecté automatiquement, ou tapé) sur le visuel
- **Mode fluide** : API Entertainment de Hue (DTLS, 50 images/s) via une zone de divertissement — vrai stroboscope, fondus parfaits ; retour automatique au mode classique en cas de souci
- **Stroboscope** beaucoup plus violent : flashs blancs plein pot calés sur le tempo (4 par temps en mode fluide)
- **Mode DJ** : pad de couleurs au doigt, pastilles pour verrouiller une couleur, boutons à maintenir Flash / Strobo / Noir / Vague, changement d'effet en un geste
- **Enchaînement auto** des effets (32 temps chacun, 8 pour le strobo)
- Notification : bouton **Effet suivant**

## Nouveautés v1.3.0
- **Son du téléphone** : l'appli peut écouter directement ce que joue le téléphone (Deezer, Spotify…), sans micro (Android 10+, autorisation « Commencer » à chaque lancement)
- **Retard des lumières** réglable (utile quand le son sort sur une enceinte Bluetooth)
- Luminosité **min et max sur une seule barre** à deux poignées
- Choisir une palette l'applique **tout de suite** (pendant le spectacle) ou en **aperçu 3 s** sur les lampes (hors spectacle)
- Arc-en-ciel : défile maintenant dans les couleurs de la palette choisie

## Nouveautés v1.2.0
- Effet **Stroboscope** : flash plein pot sur chaque battement, noir entre deux
- Effet **Explosion** : calme et tamisé, puis tout part d'un coup au « drop » de la musique
- Option **Demi-tempo** : un battement sur deux
- Palettes **d'une seule couleur** : Rouge, Orange, Or, Vert, Turquoise, Bleu, Violet, Rose, Blanc

## Nouveautés v1.1.0
- Réglage du pont caché une fois connecté (⚙ en haut à droite pour le retrouver)
- Lampes rangées par **pièce** (celles de l'appli Philips Hue) : cocher une ou plusieurs pièces entières, ou des lampes au choix
- Chaque lampe cochée **s'allume brièvement** pour la repérer
- **Luminosité minimale** réglable (en plus de la maximale)
- Le spectacle **continue en arrière-plan** (écran éteint, autre appli) : notification avec bouton « Arrêter »

## Utilisation
1. **Connecter le pont** : l'appli le cherche toute seule, puis on appuie sur le bouton rond du pont.
2. **Qui danse ?** : cocher une pièce ou des lampes.
3. Toucher une **ambiance** (ou choisir un effet et des couleurs), puis **Lancer**.
4. Si les flashs ne tombent pas pile : **taper la scène en rythme** (3 tapes au moins). −1 / +1 pour ajuster, « Retour à l'auto » pour revenir à la détection.
5. **Crème** : arrête et passe en lumière chaude tamisée. « Arrêter » remet les lampes comme avant (réglable).

## Effets
- **Pulsation** : changement de couleur + flash à chaque battement, la luminosité suit le volume.
- **Arc-en-ciel** : toutes les couleurs défilent, plus vite quand c'est fort.
- **Ambiance douce** : transitions lentes, la couleur dépend des basses / aigus.
- **Stroboscope** : flash sur chaque battement, noir entre deux (attention aux personnes sensibles).
- **Explosion** : lumière tamisée, puis explosion de couleurs quand la musique « part ».

## Assortiments de couleurs
Multicolores : Fête, Noël, Feu, Coucher de soleil, Océan, Forêt, Néon, Disco, Bonbon, Tropical, Club (rouge et bleu), SV (teal).

Une seule couleur (nuances vives et pastel) : Rouge, Orange, Or, Vert, Turquoise, Bleu, Violet, Rose, Blanc.

## Fichiers
| Fichier | Rôle |
|---|---|
| `MainActivity.kt` | l'ossature (onglets) et les autorisations Android |
| `Model.kt` | l'état de l'appli : réglages, ambiances, pont, lampes — le lien entre les écrans et le moteur |
| `Theme.kt` | la charte SV (couleurs, textes, formes) et les icônes |
| `Sliders.kt` | les curseurs fins de l'appli (une ou deux poignées) |
| `ScreenMusic.kt` | onglet Musique : scène, ambiances, effet, couleurs, Lancer / Crème |
| `ScreenDevices.kt` | écran « Matériel » : fiches techniques des ampoules et accessoires |
| `DjKeyboard.kt` | DJ au clavier d'ordinateur : quelle touche fait quoi |
| `Updates.kt` | recherche de mise à jour via Google Play |
| `ScreenDj.kt` | onglet DJ : pad de couleurs (deux doigts), huit touches d'effets, secousse = flash |
| `ScreenHome.kt` | onglet Maison : la liste des pièces, leur ordre |
| `ScreenRoom.kt` | une pièce en grand : scènes, animations, lampes, options d'une lampe, roue des couleurs |
| `RoomParts.kt` | briques partagées : tuile colorée, sélecteur de pièce, accessoires |
| `ScreenAuto.kt` | onglet Programmation : liste et éditeur des automatismes |
| `Automations.kt` | traduction d'un automatisme en programmes horaires du pont |
| `ScreenSettings.kt` | les réglages |
| `Sheets.kt` | les feuilles « Qui danse ? » et « ✨ Décrire » |
| `Onboarding.kt` | l'accueil : connexion du pont |
| `ShowEngine.kt` | le moteur du spectacle, indépendant de l'écran |
| `ShowService.kt` | service au premier plan (micro en arrière-plan, notification) |
| `HueBridge.kt` | dialogue avec le pont Hue (découverte, association, lampes) |
| `AudioAnalyzer.kt` | micro + FFT + détection des battements |
| `TempoClock.kt` | tempo tapé à la main |
| `LightShow.kt` | effets, palettes, envoi des couleurs au pont |
| `PhilipsTv.kt` | dialogue avec la TV Philips (association, Ambilight) |
| `TvLight.kt` | l'Ambilight suit les couleurs du spectacle |
| `ScreenTv.kt` | connexion de la TV |
| `HueStream.kt` | mode fluide : flux DTLS vers le pont (API Entertainment) |
| `Ai.kt` | fonctions IA (API Claude) |

## Publication Google Play
- Appli « Hue Musique » (com.svaug.huemusique) en test fermé (piste alpha), testeurs : liste « Nanon, Seb, juju, Cathy »
- Secret GitHub `PLAY_SERVICE_ACCOUNT_JSON` en place : chaque push (avec versionCode augmenté) envoie l'AAB sur Google Play
- Fiche, visuels et règles de confidentialité dans `play-store/`

## Compilation
GitHub Actions compile l'APK à chaque push → onglet **Releases** du dépôt.
⚠️ Augmenter `versionCode` et `versionName` dans `app/build.gradle.kts` à chaque mise à jour.

## Idées pour la suite
- Palettes personnalisées (choisir ses propres couleurs)
- Minuterie d'arrêt (crème au bout de 30 min)

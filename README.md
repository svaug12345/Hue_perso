# Hue Musique

Appli Android qui fait danser les ampoules **Philips Hue** au rythme de la musique.

## Principe
- Le téléphone **écoute la musique avec son micro** (Spotify, radio, télé, enceinte… peu importe la source).
- Une **FFT** découpe le son en basses / médiums / aigus ; un **battement** est détecté quand les basses dépassent nettement leur moyenne de la dernière seconde.
- Les couleurs sont envoyées au **pont Hue** sur le Wi-Fi (API v1, ~10 ordres par seconde maximum, sinon le pont sature).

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
1. **Connecter le pont** : l'appli le trouve toute seule, puis on appuie sur le bouton rond du pont.
2. **Choisir les lampes** qui dansent.
3. Choisir un **effet** et un **assortiment de couleurs**, puis **Lancer**.
4. Si les flashs ne tombent pas pile : **taper 4 fois en rythme** sur le gros bouton Tempo. Ajuster avec −1 / +1 BPM, « Micro » pour revenir à la détection automatique.
5. À l'arrêt, les lampes reprennent leur état d'avant (option).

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
| `MainActivity.kt` | l'écran et les réglages |
| `ShowEngine.kt` | le moteur du spectacle, indépendant de l'écran |
| `ShowService.kt` | service au premier plan (micro en arrière-plan, notification) |
| `HueBridge.kt` | dialogue avec le pont Hue (découverte, association, lampes) |
| `AudioAnalyzer.kt` | micro + FFT + détection des battements |
| `TempoClock.kt` | tempo tapé à la main |
| `LightShow.kt` | effets, palettes, envoi des couleurs au pont |
| `VisuView.kt` | le visuel à l'écran (avec le BPM) |
| `HueStream.kt` | mode fluide : flux DTLS vers le pont (API Entertainment) |
| `DjActivity.kt`, `DjPadView.kt` | écran DJ |
| `RoomsActivity.kt` | page Pièces (lumières à la main) |
| `Ai.kt` | fonctions IA (API Claude) et suivi du morceau en cours |

## Publication Google Play
- Appli « Hue Musique » (com.svaug.huemusique) en test fermé (piste alpha), testeurs : liste « Nanon, Seb, juju, Cathy »
- Secret GitHub `PLAY_SERVICE_ACCOUNT_JSON` en place : chaque push (avec versionCode augmenté) envoie l'AAB sur Google Play
- Fiche, visuels et règles de confidentialité dans `play-store/`

## Compilation
GitHub Actions compile l'APK à chaque push → onglet **Releases** du dépôt.
⚠️ Augmenter `versionCode` et `versionName` dans `app/build.gradle.kts` à chaque mise à jour.

## Idées pour la suite
- Palettes personnalisées

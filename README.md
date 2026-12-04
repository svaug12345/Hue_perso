# Hue Musique

Appli Android qui fait danser les ampoules **Philips Hue** au rythme de la musique.

## Principe
- Le téléphone **écoute la musique avec son micro** (Spotify, radio, télé, enceinte… peu importe la source).
- Une **FFT** découpe le son en basses / médiums / aigus ; un **battement** est détecté quand les basses dépassent nettement leur moyenne de la dernière seconde.
- Les couleurs sont envoyées au **pont Hue** sur le Wi-Fi (API v1, ~10 ordres par seconde maximum, sinon le pont sature).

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

## Assortiments de couleurs
Fête, Noël, Feu, Coucher de soleil, Océan, Forêt, Néon, Disco, Bonbon, Tropical, Club (rouge et bleu), SV (teal).

## Fichiers
| Fichier | Rôle |
|---|---|
| `MainActivity.kt` | l'écran et les réglages |
| `HueBridge.kt` | dialogue avec le pont Hue (découverte, association, lampes) |
| `AudioAnalyzer.kt` | micro + FFT + détection des battements |
| `TempoClock.kt` | tempo tapé à la main |
| `LightShow.kt` | effets, palettes, envoi des couleurs au pont |
| `VisuView.kt` | le visuel à l'écran |

## Compilation
GitHub Actions compile l'APK à chaque push → onglet **Releases** du dépôt.
⚠️ Augmenter `versionCode` et `versionName` dans `app/build.gradle.kts` à chaque mise à jour.

## Idées pour la suite
- API **Entertainment** de Hue (flux en continu, 25 images/s, beaucoup plus fluide)
- Continuer à tourner écran éteint (service au premier plan)
- Palettes personnalisées

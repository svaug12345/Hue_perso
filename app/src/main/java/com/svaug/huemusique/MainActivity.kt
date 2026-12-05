package com.svaug.huemusique

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

/**
 * L'unique écran Android de l'appli. Il ne contient presque rien :
 *  - les demandes d'autorisation à Android (micro, notification, son du téléphone, dictée)
 *  - l'ossature : accueil si pas de pont, sinon les quatre onglets Musique / DJ / Maison / Programmation
 * Les écrans eux-mêmes sont dans Screen*.kt, l'état dans Model.kt, le spectacle dans ShowEngine.kt.
 */
class MainActivity : ComponentActivity() {

    lateinit var model: Model
        private set

    /** Permission micro, puis permission notification (Android 13+), puis lancement. */
    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) askNotifThenStart() else model.say("Sans le micro, l'appli ne peut pas entendre la musique.")
    }
    private val askNotif = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        // Même refusée, le spectacle marche : la notification est juste invisible
        startShow()
    }
    /** Fenêtre Android « Commencer l'enregistrement ? » pour écouter le son du téléphone. */
    private val askCapture = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val data = r.data
        if (r.resultCode == RESULT_OK && data != null) {
            ShowEngine.captureCode = r.resultCode
            ShowEngine.captureData = data
            model.launchEngine(this, withPhoneSound = true)
        } else {
            model.say("Sans cette autorisation, l'appli ne peut pas écouter le son du téléphone.")
        }
    }
    /** Dictée vocale Android (aucune permission : c'est Google qui écoute, puis renvoie le texte). */
    private val askVoice = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val text = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (r.resultCode == RESULT_OK && !text.isNullOrBlank()) model.runAi(text)
    }

    /**
     * Toutes les touches d'un clavier passent par ici avant d'atteindre l'écran.
     * Quand l'onglet DJ est affiché, on les confie à DjKeys ; s'il ne reconnaît pas la touche, Android la traite comme d'habitude.
     */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (::model.isInitialized && model.djVisible && DjKeys.handle(model, event)) return true
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // L'appli dessine jusque sous l'heure et sous les boutons ◀ ● ■ (obligatoire depuis Android 15) ;
        // chaque écran se décale lui-même pour que rien d'important ne soit caché.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        // Sur un téléphone, l'appli reste en portrait. Sur une tablette (petit côté ≥ 600 dp), elle suit la tablette :
        // portrait ou paysage, et l'onglet DJ profite de la largeur (pad et clavier côte à côte).
        if (resources.configuration.smallestScreenWidthDp < 600) {
            requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        model = Model.get(this)
        setContent { HueTheme { App(model, this) } }
    }

    override fun onStart() {
        super.onStart()
        model.attach()
    }

    override fun onStop() {
        // On n'arrête PAS le spectacle : il continue en arrière-plan (ShowService)
        model.detach()
        super.onStop()
    }

    // ---------------------------------------------------------------- lancer / arrêter

    /** Le gros bouton : lance le spectacle, ou l'arrête s'il tourne. */
    fun toggle() {
        if (model.playing) model.stop(this) else tryStart()
    }

    fun tryStart() {
        if (model.bridge == null) return model.openPairing()
        if (model.lampIds.isEmpty() && !model.streamReady()) {
            model.say("Choisis d'abord les lampes qui dansent.")
            model.showLamps = true
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            askNotifThenStart()
        } else {
            askMic.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun askNotifThenStart() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !model.prefs.getBoolean("notifAsked", false)
        ) {
            model.prefs.edit().putBoolean("notifAsked", true).apply()   // on ne redemande pas à chaque fois
            askNotif.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            startShow()
        }
    }

    /** Dernière étape : autorisation de capture si on écoute le son du téléphone. */
    private fun startShow() {
        if (model.phoneSound && Build.VERSION.SDK_INT >= 29) {
            val mpm = getSystemService(MediaProjectionManager::class.java)
            askCapture.launch(mpm.createScreenCaptureIntent())
        } else {
            model.launchEngine(this, withPhoneSound = false)
        }
    }

    /** Ouvre la dictée vocale pour décrire une ambiance à l'IA. */
    fun dictate() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR")
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Quelle ambiance ?")
        try { askVoice.launch(i) } catch (e: Exception) { model.say("Dictée vocale indisponible sur ce téléphone.") }
    }
}

/** L'ossature de l'appli. */
@Composable
fun App(model: Model, act: MainActivity) {
    val snack = remember { SnackbarHostState() }
    val msg = model.message
    LaunchedEffect(msg) { if (msg != null) snack.showSnackbar(msg.text) }
    // Onglet affiché : 0 = Musique, 1 = DJ, 2 = Maison, 3 = Programmation (retenu si l'écran tourne ou si Android recrée l'appli)
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // Les trois gabarits recommandés pour Android : étroit (téléphone) = barre d'onglets en bas ;
    // moyen (≥ 600 dp, tablette en portrait) = rail de navigation à gauche ;
    // large (≥ 840 dp, tablette en paysage) = rail + deux volets (la liste à gauche, le détail à droite).
    val widthDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    val rail = widthDp >= 600
    val twoPane = widthDp >= 840

    Box(Modifier.fillMaxSize().background(SV.Bg)) {
        when {
            // Pas encore de pont (ou « Changer de pont ») : l'accueil prend tout l'écran
            model.bridge == null || model.pair.step != PairStep.IDLE -> {
                BackHandler(enabled = model.bridge != null) { model.closePairing() }
                Centered { Onboarding(model) }
            }
            // Une pièce ouverte en grand (onglet Maison) ; le retour d'Android revient à la liste
            model.openRoomId != null && !twoPane -> {
                BackHandler { model.openRoomId = null }
                Centered { RoomScreen(model) }
            }
            // L'éditeur d'automatisme prend tout l'écran ; le retour d'Android le referme sans enregistrer
            model.editingAuto != null && !twoPane -> {
                BackHandler { model.editingAuto = null }
                Centered { AutoEditor(model) }
            }
            // L'écran « Matériel » s'ouvre depuis les réglages : retour = revenir aux réglages
            model.showDevices -> {
                BackHandler { model.showDevices = false }
                Centered { DevicesScreen(model) }
            }
            model.showSettings -> {
                BackHandler { model.showSettings = false }
                Centered { SettingsScreen(model) }
            }
            else -> {
                // Le bouton retour d'Android ramène d'abord à l'onglet Musique
                BackHandler(enabled = tab != 0) { tab = 0 }
                // En deux volets, « retour » referme d'abord le détail ouvert à droite
                BackHandler(enabled = twoPane && tab == 2 && model.openRoomId != null) { model.openRoomId = null }
                BackHandler(enabled = twoPane && tab == 3 && model.editingAuto != null) { model.editingAuto = null }

                val content: @Composable () -> Unit = {
                    when (tab) {
                        0 -> MusicScreen(model, act)       // gère lui-même le grand écran (deux colonnes)
                        1 -> DjScreen(model, act)          // idem (pad + clavier)
                        2 -> if (twoPane) TwoPane(
                            list = { HomeScreen(model) },
                            detail = if (model.openRoomId != null) ({ RoomScreen(model) }) else null,
                            hint = "Choisis une pièce à gauche pour régler ses lampes, ses scènes et ses animations.",
                        ) else Centered { HomeScreen(model) }
                        else -> if (twoPane) TwoPane(
                            list = { AutoScreen(model) },
                            detail = if (model.editingAuto != null) ({ AutoEditor(model) }) else null,
                            hint = "Choisis un programme à gauche, ou crées-en un : il s'ouvrira ici.",
                        ) else Centered { AutoScreen(model) }
                    }
                }
                if (rail) {
                    // Tablette : la navigation passe à gauche, à portée du pouce, et libère toute la hauteur
                    androidx.compose.foundation.layout.Row(Modifier.fillMaxSize().safeDrawingPadding()) {
                        Rail(tab) { tab = it }
                        Box(Modifier.weight(1f).fillMaxHeight()) { content() }
                    }
                } else {
                    Scaffold(
                        containerColor = SV.Bg,
                        bottomBar = { Tabs(tab) { tab = it } },
                    ) { pad ->
                        Box(Modifier.fillMaxSize().padding(pad)) { content() }
                    }
                }
            }
        }
        // Les feuilles qui montent du bas
        if (model.showLamps) LampsSheet(model)
        if (model.showAi) AiSheet(model, act)

        SnackbarHost(
            snack,
            // En haut : un message ne doit jamais cacher le bouton Lancer / Arrêter
            Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 4.dp),
        ) { data ->
            Snackbar(data, containerColor = SV.Raised, contentColor = SV.Ink, shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
        }
    }
}

/**
 * Grands écrans (tablette) : un écran pensé pour un téléphone devient illisible s'il s'étire sur 30 cm de large.
 * On limite donc sa largeur à 720 dp et on le centre ; sur un téléphone, ça ne change rien.
 */
@Composable
private fun Centered(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = 720.dp).fillMaxHeight()) { content() }
    }
}

/**
 * Deux volets (tablette en paysage) : la liste reste visible à gauche, ce qu'on y choisit s'ouvre à droite.
 * C'est le gabarit « liste + détail » : on ne perd plus la liste de vue en ouvrant un élément.
 */
@Composable
private fun TwoPane(list: @Composable () -> Unit, detail: (@Composable () -> Unit)?, hint: String) {
    androidx.compose.foundation.layout.Row(Modifier.fillMaxSize()) {
        Box(Modifier.widthIn(max = 420.dp).fillMaxHeight()) { list() }
        androidx.compose.foundation.layout.Spacer(Modifier.fillMaxHeight().widthIn(min = 1.dp, max = 1.dp).background(SV.Line))
        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
            if (detail != null) detail()
            else Text(hint, style = androidx.compose.material3.MaterialTheme.typography.bodyLarge, color = SV.Muted,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(40.dp))
        }
    }
}

/** Le rail de navigation (tablette) : les mêmes quatre onglets, en colonne à gauche, centrés en hauteur. */
@Composable
private fun Rail(tab: Int, onTab: (Int) -> Unit) {
    val colors = androidx.compose.material3.NavigationRailItemDefaults.colors(
        selectedIconColor = SV.OnTeal, selectedTextColor = SV.Ink, indicatorColor = SV.Teal,
        unselectedIconColor = SV.Muted, unselectedTextColor = SV.Muted,
    )
    androidx.compose.material3.NavigationRail(containerColor = SV.Surface) {
        androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
        androidx.compose.material3.NavigationRailItem(tab == 0, { onTab(0) }, { Icon(Ic.Music, null) }, label = { Text("Musique") }, colors = colors)
        androidx.compose.material3.NavigationRailItem(tab == 1, { onTab(1) }, { Icon(Ic.Eq, null) }, label = { Text("DJ") }, colors = colors)
        androidx.compose.material3.NavigationRailItem(tab == 2, { onTab(2) }, { Icon(Ic.Bulb, null) }, label = { Text("Maison") }, colors = colors)
        androidx.compose.material3.NavigationRailItem(tab == 3, { onTab(3) }, { Icon(Ic.Clock, null) }, label = { Text("Programmes", maxLines = 1) }, colors = colors)
        androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
    }
}

/** La barre d'onglets du bas. */
@Composable
private fun Tabs(tab: Int, onTab: (Int) -> Unit) {
    val colors = NavigationBarItemDefaults.colors(
        selectedIconColor = SV.OnTeal, selectedTextColor = SV.Ink, indicatorColor = SV.Teal,
        unselectedIconColor = SV.Muted, unselectedTextColor = SV.Muted,
    )
    NavigationBar(containerColor = SV.Surface, tonalElevation = 0.dp) {
        NavigationBarItem(tab == 0, { onTab(0) }, { Icon(Ic.Music, null) }, label = { Text("Musique") }, colors = colors)
        NavigationBarItem(tab == 1, { onTab(1) }, { Icon(Ic.Eq, null) }, label = { Text("DJ") }, colors = colors)
        NavigationBarItem(tab == 2, { onTab(2) }, { Icon(Ic.Bulb, null) }, label = { Text("Maison") }, colors = colors)
        NavigationBarItem(tab == 3, { onTab(3) }, { Icon(Ic.Clock, null) }, label = { Text("Programmes", maxLines = 1) }, colors = colors)
    }
}

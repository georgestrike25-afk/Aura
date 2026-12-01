package app.aura.ui

import android.content.ActivityNotFoundException
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.aura.R
import app.aura.core.widget.WidgetType
import app.aura.core.signature.SignatureSection
import app.aura.signature.SignatureOpenAction
import app.aura.ui.screens.CustomizeRoute
import app.aura.ui.screens.ForecastScreen
import app.aura.ui.screens.LocationScreen
import app.aura.ui.screens.SettingsScreen
import app.aura.ui.screens.WidgetsScreen
import app.aura.studio.ui.MaskEditorScreen
import app.aura.studio.ui.StudioEditorScreen
import app.aura.studio.ui.StudioHomeScreen
import app.aura.studio.ui.StudioViewModel
import app.aura.studio.wallpaper.WallpaperApplier
import app.aura.ui.theme.Aura
import androidx.lifecycle.viewmodel.compose.viewModel

object Routes {
    const val FORECAST = "forecast"
    const val WIDGETS = "widgets"
    const val SETTINGS = "settings"
    const val LOCATION = "location"
    const val CUSTOMIZE = "customize/{type}?widgetId={widgetId}"
    const val STUDIO = "studio"
    const val SIGNATURE = "signature"
    const val STUDIO_EDITOR = "studio/editor/{id}?autoDesign={autoDesign}"
    const val STUDIO_MASK = "studio/mask/{id}"

    fun studioEditor(id: String, autoDesign: Boolean = false) = "studio/editor/$id?autoDesign=$autoDesign"
    fun studioMask(id: String) = "studio/mask/$id"

    fun customize(type: WidgetType, widgetId: Int? = null) =
        "customize/${type.name}" + (widgetId?.let { "?widgetId=$it" } ?: "")
}

private data class Tab(val route: String, val label: String, @DrawableRes val icon: Int)

private val tabs = listOf(
    Tab(Routes.FORECAST, "Clima", R.drawable.ic_ui_forecast),
    Tab(Routes.STUDIO, "Studio", R.drawable.ic_ui_studio),
    Tab(Routes.SIGNATURE, "Signature", R.drawable.ic_ui_signature),
    Tab(Routes.WIDGETS, "Widgets", R.drawable.ic_ui_widgets),
    Tab(Routes.SETTINGS, "Ajustes", R.drawable.ic_ui_settings),
)

@Composable
fun AuraNavHost(viewModel: AuraViewModel, destination: String?, onDestinationConsumed: () -> Unit) {
    val nav = rememberNavController()
    val context = LocalContext.current
    // Ámbito de la actividad: el editor, la máscara y la lista comparten el proyecto abierto.
    val studio: StudioViewModel = viewModel()
    val backStack by nav.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route

    LaunchedEffect(destination) {
        if (destination == Routes.FORECAST) nav.switchTab(Routes.FORECAST)
        if (destination == Routes.STUDIO) nav.switchTab(Routes.STUDIO)
        if (destination != null) onDestinationConsumed()
    }

    // Diseños compartidos que llegaron (enlace, mensaje, QR o archivo .aura): vista previa y «Abrir en Studio».
    app.aura.studio.ui.ShareInboxEffect(studio)
    app.aura.studio.ui.ReceivedDesignDialog(studio) { id -> nav.navigate(Routes.studioEditor(id)) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            if (tabs.any { it.route == currentRoute }) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.background, tonalElevation = 0.dp) {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = currentRoute == tab.route,
                            onClick = { nav.switchTab(tab.route) },
                            icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                            label = {
                                // Una sola línea aunque el teléfono tenga la letra grande (antes «Signatu/re»).
                                val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                                Text(tab.label, maxLines = 1,
                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = MaterialTheme.typography.labelMedium.fontSize / scale))
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.onSurface,
                                selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                indicatorColor = Aura.tokens.accent.copy(alpha = 0.22f),
                                unselectedIconColor = Aura.tokens.mutedText,
                                unselectedTextColor = Aura.tokens.mutedText,
                            ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            NavHost(nav, startDestination = Routes.FORECAST, modifier = Modifier.padding(padding).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
                composable(Routes.FORECAST) { ForecastScreen(viewModel, onOpenLocation = { nav.navigate(Routes.LOCATION) }) }
                composable(Routes.WIDGETS) {
                    WidgetsScreen(viewModel, onCustomize = { type, id -> nav.navigate(Routes.customize(type, id)) })
                }
                composable(Routes.SETTINGS) { SettingsScreen(viewModel, onOpenLocation = { nav.navigate(Routes.LOCATION) }) }
                composable(Routes.SIGNATURE) {
                    app.aura.signature.SignatureScreen(onUse = { uri, work, mask, base, section, action ->
                        val source = base.takeIf { it != app.aura.core.signature.Signature.LOCAL_BASE }?.let {
                            app.aura.core.studio.SignatureSource(it, work.id, work.title, work.image, work.thumb, work.mask)
                        }
                        val clockless = action == SignatureOpenAction.AMBIENT
                        val apply = action == SignatureOpenAction.APPLY
                        val preset = work.preset().takeIf { section == SignatureSection.CLOCK }
                        studio.createFromPhoto(uri, work.title, mask = mask, source = source, clockless = clockless,
                            signaturePreset = preset, autoApply = apply) { id ->
                            if (apply) {
                                try {
                                    context.startActivity(WallpaperApplier.liveWallpaperIntent(context))
                                } catch (_: ActivityNotFoundException) {
                                    nav.navigate(Routes.studioEditor(id))
                                }
                            } else {
                                nav.navigate(Routes.studioEditor(id, !clockless && preset == null))
                            }
                        }
                    })
                }
                composable(Routes.STUDIO) { StudioHomeScreen(studio, onOpen = { id -> nav.navigate(Routes.studioEditor(id)) }, onAutoDesign = { id -> nav.navigate(Routes.studioEditor(id, true)) }) }
                composable(Routes.STUDIO_EDITOR, arguments = listOf(navArgument("id") { type = NavType.StringType }, navArgument("autoDesign") { type = NavType.BoolType; defaultValue = false })) { entry ->
                    val id = entry.arguments?.getString("id").orEmpty()
                    StudioEditorScreen(
                        studio, id, autoDesign = entry.arguments?.getBoolean("autoDesign") == true,
                        onBack = { studio.close(); nav.popBackStack() },
                        onEditMask = { nav.navigate(Routes.studioMask(id)) },
                    )
                }
                composable(Routes.STUDIO_MASK, arguments = listOf(navArgument("id") { type = NavType.StringType })) {
                    MaskEditorScreen(studio, onDone = { nav.popBackStack() })
                }
                composable(Routes.LOCATION) { LocationScreen(viewModel, onBack = { nav.popBackStack() }) }
                composable(
                    Routes.CUSTOMIZE,
                    arguments = listOf(
                        navArgument("type") { type = NavType.StringType },
                        navArgument("widgetId") { type = NavType.IntType; defaultValue = -1 },
                    ),
                ) { entry ->
                    val type = runCatching { WidgetType.valueOf(entry.arguments?.getString("type").orEmpty()) }.getOrDefault(WidgetType.WEATHER)
                    val widgetId = entry.arguments?.getInt("widgetId")?.takeIf { it >= 0 }
                    CustomizeRoute(viewModel, type, widgetId, onDone = { nav.popBackStack() })
                }
            }
            // «Hay una versión nueva de Aura» (actualizador sin tienda), sobre la barra de pestañas.
            app.aura.update.UpdateBanner(Modifier.align(Alignment.BottomCenter).padding(padding))
        }
    }
}

private fun NavHostController.switchTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

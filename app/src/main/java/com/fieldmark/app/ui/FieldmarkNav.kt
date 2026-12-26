package com.fieldmark.app.ui

import android.net.Uri
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ListAlt
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.fieldmark.app.ui.checklist.AddBirdsScreen
import com.fieldmark.app.ui.checklist.ChecklistDetailScreen
import com.fieldmark.app.ui.checklist.ChecklistFormScreen
import com.fieldmark.app.ui.components.LocalPhotosOn
import com.fieldmark.app.ui.components.app
import com.fieldmark.app.ui.explore.ExploreScreen
import com.fieldmark.app.ui.lists.YourListsScreen
import com.fieldmark.app.ui.observation.ObservationEditorScreen
import com.fieldmark.app.ui.region.CountyDetailScreen
import com.fieldmark.app.ui.region.StateDetailScreen
import com.fieldmark.app.ui.settings.SettingsScreen
import com.fieldmark.app.ui.species.BirdIndexScreen
import com.fieldmark.app.ui.species.CustomTaxonScreen
import com.fieldmark.app.ui.species.SpeciesDetailScreen

object Routes {
    const val NEW = "new"
    const val LISTS = "lists"
    const val INDEX = "index"
    const val EXPLORE = "explore"
    const val SETTINGS = "settings"

    fun checklist(id: Long) = "checklist/$id"
    fun addBirds(id: Long) = "checklist/$id/add"
    fun editChecklist(id: Long) = "checklist/$id/edit"
    fun observation(checklistId: Long, taxonId: String) = "observation/$checklistId?taxon=${Uri.encode(taxonId)}"
    fun species(taxonId: String) = "species?id=${Uri.encode(taxonId)}"
    fun state(code: String) = "state/${Uri.encode(code)}"
    fun county(state: String, countyKey: String) = "state/${Uri.encode(state)}/county?key=${Uri.encode(countyKey)}"

    /** Create (no id) or edit a custom entry; when [checklistId] is set, it's added to that list next. */
    fun customTaxon(id: String? = null, name: String? = null, checklistId: Long? = null) = buildString {
        append("custom?")
        append("id=").append(Uri.encode(id ?: ""))
        append("&name=").append(Uri.encode(name ?: ""))
        append("&checklist=").append(checklistId ?: -1L)
    }
}

private data class TopLevel(val route: String, val label: String, val icon: ImageVector)

private val topLevels = listOf(
    TopLevel(Routes.NEW, "New List", Icons.Outlined.AddCircleOutline),
    TopLevel(Routes.LISTS, "Your Lists", Icons.AutoMirrored.Outlined.ListAlt),
    TopLevel(Routes.EXPLORE, "Explore", Icons.Outlined.Map),
    TopLevel(Routes.INDEX, "Bird Index", Icons.AutoMirrored.Outlined.MenuBook),
)

fun NavHostController.navigateTopLevel(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
fun FieldmarkNav() {
    val photosOn by app().online.enabled.collectAsState()
    CompositionLocalProvider(LocalPhotosOn provides photosOn) { NavContent() }
}

@Composable
private fun NavContent() {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val showBottomBar = topLevels.any { it.route == currentRoute }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    topLevels.forEach { item ->
                        NavigationBarItem(
                            selected = currentRoute == item.route,
                            onClick = { nav.navigateTopLevel(item.route) },
                            icon = { Icon(item.icon, contentDescription = null) },
                            label = { Text(item.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = Routes.LISTS,
            modifier = Modifier
                .padding(padding)
                .consumeWindowInsets(padding),
            // Navigation's default for the back gesture shrinks the page; fade like every other transition.
            predictivePopEnterTransition = { fadeIn(tween(700)) },
            predictivePopExitTransition = { fadeOut(tween(700)) },
        ) {
            composable(Routes.NEW) {
                ChecklistFormScreen(
                    checklistId = null,
                    onBack = null,
                    onStarted = { id ->
                        nav.navigate(Routes.checklist(id)) {
                            popUpTo(Routes.LISTS)
                        }
                        nav.navigate(Routes.addBirds(id))
                    },
                    onResume = { id -> nav.navigate(Routes.addBirds(id)) },
                )
            }
            composable(Routes.LISTS) {
                YourListsScreen(
                    onOpenChecklist = { nav.navigate(Routes.checklist(it)) },
                    onResumeChecklist = { nav.navigate(Routes.addBirds(it)) },
                    onNewList = { nav.navigateTopLevel(Routes.NEW) },
                    onOpenState = { nav.navigate(Routes.state(it)) },
                    onOpenSpecies = { nav.navigate(Routes.species(it)) },
                    onOpenSettings = { nav.navigate(Routes.SETTINGS) },
                )
            }
            composable(Routes.EXPLORE) {
                ExploreScreen(
                    onOpenSpecies = { nav.navigate(Routes.species(it)) },
                    onOpenSettings = { nav.navigate(Routes.SETTINGS) },
                )
            }
            composable(Routes.INDEX) {
                BirdIndexScreen(
                    onOpenSpecies = { nav.navigate(Routes.species(it)) },
                    onNewCustom = { name -> nav.navigate(Routes.customTaxon(name = name)) },
                )
            }
            composable(
                "checklist/{id}",
                arguments = listOf(navArgument("id") { type = NavType.LongType }),
            ) { entry ->
                val id = entry.arguments!!.getLong("id")
                ChecklistDetailScreen(
                    checklistId = id,
                    onBack = { nav.popBackStack() },
                    onAddBirds = { nav.navigate(Routes.addBirds(id)) },
                    onEdit = { nav.navigate(Routes.editChecklist(id)) },
                    onOpenObservation = { taxonId -> nav.navigate(Routes.observation(id, taxonId)) },
                )
            }
            composable(
                "checklist/{id}/add",
                arguments = listOf(navArgument("id") { type = NavType.LongType }),
            ) { entry ->
                val id = entry.arguments!!.getLong("id")
                AddBirdsScreen(
                    checklistId = id,
                    onBack = {
                        if (nav.previousBackStackEntry?.destination?.route == "checklist/{id}") nav.popBackStack()
                        else nav.navigate(Routes.checklist(id)) { popUpTo(Routes.LISTS) }
                    },
                    onPickTaxon = { taxonId -> nav.navigate(Routes.observation(id, taxonId)) },
                    onCreateCustom = { name -> nav.navigate(Routes.customTaxon(name = name, checklistId = id)) },
                )
            }
            composable(
                "checklist/{id}/edit",
                arguments = listOf(navArgument("id") { type = NavType.LongType }),
            ) { entry ->
                ChecklistFormScreen(
                    checklistId = entry.arguments!!.getLong("id"),
                    onBack = { nav.popBackStack() },
                    onStarted = { nav.popBackStack() },
                    onResume = {},
                )
            }
            composable(
                "observation/{checklistId}?taxon={taxon}",
                arguments = listOf(
                    navArgument("checklistId") { type = NavType.LongType },
                    navArgument("taxon") { type = NavType.StringType; defaultValue = "" },
                ),
            ) { entry ->
                val taxonId = entry.arguments!!.getString("taxon").orEmpty()
                ObservationEditorScreen(
                    checklistId = entry.arguments!!.getLong("checklistId"),
                    taxonId = taxonId,
                    onDone = { nav.popBackStack() },
                    onOpenSpecies = { nav.navigate(Routes.species(taxonId)) },
                )
            }
            composable(
                "species?id={id}",
                arguments = listOf(navArgument("id") { type = NavType.StringType; defaultValue = "" }),
            ) { entry ->
                SpeciesDetailScreen(
                    taxonId = entry.arguments!!.getString("id").orEmpty(),
                    onBack = { nav.popBackStack() },
                    onOpenChecklist = { nav.navigate(Routes.checklist(it)) },
                    onEditCustom = { nav.navigate(Routes.customTaxon(id = it)) },
                    onAddToList = { checklistId, taxonId -> nav.navigate(Routes.observation(checklistId, taxonId)) },
                )
            }
            composable(
                "custom?id={id}&name={name}&checklist={checklist}",
                arguments = listOf(
                    navArgument("id") { type = NavType.StringType; defaultValue = "" },
                    navArgument("name") { type = NavType.StringType; defaultValue = "" },
                    navArgument("checklist") { type = NavType.LongType; defaultValue = -1L },
                ),
            ) { entry ->
                val args = entry.arguments!!
                val checklistId = args.getLong("checklist").takeIf { it >= 0 }
                CustomTaxonScreen(
                    taxonId = args.getString("id").orEmpty().ifBlank { null },
                    initialName = args.getString("name").orEmpty(),
                    onBack = { nav.popBackStack() },
                    onSaved = { newId ->
                        nav.popBackStack()
                        if (checklistId != null) nav.navigate(Routes.observation(checklistId, newId))
                    },
                    onDeleted = { nav.popBackStack(Routes.INDEX, inclusive = false) || nav.popBackStack() },
                )
            }
            composable(
                "state/{code}",
                arguments = listOf(navArgument("code") { type = NavType.StringType }),
            ) { entry ->
                val code = entry.arguments!!.getString("code").orEmpty()
                StateDetailScreen(
                    state = code,
                    onBack = { nav.popBackStack() },
                    onOpenCounty = { key -> nav.navigate(Routes.county(code, key)) },
                    onOpenSpecies = { nav.navigate(Routes.species(it)) },
                    onOpenChecklist = { nav.navigate(Routes.checklist(it)) },
                )
            }
            composable(
                "state/{code}/county?key={key}",
                arguments = listOf(
                    navArgument("code") { type = NavType.StringType },
                    navArgument("key") { type = NavType.StringType; defaultValue = "" },
                ),
            ) { entry ->
                CountyDetailScreen(
                    state = entry.arguments!!.getString("code").orEmpty(),
                    countyKey = entry.arguments!!.getString("key").orEmpty(),
                    onBack = { nav.popBackStack() },
                    onOpenSpecies = { nav.navigate(Routes.species(it)) },
                    onOpenChecklist = { nav.navigate(Routes.checklist(it)) },
                )
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(onBack = { nav.popBackStack() })
            }
        }
    }
}

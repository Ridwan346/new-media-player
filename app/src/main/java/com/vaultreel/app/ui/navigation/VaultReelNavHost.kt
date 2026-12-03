package com.vaultreel.app.ui.navigation

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.navigation.navigation
import com.vaultreel.app.domain.model.VaultState
import com.vaultreel.app.media.PlaybackQueueHolder
import com.vaultreel.app.ui.folder.FolderScreen
import com.vaultreel.app.ui.home.HomeScreen
import com.vaultreel.app.ui.player.VerticalVideoPlayerScreen
import com.vaultreel.app.ui.playlists.PlaylistsScreen
import com.vaultreel.app.ui.settings.SettingsScreen
import com.vaultreel.app.ui.vault.VaultBrowserScreen
import com.vaultreel.app.ui.vault.VaultRecoveryScreen
import com.vaultreel.app.ui.vault.VaultSecuritySettingsScreen
import com.vaultreel.app.ui.vault.VaultSetupScreen
import com.vaultreel.app.ui.vault.VaultUnlockScreen
import com.vaultreel.app.ui.vault.VaultViewModel

object Routes {
    const val HOME = "home"
    const val FOLDER = "folder/{folderId}/{folderName}"
    const val PLAYER = "player/{folderId}/{startIndex}/{isPrivate}"
    const val PLAYLISTS = "playlists"
    const val SETTINGS = "settings"

    const val VAULT_GRAPH = "vault_graph"
    const val VAULT_GATE = "vault_gate?importUri={importUri}"
    const val VAULT_SETUP = "vault_setup"
    const val VAULT_UNLOCK = "vault_unlock"
    const val VAULT_RECOVERY = "vault_recovery"
    const val VAULT_BROWSER = "vault_browser"
    const val VAULT_SECURITY = "vault_security"

    fun folder(folderId: String, folderName: String): String =
        "folder/${Uri.encode(folderId)}/${Uri.encode(folderName)}"

    fun player(folderId: String, startIndex: Int, isPrivate: Boolean): String =
        "player/${Uri.encode(folderId)}/$startIndex/$isPrivate"

    fun vaultGate(importUri: Uri? = null): String =
        if (importUri != null) "vault_gate?importUri=${Uri.encode(importUri.toString())}"
        else "vault_gate"
}

@Composable
fun VaultReelNavHost(
    darkMode: Boolean,
    lockOnExitPrivateSection: Boolean,
    queueHolder: PlaybackQueueHolder,
    onPrivateFlagSecureChanged: (Boolean) -> Unit,
    onLockVaultIfLeavingPrivateSection: () -> Unit
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()

    val currentRoute = backStackEntry?.destination?.route ?: ""
    val isPrivatePlayer = currentRoute == Routes.PLAYER &&
        (backStackEntry?.arguments?.getBoolean("isPrivate") == true)
    val isInPrivateSection = currentRoute.startsWith("vault_") || isPrivatePlayer

    LaunchedEffect(isInPrivateSection) {
        onPrivateFlagSecureChanged(isInPrivateSection)
        if (!isInPrivateSection && lockOnExitPrivateSection) {
            onLockVaultIfLeavingPrivateSection()
        }
    }

    NavHost(
        navController = navController,
        startDestination = Routes.HOME
    ) {
        composable(Routes.HOME) {
            HomeScreen(
                darkMode = darkMode,
                onOpenPrivateFolder = {
                    navController.navigate(Routes.vaultGate())
                },
                onOpenFolder = { id, name ->
                    navController.navigate(Routes.folder(id, name))
                },
                onOpenAllSearch = {
                    navController.navigate(Routes.folder("__ALL__", "All Videos"))
                },
                onOpenPlaylists = {
                    navController.navigate(Routes.PLAYLISTS)
                },
                onOpenSettings = {
                    navController.navigate(Routes.SETTINGS)
                }
            )
        }

        composable(
            route = Routes.FOLDER,
            arguments = listOf(
                navArgument("folderId") { type = NavType.StringType },
                navArgument("folderName") { type = NavType.StringType }
            )
        ) {
            FolderScreen(
                onBack = { navController.popBackStack() },
                onPlayVideos = { videos, startIndex, folderId ->
                    queueHolder.setQueue(videos, startIndex, folderId, isPrivate = false)
                    navController.navigate(Routes.player(folderId, startIndex, isPrivate = false))
                },
                onMoveToPrivateVault = { uri ->
                    navController.navigate(Routes.vaultGate(uri))
                }
            )
        }

        composable(
            route = Routes.PLAYER,
            arguments = listOf(
                navArgument("folderId") { type = NavType.StringType },
                navArgument("startIndex") { type = NavType.IntType },
                navArgument("isPrivate") { type = NavType.BoolType }
            )
        ) {
            VerticalVideoPlayerScreen(
                onBack = { navController.popBackStack() },
                onPrivateLocked = {
                    navController.navigate(Routes.VAULT_UNLOCK) {
                        popUpTo(Routes.VAULT_GRAPH) { inclusive = true }
                    }
                }
            )
        }

        composable(Routes.PLAYLISTS) {
            PlaylistsScreen(
                onBack = { navController.popBackStack() },
                onOpenFavorites = {
                    navController.navigate(Routes.folder("__FAVORITES__", "Favorites"))
                },
                onOpenPlaylist = { playlist ->
                    navController.navigate(Routes.folder("__PLAYLIST_${playlist.id}", playlist.name))
                }
            )
        }

        composable(Routes.SETTINGS) {
            SettingsScreen(
                onBack = { navController.popBackStack() },
                onOpenPrivateFolder = {
                    navController.navigate(Routes.vaultGate())
                }
            )
        }

        navigation(
            route = Routes.VAULT_GRAPH,
            startDestination = Routes.VAULT_GATE
        ) {
            composable(
                route = Routes.VAULT_GATE,
                arguments = listOf(
                    navArgument("importUri") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                )
            ) { entry ->
                val parentEntry = remember(entry) {
                    navController.getBackStackEntry(Routes.VAULT_GRAPH)
                }
                val vaultViewModel: VaultViewModel = hiltViewModel(parentEntry)
                val uiState by vaultViewModel.uiState.collectAsStateWithLifecycle()
                val importUriArg = entry.arguments?.getString("importUri")?.let(Uri::parse)

                LaunchedEffect(uiState.vaultState, importUriArg) {
                    vaultViewModel.setPendingExternalImportUri(importUriArg)
                    val dest = when (uiState.vaultState) {
                        is VaultState.NotInitialized -> Routes.VAULT_SETUP
                        is VaultState.Locked -> Routes.VAULT_UNLOCK
                        is VaultState.Unlocked -> Routes.VAULT_BROWSER
                    }
                    navController.navigate(dest) {
                        popUpTo(Routes.VAULT_GATE) { inclusive = true }
                    }
                }
            }

            composable(Routes.VAULT_SETUP) { entry ->
                val parentEntry = remember(entry) {
                    navController.getBackStackEntry(Routes.VAULT_GRAPH)
                }
                val vaultViewModel: VaultViewModel = hiltViewModel(parentEntry)
                VaultSetupScreen(
                    viewModel = vaultViewModel,
                    onBack = { navController.popBackStack(Routes.VAULT_GRAPH, inclusive = true) },
                    onVaultReady = {
                        navController.navigate(Routes.VAULT_BROWSER) {
                            popUpTo(Routes.VAULT_SETUP) { inclusive = true }
                        }
                    }
                )
            }

            composable(Routes.VAULT_UNLOCK) { entry ->
                val parentEntry = remember(entry) {
                    navController.getBackStackEntry(Routes.VAULT_GRAPH)
                }
                val vaultViewModel: VaultViewModel = hiltViewModel(parentEntry)
                VaultUnlockScreen(
                    viewModel = vaultViewModel,
                    onBack = { navController.popBackStack(Routes.VAULT_GRAPH, inclusive = true) },
                    onUnlocked = {
                        navController.navigate(Routes.VAULT_BROWSER) {
                            popUpTo(Routes.VAULT_UNLOCK) { inclusive = true }
                        }
                    },
                    onForgotPin = {
                        navController.navigate(Routes.VAULT_RECOVERY)
                    }
                )
            }

            composable(Routes.VAULT_RECOVERY) { entry ->
                val parentEntry = remember(entry) {
                    navController.getBackStackEntry(Routes.VAULT_GRAPH)
                }
                val vaultViewModel: VaultViewModel = hiltViewModel(parentEntry)
                VaultRecoveryScreen(
                    viewModel = vaultViewModel,
                    onBack = { navController.popBackStack() },
                    onRecovered = {
                        navController.navigate(Routes.VAULT_BROWSER) {
                            popUpTo(Routes.VAULT_UNLOCK) { inclusive = true }
                        }
                    }
                )
            }

            composable(Routes.VAULT_BROWSER) { entry ->
                val parentEntry = remember(entry) {
                    navController.getBackStackEntry(Routes.VAULT_GRAPH)
                }
                val vaultViewModel: VaultViewModel = hiltViewModel(parentEntry)

                VaultBrowserScreen(
                    viewModel = vaultViewModel,
                    onBack = {
                        navController.popBackStack(Routes.VAULT_GRAPH, inclusive = true)
                    },
                    onLockedRedirect = {
                        navController.navigate(Routes.VAULT_UNLOCK) {
                            popUpTo(Routes.VAULT_GRAPH) { inclusive = true }
                        }
                    },
                    onOpenSecuritySettings = {
                        navController.navigate(Routes.VAULT_SECURITY)
                    },
                    onPlayPrivateVideos = { videos, startIndex ->
                        queueHolder.setQueue(
                            videos = videos,
                            startIndex = startIndex,
                            folderId = "__PRIVATE_VAULT__",
                            isPrivate = true
                        )
                        navController.navigate(
                            Routes.player("__PRIVATE_VAULT__", startIndex, isPrivate = true)
                        )
                    }
                )
            }

            composable(Routes.VAULT_SECURITY) { entry ->
                val parentEntry = remember(entry) {
                    navController.getBackStackEntry(Routes.VAULT_GRAPH)
                }
                val vaultViewModel: VaultViewModel = hiltViewModel(parentEntry)
                VaultSecuritySettingsScreen(
                    viewModel = vaultViewModel,
                    onBack = { navController.popBackStack() },
                    onLockedRedirect = {
                        navController.navigate(Routes.VAULT_UNLOCK) {
                            popUpTo(Routes.VAULT_GRAPH) { inclusive = true }
                        }
                    }
                )
            }
        }
    }
}

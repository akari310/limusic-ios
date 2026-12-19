package com.simohypers.limusic.ui.navigation.graph

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.simohypers.limusic.domain.manager.DataStoreManager
import com.simohypers.limusic.ui.navigation.destination.library.LibraryDynamicPlaylistDestination
import com.simohypers.limusic.ui.navigation.destination.library.LibrarySearchDestination
import com.simohypers.limusic.ui.navigation.destination.library.LikedSongsDestination
import com.simohypers.limusic.ui.navigation.destination.library.SpotifyImportDestination
import com.simohypers.limusic.ui.navigation.destination.library.StatsDestination
import com.simohypers.limusic.ui.screen.library.SpotifyImportScreen
import com.simohypers.limusic.ui.screen.library.LibraryDynamicPlaylistScreen
import com.simohypers.limusic.ui.screen.library.LibraryDynamicPlaylistType
import com.simohypers.limusic.ui.screen.library.LibrarySearchScreen
import com.simohypers.limusic.ui.screen.library.StatsScreen
import com.simohypers.limusic.ui.screen.other.PlaylistScreen
import com.simohypers.limusic.viewModel.SharedViewModel
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

@ExperimentalMaterial3Api
fun NavGraphBuilder.libraryScreenGraph(
    innerPadding: PaddingValues,
    navController: NavController,
) {
    composable<LibrarySearchDestination> { entry ->
        val data = entry.toRoute<LibrarySearchDestination>()
        // The view model of the Library page under this one: what it loaded is searched, not fetched again.
        val library = remember(entry) { navController.previousBackStackEntry ?: entry }
        LibrarySearchScreen(
            innerPadding = innerPadding,
            navController = navController,
            initialFilter = data.initialFilter,
            viewModel = koinViewModel(viewModelStoreOwner = library),
        )
    }
    composable<LibraryDynamicPlaylistDestination> { entry ->
        val data = entry.toRoute<LibraryDynamicPlaylistDestination>()
        LibraryDynamicPlaylistScreen(
            innerPadding = innerPadding,
            navController = navController,
            type = data.type,
        )
    }
    composable<SpotifyImportDestination> { entry ->
        SpotifyImportScreen(innerPadding = innerPadding, navController = navController, link = entry.toRoute<SpotifyImportDestination>().link)
    }
    composable<StatsDestination> {
        StatsScreen(innerPadding = innerPadding, navController = navController)
    }
    composable<LikedSongsDestination> {
        val sharedViewModel: SharedViewModel = koinInject()
        val loggedInState by sharedViewModel.getYouTubeLoggedIn().collectAsStateWithLifecycle(initialValue = DataStoreManager.FALSE)
        val isLoggedIn = loggedInState == DataStoreManager.TRUE

        if (isLoggedIn) {
            PlaylistScreen(
                playlistId = "LM",
                isYourYouTubePlaylist = true,
                navController = navController,
                innerPadding = innerPadding,
            )
        } else {
            LibraryDynamicPlaylistScreen(
                innerPadding = innerPadding,
                navController = navController,
                type = LibraryDynamicPlaylistType.Favorite.toStringParams(),
            )
        }
    }
}

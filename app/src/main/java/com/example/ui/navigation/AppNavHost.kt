package com.example.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.AppContainer
import com.example.domain.model.DictationInputMethod
import com.example.domain.model.DictationMode
import com.example.ui.dictation.DictationSessionScreen
import com.example.ui.dictation.DictationViewModel
import com.example.ui.home.HomeScreen
import com.example.ui.home.HomeViewModel
import com.example.ui.parent.LabScreen
import com.example.ui.parent.LabViewModel
import com.example.ui.parent.ParentAreaScreen
import com.example.ui.parent.ParentViewModel
import com.example.ui.reading.ReadingSessionScreen
import com.example.ui.reading.ReadingViewModel
import com.example.ui.warmup.WarmupScreen
import com.example.ui.warmup.WarmupViewModel

object Routes {
    const val HOME = "home"
    const val WARMUP = "warmup"
    const val READING = "reading/{textId}?round={round}"
    const val DICTATION = "dictation/{textId}/{mode}/{method}"
    const val PARENT = "parent?aiSetup={aiSetup}"
    const val LAB = "lab"

    fun reading(textId: String, roundIndex: Int = 0) = "reading/$textId?round=$roundIndex"
    fun dictation(textId: String, mode: DictationMode, method: DictationInputMethod) =
        "dictation/$textId/${mode.name}/${method.name}"
    fun parent(aiSetup: Boolean = false) = "parent?aiSetup=$aiSetup"
}

@Composable
fun AppNavHost(container: AppContainer) {
    val navController = rememberNavController()
    val context = LocalContext.current

    NavHost(
        navController = navController,
        startDestination = Routes.HOME
    ) {
        composable(Routes.HOME) {
            val vm: HomeViewModel = viewModel(
                factory = HomeViewModel.Factory(
                    repository = container.repository,
                    settingsDataStore = container.settingsDataStore,
                    bundledContent = container.bundledContent
                )
            )
            HomeScreen(
                viewModel = vm,
                onOpenReading = { textId, roundIndex ->
                    navController.navigate(Routes.reading(textId, roundIndex))
                },
                onOpenDictation = { textId, mode, method ->
                    navController.navigate(Routes.dictation(textId, mode, method))
                },
                onOpenParent = { openAiSetup ->
                    navController.navigate(Routes.parent(openAiSetup))
                },
                onStartWarmup = {
                    navController.navigate(Routes.WARMUP)
                }
            )
        }

        composable(Routes.WARMUP) {
            val vm: WarmupViewModel = viewModel(
                factory = WarmupViewModel.Factory(
                    repository = container.repository,
                    settingsDataStore = container.settingsDataStore,
                    wordSpeaker = container.wordSpeaker
                )
            )
            WarmupScreen(
                viewModel = vm,
                onBackHome = { navController.popBackStack() },
                onOpenNextRound = { textId, roundIndex ->
                    navController.navigate(Routes.reading(textId, roundIndex)) {
                        popUpTo(Routes.HOME)
                    }
                }
            )
        }

        composable(
            route = Routes.READING,
            arguments = listOf(
                navArgument("textId") { type = NavType.StringType },
                navArgument("round") {
                    type = NavType.IntType
                    defaultValue = 0
                }
            )
        ) { backStackEntry ->
            val textId = backStackEntry.arguments?.getString("textId").orEmpty()
            val roundIndex = backStackEntry.arguments?.getInt("round") ?: 0
            val vm: ReadingViewModel = viewModel(
                factory = ReadingViewModel.Factory(
                    textId = textId,
                    roundIndex = roundIndex,
                    context = context,
                    repository = container.repository,
                    settingsDataStore = container.settingsDataStore,
                    bundledContent = container.bundledContent,
                    ttsEngine = container.ttsEngine,
                    audioPlayer = container.audioPlayer,
                    wordSpeaker = container.wordSpeaker,
                    readingCoordinator = container.readingCoordinator,
                    aiProvider = container.aiProvider
                )
            )
            ReadingSessionScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Routes.DICTATION,
            arguments = listOf(
                navArgument("textId") { type = NavType.StringType },
                navArgument("mode") { type = NavType.StringType },
                navArgument("method") { type = NavType.StringType }
            )
        ) { backStackEntry ->
            val textId = backStackEntry.arguments?.getString("textId").orEmpty()
            val modeName = backStackEntry.arguments?.getString("mode") ?: DictationMode.COPIED.name
            val methodName = backStackEntry.arguments?.getString("method") ?: DictationInputMethod.SCREEN.name
            val mode = DictationMode.entries.firstOrNull { it.name == modeName } ?: DictationMode.COPIED
            val method = DictationInputMethod.entries.firstOrNull { it.name == methodName }
                ?: DictationInputMethod.SCREEN

            val vm: DictationViewModel = viewModel(
                factory = DictationViewModel.Factory(
                    textId = textId,
                    mode = mode,
                    inputMethod = method,
                    context = context,
                    repository = container.repository,
                    settingsDataStore = container.settingsDataStore,
                    bundledContent = container.bundledContent,
                    ttsEngine = container.ttsEngine,
                    audioPlayer = container.audioPlayer,
                    wordSpeaker = container.wordSpeaker,
                    aiProvider = container.aiProvider
                )
            )
            DictationSessionScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Routes.PARENT,
            arguments = listOf(
                navArgument("aiSetup") {
                    type = NavType.BoolType
                    defaultValue = false
                }
            )
        ) { backStackEntry ->
            val openAiSetup = backStackEntry.arguments?.getBoolean("aiSetup") ?: false
            val vm: ParentViewModel = viewModel(
                factory = ParentViewModel.Factory(
                    context = context,
                    repository = container.repository,
                    settingsDataStore = container.settingsDataStore,
                    aiProvider = container.aiProvider
                )
            )
            ParentAreaScreen(
                viewModel = vm,
                openAiSetup = openAiSetup,
                onBack = { navController.popBackStack() },
                onOpenLab = { navController.navigate(Routes.LAB) }
            )
        }

        composable(Routes.LAB) {
            val vm: LabViewModel = viewModel(
                factory = LabViewModel.Factory(
                    context = context.applicationContext,
                    repository = container.repository,
                    audioPlayer = container.audioPlayer,
                    settingsDataStore = container.settingsDataStore,
                    ttsEngine = container.ttsEngine,
                    aiProvider = container.aiProvider
                )
            )
            LabScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() }
            )
        }
    }
}

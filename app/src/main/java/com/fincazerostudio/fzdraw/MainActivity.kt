package com.fincazerostudio.fzdraw

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.fincazerostudio.fzdraw.ui.gallery.GalleryScreen
import com.fincazerostudio.fzdraw.ui.studio.ActivePopover
import com.fincazerostudio.fzdraw.ui.studio.AppScreen
import com.fincazerostudio.fzdraw.ui.studio.StudioScreen
import com.fincazerostudio.fzdraw.ui.studio.StudioViewModel
import com.fincazerostudio.fzdraw.ui.theme.FzColors
import com.fincazerostudio.fzdraw.ui.theme.FzDrawTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val viewModel: StudioViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        configureImmersiveCanvasMode()

        setContent {
            FzDrawTheme {
                FzDrawApp(viewModel = viewModel)
            }
        }
    }

    override fun onPause() {
        super.onPause()
        lifecycleScope.launch {
            viewModel.saveCurrentDocumentNow()
        }
    }

    private fun configureImmersiveCanvasMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}

@Composable
private fun FzDrawApp(viewModel: StudioViewModel) {
    BackHandler(enabled = viewModel.currentScreen == AppScreen.STUDIO) {
        if (viewModel.activePopover != ActivePopover.NONE) {
            viewModel.dismissPopover()
        } else {
            viewModel.returnToGallery()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(FzColors.CanvasBackdrop)
    ) {
        when (viewModel.currentScreen) {
            AppScreen.GALLERY -> GalleryScreen(viewModel)
            AppScreen.STUDIO -> StudioScreen(viewModel)
        }

        if (viewModel.isLoadingDocument) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(FzColors.CanvasBackdrop.copy(alpha = 0.72f)),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = FzColors.AccentSky)
            }
        }
    }
}

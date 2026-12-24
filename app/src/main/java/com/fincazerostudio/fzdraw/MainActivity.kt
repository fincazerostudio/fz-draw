package com.fincazerostudio.fzdraw

import android.os.Bundle
import android.view.KeyEvent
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.fincazerostudio.fzdraw.ui.gallery.GalleryScreen
import com.fincazerostudio.fzdraw.ui.studio.ActivePopover
import com.fincazerostudio.fzdraw.ui.studio.AppScreen
import com.fincazerostudio.fzdraw.ui.studio.StudioScreen
import com.fincazerostudio.fzdraw.ui.studio.StudioViewModel
import com.fincazerostudio.fzdraw.ui.theme.FzColors
import com.fincazerostudio.fzdraw.ui.theme.FzDrawTheme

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
        viewModel.saveInBackground()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // 15 = TRIM_MEMORY_RUNNING_CRITICAL, 40 and up = in the background
        if (level == 15 || level >= TRIM_MEMORY_BACKGROUND) viewModel.onLowMemory()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (event.repeatCount == 0 && !event.isAltPressed &&
            viewModel.handleShortcut(keyCode, event.isCtrlPressed || event.isMetaPressed, event.isShiftPressed)
        ) {
            return true
        }
        return super.onKeyDown(keyCode, event)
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
        if (viewModel.isLoadingDocument) {
            // Wait for the current save, open or export to finish
        } else if (viewModel.activePopover != ActivePopover.NONE) {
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
                    .background(FzColors.CanvasBackdrop.copy(alpha = 0.72f))
                    .pointerInput(Unit) {
                        // Swallow touches so nothing underneath can be edited while busy
                        awaitPointerEventScope {
                            while (true) awaitPointerEvent().changes.forEach { it.consume() }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = FzColors.AccentSky)
            }
        }
    }
}

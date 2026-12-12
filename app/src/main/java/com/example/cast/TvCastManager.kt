package com.example.cast

import android.app.Presentation
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Display
import android.view.View
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.findViewTreeViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.ui.PitchUiState
import com.example.ui.components.TvBroadcastPitchView
import com.example.ui.theme.TacticalPitchTheme

class TvCastController(
  private val context: Context,
  private val hostView: View,
  private val stateHolder: MutableState<PitchUiState>,
) {
  private val displayManager =
    runCatching { context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager }.getOrNull()

  var externalDisplays by mutableStateOf<List<Pair<Int, String>>>(emptyList())
    private set

  var activeDisplayId by mutableStateOf<Int?>(null)
    private set

  val isExternalCastActive: Boolean
    get() = activeDisplayId != null && activePresentation != null

  private var activePresentation: RugbyPitchPresentation? = null

  private val displayListener =
    object : DisplayManager.DisplayListener {
      override fun onDisplayAdded(displayId: Int) {
        refreshDisplays()
      }

      override fun onDisplayRemoved(displayId: Int) {
        if (activeDisplayId == displayId) {
          stopCasting()
        }
        refreshDisplays()
      }

      override fun onDisplayChanged(displayId: Int) {
        refreshDisplays()
      }
    }

  fun startListening() {
    refreshDisplays()
    runCatching {
      displayManager?.registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))
    }
  }

  fun stopListening() {
    runCatching { displayManager?.unregisterDisplayListener(displayListener) }
    stopCasting()
  }

  fun refreshDisplays() {
    val presentationDisplays =
      runCatching {
        displayManager?.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
      }.getOrNull() ?: emptyArray()
    externalDisplays =
      presentationDisplays.map { display ->
        val label =
          runCatching { display.name }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: "Smart TV #${display.displayId}"
        display.displayId to label
      }

    val currentId = activeDisplayId
    if (currentId != null && presentationDisplays.none { it.displayId == currentId }) {
      stopCasting()
    }
  }

  fun startCasting(displayId: Int): Boolean {
    val display =
      runCatching {
        displayManager
          ?.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
          ?.firstOrNull { it.displayId == displayId }
      }.getOrNull() ?: return false
    if (!display.isValid) return false

    stopCasting()
    return try {
      val presentation =
        RugbyPitchPresentation(
          outerContext = context,
          display = display,
          hostView = hostView,
          stateHolder = stateHolder,
        )
      presentation.show()
      activePresentation = presentation
      activeDisplayId = display.displayId
      true
    } catch (e: Exception) {
      Log.w(TAG, "Unable to attach presentation to display $displayId", e)
      activePresentation = null
      activeDisplayId = null
      false
    }
  }

  fun stopCasting() {
    runCatching { activePresentation?.dismiss() }
    activePresentation = null
    activeDisplayId = null
  }

  fun openSystemCastSettings(): Boolean {
    val candidates =
      listOf(
        Intent(Settings.ACTION_CAST_SETTINGS),
        Intent(Settings.ACTION_DISPLAY_SETTINGS),
        Intent(Settings.ACTION_SETTINGS),
      )
    for (intent in candidates) {
      intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      if (intent.resolveActivity(context.packageManager) != null) {
        return try {
          context.startActivity(intent)
          true
        } catch (e: Exception) {
          Log.w(TAG, "Failed to launch ${intent.action}", e)
          false
        }
      }
    }
    return false
  }

  private companion object {
    const val TAG = "TvCastController"
  }
}

private class RugbyPitchPresentation(
  outerContext: Context,
  display: Display,
  private val hostView: View,
  private val stateHolder: MutableState<PitchUiState>,
) : Presentation(outerContext, display) {

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

    val lifecycleOwner = hostView.findViewTreeLifecycleOwner()
    val viewModelStoreOwner = hostView.findViewTreeViewModelStoreOwner()
    val savedStateOwner = hostView.findViewTreeSavedStateRegistryOwner()

    if (lifecycleOwner == null || savedStateOwner == null) {
      Log.w("TvCastController", "Host view tree owners unavailable; cancelling external presentation")
      runCatching { dismiss() }
      return
    }

    window?.decorView?.let { decor ->
      decor.setViewTreeLifecycleOwner(lifecycleOwner)
      decor.setViewTreeViewModelStoreOwner(viewModelStoreOwner)
      decor.setViewTreeSavedStateRegistryOwner(savedStateOwner)
    }

    try {
      val composeView =
        ComposeView(context).apply {
          setViewTreeLifecycleOwner(lifecycleOwner)
          setViewTreeViewModelStoreOwner(viewModelStoreOwner)
          setViewTreeSavedStateRegistryOwner(savedStateOwner)
          setContent {
            TacticalPitchTheme {
              val currentState by stateHolder
              TvBroadcastPitchView(
                state = currentState,
                isExternalDisplay = true,
                onExitTvMode = null,
              )
            }
          }
        }
      setContentView(composeView)
    } catch (e: Exception) {
      Log.w("TvCastController", "Failed to initialize external pitch ComposeView", e)
      runCatching { dismiss() }
    }
  }
}

@Composable
fun rememberTvCastController(state: PitchUiState): TvCastController {
  val context = LocalContext.current
  val hostView = LocalView.current
  val stateHolder = remember { mutableStateOf(state) }
  SideEffect { stateHolder.value = state }

  val controller =
    remember(context, hostView) {
      TvCastController(
        context = context,
        hostView = hostView,
        stateHolder = stateHolder,
      )
    }

  DisposableEffect(controller) {
    controller.startListening()
    onDispose { controller.stopListening() }
  }

  return controller
}

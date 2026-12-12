package io.github.ns2pro.android

import android.app.Presentation
import androidx.compose.runtime.mutableStateOf
import io.github.ns2pro.protocol.Access
import android.content.Context
import android.os.Bundle
import android.view.Display
import android.view.WindowManager.LayoutParams.MATCH_PARENT
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.setViewTreeOnBackPressedDispatcherOwner
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/** Render the real screens with the default disconnected state, without starting BLE. */
class TestPanel(ctx: Context, display: Display) : Presentation(ctx, display),
    SavedStateRegistryOwner, OnBackPressedDispatcherOwner {
    private val access = mutableStateOf(Access.MISSING)
    fun showAccess(state: Access) { access.value = state }
    private val events = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = events
    private val saved = SavedStateRegistryController.create(this)
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry
    override val onBackPressedDispatcher = OnBackPressedDispatcher()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        saved.performRestore(null)
        events.currentState = Lifecycle.State.CREATED
        val root = ComposeView(context)
        root.setViewTreeLifecycleOwner(this)
        root.setViewTreeSavedStateRegistryOwner(this)
        root.setViewTreeOnBackPressedDispatcherOwner(this)
        root.setContent {
            ControllerApp(Live(),Options(),true,"",{},{},shizuku=access.value,dismiss={})
        }
        setContentView(root)
        window?.setLayout(MATCH_PARENT, MATCH_PARENT)
    }

    override fun onStart() {
        super.onStart()
        events.currentState = Lifecycle.State.RESUMED
    }

    override fun onStop() {
        events.currentState = Lifecycle.State.DESTROYED
        super.onStop()
    }
}

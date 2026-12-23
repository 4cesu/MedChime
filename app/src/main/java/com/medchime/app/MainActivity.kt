package com.medchime.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.medchime.app.ui.AppViewModel
import com.medchime.app.ui.MedChimeApp
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels { viewModelFactory { initializer { AppViewModel(container, createSavedStateHandle()) } } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MedChimeApp(vm) { dark ->
                LaunchedEffect(dark) {
                    val top = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                    enableEdgeToEdge(statusBarStyle = top, navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT))
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Repairs alarms after Android stopped the app, and after notifications were allowed.
        container.scope.launch {
            container.alarms.refresh()
            if (container.settings.current().ready) container.updater.checkIfDue()
        }
    }
}

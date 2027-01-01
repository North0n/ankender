package com.north0n.ankender

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModelProvider
import com.ichi2.anki.api.AddContentApi
import com.north0n.ankender.editor.CardEditorScreen
import com.north0n.ankender.editor.CardEditorViewModel
import com.north0n.ankender.ui.AnkenderTheme
import com.north0n.ankender.update.UpdateDialog
import com.north0n.ankender.update.UpdateViewModel

class MainActivity : ComponentActivity() {
    private lateinit var editor: CardEditorViewModel
    private val updates by viewModels<UpdateViewModel>()

    private val requestAnkiPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        editor.refreshDecks()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val appearance = getSharedPreferences("appearance", MODE_PRIVATE)
        val initialDarkTheme = appearance.getBoolean("dark_theme", false)
        updateSystemBars(initialDarkTheme)

        val app = application as AnkenderApplication
        editor = ViewModelProvider(this, app.editorFactory)[CardEditorViewModel::class.java]

        setContent {
            var darkTheme by remember { mutableStateOf(initialDarkTheme) }
            AnkenderTheme(darkTheme = darkTheme) {
                CardEditorScreen(
                    editor = editor,
                    darkTheme = darkTheme,
                    onDarkThemeChange = { enabled ->
                        appearance.edit().putBoolean("dark_theme", enabled).apply()
                        darkTheme = enabled
                        updateSystemBars(enabled)
                    },
                    onAnkiPermissionRequest = {
                        requestAnkiPermission.launch(AddContentApi.READ_WRITE_PERMISSION)
                    },
                )
                if (!editor.uiState.busy) UpdateDialog(updates)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        updates.checkOnLaunch()
    }

    private fun updateSystemBars(darkTheme: Boolean) {
        val style = if (darkTheme) {
            SystemBarStyle.dark(Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        }
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }

    override fun onResume() {
        super.onResume()
        editor.setForeground(true)
        editor.refreshDecks()
    }

    override fun onPause() {
        editor.setForeground(false)
        super.onPause()
    }
}

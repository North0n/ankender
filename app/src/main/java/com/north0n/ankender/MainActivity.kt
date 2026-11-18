package com.north0n.ankender

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.ViewModelProvider
import com.ichi2.anki.api.AddContentApi
import com.north0n.ankender.editor.CardEditorScreen
import com.north0n.ankender.editor.CardEditorViewModel
import com.north0n.ankender.ui.AnkenderTheme

class MainActivity : ComponentActivity() {
    private lateinit var editor: CardEditorViewModel

    private val requestAnkiPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        editor.refreshDecks()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )

        val app = application as AnkenderApplication
        editor = ViewModelProvider(this, app.editorFactory)[CardEditorViewModel::class.java]

        setContent {
            AnkenderTheme {
                CardEditorScreen(
                    editor = editor,
                    onAnkiPermissionRequest = {
                        requestAnkiPermission.launch(AddContentApi.READ_WRITE_PERMISSION)
                    },
                )
            }
        }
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

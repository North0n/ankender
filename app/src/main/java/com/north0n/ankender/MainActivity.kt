package com.north0n.ankender

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import com.north0n.ankender.editor.CardEditorScreen
import com.north0n.ankender.editor.CardEditorViewModel
import com.north0n.ankender.ui.AnkenderTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )

        val app = application as AnkenderApplication
        val editor = ViewModelProvider(this, app.editorFactory)[CardEditorViewModel::class.java]

        setContent {
            AnkenderTheme {
                CardEditorScreen(
                    state = editor.uiState,
                    deck = editor.deck,
                    samples = editor.samplePhrases,
                    input = editor.input,
                    onSampleClick = editor::chooseSample,
                    onGenerate = editor::generate,
                    onFlip = editor::flip,
                    onSave = editor::save,
                )
            }
        }
    }
}

package com.north0n.ankender

import android.app.Application
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.north0n.ankender.data.DemoCardGenerator
import com.north0n.ankender.data.MemoryCardRepository
import com.north0n.ankender.editor.CardEditorViewModel
import com.north0n.ankender.model.Deck
import com.north0n.ankender.model.LanguagePair

class AnkenderApplication : Application() {
    private val generator = DemoCardGenerator()
    private val repository = MemoryCardRepository()
    private val deck = Deck("english", "Английский", LanguagePair("en", "ru"))

    val editorFactory: ViewModelProvider.Factory = viewModelFactory {
        initializer {
            CardEditorViewModel(generator, repository, deck, generator.samplePhrases)
        }
    }
}

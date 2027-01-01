package com.north0n.ankender

import android.app.Application
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.north0n.ankender.data.AmericanPronunciations
import com.north0n.ankender.data.AnkiDroidCardRepository
import com.north0n.ankender.data.GeminiNanoCardGenerator
import com.north0n.ankender.data.LocalReadingDraftStore
import com.north0n.ankender.editor.CardEditorViewModel
import com.north0n.ankender.model.LanguagePair

class AnkenderApplication : Application() {
    private val pronunciations = AmericanPronunciations { assets.open("en_US.ipa.gzip") }

    private val generator by lazy {
        val prompt = assets.open("card_system_prompt.txt").bufferedReader().use { it.readText() }
        GeminiNanoCardGenerator(prompt, pronunciations)
    }

    private val repository by lazy { AnkiDroidCardRepository(this, pronunciations) }
    private val draftStore by lazy { LocalReadingDraftStore(this) }

    val editorFactory: ViewModelProvider.Factory = viewModelFactory {
        initializer {
            CardEditorViewModel(generator, repository, LanguagePair(source = "en", target = "ru"), draftStore)
        }
    }
}

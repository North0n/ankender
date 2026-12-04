package com.north0n.ankender.data

import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.text.Html
import android.text.TextUtils
import com.ichi2.anki.FlashCardsContract
import com.ichi2.anki.FlashCardsContract.CardTemplate
import com.ichi2.anki.FlashCardsContract.Deck as AnkiDeck
import com.ichi2.anki.FlashCardsContract.Model
import com.ichi2.anki.FlashCardsContract.Note
import com.ichi2.anki.api.AddContentApi
import com.north0n.ankender.model.CardDraft
import com.north0n.ankender.model.CardRepository
import com.north0n.ankender.model.Deck
import com.north0n.ankender.model.DeckAccess
import com.north0n.ankender.model.LanguagePair
import com.north0n.ankender.model.MAX_SYNONYMS
import com.north0n.ankender.model.SaveResult
import com.north0n.ankender.model.formatVocabularyTranslation
import com.north0n.ankender.model.vocabularyLine
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray

/** A card repository backed by AnkiDroid's public content-provider API. */
class AnkiDroidCardRepository(context: Context) : CardRepository {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver
    private val api = AddContentApi(appContext)
    private val saveMutex = Mutex()

    override suspend fun decks(): DeckAccess =
        withContext(Dispatchers.IO) {
            try {
                when (providerStatus()) {
                    ProviderStatus.MISSING -> DeckAccess.AppMissing
                    ProviderStatus.PERMISSION_REQUIRED -> DeckAccess.PermissionRequired
                    ProviderStatus.UNSUPPORTED -> DeckAccess.Unavailable
                    ProviderStatus.AVAILABLE -> DeckAccess.Ready(queryDecks())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SecurityException) {
                DeckAccess.PermissionRequired
            } catch (_: Exception) {
                DeckAccess.Unavailable
            }
        }

    override suspend fun save(
        languages: LanguagePair,
        card: CardDraft,
    ): SaveResult =
        withContext(Dispatchers.IO) {
            saveMutex.withLock {
                when (providerStatus()) {
                    ProviderStatus.MISSING -> fail("AnkiDroid is not installed")
                    ProviderStatus.PERMISSION_REQUIRED -> fail("AnkiDroid read/write permission is required")
                    ProviderStatus.UNSUPPORTED -> fail("AnkiDroid provider spec v2 or newer is required")
                    ProviderStatus.AVAILABLE -> Unit
                }
                saveLocked(languages, card)
            }
        }

    private fun saveLocked(
        languages: LanguagePair,
        card: CardDraft,
    ): SaveResult {
        // The optional usage exercise is rendered into the same note. If it is absent or
        // malformed, the vocabulary portion still produces its normal two cards.
        val usage = prepareUsage(card.exercise)
        requireNonBlank(card.expression, "expression")
        requireNonBlank(card.translation, "translation")

        val deckId = findOrCreateDeck(MY_WORDS_DECK_NAME)
        requireWritableDeck(deckId)

        val tag = identityTag(languages, card)
        val existingNote = findNoteByTag(tag, deckId)
        if (existingNote != null) {
            verifyStoredIdentity(existingNote, card)
            verifyCards(existingNote.id, deckId, existingNote.fields)
            return SaveResult.AlreadySaved
        }

        // Older user-created notes do not carry Ankender's identity tag. Use a conservative
        // vocabulary match before adding a second note with the same sense.
        if (hasManualVocabularyDuplicate(deckId, languages, card)) {
            return SaveResult.Duplicate
        }

        val modelId = findOrCreateModel()
        requireWritableDeck(deckId)
        val fields = noteFields(card, usage)

        val added = api.addNotes(modelId, deckId, listOf(fields), listOf(setOf(tag)))
        if (added != 1) {
            fail("AnkiDroid did not add exactly one note (result=$added)")
        }

        // The provider's return value is a count, not a note id. Looking up and validating the
        // tag makes a partially completed IPC call safe to retry without creating another note.
        val addedNote = findNoteByTag(tag, deckId) ?: fail("Added AnkiDroid note could not be found")
        verifyStoredIdentity(addedNote, card)
        verifyCards(addedNote.id, deckId, addedNote.fields)
        return SaveResult.Added
    }

    private fun providerStatus(): ProviderStatus {
        if (AddContentApi.getAnkiDroidPackageName(appContext) == null) {
            return ProviderStatus.MISSING
        }
        if (appContext.checkSelfPermission(AddContentApi.READ_WRITE_PERMISSION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return ProviderStatus.PERMISSION_REQUIRED
        }
        val providerSpec = api.apiHostSpecVersion
        return when {
            providerSpec < 0 -> ProviderStatus.MISSING
            providerSpec < REQUIRED_PROVIDER_SPEC_VERSION -> ProviderStatus.UNSUPPORTED
            else -> ProviderStatus.AVAILABLE
        }
    }

    private fun queryDeckRows(): List<DeckRow> {
        val projection =
            arrayOf(
                AnkiDeck.DECK_ID,
                AnkiDeck.DECK_NAME,
                AnkiDeck.DECK_DYN,
            )
        val cursor =
            resolver.query(
                AnkiDeck.CONTENT_ALL_URI,
                projection,
                null,
                null,
                AnkiDeck.DECK_NAME,
            ) ?: providerFailure("AnkiDroid deck query returned no cursor")

        cursor.use {
            val idColumn = it.getColumnIndexOrThrow(AnkiDeck.DECK_ID)
            val nameColumn = it.getColumnIndexOrThrow(AnkiDeck.DECK_NAME)
            val dynamicColumn = it.getColumnIndexOrThrow(AnkiDeck.DECK_DYN)
            val decks = ArrayList<DeckRow>(it.count.coerceAtLeast(0))
            while (it.moveToNext()) {
                val id = it.getLong(idColumn)
                val title = it.getString(nameColumn) ?: fail("AnkiDroid returned a null deck name")
                decks += DeckRow(id, title, readBoolean(it, dynamicColumn))
            }
            return decks
        }
    }

    private fun queryDecks(): List<Deck> =
        queryDeckRows()
            .asSequence()
            .filterNot { it.isDynamic }
            .map { Deck(it.id, it.title) }
            .toList()

    private fun findOrCreateDeck(title: String): Long {
        val matching = queryDeckRows().filter { it.title == title }
        if (matching.size > 1) {
            fail("More than one AnkiDroid deck is named $title")
        }
        matching.singleOrNull()?.let { deck ->
            if (deck.isDynamic) {
                fail("Filtered AnkiDroid deck $title cannot receive cards")
            }
            requireWritableDeck(deck.id)
            return deck.id
        }

        val createdId = api.addNewDeck(title) ?: providerFailure("AnkiDroid deck $title could not be created")
        if (createdId <= 0L) {
            providerFailure("AnkiDroid returned an invalid id for deck $title: $createdId")
        }
        // Re-read by name and id: this catches provider implementations that return a stale or
        // default id and also makes the newly provisioned deck pass the same writable check.
        val created = queryDeckRows().filter { it.title == title }
        if (created.size != 1 || created.single().id != createdId || created.single().isDynamic) {
            providerFailure("AnkiDroid deck $title was not created unambiguously")
        }
        requireWritableDeck(createdId)
        return createdId
    }

    private fun requireWritableDeck(deckId: Long) {
        val uri = Uri.withAppendedPath(AnkiDeck.CONTENT_ALL_URI, deckId.toString())
        val cursor =
            resolver.query(
                uri,
                arrayOf(AnkiDeck.DECK_ID, AnkiDeck.DECK_NAME, AnkiDeck.DECK_DYN),
                null,
                null,
                null,
            ) ?: providerFailure("AnkiDroid deck recheck returned no cursor")

        cursor.use {
            val idColumn = it.getColumnIndexOrThrow(AnkiDeck.DECK_ID)
            val nameColumn = it.getColumnIndexOrThrow(AnkiDeck.DECK_NAME)
            val dynamicColumn = it.getColumnIndexOrThrow(AnkiDeck.DECK_DYN)
            if (!it.moveToNext()) {
                fail("AnkiDroid deck $deckId does not exist")
            }
            val returnedId = it.getLong(idColumn)
            val returnedName = it.getString(nameColumn)
            val isDynamic = readBoolean(it, dynamicColumn)
            if (it.moveToNext() || returnedId != deckId || returnedName == null) {
                fail("AnkiDroid deck $deckId lookup was ambiguous")
            }
            if (isDynamic) {
                fail("Filtered AnkiDroid decks cannot receive cards")
            }
        }
    }

    private fun findOrCreateModel(): Long {
        val spec = ANKENDER_MODEL
        val models = api.modelList ?: providerFailure("AnkiDroid model query returned no result")
        val candidates = models.entries.filter { isOwnedModelName(it.value, spec.modelName) }
        val validIds =
            candidates.mapNotNull { (id, _) ->
                when (validateModel(id, spec)) {
                    ModelValidation.VALID -> id
                    ModelValidation.MALFORMED -> null
                }
            }
        if (validIds.size > 1) {
            fail("Multiple valid ${spec.modelName} note types exist")
        }
        validIds.singleOrNull()?.let { return it }

        val modelName =
            if (candidates.isEmpty()) spec.modelName
            else nextModelName(models.values, spec.modelName)
        val modelId =
            api.addNewCustomModel(
                modelName,
                spec.fields.toTypedArray(),
                spec.templates.map { it.name }.toTypedArray(),
                spec.templates.map { it.question }.toTypedArray(),
                spec.templates.map { it.answer }.toTypedArray(),
                null,
                null,
                null,
            ) ?: providerFailure("Ankender note type $modelName could not be created")

        // addNewCustomModel creates the model before updating each template. If that sequence was
        // interrupted, leave the malformed type untouched and let the next retry choose another
        // unique canonical name.
        if (validateModel(modelId, spec) != ModelValidation.VALID) {
            fail("New Ankender note type $modelName is structurally malformed")
        }
        return modelId
    }

    private fun validateModel(modelId: Long, spec: NoteTypeSpec): ModelValidation {
        val modelUri = Uri.withAppendedPath(Model.CONTENT_URI, modelId.toString())
        val modelCursor =
            resolver.query(
                modelUri,
                arrayOf(Model._ID, Model.FIELD_NAMES, Model.NUM_CARDS),
                null,
                null,
                null,
            ) ?: providerFailure("AnkiDroid note type query returned no cursor")

        val modelShape = modelCursor.use {
            val idColumn = it.getColumnIndexOrThrow(Model._ID)
            val fieldsColumn = it.getColumnIndexOrThrow(Model.FIELD_NAMES)
            val cardsColumn = it.getColumnIndexOrThrow(Model.NUM_CARDS)
            if (!it.moveToNext()) {
                providerFailure("Ankender note type $modelId was not found")
            }
            val returnedId = it.getLong(idColumn)
            val fields = it.getString(fieldsColumn)
            val cardCount = it.getInt(cardsColumn)
            if (it.moveToNext() || returnedId != modelId) {
                providerFailure("Ankender note type $modelId lookup was ambiguous")
            }
            if (fields == null || fields.split(FIELD_SEPARATOR) != spec.fields ||
                cardCount != spec.templates.size
            ) {
                ModelValidation.MALFORMED
            } else {
                ModelValidation.VALID
            }
        }
        if (modelShape == ModelValidation.MALFORMED) return modelShape

        val templatesUri = Uri.withAppendedPath(modelUri, "templates")
        val templatesCursor =
            resolver.query(
                templatesUri,
                arrayOf(
                    CardTemplate.ORD,
                    CardTemplate.NAME,
                    CardTemplate.QUESTION_FORMAT,
                    CardTemplate.ANSWER_FORMAT,
                ),
                null,
                null,
                null,
            ) ?: providerFailure("AnkiDroid template query returned no cursor")

        return templatesCursor.use {
            val ordColumn = it.getColumnIndexOrThrow(CardTemplate.ORD)
            val nameColumn = it.getColumnIndexOrThrow(CardTemplate.NAME)
            val questionColumn = it.getColumnIndexOrThrow(CardTemplate.QUESTION_FORMAT)
            val answerColumn = it.getColumnIndexOrThrow(CardTemplate.ANSWER_FORMAT)

            val actualTemplates = HashMap<Int, TemplateSpec>()
            var malformed = false
            while (it.moveToNext()) {
                val ord = it.getInt(ordColumn)
                val name = it.getString(nameColumn)
                val question = it.getString(questionColumn)
                val answer = it.getString(answerColumn)
                if (ord !in spec.templates.indices || name == null || question == null || answer == null) {
                    malformed = true
                    continue
                }
                if (actualTemplates.put(ord, TemplateSpec(name, question, answer)) != null) {
                    malformed = true
                }
            }
            if (malformed || actualTemplates.size != spec.templates.size ||
                spec.templates.indices.any { ord -> actualTemplates[ord] != spec.templates[ord] }
            ) {
                ModelValidation.MALFORMED
            } else {
                ModelValidation.VALID
            }
        }
    }

    private fun isOwnedModelName(name: String, baseName: String): Boolean {
        if (name == baseName) return true
        val prefix = "$baseName ("
        return name.startsWith(prefix) &&
            name.endsWith(")") &&
            name.substring(prefix.length, name.length - 1).toIntOrNull()?.let { it >= 2 } == true
    }

    private fun nextModelName(existingNames: Collection<String>, baseName: String): String {
        var suffix = 2
        while ("$baseName ($suffix)" in existingNames) suffix++
        return "$baseName ($suffix)"
    }

    private fun findNoteByTag(tag: String, deckId: Long): TaggedNote? {
        val selection = "$TAG_SELECTION AND $DECK_NOTE_SELECTION"
        val cursor =
            resolver.query(
                Note.CONTENT_URI_V2,
                arrayOf(Note._ID, Note.MID, Note.FLDS),
                selection,
                arrayOf(" $tag ", deckId.toString(), deckId.toString()),
                null,
            ) ?: providerFailure("AnkiDroid duplicate lookup returned no cursor")

        cursor.use {
            val idColumn = it.getColumnIndexOrThrow(Note._ID)
            val modelColumn = it.getColumnIndexOrThrow(Note.MID)
            val fieldsColumn = it.getColumnIndexOrThrow(Note.FLDS)
            var foundNote: TaggedNote? = null
            while (it.moveToNext()) {
                if (foundNote != null) {
                    fail("More than one AnkiDroid note has tag $tag in deck $deckId")
                }
                val fields = it.getString(fieldsColumn) ?: fail("Tagged AnkiDroid note has no fields")
                val splitFields = fields.split(FIELD_SEPARATOR)
                if (splitFields.size < 2) {
                    fail("Tagged AnkiDroid note has too few fields")
                }
                foundNote = TaggedNote(it.getLong(idColumn), it.getLong(modelColumn), splitFields)
            }
            // An empty, non-null cursor is authoritative: the note is absent.
            return foundNote
        }
    }

    private fun verifyStoredIdentity(note: TaggedNote, card: CardDraft) {
        val translationIndex = when (note.fields.size) {
            CURRENT_FIELD_COUNT -> 1
            LEGACY_VOCABULARY_FIELD_COUNT, LEGACY_LINKED_FIELD_COUNT -> 2
            else -> fail("Tagged AnkiDroid note ${note.id} has an unsupported field shape")
        }
        val storedExpression = normalizeRendered(note.fields[0])
        val expectedExpression = normalizePhrase(card.expression)
        val expressionMatches = storedExpression == expectedExpression ||
            (translationIndex == 1 && storedExpression.startsWith("$expectedExpression, "))
        val storedTranslation = translationKey(decodeHtml(note.fields[translationIndex]))
        if (!expressionMatches || storedTranslation != translationKey(card.translation)) {
            fail("AnkiDroid note ${note.id} has a conflicting stored identity")
        }
    }

    private fun verifyCards(noteId: Long, deckId: Long, fields: List<String>) {
        val cardsUri =
            Uri.withAppendedPath(
                Uri.withAppendedPath(Note.CONTENT_URI, noteId.toString()),
                "cards",
            )
        val cursor =
            resolver.query(
                cardsUri,
                arrayOf(
                    FlashCardsContract.Card.CARD_ORD,
                    FlashCardsContract.Card.DECK_ID,
                ),
                null,
                null,
                null,
            ) ?: providerFailure("AnkiDroid card verification returned no cursor")

        cursor.use {
            val ordColumn = it.getColumnIndexOrThrow(FlashCardsContract.Card.CARD_ORD)
            val deckColumn = it.getColumnIndexOrThrow(FlashCardsContract.Card.DECK_ID)
            val expectedOrdinals = expectedCardOrdinals(fields)
            val decksByOrdinal = HashMap<Int, CardPlacement>()
            while (it.moveToNext()) {
                val ord = it.getInt(ordColumn)
                if (ord !in expectedOrdinals) {
                    fail("AnkiDroid note $noteId has an unexpected card ordinal $ord")
                }
                if (decksByOrdinal.put(
                        ord,
                        CardPlacement(
                            deckId = it.getLong(deckColumn),
                        ),
                    ) != null
                ) {
                    fail("AnkiDroid note $noteId has duplicate card ordinal $ord")
                }
            }
            val allCardsAreInDeck = expectedOrdinals.all { ord ->
                decksByOrdinal[ord]?.deckId == deckId
            }
            if (decksByOrdinal.size != expectedOrdinals.size ||
                (!allCardsAreInDeck && !noteBelongsToDeck(noteId, deckId))
            ) {
                fail("AnkiDroid note $noteId did not produce the expected cards in deck $deckId")
            }
        }
    }

    private fun expectedCardOrdinals(fields: List<String>): Set<Int> {
        val prompt = when (fields.size) {
            LEGACY_VOCABULARY_FIELD_COUNT -> ""
            LEGACY_LINKED_FIELD_COUNT -> fields[4]
            CURRENT_FIELD_COUNT -> fields[3]
            else -> fail("AnkiDroid note has an unsupported field shape")
        }
        return if (normalizeRendered(prompt).isBlank()) setOf(0, 1) else setOf(0, 1, 2)
    }

    private fun noteBelongsToDeck(noteId: Long, deckId: Long): Boolean {
        val cursor =
            resolver.query(
                Note.CONTENT_URI_V2,
                arrayOf(Note._ID),
                "id = ? AND $DECK_NOTE_SELECTION",
                arrayOf(noteId.toString(), deckId.toString(), deckId.toString()),
                null,
            ) ?: providerFailure("AnkiDroid deck membership lookup returned no cursor")

        cursor.use {
            val idColumn = it.getColumnIndexOrThrow(Note._ID)
            var found = false
            while (it.moveToNext()) {
                if (found || it.getLong(idColumn) != noteId) {
                    fail("AnkiDroid note $noteId deck membership lookup was ambiguous")
                }
                found = true
            }
            return found
        }
    }

    private fun hasManualVocabularyDuplicate(
        deckId: Long,
        languages: LanguagePair,
        card: CardDraft,
    ): Boolean {
        if (!isEnglishRussian(languages)) return false

        val expectedTranslation = translationKey(card.translation)
        val expectedEnglish = englishForms(card.expression)
        if (expectedTranslation.isBlank() || expectedEnglish.isEmpty()) return false

        val cursor =
            resolver.query(
                Note.CONTENT_URI_V2,
                arrayOf(Note.FLDS, Note.TAGS),
                DECK_NOTE_SELECTION,
                arrayOf(deckId.toString(), deckId.toString()),
                null,
            ) ?: providerFailure("AnkiDroid manual duplicate lookup returned no cursor")

        cursor.use {
            val fieldsColumn = it.getColumnIndexOrThrow(Note.FLDS)
            val tagsColumn = it.getColumnIndexOrThrow(Note.TAGS)
            while (it.moveToNext()) {
                val rawFields = it.getString(fieldsColumn) ?: continue
                val fields = rawFields.split(FIELD_SEPARATOR)
                if (fields.size < 2) continue

                // My Words contains both normal and reversed Basic notes. Check both possible
                // orientations, but require the complete normalized RU field to match exactly.
                val combinedEnglish = fields.size == CURRENT_FIELD_COUNT &&
                    it.getString(tagsColumn).orEmpty().split(' ').any { tag -> tag.startsWith(TAG_PREFIX) }
                val matches = if (combinedEnglish) {
                    manualOrientationMatches(fields[0], fields[1], expectedEnglish, expectedTranslation)
                } else {
                    manualNoteMatches(fields, expectedEnglish, expectedTranslation)
                }
                if (matches) return true
            }
        }
        return false
    }

    private fun manualNoteMatches(
        fields: List<String>,
        expectedEnglish: Set<String>,
        expectedTranslation: String,
    ): Boolean {
        // Older Ankender notes keep the expression and synonyms in separate fields. Match
        // each field on its own so an expression containing a comma stays intact.
        if (fields.size >= 3 && translationKey(decodeHtml(fields[2])) == expectedTranslation) {
            val english = manualEnglishTokens(fields[0]) + manualEnglishTokens(fields[1])
            if (english.any { it in expectedEnglish }) return true
        }

        // My Words legacy notes use Basic/Basic (optional reversed card): Front and Back can be
        // either orientation, and the English field may itself contain comma/semicolon tokens.
        return manualOrientationMatches(fields[0], fields[1], expectedEnglish, expectedTranslation) ||
            manualOrientationMatches(fields[1], fields[0], expectedEnglish, expectedTranslation)
    }

    private fun manualOrientationMatches(
        englishField: String,
        russianField: String,
        expectedEnglish: Set<String>,
        expectedTranslation: String,
    ): Boolean {
        if (translationKey(decodeHtml(russianField)) != expectedTranslation) return false
        return manualEnglishTokens(englishField).any { it in expectedEnglish }
    }

    private fun manualEnglishTokens(value: String): Set<String> {
        val decoded = decodeHtml(value)
        val values = LinkedHashSet<String>()
        addEnglishToken(values, decoded)
        decoded.split(ENGLISH_LIST_SEPARATOR).forEach { part ->
            // Bracketed annotations and footnotes are intentionally not stripped: matching a
            // phrase inside them would turn a different manual meaning into a false duplicate.
            if (part.contains('[') || part.contains(']') || part.contains('{') || part.contains('}')) return@forEach
            addEnglishToken(values, part)
        }
        return values
    }

    private fun addEnglishToken(values: MutableSet<String>, value: String) {
        englishForms(value).forEach { form ->
            if (form.isNotBlank()) values += form
        }
    }

    private fun englishForms(value: String): Set<String> {
        val normalized = normalizePhrase(value)
        if (normalized.isBlank()) return emptySet()
        val forms = LinkedHashSet<String>()
        forms += normalized
        if (normalized.startsWith("to ")) {
            forms += normalized.removePrefix("to ").trim()
        }
        return forms
    }

    private fun noteFields(card: CardDraft, usage: PreparedUsage?): Array<String> {
        val expression = requireNonBlank(vocabularyLine(card.expression), "expression")
        val translation = requireNonBlank(formatVocabularyTranslation(card.translation), "translation")
        val expressionKey = normalizePhrase(expression)
        val synonyms =
            card.synonyms
                .map { vocabularyLine(normalizeFieldText(it)) }
                .filter { it.isNotBlank() }
                .filter { normalizePhrase(it) != expressionKey }
                .distinctBy { normalizePhrase(it) }
                .take(MAX_SYNONYMS)
        val english = (listOf(expression) + synonyms).joinToString(", ")
        return arrayOf(
            encodeField(english),
            encodeField(translation),
            encodeField(usage?.situation.orEmpty(), allowBlank = true),
            usage?.prompt.orEmpty(),
            usage?.answer.orEmpty(),
        )
    }

    private fun prepareUsage(exercise: com.north0n.ankender.model.UsageExercise?): PreparedUsage? {
        exercise ?: return null
        val sentence = exercise.sentence
        val range = exercise.answerRange() ?: return null
        if (range.first < 0 || range.last < range.first || range.last >= sentence.length) {
            return null
        }
        val answer = sentence.substring(range.first, range.last + 1)
        if (answer.isBlank()) return null
        val situation = normalizeFieldText(exercise.situation).trim()
        if (situation.isBlank()) return null
        return PreparedUsage(
            situation = situation,
            prompt = renderBlank(sentence, range),
            answer = renderHighlight(sentence, range),
        )
    }

    private fun renderBlank(sentence: String, range: IntRange): String {
        val before = encodeField(sentence.substring(0, range.first), allowBlank = true)
        val after = encodeField(sentence.substring(range.last + 1), allowBlank = true)
        return before + ANSWER_BLANK + after
    }

    private fun renderHighlight(sentence: String, range: IntRange): String {
        val before = encodeField(sentence.substring(0, range.first), allowBlank = true)
        val actual = encodeField(sentence.substring(range.first, range.last + 1))
        val after = encodeField(sentence.substring(range.last + 1), allowBlank = true)
        return before + "<mark>" + actual + "</mark>" + after
    }

    private fun identityTag(languages: LanguagePair, card: CardDraft): String {
        val identity =
            JSONArray()
                .put(TAG_VERSION)
                .put(VOCABULARY_TAG_KIND)
                .put(normalizePhrase(languages.source))
                .put(normalizePhrase(languages.target))
                .put(normalizePhrase(card.expression))
                .put(translationKey(card.translation))
        val digest = MessageDigest.getInstance("SHA-256").digest(identity.toString().toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString(separator = "") { byte -> "%02x".format(Locale.ROOT, byte) }
        return "$TAG_PREFIX$hex"
    }

    private fun requireNonBlank(value: String, label: String): String {
        val normalized = normalizeFieldText(value).trim()
        check(normalized.isNotBlank()) { "AnkiDroid $label must not be blank" }
        return normalized
    }

    private fun encodeField(value: String, allowBlank: Boolean = false): String {
        val normalized = normalizeFieldText(value)
        if (!allowBlank) check(normalized.isNotBlank()) { "AnkiDroid card fields must not be blank" }
        return TextUtils.htmlEncode(normalized).replace("\n", "<br>")
    }

    private fun normalizeRendered(value: String): String =
        normalizePhrase(decodeHtml(value))

    private fun translationKey(value: String): String = normalizePhrase(formatVocabularyTranslation(value))

    private fun decodeHtml(value: String): String =
        Html.fromHtml(value, Html.FROM_HTML_MODE_LEGACY).toString()

    private fun normalizePhrase(value: String): String =
        normalizeFieldText(value)
            .trim()
            .replace(WHITESPACE_REGEX, " ")
            .lowercase(Locale.ROOT)

    private fun normalizeFieldText(value: String): String {
        val lineBreaksNormalized =
            Normalizer.normalize(value, Normalizer.Form.NFC)
                .replace("\r\n", "\n")
                .replace('\r', '\n')
        return buildString(lineBreaksNormalized.length) {
            lineBreaksNormalized.forEach { character ->
                if ((character.code in 0..0x1F && character != '\n' && character != '\t') ||
                    character.code == 0x7F
                ) {
                    append(' ')
                } else {
                    append(character)
                }
            }
        }
    }

    private fun isEnglishRussian(languages: LanguagePair): Boolean =
        languages.source.equals("en", ignoreCase = true) &&
            languages.target.equals("ru", ignoreCase = true)

    private fun readBoolean(cursor: Cursor, column: Int): Boolean {
        val raw = cursor.getString(column)?.lowercase(Locale.ROOT)
            ?: fail("AnkiDroid returned a null boolean")
        return when (raw) {
            "1", "true" -> true
            "0", "false" -> false
            else -> fail("AnkiDroid returned an invalid boolean: $raw")
        }
    }

    private fun fail(message: String): Nothing = throw IllegalStateException(message)

    private fun providerFailure(message: String): Nothing = throw ProviderFailure(message)

    private enum class ProviderStatus {
        MISSING,
        PERMISSION_REQUIRED,
        UNSUPPORTED,
        AVAILABLE,
    }

    private enum class ModelValidation {
        VALID,
        MALFORMED,
    }

    private class ProviderFailure(message: String) : IllegalStateException(message)

    private data class DeckRow(val id: Long, val title: String, val isDynamic: Boolean)

    private data class TaggedNote(val id: Long, val modelId: Long, val fields: List<String>)

    private data class CardPlacement(val deckId: Long)

    private data class PreparedUsage(
        val situation: String,
        val prompt: String,
        val answer: String,
    )

    private data class NoteTypeSpec(
        val modelName: String,
        val fields: List<String>,
        val templates: List<TemplateSpec>,
    )

    private data class TemplateSpec(
        val name: String,
        val question: String,
        val answer: String,
    )

    private companion object {
        private const val REQUIRED_PROVIDER_SPEC_VERSION = 2
        private const val FIELD_SEPARATOR = "\u001f"
        private const val TAG_PREFIX = "ankender_v2_"
        private const val TAG_VERSION = "v2"
        private const val VOCABULARY_TAG_KIND = "Vocabulary"
        private const val ANSWER_BLANK = "_____"
        private const val MY_WORDS_DECK_NAME = "My Words"
        private const val LEGACY_VOCABULARY_FIELD_COUNT = 3
        private const val LEGACY_LINKED_FIELD_COUNT = 6
        private const val CURRENT_FIELD_COUNT = 5
        private const val DECK_NOTE_SELECTION = "id IN (SELECT nid FROM cards WHERE did = ? OR odid = ?)"
        private const val TAG_SELECTION = "instr(' ' || trim(tags) || ' ', ?) > 0"
        private const val ENGLISH_SIDE = "{{Expression}}"
        private const val SHOW_QUESTION = "{{FrontSide}}<hr>"
        private val ENGLISH_LIST_SEPARATOR = Regex("[,;]")
        private val WHITESPACE_REGEX = Regex("\\s+")

        private val ANKENDER_MODEL =
            NoteTypeSpec(
                modelName = "Ankender",
                fields = listOf(
                    "Expression",
                    "Translation",
                    "UsageSituation",
                    "UsagePrompt",
                    "UsageAnswer",
                ),
                templates = listOf(
                    TemplateSpec(
                        "Reverse",
                        "{{Translation}}",
                        SHOW_QUESTION + ENGLISH_SIDE,
                    ),
                    TemplateSpec(
                        "Forward",
                        ENGLISH_SIDE,
                        SHOW_QUESTION + "{{Translation}}",
                    ),
                    TemplateSpec(
                        "Usage",
                        "{{#UsagePrompt}}{{UsageSituation}}<br>{{UsagePrompt}}{{/UsagePrompt}}",
                        SHOW_QUESTION + "{{UsageAnswer}}",
                    ),
                ),
            )
    }
}

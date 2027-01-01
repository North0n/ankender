package com.north0n.ankender.data

import android.content.Context
import com.north0n.ankender.model.CardDraft
import com.north0n.ankender.model.MAX_SYNONYMS
import com.north0n.ankender.model.ReadingCard
import com.north0n.ankender.model.ReadingDraft
import com.north0n.ankender.model.ReadingDraftStore
import com.north0n.ankender.model.ReadingInput
import com.north0n.ankender.model.SaveResult
import com.north0n.ankender.model.UsageExercise
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** A single local draft, including acknowledgements of completed AnkiDroid writes. */
class LocalReadingDraftStore(context: Context) : ReadingDraftStore {
    private val preferences = context.getSharedPreferences("reading_draft", Context.MODE_PRIVATE)

    override fun load(): ReadingDraft {
        val json = preferences.getString("draft", null) ?: return ReadingDraft()
        return try {
            decodeReadingDraft(json)
        } catch (_: JSONException) {
            ReadingDraft()
        }
    }

    override fun save(draft: ReadingDraft) {
        preferences.edit().putString("draft", encodeReadingDraft(draft)).apply()
    }
}

internal fun encodeReadingDraft(draft: ReadingDraft): String = JSONObject()
    .put("input", draft.input)
    .put("source", draft.source?.let {
        JSONObject().put("sentence", it.sentence).put("terms", JSONArray(it.terms))
    })
    .put("translation", draft.translation)
    .put("entries", JSONArray(draft.entries.map(::encodeEntry)))
    .put("showingResults", draft.showingResults)
    .toString()

internal fun decodeReadingDraft(text: String): ReadingDraft {
    val obj = JSONObject(text)
    val entries = obj.getJSONArray("entries")
    return ReadingDraft(
        input = obj.getString("input"),
        source = obj.optJSONObject("source")?.let { source ->
            ReadingInput(
                sentence = source.optString("sentence").takeUnless { source.isNull("sentence") },
                terms = readStrings(source.getJSONArray("terms")),
            )
        },
        translation = obj.optString("translation").takeIf { !obj.isNull("translation") },
        entries = List(entries.length()) { decodeEntry(entries.getJSONObject(it)) },
        showingResults = obj.getBoolean("showingResults"),
    )
}

private fun encodeEntry(entry: ReadingCard): JSONObject = JSONObject()
    .put("term", entry.term)
    .put("draft", entry.draft?.let { draft ->
        JSONObject()
            .put("expression", draft.expression)
            .put("translation", draft.translation)
            .put("synonyms", JSONArray(draft.synonyms))
            .put("pronunciations", JSONObject(draft.pronunciations))
            .put("exercise", draft.exercise?.let { exercise ->
                JSONObject()
                    .put("situation", exercise.situation)
                    .put("sentence", exercise.sentence)
                    .put("answer", exercise.answer)
            })
    })
    .put("usageEnabled", entry.usageEnabled)
    .put("saveResult", entry.saveResult?.name)

private fun decodeEntry(entry: JSONObject): ReadingCard = ReadingCard(
    term = entry.getString("term"),
    draft = entry.optJSONObject("draft")?.let { draft ->
        val expression = draft.getString("expression")
        val synonyms = readStrings(draft.getJSONArray("synonyms")).take(MAX_SYNONYMS)
        CardDraft(
            expression = expression,
            translation = draft.getString("translation"),
            synonyms = synonyms,
            // Keep unfinished edits until the learner saves the card.
            pronunciations = draft.readPronunciations(expression, synonyms) { it },
            exercise = draft.optJSONObject("exercise")?.let {
                UsageExercise(
                    situation = it.getString("situation"),
                    sentence = it.getString("sentence"),
                    answer = it.getString("answer"),
                )
            },
        )
    },
    usageEnabled = entry.getBoolean("usageEnabled"),
    saveResult = readSaveResult(entry.optString("saveResult"))
        ?: readSaveResult(entry.optString("vocabularySave")),
)

private fun readStrings(array: JSONArray): List<String> = List(array.length()) { array.getString(it) }

private fun readSaveResult(value: String): SaveResult? = SaveResult.entries.firstOrNull { it.name == value }

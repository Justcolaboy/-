package com.justcolaboy.boardnote.data

import android.content.Context
import com.justcolaboy.boardnote.data.model.ResultDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

class MockResultRepository(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun load(): ResultDocument = withContext(Dispatchers.IO) {
        val raw = context.assets.open(ASSET_NAME).bufferedReader().use { it.readText() }
        json.decodeFromString<ResultDocument>(raw)
    }

    private companion object {
        const val ASSET_NAME = "result_v0.1.json"
    }
}
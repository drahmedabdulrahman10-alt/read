package com.example.data.seed

import android.content.Context
import com.example.domain.model.StoryText
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

class SeedRepository(
    private val context: Context,
    private val moshi: Moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
) {
    private val cachedTexts: List<StoryText> by lazy { loadFromAssets() }

    fun getAllTexts(): List<StoryText> = cachedTexts

    fun getTextById(id: String): StoryText? = cachedTexts.firstOrNull { it.id == id }

    fun getTextsForLevel(level: Int): List<StoryText> = cachedTexts.filter { it.level == level }

    private fun loadFromAssets(): List<StoryText> {
        val json = context.assets.open("seed_texts.json").bufferedReader(Charsets.UTF_8).use {
            it.readText()
        }
        val listType = Types.newParameterizedType(List::class.java, StoryText::class.java)
        val adapter = moshi.adapter<List<StoryText>>(listType)
        return adapter.fromJson(json).orEmpty()
    }
}

package net.pakutoma.jasmine.ime_service.di

import net.pakutoma.jasmine.converter.engine.KanaKanjiEngine
import net.pakutoma.jasmine.dictionary_override.DictionaryBinaryReader
import net.pakutoma.jasmine.repository.UserDictionaryRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@EntryPoint
@InstallIn(SingletonComponent::class)
interface KanaKanjiEngineEntryPoint {
    fun kanaKanjiEngine(): KanaKanjiEngine
    fun userDictionaryRepository(): UserDictionaryRepository
    fun dictionaryBinaryReader(): DictionaryBinaryReader
}

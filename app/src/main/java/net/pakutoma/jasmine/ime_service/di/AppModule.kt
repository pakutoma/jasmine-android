package net.pakutoma.jasmine.ime_service.di

import android.content.Context
import android.content.Context.INPUT_METHOD_SERVICE
import android.view.inputmethod.InputMethodManager
import androidx.room.Room
import net.pakutoma.jasmine.Louds.LOUDS
import net.pakutoma.jasmine.Louds.with_term_id.LOUDSWithTermId
import net.pakutoma.jasmine.dictionary.TokenArray
import net.pakutoma.jasmine.clicked_symbol.database.ClickedSymbolDao
import net.pakutoma.jasmine.converter.bitset.SuccinctBitVector
import net.pakutoma.jasmine.converter.engine.EnglishEngine
import net.pakutoma.jasmine.converter.engine.KanaKanjiEngine
import net.pakutoma.jasmine.converter.engine.LatticeSymbolDictionary
import net.pakutoma.jasmine.converter.graph.GraphBuilder
import net.pakutoma.jasmine.converter.mozc.MozcNodeAttributeTableReader
import net.pakutoma.jasmine.converter.mozc.MozcSegmenter
import net.pakutoma.jasmine.converter.mozc.MozcSegmenterDataReader
import net.pakutoma.jasmine.converter.path_algorithm.FindPath
import net.pakutoma.jasmine.custom_romaji.database.RomajiMapDao
import net.pakutoma.jasmine.database.AppDatabase
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_10_11
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_11_12
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_12_13
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_13_14
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_14_15
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_15_16
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_16_17
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_17_18
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_18_19
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_19_20
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_1_2
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_20_21
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_21_22
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_22_23
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_23_24
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_24_25
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_25_26
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_26_27
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_27_28
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_28_29
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_29_30
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_30_31
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_31_32
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_32_33
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_33_34
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_34_35
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_35_36
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_36_37
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_37_38
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_38_39
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_39_40
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_40_41
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_41_42
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_42_43
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_43_44
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_44_45
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_45_46
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_46_47
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_47_48
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_48_49
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_49_50
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_50_51
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_51_52
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_52_53
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_53_54
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_2_3
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_3_4
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_4_5
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_5_6
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_6_7
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_7_8
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_8_9
import net.pakutoma.jasmine.database.AppDatabase.Companion.MIGRATION_9_10
import net.pakutoma.jasmine.dictionary_override.DictionaryBinaryReader
import net.pakutoma.jasmine.dictionary_override.DictionaryCategory
import net.pakutoma.jasmine.dictionary_override.DictionaryCategoryLoadState
import net.pakutoma.jasmine.dictionary_override.DictionaryFileKey
import net.pakutoma.jasmine.converter.ConnectionMatrix
import net.pakutoma.jasmine.ime_service.clipboard.ClipboardUtil
import net.pakutoma.jasmine.ime_service.models.PressedKeyStatus
import net.pakutoma.jasmine.learning.database.LearnDao
import net.pakutoma.jasmine.ng_word.database.NgWordDao
import net.pakutoma.jasmine.physical_keyboard.shortcut.database.PhysicalKeyboardShortcutDao
import net.pakutoma.jasmine.repository.RomajiMapRepository
import net.pakutoma.jasmine.setting_activity.AppPreference
import net.pakutoma.jasmine.user_dictionary.database.UserWordDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import timber.log.Timber
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Singleton
    @Provides
    fun providesLearnDatabase(
        @ApplicationContext context: Context
    ) = Room
        .databaseBuilder(
            context,
            AppDatabase::class.java,
            "learn_database"
        )
        .addMigrations(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5,
            MIGRATION_5_6,
            MIGRATION_6_7,
            MIGRATION_7_8,
            MIGRATION_8_9,
            MIGRATION_9_10,
            MIGRATION_10_11,
            MIGRATION_11_12,
            MIGRATION_12_13,
            MIGRATION_13_14,
            MIGRATION_14_15,
            MIGRATION_15_16,
            MIGRATION_16_17,
            MIGRATION_17_18,
            MIGRATION_18_19,
            MIGRATION_19_20,
            MIGRATION_20_21,
            MIGRATION_21_22,
            MIGRATION_22_23,
            MIGRATION_23_24,
            MIGRATION_24_25,
            MIGRATION_25_26,
            MIGRATION_26_27,
            MIGRATION_27_28,
            MIGRATION_28_29,
            MIGRATION_29_30,
            MIGRATION_30_31,
            MIGRATION_31_32,
            MIGRATION_32_33,
            MIGRATION_33_34,
            MIGRATION_34_35,
            MIGRATION_35_36,
            MIGRATION_36_37,
            MIGRATION_37_38,
            MIGRATION_38_39,
            MIGRATION_39_40,
            MIGRATION_40_41,
            MIGRATION_41_42,
            MIGRATION_42_43,
            MIGRATION_43_44,
            MIGRATION_44_45,
            MIGRATION_45_46,
            MIGRATION_46_47,
            MIGRATION_47_48,
            MIGRATION_48_49,
            MIGRATION_49_50,
            MIGRATION_50_51,
            MIGRATION_51_52,
            MIGRATION_52_53,
            MIGRATION_53_54,
        )
        .build()

    @Singleton
    @Provides
    fun providesLearnDao(db: AppDatabase): LearnDao = db.learnDao()

    @Singleton
    @Provides
    fun provideClickedSymbolDao(db: AppDatabase): ClickedSymbolDao = db.clickedSymbolDao()

    @Singleton
    @Provides
    fun provideUserWordDao(db: AppDatabase): UserWordDao = db.userWordDao()

    @Singleton
    @Provides
    fun providesRomajiMapDao(db: AppDatabase): RomajiMapDao = db.romajiMapDao()

    @Singleton
    @Provides
    fun providesNgWordDao(db: AppDatabase): NgWordDao = db.ngWordDao()

    @Singleton
    @Provides
    fun providesPhysicalKeyboardShortcutDao(db: AppDatabase): PhysicalKeyboardShortcutDao =
        db.physicalKeyboardShortcutDao()

    @Singleton
    @Provides
    fun provideActiveRomajiMapFlow(repository: RomajiMapRepository): Flow<Map<String, Pair<String, Int>>> {
        return repository.getActiveMap()
            .map { entity ->
                val mapData = entity?.mapData
                if (mapData.isNullOrEmpty()) repository.getDefaultMapData() else mapData
            }
    }

    @Singleton
    @Provides
    fun providesPreference(@ApplicationContext context: Context): AppPreference {
        return AppPreference.apply {
            init(context)
        }
    }

    @Singleton
    @Provides
    fun providesClipboardUtil(@ApplicationContext context: Context): ClipboardUtil =
        ClipboardUtil(context)

    @Singleton
    @Provides
    @ConnectionIds
    fun provideConnectionMatrix(reader: DictionaryBinaryReader): ConnectionMatrix.CostTable {
        return reader.loadConnectionMatrix(DictionaryFileKey.CONNECTION_ID)
    }

    @SystemTangoTrie
    @Singleton
    @Provides
    fun provideTangoTrie(reader: DictionaryBinaryReader): LOUDS {
        return reader.loadLouds(DictionaryFileKey.SYSTEM_TANGO)
    }

    @SystemYomiTrie
    @Singleton
    @Provides
    fun provideYomiTrie(reader: DictionaryBinaryReader): LOUDSWithTermId {
        return reader.loadLoudsWithTermId(DictionaryFileKey.SYSTEM_YOMI)
    }

    @SystemTokenArray
    @Singleton
    @Provides
    fun providesTokenArray(reader: DictionaryBinaryReader): TokenArray {
        return reader.loadTokenArray(DictionaryFileKey.SYSTEM_TOKEN)
    }

    @Singleton
    @Provides
    @SystemSuccinctBitVectorLBSYomi
    fun provideSuccinctBitVectorLBSYomi(
        @SystemYomiTrie yomiTrie: LOUDSWithTermId,
        reader: DictionaryBinaryReader,
    ): SuccinctBitVector = reader.loadSystemYomiLbsIndex(yomiTrie)

    @Singleton
    @Provides
    @SystemSuccinctBitVectorIsLeafYomi
    fun provideSuccinctBitVectorIsLeaf(
        @SystemYomiTrie yomiTrie: LOUDSWithTermId,
        reader: DictionaryBinaryReader,
    ): SuccinctBitVector = reader.loadSystemYomiLeafIndex(yomiTrie)

    @Singleton
    @Provides
    @SystemSuccinctBitVectorTokenArray
    fun provideSystemSuccinctBitVectorTokenArray(
        @SystemTokenArray tokenArray: TokenArray,
        reader: DictionaryBinaryReader,
    ): SuccinctBitVector = reader.loadSystemTokenIndex(tokenArray)

    @Singleton
    @Provides
    @SystemSuccinctBitVectorTangoLBS
    fun provideSystemSuccinctBitVectorTangoLBS(
        @SystemTangoTrie tangoTrie: LOUDS,
        reader: DictionaryBinaryReader,
    ): SuccinctBitVector = reader.loadSystemTangoLbsIndex(tangoTrie)


    @SingleKanjiTangoTrie
    @Singleton
    @Provides
    fun provideSingleKanjiTangoTrie(reader: DictionaryBinaryReader): LOUDS {
        return reader.loadLouds(DictionaryFileKey.SINGLE_KANJI_TANGO)
    }

    @SingleKanjiYomiTrie
    @Singleton
    @Provides
    fun provideSingleKanjiYomiTrie(reader: DictionaryBinaryReader): LOUDSWithTermId {
        return reader.loadLoudsWithTermId(DictionaryFileKey.SINGLE_KANJI_YOMI)
    }

    @SingleKanjiTokenArray
    @Singleton
    @Provides
    fun providesSingleKanjiTokenArray(reader: DictionaryBinaryReader): TokenArray {
        return reader.loadTokenArray(DictionaryFileKey.SINGLE_KANJI_TOKEN)
    }

    @Singleton
    @Provides
    @SingleKanjiSuccinctBitVectorLBSYomi
    fun provideSingleKanjiSuccinctBitVectorLBSYomi(@SingleKanjiYomiTrie yomiTrie: LOUDSWithTermId, reader: DictionaryBinaryReader): SuccinctBitVector =
        reader.loadYomiLbsIndex(DictionaryFileKey.SINGLE_KANJI_YOMI, yomiTrie)

    @Singleton
    @Provides
    @SingleKanjiSuccinctBitVectorIsLeafYomi
    fun provideSingleKanjiSuccinctBitVectorIsLeafYomi(@SingleKanjiYomiTrie yomiTrie: LOUDSWithTermId, reader: DictionaryBinaryReader): SuccinctBitVector =
        reader.loadYomiLeafIndex(DictionaryFileKey.SINGLE_KANJI_YOMI, yomiTrie)

    @Singleton
    @Provides
    @SingleKanjiSuccinctBitVectorTokenArray
    fun provideSingleKanjiSuccinctBitVectorTokenArray(@SingleKanjiTokenArray tokenArray: TokenArray, reader: DictionaryBinaryReader): SuccinctBitVector =
        reader.loadTokenIndex(DictionaryFileKey.SINGLE_KANJI_TOKEN, tokenArray)

    @Singleton
    @Provides
    @SingleKanjiSuccinctBitVectorTangoLBS
    fun provideSSingleKanjiSuccinctBitVectorTangoLBS(@SingleKanjiTangoTrie tangoTrie: LOUDS, reader: DictionaryBinaryReader): SuccinctBitVector =
        reader.loadTangoLbsIndex(DictionaryFileKey.SINGLE_KANJI_TANGO, tangoTrie)

    @EmojiTangoTrie
    @Singleton
    @Provides
    fun provideEmojiTangoTrie(reader: DictionaryBinaryReader): LOUDS {
        return reader.loadLouds(DictionaryFileKey.EMOJI_TANGO)
    }

    @EmojiYomiTrie
    @Singleton
    @Provides
    fun provideEmojiYomiTrie(reader: DictionaryBinaryReader): LOUDSWithTermId {
        return reader.loadLoudsWithTermId(DictionaryFileKey.EMOJI_YOMI)
    }

    @EmojiTokenArray
    @Singleton
    @Provides
    fun providesEmojiTokenArray(reader: DictionaryBinaryReader): TokenArray {
        return reader.loadTokenArray(DictionaryFileKey.EMOJI_TOKEN)
    }

    @Singleton
    @Provides
    @EmojiSuccinctBitVectorLBSYomi
    fun provideEmojiSuccinctBitVectorLBSYomi(@EmojiYomiTrie yomiTrie: LOUDSWithTermId, reader: DictionaryBinaryReader): SuccinctBitVector =
        reader.loadYomiLbsIndex(DictionaryFileKey.EMOJI_YOMI, yomiTrie)

    @Singleton
    @Provides
    @EmojiSuccinctBitVectorIsLeafYomi
    fun provideEmojiSuccinctBitVectorIsLeafYomi(@EmojiYomiTrie yomiTrie: LOUDSWithTermId, reader: DictionaryBinaryReader): SuccinctBitVector =
        reader.loadYomiLeafIndex(DictionaryFileKey.EMOJI_YOMI, yomiTrie)

    @Singleton
    @Provides
    @EmojiSuccinctBitVectorTokenArray
    fun provideEmojiSuccinctBitVectorTokenArray(@EmojiTokenArray tokenArray: TokenArray, reader: DictionaryBinaryReader): SuccinctBitVector =
        reader.loadTokenIndex(DictionaryFileKey.EMOJI_TOKEN, tokenArray)

    @Singleton
    @Provides
    @EmojiSuccinctBitVectorTangoLBS
    fun provideEmojiSuccinctBitVectorTangoLBS(@EmojiTangoTrie tangoTrie: LOUDS, reader: DictionaryBinaryReader): SuccinctBitVector =
        reader.loadTangoLbsIndex(DictionaryFileKey.EMOJI_TANGO, tangoTrie)

    @EmoticonTangoTrie
    @Singleton
    @Provides
    fun provideEmoticonTangoTrie(reader: DictionaryBinaryReader): LOUDS {
        return reader.loadLouds(DictionaryFileKey.EMOTICON_TANGO)
    }

    @EmoticonYomiTrie
    @Singleton
    @Provides
    fun provideEmoticonYomiTrie(reader: DictionaryBinaryReader): LOUDSWithTermId {
        return reader.loadLoudsWithTermId(DictionaryFileKey.EMOTICON_YOMI)
    }

    @EmoticonTokenArray
    @Singleton
    @Provides
    fun providesEmoticonTokenArray(reader: DictionaryBinaryReader): TokenArray {
        return reader.loadTokenArray(DictionaryFileKey.EMOTICON_TOKEN)
    }

    @Singleton
    @Provides
    @EmoticonSuccinctBitVectorLBSYomi
    fun provideEmoticonSuccinctBitVectorLBSYomi(@EmoticonYomiTrie yomiTrie: LOUDSWithTermId, reader: DictionaryBinaryReader): SuccinctBitVector =
        reader.loadYomiLbsIndex(DictionaryFileKey.EMOTICON_YOMI, yomiTrie)

    @Singleton
    @Provides
    @EmoticonSuccinctBitVectorIsLeafYomi
    fun provideEmoticonSuccinctBitVectorIsLeafYomi(@EmoticonYomiTrie yomiTrie: LOUDSWithTermId, reader: DictionaryBinaryReader): SuccinctBitVector =
        reader.loadYomiLeafIndex(DictionaryFileKey.EMOTICON_YOMI, yomiTrie)

    @Singleton
    @Provides
    @EmoticonSuccinctBitVectorTokenArray
    fun provideEmoticonSuccinctBitVectorTokenArray(@EmoticonTokenArray tokenArray: TokenArray, reader: DictionaryBinaryReader): SuccinctBitVector =
        reader.loadTokenIndex(DictionaryFileKey.EMOTICON_TOKEN, tokenArray)

    @Singleton
    @Provides
    @EmoticonSuccinctBitVectorTangoLBS
    fun provideEmoticonSuccinctBitVectorTangoLBS(@EmoticonTangoTrie tangoTrie: LOUDS, reader: DictionaryBinaryReader): SuccinctBitVector =
        reader.loadTangoLbsIndex(DictionaryFileKey.EMOTICON_TANGO, tangoTrie)

    @SymbolTangoTrie
    @Singleton
    @Provides
    fun provideSymbolTangoTrie(reader: DictionaryBinaryReader): LOUDS {
        return reader.loadLouds(DictionaryFileKey.SYMBOL_TANGO)
    }

    @SymbolYomiTrie
    @Singleton
    @Provides
    fun provideSymbolYomiTrie(reader: DictionaryBinaryReader): LOUDSWithTermId {
        return reader.loadLoudsWithTermId(DictionaryFileKey.SYMBOL_YOMI)
    }

    @SymbolTokenArray
    @Singleton
    @Provides
    fun providesSymbolTokenArray(reader: DictionaryBinaryReader): TokenArray {
        return reader.loadTokenArray(DictionaryFileKey.SYMBOL_TOKEN)
    }

    @Singleton
    @Provides
    @SymbolSuccinctBitVectorLBSYomi
    fun provideSymbolSuccinctBitVectorLBSYomi(@SymbolYomiTrie yomiTrie: LOUDSWithTermId, reader: DictionaryBinaryReader): SuccinctBitVector =
        reader.loadYomiLbsIndex(DictionaryFileKey.SYMBOL_YOMI, yomiTrie)

    @Singleton
    @Provides
    @SymbolSuccinctBitVectorIsLeafYomi
    fun provideSymbolSuccinctBitVectorIsLeafYomi(@SymbolYomiTrie yomiTrie: LOUDSWithTermId, reader: DictionaryBinaryReader): SuccinctBitVector =
        reader.loadYomiLeafIndex(DictionaryFileKey.SYMBOL_YOMI, yomiTrie)

    @Singleton
    @Provides
    @SymbolSuccinctBitVectorTokenArray
    fun provideSymbolSuccinctBitVectorTokenArray(@SymbolTokenArray tokenArray: TokenArray, reader: DictionaryBinaryReader): SuccinctBitVector =
        reader.loadTokenIndex(DictionaryFileKey.SYMBOL_TOKEN, tokenArray)

    @Singleton
    @Provides
    @SymbolSuccinctBitVectorTangoLBS
    fun provideSymbolSuccinctBitVectorTangoLBS(@SymbolTangoTrie tangoTrie: LOUDS, reader: DictionaryBinaryReader): SuccinctBitVector =
        reader.loadTangoLbsIndex(DictionaryFileKey.SYMBOL_TANGO, tangoTrie)


    @ReadingCorrectionTangoTrie
    @Singleton
    @Provides
    fun provideReadingCorrectionTangoTrie(reader: DictionaryBinaryReader): LOUDS {
        return reader.loadLouds(DictionaryFileKey.READING_CORRECTION_TANGO)
    }

    @ReadingCorrectionYomiTrie
    @Singleton
    @Provides
    fun provideReadingCorrectionYomiTrie(reader: DictionaryBinaryReader): LOUDSWithTermId {
        return reader.loadLoudsWithTermId(DictionaryFileKey.READING_CORRECTION_YOMI)
    }

    @ReadingCorrectionTokenArray
    @Singleton
    @Provides
    fun providesReadingCorrectionTokenArray(reader: DictionaryBinaryReader): TokenArray {
        return reader.loadTokenArray(DictionaryFileKey.READING_CORRECTION_TOKEN)
    }

    @Singleton
    @Provides
    @ReadingCorrectionSuccinctBitVectorLBSYomi
    fun provideReadingCorrectionSuccinctBitVectorLBSYomi(@ReadingCorrectionYomiTrie yomiTrie: LOUDSWithTermId, reader: DictionaryBinaryReader): SuccinctBitVector =
        reader.loadYomiLbsIndex(DictionaryFileKey.READING_CORRECTION_YOMI, yomiTrie)

    @Singleton
    @Provides
    @ReadingCorrectionSuccinctBitVectorIsLeafYomi
    fun provideReadingCorrectionSuccinctBitVectorIsLeafYomi(@ReadingCorrectionYomiTrie yomiTrie: LOUDSWithTermId, reader: DictionaryBinaryReader): SuccinctBitVector =
        reader.loadYomiLeafIndex(DictionaryFileKey.READING_CORRECTION_YOMI, yomiTrie)

    @Singleton
    @Provides
    @ReadingCorrectionSuccinctBitVectorTokenArray
    fun provideReadingCorrectionSuccinctBitVectorTokenArray(@ReadingCorrectionTokenArray tokenArray: TokenArray, reader: DictionaryBinaryReader): SuccinctBitVector =
        reader.loadTokenIndex(DictionaryFileKey.READING_CORRECTION_TOKEN, tokenArray)

    @Singleton
    @Provides
    @ReadingCorrectionSuccinctBitVectorTangoLBS
    fun provideReadingCorrectionSuccinctBitVectorTangoLBS(@ReadingCorrectionTangoTrie tangoTrie: LOUDS, reader: DictionaryBinaryReader): SuccinctBitVector =
        reader.loadTangoLbsIndex(DictionaryFileKey.READING_CORRECTION_TANGO, tangoTrie)

    @Singleton
    @Provides
    fun provideKanaKanjiHenkanEngine(
        @ConnectionIds connectionMatrix: ConnectionMatrix.CostTable,

        @SystemTangoTrie systemTangoTrie: LOUDS,
        @SystemYomiTrie systemYomiTrie: LOUDSWithTermId,
        @SystemTokenArray systemTokenArray: TokenArray,
        @SystemSuccinctBitVectorLBSYomi systemSuccinctBitVectorLBSYomi: SuccinctBitVector,
        @SystemSuccinctBitVectorIsLeafYomi systemSuccinctBitVectorIsLeafYomi: SuccinctBitVector,
        @SystemSuccinctBitVectorTokenArray systemSuccinctBitVectorTokenArray: SuccinctBitVector,
        @SystemSuccinctBitVectorTangoLBS systemSuccinctBitVectorTangoLBS: SuccinctBitVector,

        @SingleKanjiTangoTrie singleKanjiTangoTrie: LOUDS,
        @SingleKanjiYomiTrie singleKanjiYomiTrie: LOUDSWithTermId,
        @SingleKanjiTokenArray singleKanjiTokenArray: TokenArray,
        @SingleKanjiSuccinctBitVectorLBSYomi singleKanjiSuccinctBitVectorLBSYomi: SuccinctBitVector,
        @SingleKanjiSuccinctBitVectorIsLeafYomi singleKanjiSuccinctBitVectorIsLeafYomi: SuccinctBitVector,
        @SingleKanjiSuccinctBitVectorTokenArray singleKanjiSuccinctBitVectorTokenArray: SuccinctBitVector,
        @SingleKanjiSuccinctBitVectorTangoLBS singleKanjiSuccinctBitVectorTangoLBS: SuccinctBitVector,

        @EmojiTangoTrie emojiTangoTrie: LOUDS,
        @EmojiYomiTrie emojiYomiTrie: LOUDSWithTermId,
        @EmojiTokenArray emojiTokenArray: TokenArray,
        @EmojiSuccinctBitVectorLBSYomi emojiSuccinctBitVectorLBSYomi: SuccinctBitVector,
        @EmojiSuccinctBitVectorIsLeafYomi emojiSuccinctBitVectorIsLeafYomi: SuccinctBitVector,
        @EmojiSuccinctBitVectorTokenArray emojiSuccinctBitVectorTokenArray: SuccinctBitVector,
        @EmojiSuccinctBitVectorTangoLBS emojiSuccinctBitVectorTangoLBS: SuccinctBitVector,

        @EmoticonTangoTrie emoticonTangoTrie: LOUDS,
        @EmoticonYomiTrie emoticonYomiTrie: LOUDSWithTermId,
        @EmoticonTokenArray emoticonTokenArray: TokenArray,
        @EmoticonSuccinctBitVectorLBSYomi emoticonSuccinctBitVectorLBSYomi: SuccinctBitVector,
        @EmoticonSuccinctBitVectorIsLeafYomi emoticonSuccinctBitVectorIsLeafYomi: SuccinctBitVector,
        @EmoticonSuccinctBitVectorTokenArray emoticonSuccinctBitVectorTokenArray: SuccinctBitVector,
        @EmoticonSuccinctBitVectorTangoLBS emoticonSuccinctBitVectorTangoLBS: SuccinctBitVector,

        @SymbolTangoTrie symbolTangoTrie: LOUDS,
        @SymbolYomiTrie symbolYomiTrie: LOUDSWithTermId,
        @SymbolTokenArray symbolTokenArray: TokenArray,
        @SymbolSuccinctBitVectorLBSYomi symbolSuccinctBitVectorLBSYomi: SuccinctBitVector,
        @SymbolSuccinctBitVectorIsLeafYomi symbolSuccinctBitVectorIsLeafYomi: SuccinctBitVector,
        @SymbolSuccinctBitVectorTokenArray symbolSuccinctBitVectorTokenArray: SuccinctBitVector,
        @SymbolSuccinctBitVectorTangoLBS symbolSuccinctBitVectorTangoLBS: SuccinctBitVector,

        @ReadingCorrectionTangoTrie readingCorrectionTangoTrie: LOUDS,
        @ReadingCorrectionYomiTrie readingCorrectionYomiTrie: LOUDSWithTermId,
        @ReadingCorrectionTokenArray readingCorrectionTokenArray: TokenArray,
        @ReadingCorrectionSuccinctBitVectorLBSYomi readingCorrectionSuccinctBitVectorLBSYomi: SuccinctBitVector,
        @ReadingCorrectionSuccinctBitVectorIsLeafYomi readingCorrectionSuccinctBitVectorIsLeafYomi: SuccinctBitVector,
        @ReadingCorrectionSuccinctBitVectorTokenArray readingCorrectionSuccinctBitVectorTokenArray: SuccinctBitVector,
        @ReadingCorrectionSuccinctBitVectorTangoLBS readingCorrectionSuccinctBitVectorTangoLBS: SuccinctBitVector,

        englishEngine: EnglishEngine,
        dictionaryBinaryReader: DictionaryBinaryReader,
        @ApplicationContext context: Context,
    ): KanaKanjiEngine {
        val kanaKanjiEngine = KanaKanjiEngine()
        val graphBuilder = GraphBuilder()
        val findPath = FindPath()
        val bundledMozcDictionaryActive =
            dictionaryBinaryReader.resolveCategoryLoadState(DictionaryCategory.SYSTEM) == DictionaryCategoryLoadState.Bundled
        val mozcSegmenter = if (bundledMozcDictionaryActive) {
            runCatching {
                context.assets.open("mozc/segmenter.dat").use { input ->
                    MozcSegmenter(MozcSegmenterDataReader().read(input))
                }
            }.onFailure {
                Timber.w(it, "Mozc segmenter asset is unavailable. Falling back to legacy conversion path.")
            }.getOrNull()
        } else {
            null
        }
        val mozcNodeAttributeTable = if (bundledMozcDictionaryActive) {
            runCatching {
                context.assets.open("mozc/node_attribute_by_lid.dat").use { input ->
                    MozcNodeAttributeTableReader().read(input)
                }
            }.onFailure {
                Timber.w(it, "Mozc node attribute asset is unavailable. Falling back to legacy conversion path.")
            }.getOrNull()
        } else {
            null
        }

        kanaKanjiEngine.buildEngine(
            graphBuilder = graphBuilder,
            findPath = findPath,
            connectionMatrix = connectionMatrix,

            systemTangoTrie = systemTangoTrie,
            systemYomiTrie = systemYomiTrie,
            systemTokenArray = systemTokenArray,
            systemSuccinctBitVectorLBSYomi = systemSuccinctBitVectorLBSYomi,
            systemSuccinctBitVectorIsLeafYomi = systemSuccinctBitVectorIsLeafYomi,
            systemSuccinctBitVectorTokenArray = systemSuccinctBitVectorTokenArray,
            systemSuccinctBitVectorTangoLBS = systemSuccinctBitVectorTangoLBS,

            singleKanjiTangoTrie = singleKanjiTangoTrie,
            singleKanjiYomiTrie = singleKanjiYomiTrie,
            singleKanjiTokenArray = singleKanjiTokenArray,
            singleKanjiSuccinctBitVectorLBSYomi = singleKanjiSuccinctBitVectorLBSYomi,
            singleKanjiSuccinctBitVectorIsLeafYomi = singleKanjiSuccinctBitVectorIsLeafYomi,
            singleKanjiSuccinctBitVectorTokenArray = singleKanjiSuccinctBitVectorTokenArray,
            singleKanjiSuccinctBitVectorTangoLBS = singleKanjiSuccinctBitVectorTangoLBS,

            emojiTangoTrie = emojiTangoTrie,
            emojiYomiTrie = emojiYomiTrie,
            emojiTokenArray = emojiTokenArray,
            emojiSuccinctBitVectorLBSYomi = emojiSuccinctBitVectorLBSYomi,
            emojiSuccinctBitVectorIsLeafYomi = emojiSuccinctBitVectorIsLeafYomi,
            emojiSuccinctBitVectorTokenArray = emojiSuccinctBitVectorTokenArray,
            emojiSuccinctBitVectorTangoLBS = emojiSuccinctBitVectorTangoLBS,

            emoticonTangoTrie = emoticonTangoTrie,
            emoticonYomiTrie = emoticonYomiTrie,
            emoticonTokenArray = emoticonTokenArray,
            emoticonSuccinctBitVectorLBSYomi = emoticonSuccinctBitVectorLBSYomi,
            emoticonSuccinctBitVectorIsLeafYomi = emoticonSuccinctBitVectorIsLeafYomi,
            emoticonSuccinctBitVectorTokenArray = emoticonSuccinctBitVectorTokenArray,
            emoticonSuccinctBitVectorTangoLBS = emoticonSuccinctBitVectorTangoLBS,

            symbolTangoTrie = symbolTangoTrie,
            symbolYomiTrie = symbolYomiTrie,
            symbolTokenArray = symbolTokenArray,
            symbolSuccinctBitVectorLBSYomi = symbolSuccinctBitVectorLBSYomi,
            symbolSuccinctBitVectorIsLeafYomi = symbolSuccinctBitVectorIsLeafYomi,
            symbolSuccinctBitVectorTokenArray = symbolSuccinctBitVectorTokenArray,
            symbolSuccinctBitVectorTangoLBS = symbolSuccinctBitVectorTangoLBS,

            latticeSymbolDictionary = LatticeSymbolDictionary.load(context.assets::open),

            readingCorrectionTangoTrie = readingCorrectionTangoTrie,
            readingCorrectionYomiTrie = readingCorrectionYomiTrie,
            readingCorrectionTokenArray = readingCorrectionTokenArray,
            readingCorrectionSuccinctBitVectorLBSYomi = readingCorrectionSuccinctBitVectorLBSYomi,
            readingCorrectionSuccinctBitVectorIsLeafYomi = readingCorrectionSuccinctBitVectorIsLeafYomi,
            readingCorrectionSuccinctBitVectorTokenArray = readingCorrectionSuccinctBitVectorTokenArray,
            readingCorrectionSuccinctBitVectorTangoLBS = readingCorrectionSuccinctBitVectorTangoLBS,

            engineEngine = englishEngine,
            mozcSegmenter = mozcSegmenter,
            mozcNodeAttributeTable = mozcNodeAttributeTable,
            mozcDictionaryActive = bundledMozcDictionaryActive &&
                mozcSegmenter != null &&
                mozcNodeAttributeTable != null,
        )
        kanaKanjiEngine.setDictionaryBinaryReader(dictionaryBinaryReader)

        return kanaKanjiEngine
    }

    @Singleton
    @Provides
    fun providePressedKeyStatus(): PressedKeyStatus = PressedKeyStatus()

    @Singleton
    @Provides
    fun providesInputManager(@ApplicationContext context: Context): InputMethodManager =
        context.getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager

    @Provides
    @Singleton
    @EnglishReadingLOUDS
    fun provideEnglishReadingLOUDS(reader: DictionaryBinaryReader): net.pakutoma.jasmine.converter.english.louds.louds_with_term_id.LOUDSWithTermId {
        return reader.loadEnglishReading(DictionaryFileKey.ENGLISH_READING)
    }

    @EnglishWordLOUDS
    @Singleton
    @Provides
    fun provideEnglishWordLOUDS(reader: DictionaryBinaryReader): net.pakutoma.jasmine.converter.english.louds.LOUDS {
        return reader.loadEnglishWord(DictionaryFileKey.ENGLISH_WORD)
    }

    @Provides
    @Singleton
    @EnglishTokenArray
    fun provideEnglishTokenArray(reader: DictionaryBinaryReader): net.pakutoma.jasmine.converter.english.tokenArray.TokenArray {
        return reader.loadEnglishToken(DictionaryFileKey.ENGLISH_TOKEN)
    }

    @Singleton
    @Provides
    fun providesEnglishEngine(
        reader: DictionaryBinaryReader,
    ): EnglishEngine {
        return EnglishEngine().apply { configureLazyDictionaryLoading(reader) }
    }

    @Singleton
    @Provides
    @EnglishSuccinctBitVectorLBSReading
    fun provideEnglishSuccinctBitVectorLBS(@EnglishReadingLOUDS englishLOUDS: net.pakutoma.jasmine.converter.english.louds.louds_with_term_id.LOUDSWithTermId, reader: DictionaryBinaryReader): SuccinctBitVector {
        return reader.loadEnglishReadingLbsIndex(englishLOUDS)
    }

    @Singleton
    @Provides
    @EnglishSuccinctBitVectorReadingIsLeaf
    fun provideEnglishSuccinctBitVectorIsLeaf(@EnglishReadingLOUDS englishLOUDS: net.pakutoma.jasmine.converter.english.louds.louds_with_term_id.LOUDSWithTermId, reader: DictionaryBinaryReader): SuccinctBitVector {
        return reader.loadEnglishReadingLeafIndex(englishLOUDS)
    }

    @Singleton
    @Provides
    @EnglishSuccinctBitVectorLBSWord
    fun provideEnglishSuccinctBitVectorWord(@EnglishWordLOUDS englishLOUDS: net.pakutoma.jasmine.converter.english.louds.LOUDS, reader: DictionaryBinaryReader): SuccinctBitVector {
        return reader.loadEnglishWordLbsIndex(englishLOUDS)
    }

    @Singleton
    @Provides
    @EnglishSuccinctBitVectorTokenArray
    fun provideEnglishSuccinctBitVectorTokenArray(@EnglishTokenArray englishTokenArray: net.pakutoma.jasmine.converter.english.tokenArray.TokenArray, reader: DictionaryBinaryReader): SuccinctBitVector {
        Timber.d("provideEnglishSuccinctBitVectorTokenArray: ${englishTokenArray.bitvector.size()}")
        return reader.loadEnglishTokenIndex(englishTokenArray)
    }

}

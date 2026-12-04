package net.pakutoma.jasmine.converter.candidate

/**
 * 変換候補を構成する 1 単語（ラティスノード）の情報。
 * 全文変換の単語単位学習や既存学習語の LRU 鮮度更新に利用する。
 */
data class CandidateConversionSegment(
    val reading: String,
    val surface: String,
    val start: Int,
    val length: Int,
    val leftId: Short? = null,
    val rightId: Short? = null,
    val wordCost: Int? = null,
)

/**
 * @see 1:NBest 2:Part of letters 3:Hirakana 4:Katakana 5:Combine part of letter 6. Single Kanji
 **/
data class Candidate(
    val string: String,
    val type: Byte,
    val length: UByte,
    val score: Int,
    val yomi: String? = null,
    val leftId: Short? = null,
    val rightId: Short? = null,
    val conversionSegments: List<CandidateConversionSegment> = emptyList(),
)

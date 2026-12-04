package net.pakutoma.jasmine.learning

import net.pakutoma.jasmine.learning.database.LearnDao
import kotlin.math.roundToInt

/**
 * 学習辞書エントリをラティスノードの単語コストへ反映する際のポリシー。
 *
 * - **既知語**（既存辞書ノードと読み・表記が一致する語）:
 *   別ノードで置き換えず、既知語プール（容量 [KNOWN_POOL_CAPACITY] 件）内の LRU 順位
 *   （0 = 最新）に応じて [MAX_COST_BONUS] から 0 へ線形減衰するボーナスを既存コストから減算する。
 *   元の品詞 ID・接続コスト・統計特徴量を維持したまま `la_gap` / `d0` へ穏やかに反映する。
 * - **未知語**（既存辞書に単一語として存在しない語・複合語・未知文節区切り）:
 *   2 語以上の分割パスに勝つ必要があるため順位減衰を行わず、ユーザー辞書のデフォルトスコア
 *   （4000）より少し控えめな定数コスト [UNKNOWN_WORD_COST] でラティスノードを追加する。
 */
object LearnedWordCostPolicy {
    /**
     * 既知語の最新 LRU 順位 (`lruRank = 0`) でのコスト減算量上限。
     * 1GB・5GB 実モデル × fineweb-homophones / reazonspeech-homophones の較正において、
     * 中立追従率（約 70〜72%）と強文脈破壊率の差（直す − 壊す）が最大ピークとなる値。
     */
    const val MAX_COST_BONUS = 2000

    /**
     * 既知語プールの LRU 容量上限。
     * `lruRank = 0`（最新）で係数 1.0、`lruRank >= KNOWN_POOL_CAPACITY` で係数 0.0 に到達する。
     */
    const val KNOWN_POOL_CAPACITY = LearnDao.DEFAULT_MAX_KNOWN_LEARN_ENTRIES

    /** 減算後の単語コスト下限。 */
    const val MIN_ADJUSTED_WORD_COST = 0

    /**
     * 未知語（既存辞書に単一語として存在しない語・複合語）を新規ノード追加する際の定数単語コスト。
     * ユーザー辞書のデフォルトスコア（4000）より少し大きい（選ばれにくい）値としつつ、
     * 順位減衰なしで複数語分割パスに安定して勝てる水準を維持する。
     */
    const val UNKNOWN_WORD_COST = 4500

    /**
     * 既知語の LRU 順位（`0` = 最新）に応じた線形減衰係数を返す（範囲 `[0.0, 1.0]`）。
     * `lruRank = 0` で `1.0`、`lruRank >= KNOWN_POOL_CAPACITY` で `0.0` となる。
     */
    fun lruRecencyFactor(lruRank: Int): Double {
        val safeRank = lruRank.coerceAtLeast(0)
        if (safeRank >= KNOWN_POOL_CAPACITY) return 0.0
        return (1.0 - safeRank.toDouble() / KNOWN_POOL_CAPACITY.toDouble()).coerceIn(0.0, 1.0)
    }

    fun costBonus(lruRank: Int = 0): Int {
        val scaled = (MAX_COST_BONUS * lruRecencyFactor(lruRank)).roundToInt()
        return scaled.coerceIn(0, MAX_COST_BONUS)
    }

    fun adjustedExistingNodeCost(
        existingCost: Int,
        lruRank: Int = 0,
    ): Int {
        val bonus = costBonus(lruRank)
        return (existingCost - bonus).coerceAtLeast(MIN_ADJUSTED_WORD_COST)
    }

    fun unknownWordNodeCost(): Int = UNKNOWN_WORD_COST
}

package com.example.poker.engine

import com.example.poker.model.Card
import com.example.poker.model.Rank
import com.example.poker.model.Suit

enum class SamComboType(val viLabel: String) {
    SINGLE("Lẻ"),
    PAIR("Đôi"),
    TRIPLE("Sám cô"),
    STRAIGHT("Sảnh"),
    FOUR_OF_A_KIND("Tứ quý")
}

data class SamCombo(
    val type: SamComboType,
    val cards: List<Card>,
    val strength: Int,
    val length: Int = cards.size,
    val label: String
)

object SamLocEvaluator {

    /**
     * Sâm Lốc rank order: 3 (3) < 4 (4) < ... < 10 (10) < J (11) < Q (12) < K (13) < A (14) < 2 (15).
     * Suits are ignored when comparing combos in Sâm Lốc.
     */
    fun samRankValue(rank: Rank): Int = when (rank) {
        Rank.TWO -> 15
        else -> rank.value
    }

    /**
     * Tiebreaker used only for sorting cards nicely in hand and finding the starting player on Hand #1.
     */
    fun suitTieOrder(suit: Suit): Int = when (suit) {
        Suit.SPADES -> 0
        Suit.CLUBS -> 1
        Suit.DIAMONDS -> 2
        Suit.HEARTS -> 3
    }

    fun sortHand(cards: List<Card>): List<Card> =
        cards.sortedWith(compareBy<Card> { samRankValue(it.rank) }.thenBy { suitTieOrder(it.suit) })

    fun lowestCardComparator(): Comparator<Card> =
        compareBy<Card> { samRankValue(it.rank) }.thenBy { suitTieOrder(it.suit) }

    fun evaluateCombo(rawCards: List<Card>): SamCombo? {
        if (rawCards.isEmpty() || rawCards.size > 10) return null
        val sorted = sortHand(rawCards)
        val n = sorted.size

        if (n == 1) {
            val c = sorted[0]
            return SamCombo(
                type = SamComboType.SINGLE,
                cards = sorted,
                strength = samRankValue(c.rank),
                length = 1,
                label = "Lẻ ${c.rank.display}"
            )
        }

        val distinctRanks = sorted.map { it.rank }.distinct()
        if (distinctRanks.size == 1) {
            val r = distinctRanks[0]
            return when (n) {
                2 -> SamCombo(
                    type = SamComboType.PAIR,
                    cards = sorted,
                    strength = samRankValue(r),
                    length = 2,
                    label = "Đôi ${r.display}"
                )
                3 -> SamCombo(
                    type = SamComboType.TRIPLE,
                    cards = sorted,
                    strength = samRankValue(r),
                    length = 3,
                    label = "Sám ${r.display}"
                )
                4 -> SamCombo(
                    type = SamComboType.FOUR_OF_A_KIND,
                    cards = sorted,
                    strength = samRankValue(r),
                    length = 4,
                    label = "Tứ quý ${r.display}"
                )
                else -> null
            }
        }

        // Must be a straight (Sảnh) of 3..10 distinct consecutive cards
        if (n >= 3 && distinctRanks.size == n) {
            // Case 1: Standard straight 3..A (no 2)
            if (sorted.none { it.rank == Rank.TWO }) {
                val vals = sorted.map { it.rank.value }.sorted()
                var consecutive = true
                for (i in 1 until vals.size) {
                    if (vals[i] != vals[i - 1] + 1) {
                        consecutive = false
                        break
                    }
                }
                if (consecutive) {
                    val ordered = sorted.sortedBy { it.rank.value }
                    val lowDisp = ordered.first().rank.display
                    val highDisp = ordered.last().rank.display
                    return SamCombo(
                        type = SamComboType.STRAIGHT,
                        cards = ordered,
                        strength = vals.last(),
                        length = n,
                        label = "Sảnh $n lá ($lowDisp–$highDisp)"
                    )
                }
            }

            // Case 2: Low straight containing 2 (A-2-3-... or 2-3-4-...). K-A-2 is NOT allowed.
            // Assign Ace = 1, Two = 2, Three = 3 ... Ten = 10
            val lowMapped = sorted.map { card ->
                val v = when (card.rank) {
                    Rank.ACE -> 1
                    Rank.TWO -> 2
                    else -> card.rank.value
                }
                v to card
            }.sortedBy { it.first }

            // Ensure no J/Q/K wrapping (all consecutive from 1 or 2)
            var lowConsecutive = true
            for (i in 1 until lowMapped.size) {
                if (lowMapped[i].first != lowMapped[i - 1].first + 1) {
                    lowConsecutive = false
                    break
                }
            }
            if (lowConsecutive && lowMapped.first().first in 1..2 && lowMapped.last().first <= 11) {
                val ordered = lowMapped.map { it.second }
                val lowDisp = ordered.first().rank.display
                val highDisp = ordered.last().rank.display
                return SamCombo(
                    type = SamComboType.STRAIGHT,
                    cards = ordered,
                    strength = lowMapped.last().first,
                    length = n,
                    label = "Sảnh $n lá ($lowDisp–$highDisp)"
                )
            }
        }

        return null
    }

    /**
     * Checks whether [play] legally beats [tableCombo] in Sâm Lốc.
     * - Same type & same length: strictly higher strength (suits ignored).
     * - Four of a kind (Tứ quý) chops a single 2 (Heo).
     */
    fun canBeat(play: SamCombo, tableCombo: SamCombo): Boolean {
        if (play.type == SamComboType.FOUR_OF_A_KIND) {
            if (tableCombo.type == SamComboType.SINGLE && tableCombo.cards.firstOrNull()?.rank == Rank.TWO) {
                return true
            }
            if (tableCombo.type == SamComboType.FOUR_OF_A_KIND) {
                return play.strength > tableCombo.strength
            }
            return false
        }
        if (play.type != tableCombo.type) return false
        if (play.length != tableCombo.length) return false
        return play.strength > tableCombo.strength
    }

    /**
     * Returns true if this play is a "Chặt" (Four of a kind chopping a 2 or smaller Four of a kind).
     */
    fun isChopPlay(play: SamCombo, tableCombo: SamCombo?): Boolean {
        if (tableCombo == null) return false
        if (play.type != SamComboType.FOUR_OF_A_KIND) return false
        return (tableCombo.type == SamComboType.SINGLE && tableCombo.cards.firstOrNull()?.rank == Rank.TWO) ||
            (tableCombo.type == SamComboType.FOUR_OF_A_KIND && play.strength > tableCombo.strength)
    }

    /**
     * Detects Sâm Lốc instant wins (Ăn trắng / Tới trắng) on an initial 10-card hand.
     */
    fun detectInstantWin(cards: List<Card>): String? {
        if (cards.size != 10) return null

        // 1. Sảnh rồng (10-card straight)
        val combo = evaluateCombo(cards)
        if (combo != null && combo.type == SamComboType.STRAIGHT && combo.length == 10) {
            return "Ăn trắng • Sảnh rồng 10 lá"
        }

        val byRank = cards.groupBy { it.rank }

        // 2. Tứ quý 2
        if ((byRank[Rank.TWO]?.size ?: 0) == 4) {
            return "Ăn trắng • Tứ quý 2"
        }

        // 3. Đồng màu (all red or all black)
        if (cards.all { it.suit.isRed } || cards.all { !it.suit.isRed }) {
            return "Ăn trắng • Đồng màu 10 lá"
        }

        // 4. 3 Sám cô
        val tripleCount = byRank.values.count { it.size >= 3 }
        if (tripleCount >= 3) {
            return "Ăn trắng • 3 Sám cô"
        }

        // 5. 5 đôi (four-of-a-kind counts as 2 pairs)
        val pairCount = byRank.values.sumOf { it.size / 2 }
        if (pairCount >= 5) {
            return "Ăn trắng • 5 Đôi"
        }

        return null
    }
}

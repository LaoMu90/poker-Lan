package com.example.poker.engine

import com.example.poker.model.Card
import com.example.poker.model.HandCategory

data class EvaluatedHand(
    val category: HandCategory,
    val tieBreakers: List<Int>,
    val bestFive: List<Card>
) : Comparable<EvaluatedHand> {
    override fun compareTo(other: EvaluatedHand): Int {
        val catCmp = category.rankValue.compareTo(other.category.rankValue)
        if (catCmp != 0) return catCmp
        val size = minOf(tieBreakers.size, other.tieBreakers.size)
        for (i in 0 until size) {
            val cmp = tieBreakers[i].compareTo(other.tieBreakers[i])
            if (cmp != 0) return cmp
        }
        return tieBreakers.size.compareTo(other.tieBreakers.size)
    }
}

object HandEvaluator {

    fun evaluateBestHand(cards: List<Card>): EvaluatedHand {
        require(cards.size >= 5) { "Need at least 5 cards to evaluate a Texas Hold'em hand" }
        var best: EvaluatedHand? = null
        val n = cards.size
        for (a in 0 until n - 4) {
            for (b in a + 1 until n - 3) {
                for (c in b + 1 until n - 2) {
                    for (d in c + 1 until n - 1) {
                        for (e in d + 1 until n) {
                            val five = listOf(cards[a], cards[b], cards[c], cards[d], cards[e])
                            val evaluated = evaluateFiveCards(five)
                            if (best == null || evaluated > best) {
                                best = evaluated
                            }
                        }
                    }
                }
            }
        }
        return best!!
    }

    fun evaluateFiveCards(cards: List<Card>): EvaluatedHand {
        require(cards.size == 5) { "Expected exactly 5 cards" }
        val sortedDesc = cards.sortedByDescending { it.rank.value }
        val valuesDesc = sortedDesc.map { it.rank.value }

        val isFlush = sortedDesc.all { it.suit == sortedDesc[0].suit }
        val straightHigh = findStraightHigh(valuesDesc)
        val isStraight = straightHigh != null

        val freqGroups = valuesDesc.groupingBy { it }
            .eachCount()
            .entries
            .sortedWith(
                compareByDescending<Map.Entry<Int, Int>> { it.value }
                    .thenByDescending { it.key }
            )

        val counts = freqGroups.map { it.value }
        val groupRanks = freqGroups.map { it.key }

        return when {
            isFlush && isStraight && straightHigh == 14 ->
                EvaluatedHand(HandCategory.ROYAL_FLUSH, listOf(14), sortedDesc)

            isFlush && isStraight ->
                EvaluatedHand(HandCategory.STRAIGHT_FLUSH, listOf(straightHigh!!), sortedDesc)

            counts == listOf(4, 1) ->
                EvaluatedHand(HandCategory.FOUR_OF_A_KIND, groupRanks, sortedDesc)

            counts == listOf(3, 2) ->
                EvaluatedHand(HandCategory.FULL_HOUSE, groupRanks, sortedDesc)

            isFlush ->
                EvaluatedHand(HandCategory.FLUSH, valuesDesc, sortedDesc)

            isStraight ->
                EvaluatedHand(HandCategory.STRAIGHT, listOf(straightHigh!!), sortedDesc)

            counts == listOf(3, 1, 1) ->
                EvaluatedHand(HandCategory.THREE_OF_A_KIND, groupRanks, sortedDesc)

            counts == listOf(2, 2, 1) ->
                EvaluatedHand(HandCategory.TWO_PAIR, groupRanks, sortedDesc)

            counts == listOf(2, 1, 1, 1) ->
                EvaluatedHand(HandCategory.ONE_PAIR, groupRanks, sortedDesc)

            else ->
                EvaluatedHand(HandCategory.HIGH_CARD, valuesDesc, sortedDesc)
        }
    }

    private fun findStraightHigh(sortedValuesDesc: List<Int>): Int? {
        val unique = sortedValuesDesc.distinct()
        if (unique.size != 5) return null
        // Normal straight: highest - lowest == 4
        if (unique[0] - unique[4] == 4) {
            return unique[0]
        }
        // Wheel straight: A-5-4-3-2
        if (unique == listOf(14, 5, 4, 3, 2)) {
            return 5
        }
        return null
    }
}

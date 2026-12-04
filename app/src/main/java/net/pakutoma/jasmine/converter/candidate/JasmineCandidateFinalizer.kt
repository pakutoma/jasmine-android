package net.pakutoma.jasmine.converter.candidate

/**
 * Jasmine 変換の N-best 候補を先頭に配置し、ユーザー辞書の完全一致候補が
 * 1 位に含まれていない場合は 1 位へ保証挿入する。
 */
internal object JasmineCandidateFinalizer {

    fun finalize(
        orderedCandidates: List<Candidate>,
        jasminePrimaryCandidates: List<Candidate>,
        userDictionaryExactCandidates: List<Candidate>,
        isAllowed: (Candidate) -> Boolean = { true },
    ): List<Candidate> {
        if (jasminePrimaryCandidates.isEmpty()) return orderedCandidates

        val allowedTop = jasminePrimaryCandidates.filter(isAllowed)
        if (allowedTop.isEmpty()) return orderedCandidates

        val topStrings = allowedTop.mapTo(HashSet(allowedTop.size * 2)) { it.string }
        val byString = orderedCandidates.associateBy { it.string }
        val promoted = allowedTop.map { cand ->
            mergeWithExisting(existing = byString[cand.string], jasmineCandidate = cand)
        }
        val merged = promoted + orderedCandidates.filter { it.string !in topStrings }

        return guaranteeUserDictionaryExactAtFirst(
            merged = merged,
            userDictionaryExactCandidates = userDictionaryExactCandidates,
            isAllowed = isAllowed,
        )
    }

    private fun mergeWithExisting(
        existing: Candidate?,
        jasmineCandidate: Candidate,
    ): Candidate {
        if (existing == null) return jasmineCandidate
        val segments = if (existing.conversionSegments.isNotEmpty()) {
            existing.conversionSegments
        } else {
            jasmineCandidate.conversionSegments
        }
        val leftId = existing.leftId ?: jasmineCandidate.leftId
        val rightId = existing.rightId ?: jasmineCandidate.rightId
        return if (
            segments === existing.conversionSegments &&
            leftId == existing.leftId &&
            rightId == existing.rightId
        ) {
            existing
        } else {
            existing.copy(
                leftId = leftId,
                rightId = rightId,
                conversionSegments = segments,
            )
        }
    }

    private fun guaranteeUserDictionaryExactAtFirst(
        merged: List<Candidate>,
        userDictionaryExactCandidates: List<Candidate>,
        isAllowed: (Candidate) -> Boolean,
    ): List<Candidate> {
        if (merged.isEmpty() || userDictionaryExactCandidates.isEmpty()) return merged

        val allowedUserCandidates = userDictionaryExactCandidates.filter(isAllowed)
        if (allowedUserCandidates.isEmpty()) return merged

        val allowedUserStrings = allowedUserCandidates.mapTo(LinkedHashSet(allowedUserCandidates.size * 2)) {
            it.string
        }
        // 1 位にユーザー辞書の完全一致候補が既にある場合は順位を維持する。
        if (merged[0].string in allowedUserStrings) {
            return merged
        }

        val existingIndex = merged.indexOfFirst { it.string in allowedUserStrings }
        val result = ArrayList<Candidate>(if (existingIndex >= 0) merged.size else merged.size + 1)
        if (existingIndex >= 0) {
            result.add(merged[existingIndex])
            for (i in merged.indices) {
                if (i != existingIndex) {
                    result.add(merged[i])
                }
            }
        } else {
            result.add(allowedUserCandidates.first())
            result.addAll(merged)
        }
        return result
    }
}

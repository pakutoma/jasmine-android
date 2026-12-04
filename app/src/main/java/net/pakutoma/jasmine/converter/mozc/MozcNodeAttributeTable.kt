package net.pakutoma.jasmine.converter.mozc

import net.pakutoma.jasmine.graph.MozcNodeAttributes

class MozcNodeAttributeTable(
    private val attributesByLid: IntArray,
) {
    fun attributesFor(lid: Int): Int {
        if (lid !in attributesByLid.indices) {
            return MozcNodeAttributes.NONE
        }
        return attributesByLid[lid]
    }
}

package net.pakutoma.jasmine.dictionary.models

data class Dictionary(
    val yomi: String,
    val leftId: Short,
    val rightId: Short,
    val cost: Short,
    val tango: String
)

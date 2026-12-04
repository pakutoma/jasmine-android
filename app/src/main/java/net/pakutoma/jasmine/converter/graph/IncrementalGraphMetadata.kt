package net.pakutoma.jasmine.converter.graph

/** Metadata carried only by graphs built from a one-character append. */
interface IncrementalGraphMetadata {
    val reusedThroughEndIndex: Int
    val forwardDpReusableThroughEndIndex: Int
        get() = reusedThroughEndIndex
    val conversionSignature: Int
}

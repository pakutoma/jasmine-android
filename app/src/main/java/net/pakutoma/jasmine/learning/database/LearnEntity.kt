package net.pakutoma.jasmine.learning.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "learn_table",
    indices = [
        Index(value = ["input"], unique = false),
        Index(
            value = ["input", "out"],
            unique = true
        ),
        Index(value = ["lastUsedAt"], unique = false),
        Index(value = ["isKnownWord", "lastUsedAt"], unique = false),
    ]
)
data class LearnEntity(
    val input: String,
    val out: String,
    val score: Int = 3000,
    val leftId: Short? = null,
    val rightId: Short? = null,
    val usageCount: Int = 1,
    val lastUsedAt: Long = 0L,
    val isPhrase: Boolean = false,
    val isKnownWord: Boolean = false,
    val posPairs: String? = null,
    @PrimaryKey(autoGenerate = true)
    val id: Int? = null
)

package net.pakutoma.jasmine.converter.jasmine_conversion

/**
 * Jasmine 変換モデルのラインナップおよび Hugging Face 配信元定義。
 */
enum class JasmineModelVariant(
    val id: String,
    val remoteSubPath: String,
    val estimatedBytes: Long,
) {
    PACK_1GB(
        id = "1gb",
        remoteSubPath = "1GB",
        estimatedBytes = 1_000_000_000L,
    ),
    PACK_5GB(
        id = "5gb",
        remoteSubPath = "5GB",
        estimatedBytes = 5_000_000_000L,
    ),
    PACK_10GB(
        id = "10gb",
        remoteSubPath = "10GB",
        estimatedBytes = 10_000_000_000L,
    );

    companion object {
        fun fromId(id: String?): JasmineModelVariant? =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) }
    }
}

data class JasmineModelSourceConfig(
    val repoId: String = DEFAULT_HF_REPO_ID,
    val revision: String = DEFAULT_HF_REVISION,
    val baseUrl: String = DEFAULT_HF_BASE_URL,
) {
    fun normalized(): JasmineModelSourceConfig {
        val cleanRepo = repoId.trim().trim('/')
        val cleanRevision = revision.trim().ifBlank { DEFAULT_HF_REVISION }
        val cleanBase = baseUrl.trim().trimEnd('/').ifBlank { DEFAULT_HF_BASE_URL }
        return JasmineModelSourceConfig(
            repoId = cleanRepo.ifBlank { DEFAULT_HF_REPO_ID },
            revision = cleanRevision,
            baseUrl = cleanBase,
        )
    }

    companion object {
        const val DEFAULT_HF_BASE_URL = "https://huggingface.co"
        const val DEFAULT_HF_REPO_ID = "pakutoma/jasmine-conversion"
        const val DEFAULT_HF_REVISION = "f787e509caa3ac86d6127b59af8f3afcf61eb4ce"
    }
}

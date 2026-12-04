package net.pakutoma.jasmine.converter.jasmine_conversion

import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import kotlin.math.min

data class HuggingFaceRemoteFile(
    val remotePath: String,
    val fileName: String,
    val sizeBytes: Long,
    val sha256: String? = null,
)

/**
 * Hugging Face Hub API を通じてモデルファイル一覧と `SHA256SUMS.txt` マニフェストを取得・検証し、
 * 各ファイルを HTTPS のみ・レジューム対応・全ファイル SHA-256 検証付きでダウンロードするクライアント。
 */
class HuggingFaceModelClient(
    private val connectTimeoutMs: Int = DEFAULT_CONNECT_TIMEOUT_MS,
    private val readTimeoutMs: Int = DEFAULT_READ_TIMEOUT_MS,
    private val maxTextResponseBytes: Int = DEFAULT_MAX_TEXT_RESPONSE_BYTES,
    internal val allowCleartextLoopbackForTesting: Boolean = false,
) {

    private val gson = Gson()

    private data class HfTreeEntry(
        @SerializedName("type") val type: String? = null,
        @SerializedName("path") val path: String? = null,
        @SerializedName("size") val size: Long? = null,
        @SerializedName("lfs") val lfs: HfLfsInfo? = null,
    )

    private data class HfLfsInfo(
        @SerializedName("oid") val oid: String? = null,
        @SerializedName("size") val size: Long? = null,
    )

    /**
     * 指定バリアントのモデルファイル一覧を Hugging Face Tree API から取得し、
     * 同ディレクトリの `SHA256SUMS.txt` を取得・検証して全ファイルへ SHA-256 を紐付ける。
     * まず `{subPath}` 配下を参照し、見つからない (404) 場合はリポジトリ直下へフォールバックする。
     */
    @Throws(IOException::class)
    suspend fun fetchModelFiles(
        source: JasmineModelSourceConfig,
        variant: JasmineModelVariant,
    ): List<HuggingFaceRemoteFile> {
        currentCoroutineContext().ensureActive()
        val normalized = source.normalized()
        var resolvedSubPath = variant.remoteSubPath.trim('/')
        val subPathUrl = buildTreeApiUrl(normalized, resolvedSubPath)
        val jsonBody = try {
            fetchTextWithRedirects(subPathUrl)
        } catch (e: HttpStatusException) {
            if (e.statusCode == HttpURLConnection.HTTP_NOT_FOUND) {
                resolvedSubPath = ""
                val rootUrl = buildTreeApiUrl(normalized, subPath = "")
                fetchTextWithRedirects(rootUrl)
            } else {
                throw e
            }
        }
        val parsedFiles = parseTreeJson(jsonBody, preferredSubPath = resolvedSubPath)
        if (parsedFiles.isEmpty()) {
            throw IOException("No Jasmine model files found in ${normalized.repoId}/${variant.remoteSubPath}")
        }
        val names = parsedFiles.map { it.fileName }.toSet()
        if ("meta.txt" !in names || "model.txt" !in names) {
            throw IOException("Remote directory is missing meta.txt or model.txt")
        }

        val manifestRemotePath = if (resolvedSubPath.isEmpty()) {
            MANIFEST_FILE_NAME
        } else {
            "$resolvedSubPath/$MANIFEST_FILE_NAME"
        }
        val manifestBytes = fetchBytesWithRedirects(buildResolveUrl(normalized, manifestRemotePath))
        val manifestHashes = parseSha256Sums(manifestBytes.toString(Charsets.UTF_8))
        if (manifestHashes.isEmpty()) {
            throw IOException("$MANIFEST_FILE_NAME contains no valid SHA-256 entries")
        }

        val missingInTree = manifestHashes.keys
            .filter { JasmineModelStorage.isModelAssetFileName(it) && it !in names }
            .sorted()
        if (missingInTree.isNotEmpty()) {
            throw IOException(
                "Remote tree is missing files listed in $MANIFEST_FILE_NAME: ${missingInTree.joinToString(", ")}"
            )
        }

        return parsedFiles.map { file ->
            val manifestSha = manifestHashes[file.fileName]
                ?: throw IOException("Missing SHA-256 entry in $MANIFEST_FILE_NAME for ${file.fileName}")
            if (file.sha256 != null && !file.sha256.equals(manifestSha, ignoreCase = true)) {
                throw IOException(
                    "SHA-256 mismatch between LFS oid and $MANIFEST_FILE_NAME for ${file.fileName}"
                )
            }
            file.copy(sha256 = manifestSha)
        }
    }

    /**
     * 個別ファイルをダウンロードする。
     * 既に完成ファイルが存在しサイズ・SHA-256 が一致している場合は再ダウンロードをスキップし、
     * 途中の `.part` ファイルが存在する場合は HTTP `Range` ヘッダで途中再開を試みる。
     * 全ファイルについて有効な SHA-256 が必須であり、検証をスキップしない。
     */
    @Throws(IOException::class)
    suspend fun downloadFile(
        source: JasmineModelSourceConfig,
        remoteFile: HuggingFaceRemoteFile,
        destinationFile: File,
        onProgress: (downloadedBytesInFile: Long) -> Unit,
    ) {
        currentCoroutineContext().ensureActive()
        val expectedSha256 = remoteFile.sha256?.takeIf { isValidSha256Hex(it) }
            ?: throw IOException("Missing or invalid expected SHA-256 for ${remoteFile.fileName}")

        destinationFile.parentFile?.mkdirs()

        // すでに完成ファイルが存在しサイズ・ハッシュが一致すればスキップ
        if (destinationFile.isFile && remoteFile.sizeBytes > 0L && destinationFile.length() == remoteFile.sizeBytes) {
            if (verifySha256(destinationFile, expectedSha256)) {
                onProgress(remoteFile.sizeBytes)
                return
            }
            destinationFile.delete()
        }

        val partFile = File(destinationFile.parentFile, "${destinationFile.name}.part")
        val existingPartBytes = if (partFile.isFile) partFile.length() else 0L
        val resumeOffset = if (existingPartBytes > 0L &&
            (remoteFile.sizeBytes <= 0L || existingPartBytes < remoteFile.sizeBytes)
        ) {
            existingPartBytes
        } else {
            if (partFile.exists()) partFile.delete()
            0L
        }

        val downloadUrl = buildResolveUrl(source.normalized(), remoteFile.remotePath)
        var connection: HttpURLConnection? = null
        try {
            connection = openFollowingRedirects(downloadUrl, resumeOffset)
            var status = connection.responseCode
            var effectiveOffset = resumeOffset

            // サーバー側で Range が無効・範囲外になった場合は先頭からやり直す
            if (status == 416 && resumeOffset > 0L) {
                connection.disconnect()
                partFile.delete()
                effectiveOffset = 0L
                connection = openFollowingRedirects(downloadUrl, 0L)
                status = connection.responseCode
            }

            if (status == HttpURLConnection.HTTP_OK) {
                effectiveOffset = 0L
            } else if (status != HttpURLConnection.HTTP_PARTIAL) {
                throw HttpStatusException(status, "HTTP $status while downloading ${remoteFile.fileName}")
            }

            val append = (status == HttpURLConnection.HTTP_PARTIAL && effectiveOffset > 0L)
            var downloadedInFile = effectiveOffset
            onProgress(downloadedInFile)

            BufferedInputStream(connection.inputStream, STREAM_BUFFER_BYTES).use { input ->
                FileOutputStream(partFile, append).use { output ->
                    val buffer = ByteArray(STREAM_BUFFER_BYTES)
                    var lastReported = downloadedInFile
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloadedInFile += read
                        if (downloadedInFile - lastReported >= PROGRESS_REPORT_STEP_BYTES) {
                            lastReported = downloadedInFile
                            onProgress(downloadedInFile)
                        }
                    }
                    output.flush()
                }
            }
            onProgress(downloadedInFile)

            if (remoteFile.sizeBytes > 0L && partFile.length() != remoteFile.sizeBytes) {
                throw IOException(
                    "Size mismatch for ${remoteFile.fileName}: expected ${remoteFile.sizeBytes}, got ${partFile.length()}"
                )
            }
            if (!verifySha256(partFile, expectedSha256)) {
                partFile.delete()
                throw IOException("SHA-256 verification failed for ${remoteFile.fileName}")
            }

            if (destinationFile.exists() && !destinationFile.delete()) {
                throw IOException("Failed to replace existing file: ${destinationFile.name}")
            }
            if (!partFile.renameTo(destinationFile)) {
                partFile.inputStream().use { input ->
                    destinationFile.outputStream().use { output ->
                        input.copyTo(output, STREAM_BUFFER_BYTES)
                    }
                }
                partFile.delete()
            }
        } finally {
            connection?.disconnect()
        }
    }

    internal fun buildTreeApiUrl(source: JasmineModelSourceConfig, subPath: String): String {
        val encodedRev = encodePathSegment(source.revision)
        val cleanSubPath = subPath.trim('/')
        val suffix = if (cleanSubPath.isEmpty()) {
            ""
        } else {
            "/" + cleanSubPath.split('/').joinToString("/") { encodePathSegment(it) }
        }
        return "${source.baseUrl}/api/models/${source.repoId}/tree/$encodedRev$suffix?recursive=true"
    }

    internal fun buildResolveUrl(source: JasmineModelSourceConfig, remotePath: String): String {
        val encodedRev = encodePathSegment(source.revision)
        val encodedPath = remotePath.trim('/').split('/').joinToString("/") { encodePathSegment(it) }
        return "${source.baseUrl}/${source.repoId}/resolve/$encodedRev/$encodedPath"
    }

    internal fun parseTreeJson(json: String, preferredSubPath: String): List<HuggingFaceRemoteFile> {
        val listType = object : TypeToken<List<HfTreeEntry>>() {}.type
        val entries: List<HfTreeEntry> = gson.fromJson(json, listType) ?: emptyList()
        val prefix = preferredSubPath.trim('/').let { if (it.isEmpty()) "" else "$it/" }

        val candidates = entries.mapNotNull { entry ->
            if (entry.type != "file") return@mapNotNull null
            val path = entry.path?.trim('/')?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val relative = if (prefix.isNotEmpty() && path.startsWith(prefix)) {
                path.removePrefix(prefix)
            } else {
                path
            }
            // ネストされた別サブディレクトリのファイルは除外し、直下ファイルのみを採用
            if ('/' in relative) return@mapNotNull null
            if (!JasmineModelStorage.isModelAssetFileName(relative)) return@mapNotNull null

            val size = entry.lfs?.size ?: entry.size ?: 0L
            val sha256 = entry.lfs?.oid?.takeIf { isValidSha256Hex(it) }?.lowercase()
            HuggingFaceRemoteFile(
                remotePath = path,
                fileName = relative,
                sizeBytes = size,
                sha256 = sha256,
            )
        }

        // 小さいメタファイルを先に、大きいテーブルを後に並べて早期検証しやすくしつつ、
        // 最後の配置順は JasmineModelStorage.promoteStagedModel が制御する
        return candidates.sortedWith(
            compareBy<HuggingFaceRemoteFile> { it.fileName != "meta.txt" }
                .thenBy { it.fileName != "model.txt" }
                .thenBy { it.sizeBytes }
                .thenBy { it.fileName }
        )
    }

    internal fun parseSha256Sums(content: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        content.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEach
            val match = SHA256SUM_LINE_REGEX.matchEntire(line)
                ?: throw IOException("Malformed SHA256SUMS.txt line: $line")
            val hash = match.groupValues[1].lowercase()
            val fileName = match.groupValues[2].removePrefix("./").trim()
            if (fileName.isEmpty() || '/' in fileName || '\\' in fileName || fileName == "." || fileName == "..") {
                throw IOException("Invalid filename in SHA256SUMS.txt: $fileName")
            }
            val prev = result.put(fileName, hash)
            if (prev != null && prev != hash) {
                throw IOException("Conflicting SHA-256 entries in SHA256SUMS.txt for $fileName")
            }
        }
        return result
    }

    internal fun validateAllowedUrl(url: URL, startedWithHttps: Boolean) {
        val protocol = url.protocol.lowercase()
        if (protocol == "https") return
        if (startedWithHttps) {
            throw IOException("Refusing HTTPS-to-$protocol downgrade redirect to ${url.host}")
        }
        if (allowCleartextLoopbackForTesting && protocol == "http" && isLoopbackHost(url.host)) {
            return
        }
        throw IOException("Cleartext or unsupported scheme '$protocol' is not allowed: $url")
    }

    private fun isLoopbackHost(host: String?): Boolean {
        val normalized = host?.lowercase() ?: return false
        return normalized == "127.0.0.1" || normalized == "localhost" || normalized == "::1" || normalized == "[::1]"
    }

    @Throws(IOException::class)
    internal fun fetchTextWithRedirects(urlString: String): String =
        fetchBytesWithRedirects(urlString).toString(Charsets.UTF_8)

    @Throws(IOException::class)
    private fun fetchBytesWithRedirects(urlString: String): ByteArray {
        val connection = openFollowingRedirects(urlString, resumeOffset = 0L)
        try {
            val status = connection.responseCode
            if (status !in 200..299) {
                throw HttpStatusException(status, "HTTP $status from $urlString")
            }
            return readBoundedBytes(connection, maxTextResponseBytes)
        } finally {
            connection.disconnect()
        }
    }

    @Throws(IOException::class)
    private fun readBoundedBytes(connection: HttpURLConnection, maxBytes: Int): ByteArray {
        val declaredLen = connection.contentLengthLong
        if (declaredLen > maxBytes.toLong()) {
            throw IOException("Response size $declaredLen exceeds maximum allowed size ($maxBytes bytes)")
        }
        val out = ByteArrayOutputStream(
            if (declaredLen in 1L..maxBytes.toLong()) declaredLen.toInt() else 8 * 1024
        )
        BufferedInputStream(connection.inputStream, min(STREAM_BUFFER_BYTES, 16 * 1024)).use { input ->
            val buf = ByteArray(min(STREAM_BUFFER_BYTES, 16 * 1024))
            var total = 0
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                total += read
                if (total > maxBytes) {
                    throw IOException("Response exceeds maximum allowed size ($maxBytes bytes)")
                }
                out.write(buf, 0, read)
            }
        }
        return out.toByteArray()
    }

    /**
     * Hugging Face LFS のリダイレクト（別ホストの CDN / S3 / Xet 含む）を手動で追跡する。
     * 初回および全リダイレクト先について HTTPS 必須・ダウングレード禁止を強制する。
     */
    @Throws(IOException::class)
    private fun openFollowingRedirects(initialUrl: String, resumeOffset: Long): HttpURLConnection {
        var currentUrlObj = URL(initialUrl)
        val startedWithHttps = currentUrlObj.protocol.equals("https", ignoreCase = true)
        validateAllowedUrl(currentUrlObj, startedWithHttps)

        for (hop in 0 until MAX_REDIRECTS) {
            val connection = (currentUrlObj.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                requestMethod = "GET"
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept-Encoding", "identity")
                if (resumeOffset > 0L) {
                    setRequestProperty("Range", "bytes=$resumeOffset-")
                }
            }
            val status = connection.responseCode
            if (status == HttpURLConnection.HTTP_MOVED_PERM ||
                status == HttpURLConnection.HTTP_MOVED_TEMP ||
                status == HttpURLConnection.HTTP_SEE_OTHER ||
                status == 307 ||
                status == 308
            ) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank()) {
                    throw IOException("Redirect without Location header from $currentUrlObj")
                }
                val nextUrl = URL(currentUrlObj, location)
                validateAllowedUrl(nextUrl, startedWithHttps)
                currentUrlObj = nextUrl
                continue
            }
            return connection
        }
        throw IOException("Too many redirects while fetching $initialUrl")
    }

    private suspend fun verifySha256(file: File, expectedHex: String): Boolean {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(min(STREAM_BUFFER_BYTES, 256 * 1024))
        FileInputStream(file).use { input ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        return actual.equals(expectedHex, ignoreCase = true)
    }

    private fun isValidSha256Hex(value: String): Boolean =
        value.length == 64 && value.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }

    private fun encodePathSegment(segment: String): String =
        URLEncoder.encode(segment, Charsets.UTF_8.name()).replace("+", "%20")

    class HttpStatusException(
        val statusCode: Int,
        message: String,
    ) : IOException(message)

    companion object {
        const val MANIFEST_FILE_NAME = "SHA256SUMS.txt"
        private const val DEFAULT_CONNECT_TIMEOUT_MS = 20_000
        private const val DEFAULT_READ_TIMEOUT_MS = 60_000
        private const val DEFAULT_MAX_TEXT_RESPONSE_BYTES = 4 * 1024 * 1024
        private const val STREAM_BUFFER_BYTES = 64 * 1024
        private const val PROGRESS_REPORT_STEP_BYTES = 256 * 1024L
        private const val MAX_REDIRECTS = 10
        private const val USER_AGENT = "JasmineIME/1.0 (Android)"
        private val SHA256SUM_LINE_REGEX = Regex("""^([0-9a-fA-F]{64})\s+\*?(.+)$""")
    }
}

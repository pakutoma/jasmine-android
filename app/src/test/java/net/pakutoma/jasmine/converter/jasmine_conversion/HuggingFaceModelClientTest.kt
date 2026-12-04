package net.pakutoma.jasmine.converter.jasmine_conversion

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.security.MessageDigest
import kotlin.concurrent.thread

class HuggingFaceModelClientTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun defaultCatalogMatchesPublicHuggingFaceLayout() {
        assertEquals("pakutoma/jasmine-conversion", JasmineModelSourceConfig.DEFAULT_HF_REPO_ID)
        assertEquals("https://huggingface.co", JasmineModelSourceConfig.DEFAULT_HF_BASE_URL)
        assertTrue(JasmineModelSourceConfig.DEFAULT_HF_REVISION.matches(Regex("[0-9a-f]{40}")))
        assertEquals("1GB", JasmineModelVariant.PACK_1GB.remoteSubPath)
        assertEquals("5GB", JasmineModelVariant.PACK_5GB.remoteSubPath)
        assertEquals("10GB", JasmineModelVariant.PACK_10GB.remoteSubPath)
    }

    @Test
    fun parseTreeJsonExtractsModelAssetsAndExcludesManifestAndMetaDocs() {
        val client = HuggingFaceModelClient()
        val json = """
            [
              {"type": "file", "path": "1GB/README.md", "size": 500},
              {"type": "file", "path": "1GB/SHA256SUMS.txt", "size": 2400},
              {"type": "file", "path": "1GB/w3.id.pef", "size": 1000, "lfs": {"oid": "${"a".repeat(64)}", "size": 5000000}},
              {"type": "file", "path": "1GB/model.txt", "size": 200000},
              {"type": "file", "path": "1GB/meta.txt", "size": 400},
              {"type": "file", "path": "1GB/vocab.fc", "size": 120000},
              {"type": "file", "path": "1GB/nested/other.v2", "size": 999},
              {"type": "directory", "path": "1GB/nested"}
            ]
        """.trimIndent()

        val files = client.parseTreeJson(json, preferredSubPath = "1GB")
        assertEquals(listOf("meta.txt", "model.txt", "vocab.fc", "w3.id.pef"), files.map { it.fileName })
        assertEquals(5_000_000L, files.last().sizeBytes)
        assertEquals("a".repeat(64), files.last().sha256)
    }

    @Test
    fun buildUrlsEncodeSegmentsCleanly() {
        val client = HuggingFaceModelClient()
        val source = JasmineModelSourceConfig()
        val rev = JasmineModelSourceConfig.DEFAULT_HF_REVISION
        assertEquals(
            "https://huggingface.co/api/models/pakutoma/jasmine-conversion/tree/$rev/1GB?recursive=true",
            client.buildTreeApiUrl(source, JasmineModelVariant.PACK_1GB.remoteSubPath),
        )
        assertEquals(
            "https://huggingface.co/pakutoma/jasmine-conversion/resolve/$rev/1GB/w3.id.pef",
            client.buildResolveUrl(source, "1GB/w3.id.pef"),
        )
    }

    @Test
    fun cleartextAndHttpsDowngradeRedirectsAreRejected() {
        val prodClient = HuggingFaceModelClient()

        // デフォルト設定ではローカルであっても平文 HTTP を拒否
        try {
            prodClient.validateAllowedUrl(URL("http://127.0.0.1:8080/test"), startedWithHttps = false)
            fail("Expected IOException for cleartext HTTP in default config")
        } catch (e: IOException) {
            assertTrue(e.message.orEmpty().contains("Cleartext"))
        }

        // https -> http ダウングレードはテスト用フラグ有効時でも無条件拒否
        val testClient = HuggingFaceModelClient(allowCleartextLoopbackForTesting = true)
        try {
            testClient.validateAllowedUrl(URL("http://127.0.0.1:8080/cdn/file"), startedWithHttps = true)
            fail("Expected IOException for HTTPS-to-HTTP downgrade")
        } catch (e: IOException) {
            assertTrue(e.message.orEmpty().contains("downgrade"))
        }

        try {
            testClient.validateAllowedUrl(URL("http://evil.example.com/file"), startedWithHttps = true)
            fail("Expected IOException for external HTTPS-to-HTTP downgrade")
        } catch (e: IOException) {
            assertTrue(e.message.orEmpty().contains("downgrade"))
        }

        // テスト用フラグ有効時でもループバック以外の平文 HTTP は拒否
        try {
            testClient.validateAllowedUrl(URL("http://example.com/file"), startedWithHttps = false)
            fail("Expected IOException for non-loopback cleartext HTTP")
        } catch (e: IOException) {
            assertTrue(e.message.orEmpty().contains("Cleartext"))
        }

        // file:// など非 HTTPS スキームも拒否
        try {
            prodClient.validateAllowedUrl(URL("file:///etc/passwd"), startedWithHttps = false)
            fail("Expected IOException for non-HTTPS scheme")
        } catch (e: IOException) {
            assertTrue(e.message.orEmpty().contains("unsupported"))
        }

        // HTTPS は許可
        prodClient.validateAllowedUrl(URL("https://cdn-lfs.hf.co/model.bin"), startedWithHttps = true)
    }

    @Test
    fun fetchAndDownloadSupportsManifestSha256RedirectsAndResume() = runTest {
        val payload = ByteArray(1024 * 64) { (it * 31 and 0xFF).toByte() }
        val payloadSha = sha256Hex(payload)
        val metaBytes = "pack_version=2\nV=10\nN=100\n".toByteArray()
        val metaSha = sha256Hex(metaBytes)
        val modelBytes = "tree\n".toByteArray()
        val modelSha = sha256Hex(modelBytes)
        val manifestText = """
            $metaSha  meta.txt
            $modelSha  model.txt
            $payloadSha  vocab.fc
        """.trimIndent() + "\n"

        var observedRangeHeader: String? = null
        val server = LocalTestHttpServer { path, headers ->
            when {
                path.startsWith("/api/models/user/repo/tree/main/1GB") -> {
                    val body = """
                        [
                          {"type": "file", "path": "1GB/SHA256SUMS.txt", "size": ${manifestText.toByteArray().size}},
                          {"type": "file", "path": "1GB/meta.txt", "size": ${metaBytes.size}},
                          {"type": "file", "path": "1GB/model.txt", "size": ${modelBytes.size}},
                          {"type": "file", "path": "1GB/vocab.fc", "size": ${payload.size}, "lfs": {"oid": "$payloadSha", "size": ${payload.size}}}
                        ]
                    """.trimIndent().toByteArray()
                    TestHttpResponse(200, "OK", mapOf("Content-Type" to "application/json"), body)
                }

                path == "/user/repo/resolve/main/1GB/SHA256SUMS.txt" -> {
                    TestHttpResponse(200, "OK", mapOf("Content-Type" to "text/plain"), manifestText.toByteArray())
                }

                path == "/user/repo/resolve/main/1GB/meta.txt" -> {
                    TestHttpResponse(200, "OK", emptyMap(), metaBytes)
                }

                path == "/user/repo/resolve/main/1GB/vocab.fc" -> {
                    TestHttpResponse(302, "Found", mapOf("Location" to "/cdn/vocab.fc"), ByteArray(0))
                }

                path == "/cdn/vocab.fc" -> {
                    val range = headers["range"]
                    observedRangeHeader = range
                    if (range != null && range.startsWith("bytes=")) {
                        val start = range.removePrefix("bytes=").substringBefore('-').toInt()
                        val slice = payload.copyOfRange(start, payload.size)
                        TestHttpResponse(
                            status = 206,
                            reason = "Partial Content",
                            headers = mapOf("Content-Range" to "bytes $start-${payload.size - 1}/${payload.size}"),
                            body = slice,
                        )
                    } else {
                        TestHttpResponse(200, "OK", emptyMap(), payload)
                    }
                }

                else -> TestHttpResponse(404, "Not Found", emptyMap(), ByteArray(0))
            }
        }

        server.use {
            val baseUrl = "http://127.0.0.1:${server.port}"
            val source = JasmineModelSourceConfig(
                repoId = "user/repo",
                revision = "main",
                baseUrl = baseUrl,
            )
            val client = HuggingFaceModelClient(
                connectTimeoutMs = 5_000,
                readTimeoutMs = 5_000,
                allowCleartextLoopbackForTesting = true,
            )

            val remoteFiles = client.fetchModelFiles(source, JasmineModelVariant.PACK_1GB)
            assertEquals(3, remoteFiles.size)
            // 非 LFS ファイル (meta.txt, model.txt) にも SHA256SUMS.txt 由来の SHA-256 が付与される
            assertEquals(metaSha, remoteFiles.first { it.fileName == "meta.txt" }.sha256)
            assertEquals(modelSha, remoteFiles.first { it.fileName == "model.txt" }.sha256)

            val destDir = tempFolder.newFolder("dl")
            val metaDest = File(destDir, "meta.txt")
            client.downloadFile(source, remoteFiles.first { it.fileName == "meta.txt" }, metaDest) {}
            assertArrayEquals(metaBytes, metaDest.readBytes())

            val vocabRemote = remoteFiles.first { it.fileName == "vocab.fc" }
            val destFile = File(destDir, "vocab.fc")
            val partialLen = 10_000
            File(destDir, "vocab.fc.part").writeBytes(payload.copyOfRange(0, partialLen))

            val progressUpdates = mutableListOf<Long>()
            client.downloadFile(source, vocabRemote, destFile) { progressUpdates += it }

            assertEquals("bytes=$partialLen-", observedRangeHeader)
            assertArrayEquals(payload, destFile.readBytes())
            assertTrue(progressUpdates.last() == payload.size.toLong())

            // SHA-256 不一致時はエラーになって壊れたファイルを残さない
            val badRemote = vocabRemote.copy(sha256 = "0".repeat(64))
            val badDest = File(destDir, "vocab_bad.fc")
            try {
                client.downloadFile(source, badRemote, badDest) {}
                fail("Expected IOException for SHA-256 mismatch")
            } catch (e: IOException) {
                assertTrue(e.message.orEmpty().contains("SHA-256"))
            }

            // SHA-256 未指定 (null) は検証スキップせず拒否
            val nullShaRemote = vocabRemote.copy(sha256 = null)
            try {
                client.downloadFile(source, nullShaRemote, File(destDir, "vocab_null.fc")) {}
                fail("Expected IOException when expected SHA-256 is null")
            } catch (e: IOException) {
                assertTrue(e.message.orEmpty().contains("SHA-256"))
            }
        }
    }

    @Test
    fun fetchTextRejectsOversizedResponseAndExternalCleartextRedirect() = runTest {
        val oversizedBody = ByteArray(2048) { 'a'.code.toByte() }
        val server = LocalTestHttpServer { path, _ ->
            when (path) {
                "/oversized" -> TestHttpResponse(200, "OK", emptyMap(), oversizedBody)
                "/redirect-external-http" -> TestHttpResponse(
                    302,
                    "Found",
                    mapOf("Location" to "http://example.com/evil"),
                    ByteArray(0),
                )
                else -> TestHttpResponse(404, "Not Found", emptyMap(), ByteArray(0))
            }
        }

        server.use {
            val client = HuggingFaceModelClient(
                connectTimeoutMs = 5_000,
                readTimeoutMs = 5_000,
                maxTextResponseBytes = 512,
                allowCleartextLoopbackForTesting = true,
            )

            try {
                client.fetchTextWithRedirects("http://127.0.0.1:${server.port}/oversized")
                fail("Expected IOException for oversized text response")
            } catch (e: IOException) {
                assertTrue(e.message.orEmpty().contains("maximum allowed size"))
            }

            try {
                client.fetchTextWithRedirects("http://127.0.0.1:${server.port}/redirect-external-http")
                fail("Expected IOException for redirect to external cleartext HTTP")
            } catch (e: IOException) {
                assertTrue(e.message.orEmpty().contains("Cleartext"))
            }
        }
    }

    @Test
    fun liveHuggingFaceFetchAndMetaDownloadSucceedsForAllVariants() = runTest {
        assumeTrue(
            System.getProperty("jasmine.liveHfTest") == "true" ||
                System.getenv("JASMINE_LIVE_HF_TEST") == "true"
        )
        val client = HuggingFaceModelClient()
        val source = JasmineModelSourceConfig()
        val dlRoot = tempFolder.newFolder("live_hf")

        JasmineModelVariant.entries.forEach { variant ->
            val files = client.fetchModelFiles(source, variant)
            assertTrue("Expected model files for ${variant.name}", files.size >= 30)
            assertTrue(files.all { !it.sha256.isNullOrBlank() })
            val metaFile = files.first { it.fileName == "meta.txt" }
            val dest = File(dlRoot, "${variant.id}_meta.txt")
            client.downloadFile(source, metaFile, dest) {}
            assertTrue(dest.isFile && dest.length() > 0L)
            assertTrue(dest.readText().contains("pack_version=2"))
        }
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }

    private data class TestHttpResponse(
        val status: Int,
        val reason: String,
        val headers: Map<String, String>,
        val body: ByteArray,
    )

    private class LocalTestHttpServer(
        private val handler: (path: String, headers: Map<String, String>) -> TestHttpResponse,
    ) : AutoCloseable {
        private val serverSocket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val port: Int get() = serverSocket.localPort
        @Volatile private var running = true
        private val worker = thread(isDaemon = true, name = "LocalTestHttpServer") {
            while (running) {
                val socket = runCatching { serverSocket.accept() }.getOrNull() ?: break
                runCatching {
                    socket.use { s ->
                        val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.ISO_8859_1))
                        val requestLine = reader.readLine() ?: return@use
                        val path = requestLine.split(' ').getOrNull(1) ?: "/"
                        val headers = mutableMapOf<String, String>()
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            val idx = line.indexOf(':')
                            if (idx > 0) {
                                headers[line.substring(0, idx).trim().lowercase()] =
                                    line.substring(idx + 1).trim()
                            }
                        }
                        val response = handler(path, headers)
                        val out = s.getOutputStream()
                        val headerText = buildString {
                            append("HTTP/1.1 ${response.status} ${response.reason}\r\n")
                            append("Content-Length: ${response.body.size}\r\n")
                            append("Connection: close\r\n")
                            response.headers.forEach { (k, v) -> append("$k: $v\r\n") }
                            append("\r\n")
                        }
                        out.write(headerText.toByteArray(Charsets.ISO_8859_1))
                        if (response.body.isNotEmpty()) {
                            out.write(response.body)
                        }
                        out.flush()
                    }
                }
            }
        }

        override fun close() {
            running = false
            runCatching { serverSocket.close() }
            worker.join(1_000)
        }
    }
}

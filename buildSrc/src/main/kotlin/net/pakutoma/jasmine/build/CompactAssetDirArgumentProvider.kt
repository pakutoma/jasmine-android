package net.pakutoma.jasmine.build

import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.process.CommandLineArgumentProvider
import javax.inject.Inject

/**
 * Configuration-cache-safe JVM system property provider that wires a generated
 * asset directory from a `@CacheableTask` into `Test` tasks without hooking `preBuild`.
 */
abstract class CompactAssetDirArgumentProvider @Inject constructor(
    private val propertyName: String,
) : CommandLineArgumentProvider {

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val assetDir: DirectoryProperty

    override fun asArguments(): Iterable<String> =
        listOf("-D$propertyName=${assetDir.get().asFile.absolutePath}")
}

package com.fongmi.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction

import java.nio.file.Files
import java.security.MessageDigest

@CacheableTask
abstract class GenerateObfuscationDictionaryTask extends DefaultTask {

    @Input
    abstract Property<Integer> getVersionCode()

    @OutputDirectory
    abstract DirectoryProperty getOutputDirectory()

    @TaskAction
    void generate() {
        def directory = outputDirectory.get().asFile.toPath()
        def names = (0..<(36 * 36 * 36)).collect { 'x' + Integer.toString(it, 36).padLeft(3, '0') }
        Collections.shuffle(names, new Random(versionCode.get()))
        def dictionary = names.join('\n') + '\n'
        def checksum = MessageDigest.getInstance('SHA-256').digest(dictionary.getBytes('UTF-8')).encodeHex()
        Files.createDirectories(directory)
        Files.writeString(directory.resolve('names.txt'), dictionary)
        Files.writeString(directory.resolve('dictionary.pro'), """# SHA-256: $checksum
-classobfuscationdictionary names.txt
-obfuscationdictionary names.txt
""")
    }
}

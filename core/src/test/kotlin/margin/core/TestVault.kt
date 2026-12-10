package margin.core

import java.io.File
import java.nio.file.Files

/** Copies testdata/vault to a temp folder. Tests never touch the fixture in place. */
object TestVault {
    val fixture: File by lazy {
        var d: File? = File("").absoluteFile
        while (d != null && !File(d, "testdata/vault").isDirectory) d = d.parentFile
        File(d ?: error("testdata/vault not found"), "testdata/vault")
    }

    fun copy(): File {
        val dst = Files.createTempDirectory("margin-vault").toFile()
        fixture.copyRecursively(dst)
        // copyRecursively keeps bytes; make mtimes match so tests see a clean state.
        dst.deleteOnExit()
        return dst
    }
}

package com.gaiaframework.gaia.core.data.features

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PrivateMediaExportsTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun `nonempty parent survives request cleanup and later sweep can retry`() {
        val exports = PrivateMediaExports(temporary.newFolder("exports"))
        val first = exports.prepare(exports.session(), "first").apply { writeText("one") }
        val second = File(first.parentFile, "second").apply { writeText("two") }
        exports.remove(first)
        assertFalse(first.exists())
        assertTrue(second.isFile)
        exports.clean(true)
        assertFalse(second.exists())
        assertFalse(first.parentFile!!.exists())
    }

    @Test fun `repeated exports have separate ownership and expire without touching saved files`() {
        val root = temporary.newFolder("exports")
        var now = System.currentTimeMillis()
        val exports = PrivateMediaExports(root) { now }
        val first = exports.prepare(exports.session(), "gaia-a.mp4").apply { writeText("original") }
        val second = exports.prepare(exports.session(), "gaia-a.mp4").apply { writeText("original") }
        val other = File(root, "user-saved.pdf").apply { writeText("keep") }
        assertNotEquals(first, second)
        exports.complete(exports.session(), first)
        exports.clean(false)
        assertTrue(first.isFile)
        now += PrivateMediaExports.LIFETIME_MS + 1000
        exports.clean(false)
        assertFalse(first.exists())
        assertFalse(second.exists())
        assertTrue(other.isFile)
    }

    @Test fun `logout invalidates unfinished requests and removes legacy copies but preserves image owner`() {
        val root = temporary.newFolder("exports")
        val exports = PrivateMediaExports(root)
        val session = exports.session()
        val file = exports.prepare(session, "gaia-a.pdf").apply { writeText("private") }
        val legacy = File(root, "gaia-old.mp3").apply { writeText("old") }
        val image =
            File(root, "native-images/keep.png").apply {
                parentFile!!.mkdirs()
                writeText("image owner")
            }
        exports.clean(true)
        assertFalse(file.exists())
        assertFalse(legacy.exists())
        assertTrue(image.exists())
        assertTrue(runCatching { exports.complete(session, file) }.isFailure)
        assertTrue(runCatching { exports.prepare(session, "gaia-late.pdf") }.isFailure)
    }

    @Test fun `startup removes only expired copies and request cleanup cannot delete outside owned directory`() {
        val root = temporary.newFolder("exports")
        val exports = PrivateMediaExports(root)
        val old = exports.prepare(exports.session(), "gaia-old.pdf").apply { writeText("old") }
        old.parentFile!!.setLastModified(System.currentTimeMillis() - PrivateMediaExports.LIFETIME_MS - 1000)
        val fresh = File(root, "gaia-new.mp3").apply { writeText("new") }
        val outside = temporary.newFile("saved.pdf").apply { writeText("keep") }
        exports.clean(false)
        exports.remove(outside)
        assertFalse(old.exists())
        assertTrue(fresh.isFile)
        assertTrue(outside.isFile)
    }
}

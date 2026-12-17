package com.gaiaframework.gaia.feature.activity

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SuggestedBuildCheckTest {
    private val hash = "abcdef12".repeat(5)
    private val step = "build example/mobile $hash Android compatibility"

    @Test fun onlyAddsANewCheckForTheSameUnambiguousCommit() {
        val sync = "sync example/mobile $hash main"
        val other = sync.replace(hash, "0".repeat(40))
        val targets =
            listOf(
                sync,
                "published example/mobile v1.0.0 $hash",
                "provenance example/mobile sdk@1.0.0 latest $hash",
                "build example/mobile $hash API compatibility",
                "dependency example/mobile $hash packages/core sdk@1.0.0",
                "merged example/mobile#2 " + "a".repeat(40) + " main $hash",
            )
        for (target in targets) assertTrue(step.matchesDraft(listOf(target)))
        assertTrue(step.matchesDraft(listOf("after none: $sync")))
        assertFalse(step.matchesDraft(listOf(other)))
        assertFalse(step.matchesDraft(listOf(sync, other)))
        assertFalse(step.matchesDraft(listOf(sync.replace("example/mobile", "example/desktop"))))
        assertFalse(step.matchesDraft(listOf(sync, "after 1: $step")))
        assertFalse(step.matchesDraft(listOf("manual review")))
    }

    @Test fun acceptsOnlyPinnedSingleLineBuildChecks() {
        assertTrue(step.isPinnedBuildCheck())
        val invalid =
            listOf(
                "checks example/mobile",
                "manual approve changes",
                "patch example/mobile",
                step.replace("build ", "publish "),
                step.replace(hash, "main"),
                step.replace(hash, hash.uppercase()),
                step.replace(hash, hash.take(39)),
                step.replace("example/mobile", "bad/../repo"),
                "build example/mobile $hash",
                "build example/mobile $hash  ",
                "after 1: $step",
                step + "x".repeat(300),
            )
        for (line in invalid) assertFalse(line.isPinnedBuildCheck())
        for (separator in listOf('\r', '\n', '\t', '\u0000', '\u0085', '\u2028', '\u2029', '\u00A0', '\uFEFF')) {
            assertFalse((step + separator + "approve changes").isPinnedBuildCheck())
            assertFalse((step + separator).isPinnedBuildCheck())
        }
    }
}

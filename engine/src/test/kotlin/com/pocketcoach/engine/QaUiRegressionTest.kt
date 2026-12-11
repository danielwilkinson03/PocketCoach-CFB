package com.pocketcoach.engine

import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * App-side bugs that can be guarded from the engine tests (the cloud sandbox has no Android SDK), by reading the app's
 * build files and sources.
 */
class QaUiRegressionTest {
    private val app = File("../app")

    /**
     * December 2026: tapping Play / Sit / Trainers on the injury report saved the call but the buttons kept showing the
     * old choice until you left the screen. The career is changed in place and screens redraw from
     * AppViewModel.version, but Compose's strong skipping let the decision card skip because it got the same Career
     * and Player objects back. Strong skipping must stay off for the whole app.
     */
    @Test
    fun strongSkippingStaysOffSoTapsShowRightAway() {
        val gradle = File(app, "build.gradle.kts").readText()
        assertTrue(
            "ComposeFeatureFlag.StrongSkipping.disabled()" in gradle,
            "app/build.gradle.kts must keep Compose strong skipping disabled (screens redraw from AppViewModel.version)",
        )
    }

    /** With skipping off, the play animation's frame must be read only inside the field, not by the whole game screen. */
    @Test
    fun gameScreenReadsAnimationFrameOnlyInTheField() {
        val src = File(app, "src/main/kotlin/com/pocketcoach/app/ui/GameScreen.kt").readText()
        assertTrue("AnimatedField(" in src)
        assertFalse(Regex("""frame\.toInt\(\)""").containsMatchIn(src), "read the frame through AnimatedField's frame() instead")
    }
}

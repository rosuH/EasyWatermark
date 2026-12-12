package me.rosuh.easywatermark

import me.rosuh.easywatermark.MyApp.Companion.recoveryDecision
import me.rosuh.easywatermark.MyApp.RecoveryDecision
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Testmap `android-crash-recovery`: the gate [MyApp] runs in `onCreate` before anything else.
 * Two uncaught crashes of the same build open recovery mode; crashes recorded by an older build are
 * forgiven once after an upgrade.
 */
class MyAppRecoveryDecisionTest {

    private val versionCode = 30_201

    @Test
    fun belowTwoCrashes_startsNormally_whateverTheRecordedVersion() {
        for (crashes in listOf(-1, 0, 1)) {
            for (recorded in listOf(0, versionCode - 1, versionCode, versionCode + 1)) {
                assertEquals("crashes=$crashes recorded=$recorded", RecoveryDecision.Normal, recoveryDecision(crashes, recorded, versionCode))
            }
        }
    }

    @Test
    fun atTheThreshold_crashesOfThisBuild_openRecovery() {
        assertEquals(RecoveryDecision.Recover, recoveryDecision(2, versionCode, versionCode))
    }

    @Test
    fun pastTheThreshold_crashesOfThisOrANewerBuild_openRecovery() {
        assertEquals(RecoveryDecision.Recover, recoveryDecision(3, versionCode, versionCode))
        assertEquals(RecoveryDecision.Recover, recoveryDecision(Int.MAX_VALUE, versionCode, versionCode))
        // A recorded version above the running one (a downgrade) still counts as this build's crashes.
        assertEquals(RecoveryDecision.Recover, recoveryDecision(2, versionCode + 1, versionCode))
    }

    @Test
    fun crashesRecordedByAnOlderBuild_areForgivenOnce() {
        assertEquals(RecoveryDecision.ResetAfterUpgrade, recoveryDecision(2, versionCode - 1, versionCode))
        assertEquals(RecoveryDecision.ResetAfterUpgrade, recoveryDecision(5, 0, versionCode))
    }

    /** No recorded version: MyApp reads it as `VERSION_CODE - 1`, i.e. "an older build". */
    @Test
    fun missingRecordedVersion_isTreatedAsAnOlderBuild() {
        assertEquals(RecoveryDecision.ResetAfterUpgrade, recoveryDecision(2, BuildConfig.VERSION_CODE - 1, BuildConfig.VERSION_CODE))
    }
}

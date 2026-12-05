package com.kurtz.homerecord.fieldlog.capture

import com.google.common.truth.Truth.assertThat
import org.junit.Test

// AC-F29: the lens limiter picks a lens the device has, so single-camera phones and emulators still capture
class LensLimiterTest {
    @Test fun choosesALensTheDeviceHas() {
        assertThat(LensLimiter.choose(hasBack = true, hasFront = false, wantFront = true)).isEqualTo(LensChoice.Back)
        assertThat(LensLimiter.choose(hasBack = false, hasFront = true, wantFront = false)).isEqualTo(LensChoice.Front)
        assertThat(LensLimiter.choose(hasBack = true, hasFront = true, wantFront = true)).isEqualTo(LensChoice.Front)
        assertThat(LensLimiter.choose(hasBack = false, hasFront = false, wantFront = false)).isEqualTo(LensChoice.None)
    }

    @Test fun flipShowsOnlyWithTwoLenses() {
        assertThat(LensLimiter.canFlip(true, false)).isFalse()
        assertThat(LensLimiter.canFlip(true, true)).isTrue()
    }
}

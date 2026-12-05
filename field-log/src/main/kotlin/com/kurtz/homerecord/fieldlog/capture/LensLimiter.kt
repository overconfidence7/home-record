package com.kurtz.homerecord.fieldlog.capture

/** What the lens limiter decided for this device (AC-F29). */
enum class LensChoice { Back, Front, None }

/** Picks a lens from what the device has, so single-camera emulators and phones still capture (AC-F29). */
object LensLimiter {
    fun choose(hasBack: Boolean, hasFront: Boolean, wantFront: Boolean): LensChoice = when {
        wantFront && hasFront -> LensChoice.Front
        hasBack -> LensChoice.Back
        hasFront -> LensChoice.Front
        else -> LensChoice.None
    }

    /** The flip button shows only when there is something to flip to. */
    fun canFlip(hasBack: Boolean, hasFront: Boolean): Boolean = hasBack && hasFront
}

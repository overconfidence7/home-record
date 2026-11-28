package com.kurtz.homerecord.housemodel.scene

import kotlin.math.pow

/**
 * The colour the opaque 3D scene clears to: the screen's surface colour (an sRGB ARGB int), so the house sits on the
 * same surface in light and dark as the screen around it. Always fully opaque.
 *
 * [linear] is what Filament expects when post-processing runs (its colour grading encodes to sRGB after the clear).
 * [forDirectOutput] is the colour as stored: with post-processing off ([PlainPostProcessing]) Filament writes the
 * clear straight to the surface with no encoding, so a linear value would show darker than the screen around it.
 */
object SceneClearColor {
    fun forDirectOutput(argb: Int): DoubleArray = doubleArrayOf(
        ((argb shr 16) and 0xFF) / 255.0,
        ((argb shr 8) and 0xFF) / 255.0,
        (argb and 0xFF) / 255.0,
        1.0,
    )

    /**
     * True when the renderer's clear no longer paints [wanted]: SceneView's own effect sets an opaque view's clear to
     * black, and with post-processing off the 56adcda2 suite run showed black around the house instead of the surface.
     */
    fun needsReapply(clear: Boolean, current: DoubleArray?, wanted: DoubleArray): Boolean =
        !clear || current == null || current.size != wanted.size ||
            current.indices.any { kotlin.math.abs(current[it] - wanted[it]) > 1e-3 }

    /**
     * The colour for the scene's skybox, which SceneView makes black for an opaque view and which paints over the clear:
     * the surface colour as stored, like [forDirectOutput], as Filament's `Skybox.setColor` takes it.
     */
    fun skybox(argb: Int): FloatArray = FloatArray(4) { forDirectOutput(argb)[it].toFloat() }

    fun linear(argb: Int): DoubleArray = doubleArrayOf(
        toLinear((argb shr 16) and 0xFF),
        toLinear((argb shr 8) and 0xFF),
        toLinear(argb and 0xFF),
        1.0,
    )

    private fun toLinear(channel: Int): Double {
        val c = channel / 255.0
        val l = if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        return l
    }
}

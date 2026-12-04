package com.gabrielmutseriwa.colortune

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ColorParamsTest {
    @Test fun identityLeavesPixelsUnchanged() {
        val px = IntArray(4096) { (0xFF shl 24) or (it * 2654435761L).toInt().and(0xFFFFFF) }
        val out = px.copyOf()
        ColorParams().applyTo(out)
        assertTrue(px.contentEquals(out))
    }

    @Test fun hueRotationKeepsGreyGrey() {
        val a = ColorParams(hue = 120f).affine()
        for (r in 0 until 3) {
            val v = 0.5f * (a[r * 4] + a[r * 4 + 1] + a[r * 4 + 2]) + a[r * 4 + 3]
            assertEquals(0.5f, v, 1e-3f)
        }
    }

    @Test fun monoIsGrey() {
        val px = intArrayOf(0xFFFF2040.toInt())
        ColorParams(saturation = -1f).applyTo(px)
        val r = (px[0] shr 16) and 0xFF; val g = (px[0] shr 8) and 0xFF; val b = px[0] and 0xFF
        assertTrue(abs(r - g) <= 1 && abs(g - b) <= 1)
    }

    @Test fun encodeRoundTrips() {
        val p = ColorParams(0.1f, -0.2f, 1.3f, 0.4f, 0.5f, 30f, -0.6f, 0.7f, 1.1f, 0.9f, 1.2f)
        assertEquals(p, ColorParams.decode(p.encode()))
    }
}

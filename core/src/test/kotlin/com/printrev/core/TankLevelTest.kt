package com.printrev.core

import com.printrev.core.ink.TankLevel
import org.junit.Assert.assertEquals
import org.junit.Test

class TankLevelTest {
    private val empty = floatArrayOf(0.86f, 0.86f, 0.84f)
    private fun strip(n: Int, filled: Int, ink: FloatArray) = List(n) { i -> if (i >= n - filled) ink.copyOf() else empty.copyOf() }

    @Test fun findsCyanSurface() {
        assertEquals(0.4f, TankLevel.detect(strip(100, 40, floatArrayOf(0.05f, 0.62f, 0.78f))), 0.02f)
    }

    @Test fun findsBlackSurfaceWithNoise() {
        val rows = strip(120, 90, floatArrayOf(0.08f, 0.08f, 0.09f)).mapIndexed { i, r -> FloatArray(3) { k -> (r[k] + ((i * 7 + k) % 5 - 2) * 0.01f).coerceIn(0f, 1f) } }
        assertEquals(0.75f, TankLevel.detect(rows), 0.02f)
    }

    @Test fun emptyAndFull() {
        assertEquals(0f, TankLevel.detect(strip(50, 0, empty)), 0.02f)
        assertEquals(1f, TankLevel.detect(strip(50, 50, floatArrayOf(0.85f, 0.1f, 0.55f))), 0.02f)
    }
}

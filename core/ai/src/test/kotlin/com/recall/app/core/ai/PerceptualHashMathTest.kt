package com.recall.app.core.ai

import com.google.common.truth.Truth.assertThat
import kotlin.math.sin
import org.junit.Test

class PerceptualHashMathTest {

    @Test
    fun `dHash produces zero distance for identical or shifted contrast gradients and high distance for inverted`() {
        val gradA = DoubleArray(9 * 8) { idx ->
            val x = idx % 9
            val y = idx / 9
            10.0 + x * 20.0 + y * 5.0
        }
        val gradBright = DoubleArray(gradA.size) { idx -> gradA[idx] + 40.0 }
        val gradInverted = DoubleArray(gradA.size) { idx -> 255.0 - gradA[idx] }

        val hA = PerceptualHashMath.computeDHashFromGrayscale(gradA)
        val hBright = PerceptualHashMath.computeDHashFromGrayscale(gradBright)
        val hInv = PerceptualHashMath.computeDHashFromGrayscale(gradInverted)

        assertThat(PerceptualHashMath.hammingDistance(hA, hBright)).isEqualTo(0)
        assertThat(PerceptualHashMath.hammingDistance(hA, hInv)).isAtLeast(32)
    }

    @Test
    fun `pHash stays invariant under brightness offset and separates distinct wave patterns`() {
        val patternA = DoubleArray(32 * 32) { idx ->
            val x = idx % 32
            val y = idx / 32
            100.0 + 35.0 * sin(x * 0.4) + 20.0 * sin(y * 0.3) + 15.0 * sin((x + y) * 0.25)
        }
        val patternAShifted = DoubleArray(patternA.size) { idx -> patternA[idx] + 35.0 }
        val patternB = DoubleArray(32 * 32) { idx ->
            val x = idx % 32
            val y = idx / 32
            120.0 + 40.0 * sin(x * 1.3) - 35.0 * sin((y - x) * 0.8)
        }

        val pA = PerceptualHashMath.computePHashFromGrayscale(patternA)
        val pAShift = PerceptualHashMath.computePHashFromGrayscale(patternAShifted)
        val pB = PerceptualHashMath.computePHashFromGrayscale(patternB)

        assertThat(PerceptualHashMath.hammingDistance(pA, pAShift)).isAtMost(2)
        assertThat(PerceptualHashMath.hammingDistance(pA, pB)).isAtLeast(16)
    }
}

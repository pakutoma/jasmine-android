package net.pakutoma.jasmine.tenkey.view

import net.pakutoma.jasmine.core.domain.key.KeyInfo
import net.pakutoma.jasmine.core.domain.key.KeyMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlickGuideLayoutTest {

    @Test
    fun mainTextSizeIsNeverShrunkAndFourDirectionsStayInsideBounds() {
        // 典型的な縦画面 12 キーセル (72dp x 55dp @ 3.0 density -> 216px x 165px)
        val widthPx = 216f
        val heightPx = 165f
        val mainTextSizePx = 51f // 17sp * 3
        val desiredGuidePx = 27f // 9sp * 3
        val edgePaddingPx = 7.5f // 2.5dp * 3

        val spec = FlickGuideLayout.compute(
            widthPx = widthPx,
            heightPx = heightPx,
            mainTextSizePx = mainTextSizePx,
            desiredGuideTextSizePx = desiredGuidePx,
            edgePaddingPx = edgePaddingPx,
        )

        assertEquals(mainTextSizePx, spec.mainTextSizePx, 0.001f)
        assertTrue(spec.guideTextSizePx <= desiredGuidePx)
        assertTrue(spec.guideTextSizePx < spec.mainTextSizePx)

        // 中央と 4 方向の位置関係
        assertEquals(widthPx * 0.5f, spec.center.x, 0.001f)
        assertEquals(heightPx * 0.5f, spec.center.y, 0.001f)
        assertTrue(spec.top.y > 0f && spec.top.y < spec.center.y - mainTextSizePx * 0.5f)
        assertTrue(spec.bottom.y < heightPx && spec.bottom.y > spec.center.y + mainTextSizePx * 0.5f)
        // 上下左右ガイドの外側余白（セル端〜ガイド）と内側余白（ガイド〜中央文字）が均等であること
        val guideHalf = spec.guideTextSizePx * 0.5f
        val mainHalf = spec.mainTextSizePx * 0.5f
        val topOuterMargin = spec.top.y - guideHalf
        val topInnerMargin = (spec.center.y - mainHalf) - (spec.top.y + guideHalf)
        val bottomInnerMargin = (spec.bottom.y - guideHalf) - (spec.center.y + mainHalf)
        val bottomOuterMargin = heightPx - (spec.bottom.y + guideHalf)
        assertEquals(topOuterMargin, topInnerMargin, 0.01f)
        assertEquals(bottomOuterMargin, bottomInnerMargin, 0.01f)
        assertEquals(topOuterMargin, bottomOuterMargin, 0.01f)

        val leftOuterMargin = spec.left.x - guideHalf
        val leftInnerMargin = (spec.center.x - mainHalf) - (spec.left.x + guideHalf)
        val rightInnerMargin = (spec.right.x - guideHalf) - (spec.center.x + mainHalf)
        val rightOuterMargin = widthPx - (spec.right.x + guideHalf)
        assertEquals(leftOuterMargin, leftInnerMargin, 0.01f)
        assertEquals(rightOuterMargin, rightInnerMargin, 0.01f)
        assertEquals(leftOuterMargin, rightOuterMargin, 0.01f)
    }

    @Test
    fun largeFontScalePreventsOverlapBetweenMainLabelAndGuides() {
        // 狭幅セル (64dp x 55dp @ 3.0 density -> 192px x 165px) で fontScale 2.0 相当
        val widthPx = 192f
        val heightPx = 165f
        val mainTextSizePx = 102f // 17sp * 2.0 * 3
        val desiredGuidePx = 54f  // 9sp * 2.0 * 3
        val edgePaddingPx = 7.5f

        val spec = FlickGuideLayout.compute(
            widthPx = widthPx,
            heightPx = heightPx,
            mainTextSizePx = mainTextSizePx,
            desiredGuideTextSizePx = desiredGuidePx,
            edgePaddingPx = edgePaddingPx,
        )

        val guideHalf = spec.guideTextSizePx * 0.5f
        val mainHalf = spec.mainTextSizePx * 0.5f
        // 上下左右いずれも主ラベルと交差しないこと
        assertTrue(spec.top.y + guideHalf <= spec.center.y - mainHalf + 0.01f)
        assertTrue(spec.bottom.y - guideHalf >= spec.center.y + mainHalf - 0.01f)
        assertTrue(spec.left.x + guideHalf <= spec.center.x - mainHalf + 0.01f)
        assertTrue(spec.right.x - guideHalf >= spec.center.x + mainHalf - 0.01f)
        // セル内にも収まること
        assertTrue(spec.top.y - guideHalf >= 0f)
        assertTrue(spec.bottom.y + guideHalf <= heightPx)
        assertTrue(spec.left.x - guideHalf >= 0f)
        assertTrue(spec.right.x + guideHalf <= widthPx)
    }

    @Test
    fun uppercasedTransformsCenterAndAllDirectionalGuides() {
        val lower = KeyInfo.Key2English.toFlickGuideModel()
        assertEquals("a", lower.center)
        assertEquals("b", lower.flickLeftOrNull())

        val upper = lower.uppercased()
        assertEquals("A", upper.center)
        assertEquals("B", upper.left)
        assertEquals("C", upper.top)
        assertEquals(lower.right?.uppercase(), upper.right)
        assertEquals(lower.bottom?.uppercase(), upper.bottom)
    }

    @Test
    fun allJapaneseEnglishAndNumberKeysBuildNonEmptyGuideModels() {
        val keyMap = KeyMap()
        keyMap.keysJapanese.forEach { key ->
            val info = keyMap.getKeyInfoJapanese(key) as KeyInfo.KeyTapFlickInfo
            assertTrue(info.toFlickGuideModel().center.isNotEmpty())
        }
        keyMap.keysEnglish.forEach { key ->
            val info = keyMap.getKeyInfoEnglish(key) as KeyInfo.KeyTapFlickInfo
            assertTrue(info.toFlickGuideModel().center.isNotEmpty())
        }
        keyMap.keysNumber.forEach { key ->
            val info = keyMap.getKeyInfoNumber(key) as KeyInfo.KeyTapFlickInfo
            assertTrue(info.toFlickGuideModel().center.isNotEmpty())
        }
    }

    private fun FlickGuideModel.flickLeftOrNull(): String? = left
}

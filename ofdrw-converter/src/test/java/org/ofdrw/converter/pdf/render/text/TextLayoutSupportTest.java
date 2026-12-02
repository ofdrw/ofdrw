package org.ofdrw.converter.pdf.render.text;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.ofdrw.core.basicStructure.pageObj.layer.block.TextObject;
import org.ofdrw.core.basicType.ST_Array;
import org.ofdrw.core.basicType.ST_Box;
import org.ofdrw.core.text.TextCode;
import org.ofdrw.core.text.text.Direction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 文字方向布局回归：校验 ReadDirection=90 + 旋转 CTM 时字形按阅读方向水平推进。
 */
class TextLayoutSupportTest {

    /**
     * 构造与 multi-type-text 第 3 页一致的旋转文字对象
     */
    private static TextObject rotatedTextObject() {
        TextObject text = new TextObject(1);
        text.setBoundary(new ST_Box(31.665333, 70.273331, 14.901334, 3.725333));
        text.setCTM(new ST_Array(0D, -3.725333, 3.725333, 0D, 0D, 0D));
        text.setSize(1D);
        text.setReadDirection(Direction.Angle_90);
        text.addTextCode(new TextCode()
                .setContent("过午之后")
                .setCoordinate(-1.00364, 0.999)
                .setDeltaY(1D, 1D, 1D));
        return text;
    }

    @Test
    @DisplayName("ReadDirection=90 + 旋转 CTM：DeltaY 应转为页面水平推进")
    void readDirectionAdvancesHorizontally() {
        OfdText text = OfdTextAdapter.adapt(rotatedTextObject());
        TextLayout layout = new TextLayoutEngine().layout(text, 3.725d);
        TextLayout placed = TextLayoutSupport.elementPositions(text, layout);

        assertEquals(4, placed.getGlyphs().size());
        TextLayout.PlacedGlyph first = placed.getGlyphs().get(0);
        TextLayout.PlacedGlyph second = placed.getGlyphs().get(1);
        double stepX = second.getX() - first.getX();
        double stepY = second.getY() - first.getY();
        // DeltaY=1 经 CTM 的 3.725 缩放后映射到页面 +X
        assertEquals(3.725333d, stepX, 1e-6, "DeltaY 应映射为页面水平步进");
        assertEquals(0d, stepY, 1e-6, "同一行文字不应产生纵向步进");
        assertTrue(second.getX() > first.getX(), "后续字形应向右推进");
    }

    @Test
    @DisplayName("旋转文字对象的角度与缩放提取")
    void extractsAngleAndScale() {
        OfdText text = OfdTextAdapter.adapt(rotatedTextObject());
        assertEquals(3.725333d, TextLayoutSupport.elementScale(text), 1e-6);
        assertEquals(-Math.PI / 2, TextLayoutSupport.textAngleRadians(text), 1e-6);
    }
}

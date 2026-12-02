package org.ofdrw.converter.pdf.render.text;

import org.ofdrw.converter.pdf.CoordSystem;
import org.ofdrw.converter.pdf.model.AffineMatrix;

import java.util.ArrayList;
import java.util.List;

/**
 * 文字布局结果的坐标与方向辅助计算。
 * <p>
 * 布局引擎输出的是文字对象空间坐标；本类负责把图元 CTM 作用到字形偏移上，
 * 并提取图元 CTM 的缩放与旋转分量，供 AWT / SVG / PDF 各后端共用。
 */
public final class TextLayoutSupport {

    private TextLayoutSupport() {
    }

    /**
     * 按图元 CTM 缩放字形偏移，锚点保持外接矩形角点不变。
     *
     * @param text   文字图元
     * @param layout 对象空间布局
     * @return 应用图元 CTM 后的布局；无 CTM 时原样返回
     */
    public static TextLayout elementPositions(OfdText text, TextLayout layout) {
        if (text.getCtm() == null || layout.isEmpty()) {
            return layout;
        }
        AffineMatrix ctm = CoordSystem.fromCtm(text.getCtm());
        OfdBox box = text.getBoundary();
        double bx = box == null ? 0 : box.getX();
        double by = box == null ? 0 : box.getY();
        List<TextLayout.PlacedGlyph> glyphs = new ArrayList<>(layout.getGlyphs().size());
        for (TextLayout.PlacedGlyph glyph : layout.getGlyphs()) {
            double[] moved = ctm.transform(glyph.getX() - bx, glyph.getY() - by);
            glyphs.add(new TextLayout.PlacedGlyph(glyph.getText(), glyph.getCodePoints(),
                    glyph.getExplicitGlyphId(), bx + moved[0], by + moved[1],
                    glyph.getAdvanceMm(), glyph.isShared()));
        }
        return new TextLayout(glyphs, layout.getWarnings());
    }

    /**
     * 计算文字图元 CTM 的等效线性缩放。
     *
     * @param text 文字图元
     * @return 缩放倍数；无 CTM 时为 1
     */
    public static double elementScale(OfdText text) {
        double[] ctm = text.getCtm();
        if (ctm == null || ctm.length != 6) {
            return 1d;
        }
        double sx = Math.hypot(ctm[0], ctm[1]);
        double sy = Math.hypot(ctm[2], ctm[3]);
        double scale = (sx + sy) / 2d;
        return scale <= 0 ? 1d : scale;
    }

    /**
     * 提取文字图元 CTM 的旋转角。
     * <p>
     * 返回 OFD 页面坐标系（Y 轴向下）中的旋转角，AWT 直接使用该角度旋转字形轮廓。
     *
     * @param text 文字图元
     * @return 旋转角，单位：弧度；无 CTM 时为 0
     */
    public static double textAngleRadians(OfdText text) {
        double[] ctm = text.getCtm();
        if (ctm == null || ctm.length != 6) {
            return 0d;
        }
        return Math.atan2(ctm[1], ctm[0]);
    }
}

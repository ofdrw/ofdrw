package org.ofdrw.converter.svg;

import org.apache.batik.svggen.ExtensionHandler;
import org.apache.batik.svggen.SVGCompositeDescriptor;
import org.apache.batik.svggen.SVGFilterDescriptor;
import org.apache.batik.svggen.SVGGeneratorContext;
import org.apache.batik.svggen.SVGPaintDescriptor;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.awt.Color;
import java.awt.Composite;
import java.awt.LinearGradientPaint;
import java.awt.MultipleGradientPaint;
import java.awt.Paint;
import java.awt.RadialGradientPaint;
import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImageOp;
import java.util.Locale;

/**
 * 为 Batik SVG 生成器补充 Java2D 多色标渐变支持。
 * <p>
 * Batik 1.19 的 {@code SVGPaint} 只识别 {@link java.awt.GradientPaint}，对
 * {@link LinearGradientPaint} 和 {@link RadialGradientPaint} 会静默丢弃填充，
 * 导致 OFD 的 AxialShd / RadialShd 在 SVG 中变成默认黑色。
 * 本扩展把这两类渐变转换为 SVG 的 {@code linearGradient} / {@code radialGradient}。
 */
public class SVGGradientExtensionHandler implements ExtensionHandler {

    /**
     * SVG 命名空间
     */
    private static final String SVG_NS = "http://www.w3.org/2000/svg";

    @Override
    public SVGPaintDescriptor handlePaint(Paint paint, SVGGeneratorContext ctx) {
        if (paint instanceof LinearGradientPaint) {
            return linearGradient((LinearGradientPaint) paint, ctx);
        }
        if (paint instanceof RadialGradientPaint) {
            return radialGradient((RadialGradientPaint) paint, ctx);
        }
        return null;
    }

    @Override
    public SVGCompositeDescriptor handleComposite(Composite composite, SVGGeneratorContext ctx) {
        // 透明度等复合模式仍交给 Batik 默认实现
        return null;
    }

    @Override
    public SVGFilterDescriptor handleFilter(BufferedImageOp filter, java.awt.Rectangle bounds,
                                            SVGGeneratorContext ctx) {
        // 当前 OFD 渲染未使用 BufferedImageOp
        return null;
    }

    /**
     * 生成 SVG 线性渐变定义。
     *
     * @param paint 线性渐变
     * @param ctx   SVG 生成上下文
     * @return 填充描述符
     */
    private SVGPaintDescriptor linearGradient(LinearGradientPaint paint, SVGGeneratorContext ctx) {
        Document doc = ctx.getDOMFactory();
        Element gradient = doc.createElementNS(SVG_NS, "linearGradient");
        String id = ctx.getIDGenerator().generateID("linearGradient");
        gradient.setAttributeNS(null, "id", id);
        gradient.setAttributeNS(null, "gradientUnits", "userSpaceOnUse");
        gradient.setAttributeNS(null, "spreadMethod", spreadMethod(paint.getCycleMethod()));
        Point2D start = paint.getStartPoint();
        Point2D end = paint.getEndPoint();
        gradient.setAttributeNS(null, "x1", ctx.doubleString(start.getX()));
        gradient.setAttributeNS(null, "y1", ctx.doubleString(start.getY()));
        gradient.setAttributeNS(null, "x2", ctx.doubleString(end.getX()));
        gradient.setAttributeNS(null, "y2", ctx.doubleString(end.getY()));
        applyGradientTransform(gradient, paint.getTransform(), ctx);
        appendStops(gradient, paint, doc, ctx);
        return new SVGPaintDescriptor("url(#" + id + ")", "1", gradient);
    }

    /**
     * 生成 SVG 径向渐变定义。
     *
     * @param paint 径向渐变
     * @param ctx   SVG 生成上下文
     * @return 填充描述符
     */
    private SVGPaintDescriptor radialGradient(RadialGradientPaint paint, SVGGeneratorContext ctx) {
        Document doc = ctx.getDOMFactory();
        Element gradient = doc.createElementNS(SVG_NS, "radialGradient");
        String id = ctx.getIDGenerator().generateID("radialGradient");
        gradient.setAttributeNS(null, "id", id);
        gradient.setAttributeNS(null, "gradientUnits", "userSpaceOnUse");
        gradient.setAttributeNS(null, "spreadMethod", spreadMethod(paint.getCycleMethod()));
        Point2D center = paint.getCenterPoint();
        Point2D focus = paint.getFocusPoint();
        gradient.setAttributeNS(null, "cx", ctx.doubleString(center.getX()));
        gradient.setAttributeNS(null, "cy", ctx.doubleString(center.getY()));
        gradient.setAttributeNS(null, "r", ctx.doubleString(paint.getRadius()));
        gradient.setAttributeNS(null, "fx", ctx.doubleString(focus.getX()));
        gradient.setAttributeNS(null, "fy", ctx.doubleString(focus.getY()));
        applyGradientTransform(gradient, paint.getTransform(), ctx);
        appendStops(gradient, paint, doc, ctx);
        return new SVGPaintDescriptor("url(#" + id + ")", "1", gradient);
    }

    /**
     * 写入渐变色标。
     *
     * @param gradient 渐变元素
     * @param paint    多色标渐变
     * @param doc      SVG 文档
     * @param ctx      SVG 生成上下文
     */
    private void appendStops(Element gradient, MultipleGradientPaint paint, Document doc,
                             SVGGeneratorContext ctx) {
        float[] fractions = paint.getFractions();
        Color[] colors = paint.getColors();
        for (int i = 0; i < fractions.length && i < colors.length; i++) {
            Element stop = doc.createElementNS(SVG_NS, "stop");
            stop.setAttributeNS(null, "offset", ctx.doubleString(fractions[i]));
            Color color = colors[i];
            stop.setAttributeNS(null, "stop-color", toHex(color));
            if (color.getAlpha() < 255) {
                stop.setAttributeNS(null, "stop-opacity",
                        ctx.doubleString(color.getAlpha() / 255d));
            }
            gradient.appendChild(stop);
        }
    }

    /**
     * 写入非单位渐变变换。
     *
     * @param gradient  渐变元素
     * @param transform 渐变变换
     * @param ctx       SVG 生成上下文
     */
    private void applyGradientTransform(Element gradient, AffineTransform transform, SVGGeneratorContext ctx) {
        if (transform == null || transform.isIdentity()) {
            return;
        }
        String matrix = String.join(" ",
                ctx.doubleString(transform.getScaleX()), ctx.doubleString(transform.getShearY()),
                ctx.doubleString(transform.getShearX()), ctx.doubleString(transform.getScaleY()),
                ctx.doubleString(transform.getTranslateX()), ctx.doubleString(transform.getTranslateY()));
        gradient.setAttributeNS(null, "gradientTransform", "matrix(" + matrix + ")");
    }

    /**
     * 把 Java2D 循环方式映射为 SVG spreadMethod。
     *
     * @param cycleMethod 循环方式
     * @return SVG spreadMethod
     */
    private String spreadMethod(MultipleGradientPaint.CycleMethod cycleMethod) {
        if (cycleMethod == MultipleGradientPaint.CycleMethod.REFLECT) {
            return "reflect";
        }
        if (cycleMethod == MultipleGradientPaint.CycleMethod.REPEAT) {
            return "repeat";
        }
        return "pad";
    }

    /**
     * 颜色转 #rrggbb。
     *
     * @param color 颜色
     * @return 十六进制颜色
     */
    private String toHex(Color color) {
        return String.format(Locale.ROOT, "#%02x%02x%02x",
                color.getRed(), color.getGreen(), color.getBlue());
    }
}

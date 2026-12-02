package org.ofdrw.converter;

import org.apache.batik.anim.dom.SVGDOMImplementation;
import org.apache.batik.dom.GenericDOMImplementation;
import org.apache.batik.svggen.SVGGeneratorContext;
import org.apache.batik.svggen.SVGGraphics2D;
import org.apache.batik.svggen.SVGGraphics2DIOException;
import org.ofdrw.converter.svg.SVGGradientExtensionHandler;
import org.ofdrw.core.basicType.ST_Box;
import org.ofdrw.reader.OFDReader;
import org.ofdrw.reader.PageInfo;
import org.w3c.dom.DOMImplementation;
import org.w3c.dom.Document;

import java.awt.*;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;

/**
 * SVG转换类
 *
 * @author qaqtutu
 * @version iandjava
 * @since 2021-05-06 23:00:01
 */
public class SVGMaker extends AWTMaker {

    /**
     * 页面背景色；null 表示透明背景
     */
    private Color backgroundColor = Color.WHITE;

    /**
     * 创建SVG转换对象实例
     * <p>
     * OFD内部使用毫米作为基本单位
     *
     * @param reader OFD解析器
     * @param ppm    每毫米像素数量(Pixels per millimeter)
     */
    public SVGMaker(OFDReader reader, int ppm) {
        super(reader, ppm);
    }

    /**
     * 创建SVG转换对象实例
     * <p>
     * OFD内部使用毫米作为基本单位
     *
     * @param reader OFD解析器
     * @param ppm    每毫米像素数量(Pixels per millimeter) 调用CommonUtil.dpiToPpm(200) 给定DPI下的像素数量
     */

    public SVGMaker(OFDReader reader, double ppm) {
        super(reader, ppm);
    }

    /**
     * 渲染OFD页面为SVG
     *
     * @param pageIndex 页码，从0起
     * @return 渲染完成的SVG字符串
     */
    public String makePage(int pageIndex) {
        if (pageIndex < 0 || pageIndex >= pages.size()) {
            throw new GeneralConvertException(String.format("%s 不是有效索引", pageIndex));
        }
        PageInfo pageInfo = pages.get(pageIndex);
        ST_Box pageBox = pageInfo.getSize();

        int pageWidthPixel = pixelSize(pageBox.getWidth());
        int pageHeightPixel = pixelSize(pageBox.getHeight());

        DOMImplementation domImpl = GenericDOMImplementation.getDOMImplementation();

        // Create an instance of org.w3c.dom.Document.
        Document document = domImpl.createDocument(SVGDOMImplementation.SVG_NAMESPACE_URI, "svg", null);

        // Create an instance of the SVG Generator. 自定义扩展补齐 Batik 不支持的多色标渐变。
        SVGGeneratorContext generatorContext = SVGGeneratorContext.createDefault(document);
        generatorContext.setExtensionHandler(new SVGGradientExtensionHandler());
        SVGGraphics2D svgGenerator = new SVGGraphics2D(generatorContext, false);
        svgGenerator.setSVGCanvasSize(new Dimension(pageWidthPixel, pageHeightPixel));
        // 先铺页面底色，再绘制内容；null 表示保持透明，便于印章等场景单独使用
        if (backgroundColor != null) {
            Color oldColor = svgGenerator.getColor();
            svgGenerator.setColor(backgroundColor);
            svgGenerator.fillRect(0, 0, pageWidthPixel, pageHeightPixel);
            svgGenerator.setColor(oldColor);
        }

        writePage(svgGenerator, pageInfo, null);

        // Finally, stream out SVG to the standard output using
        // UTF-8 encoding.
        boolean useCSS = false; // we want to use CSS style attributes

        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        try (Writer out = new OutputStreamWriter(outputStream, StandardCharsets.UTF_8)) {
            svgGenerator.stream(out, useCSS);
        } catch (SVGGraphics2DIOException e) {
            throw new GeneralConvertException("SVG序列化失败", e);
        } catch (IOException e) {
            throw new GeneralConvertException("SVG输出失败", e);
        }
        return new String(outputStream.toByteArray(), StandardCharsets.UTF_8);
    }

    /**
     * 设置页面背景色。
     * <p>
     * 默认白色，与 {@code CanvasImageExporter} / PDF 输出一致；传 null 表示透明背景。
     *
     * @param backgroundColor 背景色，可为 null
     */
    public void setBackground(Color backgroundColor) {
        this.backgroundColor = backgroundColor;
    }

    /**
     * 获取页面背景色。
     *
     * @return 背景色，null 表示透明
     */
    public Color getBackground() {
        return backgroundColor;
    }

    /**
     * 按页毫米尺寸计算 SVG 画布像素尺寸。
     * <p>
     * 与图片导出保持一致采用向上取整；{@code 1e-6} 像素只用于抵消浮点乘法误差，
     * 避免 {@code 228.6mm × 96/25.4} 这类本应为整数的值被多算 1px。
     *
     * @param millimeters 页面宽度或高度，单位：毫米
     * @return 画布像素尺寸，单位：像素，至少为 1
     */
    private int pixelSize(double millimeters) {
        return Math.max(1, (int) Math.ceil(ppm * millimeters - 1e-6));
    }

//    /**
//     * SVG只支持有限的颜色混合，使用透明度混合
//     */
//    @Override
//    protected Composite getStampComposite() {
//        return AlphaComposite.getInstance(AlphaComposite.SRC_ATOP, config.getStampOpacity());
//    }
}

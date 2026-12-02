package org.ofdrw.converter.export;

import org.apache.batik.anim.dom.SVGDOMImplementation;
import org.apache.batik.svggen.SVGGeneratorContext;
import org.apache.batik.svggen.SVGPaintDescriptor;
import org.apache.batik.transcoder.TranscoderInput;
import org.apache.batik.transcoder.TranscoderOutput;
import org.apache.batik.transcoder.image.PNGTranscoder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.ofdrw.converter.svg.SVGGradientExtensionHandler;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.LinearGradientPaint;
import java.awt.MultipleGradientPaint;
import java.awt.RadialGradientPaint;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SVG 多色标渐变导出回归。
 * <p>
 * Batik 1.19 只识别 {@link java.awt.GradientPaint}，OFD 的 AxialShd / RadialShd 会变成黑色；
 * 本用例同时校验自定义渐变定义与国徽红色的实际渲染结果。
 */
class SVGGradientExportTest {

    /**
     * 96 DPI 对应的每毫米像素数量
     */
    private static final double PPM_96_DPI = 96d / 25.4d;

    /**
     * 含径向渐变的样本文档：采矿许可证，国徽为红色径向渐变
     */
    static final Path GRADIENT_SAMPLE = Paths.get("src/test/resources/testPathClip.ofd");

    @Test
    @DisplayName("线性渐变转换为 SVG linearGradient 且保留全部色标")
    void linearGradientIsConverted() {
        Document document = SVGDOMImplementation.getDOMImplementation()
                .createDocument(SVGDOMImplementation.SVG_NAMESPACE_URI, "svg", null);
        SVGGeneratorContext context = SVGGeneratorContext.createDefault(document);
        SVGGradientExtensionHandler handler = new SVGGradientExtensionHandler();
        float[] fractions = {0f, 0.5f, 1f};
        Color[] colors = {Color.RED, Color.GREEN, Color.BLUE};
        LinearGradientPaint paint = new LinearGradientPaint(
                new Point2D.Double(0, 0), new Point2D.Double(100, 0), fractions, colors,
                MultipleGradientPaint.CycleMethod.NO_CYCLE);

        SVGPaintDescriptor descriptor = handler.handlePaint(paint, context);
        assertNotNull(descriptor, "线性渐变应被转换");
        Element definition = descriptor.getDef();
        assertEquals("linearGradient", definition.getTagName());
        assertEquals("userSpaceOnUse", definition.getAttribute("gradientUnits"));
        NodeList stops = definition.getElementsByTagName("stop");
        assertEquals(3, stops.getLength(), "三个色标都应写入");
        assertTrue(descriptor.getPaintValue().startsWith("url(#"), "填充应引用渐变定义");
    }

    @Test
    @DisplayName("径向渐变转换为 SVG radialGradient")
    void radialGradientIsConverted() {
        Document document = SVGDOMImplementation.getDOMImplementation()
                .createDocument(SVGDOMImplementation.SVG_NAMESPACE_URI, "svg", null);
        SVGGeneratorContext context = SVGGeneratorContext.createDefault(document);
        SVGGradientExtensionHandler handler = new SVGGradientExtensionHandler();
        float[] fractions = {0f, 1f};
        Color[] colors = {new Color(217, 37, 40), new Color(168, 41, 46)};
        RadialGradientPaint paint = new RadialGradientPaint(
                new Point2D.Double(50, 50), 60f, new Point2D.Double(50, 50), fractions, colors,
                MultipleGradientPaint.CycleMethod.NO_CYCLE);

        SVGPaintDescriptor descriptor = handler.handlePaint(paint, context);
        assertNotNull(descriptor, "径向渐变应被转换");
        Element definition = descriptor.getDef();
        assertEquals("radialGradient", definition.getTagName());
        assertEquals("60", definition.getAttribute("r"));
        assertEquals(2, definition.getElementsByTagName("stop").getLength());
    }

    @Test
    @DisplayName("国徽径向渐变实际渲染为红色，而不是黑色")
    void radialGradientRendersRedEmblem(@TempDir Path outDir) throws Exception {
        try (SVGExporter exporter = new SVGExporter(GRADIENT_SAMPLE, outDir, PPM_96_DPI)) {
            exporter.export(0);
        }
        String svg = new String(Files.readAllBytes(outDir.resolve("0.svg")), StandardCharsets.UTF_8);
        assertTrue(svg.contains("radialGradient"), "SVG 中应出现径向渐变定义");

        BufferedImage image = rasterize(outDir.resolve("0.svg"));
        int redPixels = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int rgb = image.getRGB(x, y);
                int r = (rgb >>> 16) & 0xFF;
                int g = (rgb >>> 8) & 0xFF;
                int b = rgb & 0xFF;
                if (r > 150 && g < 90 && b < 90) {
                    redPixels++;
                }
            }
        }
        assertTrue(redPixels > 20000,
                "国徽红色区域应恢复，实际红色像素数为 " + redPixels);
    }

    /**
     * 用 Batik 把 SVG 光栅化为 PNG。
     *
     * @param svg SVG 文件
     * @return 光栅化结果
     */
    private static BufferedImage rasterize(Path svg) throws Exception {
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        try (InputStream in = Files.newInputStream(svg);
             OutputStream out = png) {
            new PNGTranscoder().transcode(new TranscoderInput(in), new TranscoderOutput(out));
        }
        return ImageIO.read(new ByteArrayInputStream(png.toByteArray()));
    }
}

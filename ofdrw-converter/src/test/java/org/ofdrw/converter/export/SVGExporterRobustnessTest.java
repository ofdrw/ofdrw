package org.ofdrw.converter.export;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.apache.batik.transcoder.TranscoderInput;
import org.apache.batik.transcoder.TranscoderOutput;
import org.apache.batik.transcoder.image.PNGTranscoder;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SVG 导出基础行为回归：画布尺寸取整、UTF-8 输出与重复导出编号。
 */
class SVGExporterRobustnessTest {

    /**
     * 96 DPI 对应的每毫米像素数量
     */
    private static final double PPM_96_DPI = 96d / 25.4d;

    /**
     * 测试样本：增值税电子发票，第 1 页为 210mm × 140mm
     */
    static final Path OFD_SAMPLE = Paths.get("src/test/resources/999.ofd");

    /**
     * SVG 根节点宽度/高度属性
     */
    private static final Pattern CANVAS_SIZE =
            Pattern.compile("<svg[^>]*?width=\"(\\d+)\"[^>]*?height=\"(\\d+)\"");

    @Test
    @DisplayName("画布尺寸按页面毫米向上取整，与图片导出保持一致")
    void canvasSizeUsesCeil(@TempDir Path outDir) throws Exception {
        try (SVGExporter exporter = new SVGExporter(OFD_SAMPLE, outDir, PPM_96_DPI)) {
            exporter.export(0);
        }
        String svg = new String(Files.readAllBytes(outDir.resolve("0.svg")), StandardCharsets.UTF_8);
        Matcher matcher = CANVAS_SIZE.matcher(svg);
        assertTrue(matcher.find(), "SVG 根节点应包含 width/height");
        assertEquals(794, Integer.parseInt(matcher.group(1)), "210mm × 96/25.4 应向上取整为 794px");
        assertEquals(530, Integer.parseInt(matcher.group(2)), "140mm × 96/25.4 应向上取整为 530px");
    }

    @Test
    @DisplayName("默认保留图元 Boundary 裁剪")
    void boundaryClipEnabledByDefault(@TempDir Path outDir) throws Exception {
        try (SVGExporter exporter = new SVGExporter(OFD_SAMPLE, outDir, PPM_96_DPI)) {
            assertTrue(exporter.svgMaker.config.isClip(), "SVG 导出应默认保留 Boundary 裁剪");
        }
    }

    @Test
    @DisplayName("SVG 以 UTF-8 写出且内容完整")
    void writesUtf8Svg(@TempDir Path outDir) throws Exception {
        try (SVGExporter exporter = new SVGExporter(OFD_SAMPLE, outDir, PPM_96_DPI)) {
            exporter.export(0);
        }
        byte[] bytes = Files.readAllBytes(outDir.resolve("0.svg"));
        String svg = new String(bytes, StandardCharsets.UTF_8);
        assertTrue(svg.startsWith("<?xml"), "SVG 应以 XML 声明开头");
        assertTrue(svg.contains("<svg"), "SVG 应包含根节点");
        assertFalse(svg.contains("\uFFFD"), "UTF-8 解码后不应出现替换字符");
    }

    @Test
    @DisplayName("默认白色页面背景，可关闭为透明")
    void backgroundIsWhiteByDefault(@TempDir Path outDir) throws Exception {
        try (SVGExporter exporter = new SVGExporter(OFD_SAMPLE, outDir, PPM_96_DPI)) {
            exporter.export(0);
        }
        BufferedImage opaque = rasterize(outDir.resolve("0.svg"));
        assertEquals(0xFFFFFFFF, opaque.getRGB(0, 0), "默认背景应为不透明白色");

        Path transparentDir = outDir.resolve("transparent");
        try (SVGExporter exporter = new SVGExporter(OFD_SAMPLE, transparentDir, PPM_96_DPI)) {
            exporter.setBackground(null);
            exporter.export(0);
        }
        BufferedImage transparent = rasterize(transparentDir.resolve("0.svg"));
        assertEquals(0, transparent.getRGB(0, 0) >>> 24, "setBackground(null) 应输出透明背景");
    }

    /**
     * 用 Batik 把 SVG 光栅化为 PNG，便于检查背景像素。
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

    @Test
    @DisplayName("重复导出从 0 重新编号，不累积文件序号")
    void repeatedExportResetsIndex(@TempDir Path outDir) throws Exception {
        try (SVGExporter exporter = new SVGExporter(OFD_SAMPLE, outDir, PPM_96_DPI)) {
            exporter.export(0);
            List<Path> first = exporter.getSvgFilePaths();
            assertEquals(1, first.size());
            assertTrue(Files.exists(first.get(0)));

            exporter.export(0);
            List<Path> second = exporter.getSvgFilePaths();
            assertEquals(1, second.size(), "第二次导出应覆盖 0.svg，而不是新增 1.svg");
            assertEquals("0.svg", second.get(0).getFileName().toString());
            assertFalse(Files.exists(outDir.resolve("1.svg")), "不应残留上一轮编号的文件");
        }
    }
}

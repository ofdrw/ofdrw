package org.ofdrw.converter.export;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ReadDirection 文字在图片导出中的集成回归。
 * <p>
 * 样本中的汉字文字对象使用 ReadDirection=90 与旋转 CTM；修复前字号/起点被重复变换，
 * 大部分字形落到 Boundary 外并被裁掉，页面文字非白比例明显偏低。
 */
class DirectionalTextImageExportTest {

    /**
     * 96 DPI 对应的每毫米像素数量
     */
    private static final double PPM_96_DPI = 96d / 25.4d;

    /**
     * 含多方向文字的样本文档
     */
    static final Path OFD_SAMPLE = Paths.get("src/test/resources/multi-type-text.ofd");

    @Test
    @DisplayName("ReadDirection=90 文字不再散架或被 Boundary 裁掉")
    void directionalTextIsRendered(@TempDir Path outDir) throws Exception {
        try (CanvasImageExporter exporter = new CanvasImageExporter(OFD_SAMPLE, outDir)) {
            exporter.setPPM(PPM_96_DPI);
            exporter.setImageFormat("PNG");
            exporter.setMaxPixels(0);
            // 第 3、4、5 页分别为正文、图文混排、字号示例，均包含旋转文字
            exporter.export(2, 3, 4);
        }
        assertTextRatio(outDir.resolve("page-2.png"), 0.05, "第 3 页正文");
        assertTextRatio(outDir.resolve("page-3.png"), 0.10, "第 4 页图文");
        assertTextRatio(outDir.resolve("page-4.png"), 0.03, "第 5 页字号示例");
    }

    /**
     * 断言页面非白像素比例，用于发现文字整体被裁或未绘制。
     *
     * @param image  页面图片
     * @param minRatio 最小非白比例
     * @param pageDesc 页面描述，仅用于断言信息
     */
    private static void assertTextRatio(Path image, double minRatio, String pageDesc) throws Exception {
        BufferedImage bufferedImage = ImageIO.read(image.toFile());
        long nonWhite = 0;
        long total = (long) bufferedImage.getWidth() * bufferedImage.getHeight();
        for (int y = 0; y < bufferedImage.getHeight(); y++) {
            for (int x = 0; x < bufferedImage.getWidth(); x++) {
                int rgb = bufferedImage.getRGB(x, y);
                int r = (rgb >>> 16) & 0xFF;
                int g = (rgb >>> 8) & 0xFF;
                int b = rgb & 0xFF;
                if (r < 250 || g < 250 || b < 250) {
                    nonWhite++;
                }
            }
        }
        double ratio = (double) nonWhite / total;
        assertTrue(ratio > minRatio,
                pageDesc + " 非白比例应大于 " + minRatio + "，实际为 " + String.format("%.4f", ratio));
    }
}

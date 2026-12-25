package org.ofdrw.converter.pdf.textobj;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.ofdrw.converter.canvas.BufferedImageSurface;
import org.ofdrw.converter.canvas.CanvasImageMaker;
import org.ofdrw.converter.ofdconverter.PDFConverter;
import org.ofdrw.core.basicStructure.pageObj.Page;
import org.ofdrw.core.basicStructure.pageObj.layer.PageBlockType;
import org.ofdrw.core.basicStructure.pageObj.layer.block.CT_PageBlock;
import org.ofdrw.core.basicStructure.pageObj.layer.block.TextObject;
import org.ofdrw.core.text.TextCode;
import org.ofdrw.reader.OFDReader;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * PDF → OFD 的裁剪与文字描边回归（Issue #419）
 * <p>
 * 覆盖两个缺陷：
 * <ol>
 *     <li>PDF 中被裁剪区截断的文字，转换后整个文字对象完整显示；</li>
 *     <li>PDF 用“填充+描边”加粗文字时，OFD 的 {@code LineWidth} 被额外乘了字号，
 *     导致文字明显过粗。</li>
 * </ol>
 * <p>
 * 复现样本已入库：{@code src/test/resources/issue419/issue419-clip.pdf}、
 * {@code issue419-bold.pdf} 与 {@code issue419-multiline.pdf}。样本由 PDFBox 生成，
 * 内嵌 DejaVu Sans ASCII 子集的完整字体程序（保留 cmap），保证文字对象化与字体嵌入链路可复测。
 *
 * @author 权观宇
 * @since 2.5.4
 */
class TextObjectClipAndStrokeTest {

    /**
     * 复现样本目录（模块目录下执行 mvn test 时）
     */
    private static final Path MODULE_FIXTURES = Paths.get("src/test/resources/issue419");

    /**
     * 复现样本目录（仓库根目录下执行时）
     */
    private static final Path ROOT_FIXTURES = Paths.get("ofdrw-converter/src/test/resources/issue419");

    /**
     * 每个毫米对应的像素数，单位：像素/毫米
     */
    private static final double PPM = 2.0d;

    /**
     * 每毫米对应的 PDF 用户空间单位，单位：pt/mm
     */
    private static final double PT_PER_MM = 72d / 25.4d;

    /**
     * 临时目录
     */
    @TempDir
    Path tempDir;

    @Test
    @DisplayName("PDF 中被裁剪的文字在 OFD 中仍按裁剪区截断")
    void clippedTextStaysClipped() throws Exception {
        Path pdf = sample("issue419-clip.pdf");
        // 样本中的裁剪区（PDF 用户空间）：(10, 50)-(130, 90) pt
        final float clipX = 10f;
        final float clipY = 50f;
        final float clipW = 120f;
        final float clipH = 40f;
        Path ofd = tempDir.resolve("clipped.ofd");
        convert(pdf, ofd);

        // 文字仍然对象化，且裁剪区被写入
        List<TextObject> texts = readTextObjects(ofd);
        assertEquals(1, texts.size(), "被裁剪的文字仍应输出为一个文字对象");
        assertEquals("ABCDEFGHIJKLMNOPQRSTUVWXYZ", content(texts.get(0)), "文字内容不应因裁剪而丢失");
        assertNotNull(texts.get(0).getClips(), "文字对象应携带裁剪区");
        assertTrue(!texts.get(0).getClips().getClips().isEmpty(), "文字对象应携带裁剪区");

        // 渲染后，裁剪区外不应出现文字墨迹
        BufferedImage image = render(ofd);
        double clipLeftMm = clipX / PT_PER_MM;
        double clipTopMm = (150d - (clipY + clipH)) / PT_PER_MM;
        double clipRightMm = (clipX + clipW) / PT_PER_MM;
        double clipBottomMm = (150d - clipY) / PT_PER_MM;
        assertInkOnlyInsideClip(image, clipLeftMm, clipTopMm, clipRightMm, clipBottomMm);
    }

    @Test
    @DisplayName("多行文字只保留裁剪区内左上角部分")
    void multiLineTextStaysClipped() throws Exception {
        Path pdf = sample("issue419-multiline.pdf");
        Path ofd = tempDir.resolve("multiline.ofd");
        convert(pdf, ofd);

        List<TextObject> texts = readTextObjects(ofd);
        assertEquals(3, texts.size(), "每一行文字应分别输出为一个文字对象");
        assertEquals("LINE ONE", content(texts.get(0)), "第一行文字内容不应因裁剪而丢失");
        assertEquals("LINE TWO", content(texts.get(1)), "第二行文字内容不应因裁剪而丢失");
        assertEquals("LINE THREE", content(texts.get(2)), "第三行文字内容不应因裁剪而丢失");
        for (TextObject text : texts) {
            assertNotNull(text.getClips(), "每行文字对象都应携带裁剪区");
            assertTrue(!text.getClips().getClips().isEmpty(), "每行文字对象都应携带裁剪区");
        }

        // 裁剪区（PDF 用户空间）：(10, 160)-(90, 190) pt，页面高 200pt
        BufferedImage image = render(ofd);
        double clipLeftMm = 10d / PT_PER_MM;
        double clipTopMm = (200d - 190d) / PT_PER_MM;
        double clipRightMm = 90d / PT_PER_MM;
        double clipBottomMm = (200d - 160d) / PT_PER_MM;
        assertInkOnlyInsideClip(image, clipLeftMm, clipTopMm, clipRightMm, clipBottomMm);
    }

    @Test
    @DisplayName("文字描边线宽按 PDF 用户空间换算，不随字号放大")
    void boldStrokeKeepsPdfLineWidth() throws Exception {
        Path pdf = sample("issue419-bold.pdf");
        final float lineWidthPt = 0.4f;
        Path ofd = tempDir.resolve("bold.ofd");
        convert(pdf, ofd);

        List<TextObject> texts = readTextObjects(ofd);
        assertEquals(1, texts.size(), "加粗文字应输出为一个文字对象");
        TextObject title = texts.get(0);
        assertTrue(Boolean.TRUE.equals(title.getStroke()), "加粗文字应启用描边");
        assertNotNull(title.getLineWidth(), "启用描边时应写入 LineWidth");
        double expectedMm = lineWidthPt / PT_PER_MM;
        assertEquals(expectedMm, title.getLineWidth(), 1e-3d,
                "LineWidth 应为 PDF 线宽换算到 mm，不能按字号放大");
    }

    /**
     * 取复现样本路径
     *
     * @param name 样本文件名（含扩展名）
     * @return 样本路径
     */
    private static Path sample(String name) {
        Path module = MODULE_FIXTURES.resolve(name);
        if (Files.isRegularFile(module)) {
            return module;
        }
        Path root = ROOT_FIXTURES.resolve(name);
        assertTrue(Files.isRegularFile(root), "缺少复现样本：" + name);
        return root;
    }

    /**
     * 转换 PDF 为 OFD
     *
     * @param pdf 输入 PDF
     * @param ofd 输出 OFD
     * @throws Exception 转换失败
     */
    private static void convert(Path pdf, Path ofd) throws Exception {
        Files.deleteIfExists(ofd);
        try (PDFConverter converter = new PDFConverter(ofd)) {
            converter.convert(pdf);
        }
    }

    /**
     * 读取 OFD 第一页的文字对象
     *
     * @param ofd OFD 文件
     * @return 文字对象列表
     * @throws Exception 读取失败
     */
    private static List<TextObject> readTextObjects(Path ofd) throws Exception {
        List<TextObject> out = new ArrayList<>();
        try (OFDReader reader = new OFDReader(ofd)) {
            Page page = reader.getPage(1);
            assertNotNull(page, "应存在第 1 页");
            for (Object layer : page.getContent().getLayers()) {
                collect(((CT_PageBlock) layer).getPageBlocks(), out);
            }
        }
        return out;
    }

    /**
     * 递归收集文字对象
     *
     * @param blocks 页面块
     * @param out    输出列表
     */
    private static void collect(List<PageBlockType> blocks, List<TextObject> out) {
        if (blocks == null) {
            return;
        }
        for (PageBlockType b : blocks) {
            if (b instanceof TextObject) {
                out.add((TextObject) b);
            } else if (b instanceof CT_PageBlock) {
                collect(((CT_PageBlock) b).getPageBlocks(), out);
            }
        }
    }

    /**
     * 读取文字对象的文本内容
     *
     * @param text 文字对象
     * @return 文本内容
     */
    private static String content(TextObject text) {
        StringBuilder sb = new StringBuilder();
        for (TextCode code : text.getTextCodes()) {
            sb.append(code.getContent());
        }
        return sb.toString();
    }

    /**
     * 断言渲染结果中裁剪区内有文字墨迹，裁剪区外没有文字墨迹
     *
     * @param image       渲染位图
     * @param clipLeftMm  裁剪区左边界，单位 mm
     * @param clipTopMm   裁剪区上边界，单位 mm
     * @param clipRightMm 裁剪区右边界，单位 mm
     * @param clipBottomMm 裁剪区下边界，单位 mm
     */
    private static void assertInkOnlyInsideClip(BufferedImage image, double clipLeftMm, double clipTopMm,
                                                double clipRightMm, double clipBottomMm) {
        final double marginMm = 1.0d;
        int inkInside = 0;
        int inkOutside = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if (!isDark(image.getRGB(x, y))) {
                    continue;
                }
                double xMm = x / PPM;
                double yMm = y / PPM;
                boolean inside = xMm >= clipLeftMm - marginMm && xMm <= clipRightMm + marginMm
                        && yMm >= clipTopMm - marginMm && yMm <= clipBottomMm + marginMm;
                if (inside) {
                    inkInside++;
                } else {
                    inkOutside++;
                }
            }
        }
        assertTrue(inkInside > 0, "裁剪区内应有文字墨迹");
        assertEquals(0, inkOutside, "裁剪区外不应出现文字墨迹");
    }

    /**
     * 渲染 OFD 第一页
     *
     * @param ofd OFD 文件
     * @return 位图
     * @throws Exception 渲染失败
     */
    private static BufferedImage render(Path ofd) throws Exception {
        try (OFDReader reader = new OFDReader(ofd)) {
            int w = (int) Math.ceil(PPM * reader.getPageList().get(0).getSize().getWidth());
            int h = (int) Math.ceil(PPM * reader.getPageList().get(0).getSize().getHeight());
            BufferedImageSurface surface = new BufferedImageSurface(w, h, Color.WHITE);
            new CanvasImageMaker(reader, PPM).drawPage(surface, 0);
            return surface.getImage();
        }
    }

    /**
     * 判断像素是否为深色墨迹
     *
     * @param rgb 像素值
     * @return true - 深色
     */
    private static boolean isDark(int rgb) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        return r < 128 && g < 128 && b < 128;
    }
}

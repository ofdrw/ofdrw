package org.ofdrw.converter.regression;

import org.junit.jupiter.api.Test;
import org.ofdrw.converter.ofdconverter.PDFConverter;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * PDF 转 OFD 的图片编码与资源去重回归测试。
 * <p>
 * 覆盖 JPEG 原始字节直通、透明/索引色图片保留 PNG、其余不透明图片重编码 JPEG，
 * 以及内容相同的图片只写入一份资源。
 *
 * @author ofdrw
 * @since 2.5.3
 */
class PdfImageOptimizeTest {

    /**
     * 测试资源根目录
     */
    private static final Path RES = Paths.get("src/test/resources");

    /**
     * 测试输出目录
     */
    private static final Path OUT = Paths.get("target/pdf-image-optimize");

    @Test
    void jpegPassthroughAndDedup() throws Exception {
        Path src = RES.resolve("pdf-match/containsJPEG.pdf");
        Path ofd = convert(src, "containsJPEG.ofd");
        assertTrue(Files.size(ofd) < Files.size(src) * 1.5,
                "JPEG 直通后 OFD 体积应接近源 PDF，实际：" + Files.size(ofd));
        List<ZipEntry> images = imageResources(ofd);
        assertEquals(1, images.size(), "两张内容相同的图片应去重为一份资源");
        assertEquals(479866, images.get(0).getSize(), "直通资源应与 PDF 内原始 JPEG 字节一致");
        assertTrue(documentRes(ofd).contains("Format=\"JPEG\""));
    }

    @Test
    void transparentImageStaysPng() throws Exception {
        Path src = RES.resolve("pdf-match/1.pdf");
        Path ofd = convert(src, "transparent.ofd");
        assertTrue(documentRes(ofd).contains("Format=\"PNG\""));
    }

    @Test
    void indexedImageStaysPng() throws Exception {
        Path src = RES.resolve("pdf-textobj/V4RideRight.pdf");
        Path ofd = convert(src, "indexed.ofd");
        assertTrue(documentRes(ofd).contains("Format=\"PNG\""));
    }

    @Test
    void flateImageIsReencodedAsJpeg() throws Exception {
        Path src = RES.resolve("pdf-match/testImageNotFound.pdf");
        Path ofd = convert(src, "flate.ofd");
        assertTrue(documentRes(ofd).contains("Format=\"JPEG\""));
    }

    /**
     * 转换指定 PDF 到输出目录
     *
     * @param src  源 PDF
     * @param name 输出文件名
     * @return 输出 OFD 路径
     * @throws Exception 转换异常
     */
    private Path convert(Path src, String name) throws Exception {
        Files.createDirectories(OUT);
        Path ofd = OUT.resolve(name);
        Files.deleteIfExists(ofd);
        try (PDFConverter converter = new PDFConverter(ofd)) {
            converter.convert(src);
        }
        return ofd;
    }

    /**
     * 读取 OFD 中的图片资源条目
     *
     * @param ofd OFD 文件
     * @return 图片资源条目
     * @throws IOException 读取异常
     */
    private List<ZipEntry> imageResources(Path ofd) throws IOException {
        List<ZipEntry> result = new ArrayList<>();
        try (ZipFile zip = new ZipFile(ofd.toFile())) {
            zip.stream().filter(entry -> !entry.isDirectory() && isImage(entry.getName()))
                    .forEach(result::add);
        }
        return result;
    }

    /**
     * 判断资源文件是否为图片
     *
     * @param name 资源路径
     * @return {@code true} 表示图片
     */
    private static boolean isImage(String name) {
        String lower = name.toLowerCase();
        return lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png");
    }

    /**
     * 读取 DocumentRes.xml 内容
     *
     * @param ofd OFD 文件
     * @return XML 文本
     * @throws IOException 读取异常
     */
    private String documentRes(Path ofd) throws IOException {
        try (ZipFile zip = new ZipFile(ofd.toFile())) {
            ZipEntry entry = zip.getEntry("Doc_0/DocumentRes.xml");
            assertNotNull(entry, "缺少 DocumentRes.xml");
            return new String(read(zip.getInputStream(entry)), StandardCharsets.UTF_8);
        }
    }

    /**
     * 读取输入流全部字节
     *
     * @param in 输入流
     * @return 字节数组
     * @throws IOException 读取异常
     */
    private static byte[] read(InputStream in) throws IOException {
        try (InputStream input = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = input.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }
}

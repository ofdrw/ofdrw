package org.ofdrw.font;

import org.apache.commons.io.IOUtils;
import org.ofdrw.converter.font.MemoryTTFDataStream;
import org.ofdrw.converter.font.TrueTypeCollection;
import org.ofdrw.converter.font.TrueTypeFont;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;

/**
 * 随 jar 分发的内嵌字体
 * <p>
 * 字体文件位于本模块 {@code resources/fonts} 下，通过类加载器读取，不依赖操作系统字体目录，
 * 因此在不同平台上的可用性一致。
 *
 * @author 权观宇
 * @since 2.5.2
 */
public final class EmbeddedFont {

    private static final Logger log = LoggerFactory.getLogger(EmbeddedFont.class);

    /**
     * 内嵌思源黑体（Noto Sans CJK SC）资源路径，无衬线体，作为 CJK 回退首选
     */
    public static final String SANS = "/fonts/NotoSansCJKsc-Regular.otf";

    /**
     * 内嵌思源宋体（Noto Serif CJK SC）资源路径，衬线体，作为 CJK 回退备选
     */
    public static final String SERIF = "/fonts/NotoSerifCJKsc-Regular.otf";

    /**
     * CJK 回退字体的候选资源，按优先级排列
     */
    private static final String[] FALLBACK_RESOURCES = {SANS, SERIF};

    /**
     * 已加载的 CJK 回退字体，null 表示没有可用字体
     */
    private static volatile TrueTypeFont fallbackFont;

    /**
     * CJK 回退字体是否已完成加载尝试
     */
    private static volatile boolean fallbackLoaded;

    private EmbeddedFont() {
    }

    /**
     * 获取内嵌 CJK 回退字体
     * <p>
     * 依次尝试思源黑体、思源宋体，取第一个具备 Unicode cmap 的字体。
     * 加载结果缓存，重复调用不会重复解析字体文件。
     *
     * @return 内嵌 CJK 字体；资源均不可用时返回 null
     */
    public static TrueTypeFont fallback() {
        if (fallbackLoaded) {
            return fallbackFont;
        }
        synchronized (EmbeddedFont.class) {
            if (fallbackLoaded) {
                return fallbackFont;
            }
            for (String resource : FALLBACK_RESOURCES) {
                TrueTypeFont font = load(resource);
                if (font != null && hasUnicodeCmap(font)) {
                    fallbackFont = font;
                    break;
                }
            }
            fallbackLoaded = true;
            return fallbackFont;
        }
    }

    /**
     * 从 classpath 加载内嵌字体
     *
     * @param resource 字体资源路径，如 {@code /fonts/NotoSansCJKsc-Regular.otf}
     * @return 字体；资源不存在或解析失败时返回 null
     */
    public static TrueTypeFont load(String resource) {
        if (resource == null || resource.isEmpty()) {
            return null;
        }
        try (InputStream in = EmbeddedFont.class.getResourceAsStream(resource)) {
            if (in == null) {
                return null;
            }
            byte[] buf = IOUtils.toByteArray(in);
            if (buf.length == 0) {
                return null;
            }
            if (isTrueTypeCollection(buf)) {
                TrueTypeCollection ttc = new TrueTypeCollection().parse(new MemoryTTFDataStream(buf));
                return ttc.getNumFonts() > 0 ? ttc.getFontAtIndex(0) : null;
            }
            return new TrueTypeFont().parse(buf);
        } catch (Exception e) {
            log.warn("内嵌字体 {} 加载失败，原因: {}", resource, e.getMessage());
        }
        return null;
    }

    /**
     * 判断字体数据是否为字体集合（TTC）
     *
     * @param buf 字体数据
     * @return true 表示数据以 {@code ttcf} 标记开头
     */
    private static boolean isTrueTypeCollection(byte[] buf) {
        return buf != null && buf.length >= 4
                && buf[0] == 't' && buf[1] == 't' && buf[2] == 'c' && buf[3] == 'f';
    }

    /**
     * 判断字体是否具备可用于 Unicode 映射的 cmap
     *
     * @param font 字体
     * @return true 表示可按 Unicode 字符取字形
     */
    private static boolean hasUnicodeCmap(TrueTypeFont font) {
        try {
            return font.getUnicodeCmapLookup() != null;
        } catch (Exception e) {
            return false;
        }
    }
}

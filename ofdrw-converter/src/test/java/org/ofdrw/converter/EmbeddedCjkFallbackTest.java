package org.ofdrw.converter;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.ofdrw.converter.font.TrueTypeFont;
import org.ofdrw.font.EmbeddedFont;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 内嵌 CJK 回退字体测试
 * <p>
 * 验证思源黑体、思源宋体子集随 ofdrw-font 的 jar 分发，不依赖操作系统已安装字体，
 * 并且在没有 Unicode cmap 的字体上按 Unicode 补绘时优先使用内嵌字体。
 *
 * @author 权观宇
 * @since 2026-12-02
 */
class EmbeddedCjkFallbackTest {

    /**
     * 无 cmap 表的测试字体，用于触发 Unicode 回退
     */
    private static final String FONT_WITHOUT_CMAP = "src/test/resources/font_10.ttf";

    @Test
    @DisplayName("内嵌思源黑体可从 classpath 加载并覆盖常用汉字")
    void embeddedSansFontShouldCoverChinese() {
        TrueTypeFont font = EmbeddedFont.load(EmbeddedFont.SANS);

        assertNotNull(font, "内嵌思源黑体应可加载");
        assertTrue(glyphIdOf(font, '中') > 0, "应覆盖“中”字");
        assertTrue(glyphIdOf(font, '国') > 0, "应覆盖“国”字");
        assertTrue(glyphIdOf(font, '，') > 0, "应覆盖全角逗号");
    }

    @Test
    @DisplayName("内嵌思源宋体可从 classpath 加载并覆盖常用汉字")
    void embeddedSerifFontShouldCoverChinese() {
        TrueTypeFont font = EmbeddedFont.load(EmbeddedFont.SERIF);

        assertNotNull(font, "内嵌思源宋体应可加载");
        assertTrue(glyphIdOf(font, '文') > 0, "应覆盖“文”字");
        assertTrue(glyphIdOf(font, '字') > 0, "应覆盖“字”字");
    }

    @Test
    @DisplayName("CJK 回退字体固定为内嵌思源黑体")
    void fallbackShouldBeEmbeddedSansFont() {
        TrueTypeFont fallback = EmbeddedFont.fallback();

        assertNotNull(fallback, "内嵌回退字体不应为空");
        assertEquals("NotoSansCJKsc-Regular", fallback.psName, "回退字体应为内嵌思源黑体");
        assertTrue(FontLoader.supportsChinese(fallback), "内嵌字体应被判定为覆盖常用简体汉字");
    }

    @Test
    @DisplayName("字体无 cmap 时回退到内嵌思源黑体")
    void unicodeFallbackShouldUseEmbeddedSansFont() throws Exception {
        TrueTypeFont noCmap = new TrueTypeFont().parse(Files.readAllBytes(Paths.get(FONT_WITHOUT_CMAP)));
        assertNull(unicodeCmapOf(noCmap), "测试字体不应有 Unicode cmap");

        Method method = AWTMaker.class.getDeclaredMethod("unicodeCapableFont", TrueTypeFont.class);
        method.setAccessible(true);
        TrueTypeFont fallback = (TrueTypeFont) method.invoke(null, noCmap);

        assertNotNull(fallback, "回退字体不应为空");
        assertEquals("NotoSansCJKsc-Regular", fallback.psName, "回退字体应为内嵌思源黑体");
        assertTrue(glyphIdOf(fallback, '中') > 0, "回退字体应覆盖“中”字");
    }

    /**
     * 获取字符在字体 cmap 中的字形索引
     *
     * @param font 字体
     * @param c    待查询字符
     * @return 字形索引，0 表示 .notdef 或无法映射
     */
    private static int glyphIdOf(TrueTypeFont font, char c) {
        try {
            return font.getUnicodeCmapLookup().getGlyphId(c);
        } catch (Exception e) {
            return 0;
        }
    }

    /**
     * 获取字体的 Unicode cmap 查询表
     *
     * @param font 字体
     * @return cmap 查询表；字体没有 cmap 时返回 null
     */
    private static Object unicodeCmapOf(TrueTypeFont font) {
        try {
            return font.getUnicodeCmapLookup();
        } catch (Exception e) {
            return null;
        }
    }
}

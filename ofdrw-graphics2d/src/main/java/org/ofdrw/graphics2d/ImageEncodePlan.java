package org.ofdrw.graphics2d;

/**
 * 图片写入 OFD 时采用的编码计划。
 * <p>
 * 由 PDF 转换器按源图片的编码、透明与位深特征给出，画布据此决定资源写入方式：
 * 原始 JPEG 字节直通或按 JPEG 质量重编码；不设置计划时按 PNG 编码以保留透明通道。
 *
 * @author ofdrw
 * @since 2.5.3
 */
public final class ImageEncodePlan {

    /**
     * JPEG 重编码计划
     */
    private static final ImageEncodePlan JPEG_REENCODE = new ImageEncodePlan(null, 0, 0);

    /**
     * 原始 JPEG 字节，为 null 表示重编码
     */
    private final byte[] rawJpeg;

    /**
     * 原始像素宽度，单位：像素
     */
    private final int width;

    /**
     * 原始像素高度，单位：像素
     */
    private final int height;

    /**
     * 构造编码计划
     *
     * @param rawJpeg 原始 JPEG 字节，为 null 表示重编码
     * @param width   原始像素宽度，单位：像素
     * @param height  原始像素高度，单位：像素
     */
    private ImageEncodePlan(byte[] rawJpeg, int width, int height) {
        this.rawJpeg = rawJpeg;
        this.width = width;
        this.height = height;
    }

    /**
     * 构造 JPEG 原始字节直通计划
     *
     * @param rawJpeg 原始 JPEG 字节，不能为空
     * @param width   原始像素宽度，单位：像素
     * @param height  原始像素高度，单位：像素
     * @return JPEG 直通计划
     */
    public static ImageEncodePlan rawJpeg(byte[] rawJpeg, int width, int height) {
        return new ImageEncodePlan(rawJpeg, width, height);
    }

    /**
     * 获取 JPEG 重编码计划
     *
     * @return JPEG 重编码计划
     */
    public static ImageEncodePlan jpegReencode() {
        return JPEG_REENCODE;
    }

    /**
     * 是否为 JPEG 原始字节直通
     *
     * @return {@code true} 表示直通
     */
    public boolean isRawJpeg() {
        return rawJpeg != null;
    }

    /**
     * 是否为 JPEG 重编码
     *
     * @return {@code true} 表示重编码
     */
    public boolean isJpegReencode() {
        return this == JPEG_REENCODE;
    }

    /**
     * 获取原始 JPEG 字节
     *
     * @return 原始 JPEG 字节；非直通计划返回 null
     */
    public byte[] getRawBytes() {
        return rawJpeg;
    }

    /**
     * 获取原始像素宽度，单位：像素
     *
     * @return 原始像素宽度
     */
    public int getWidth() {
        return width;
    }

    /**
     * 获取原始像素高度，单位：像素
     *
     * @return 原始像素高度
     */
    public int getHeight() {
        return height;
    }
}

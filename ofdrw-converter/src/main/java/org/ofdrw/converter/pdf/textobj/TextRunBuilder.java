package org.ofdrw.converter.pdf.textobj;

import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.graphics.color.PDColor;
import org.apache.pdfbox.pdmodel.graphics.color.PDColorSpace;
import org.ofdrw.core.basicStructure.pageObj.layer.block.TextObject;
import org.ofdrw.core.basicType.ST_Array;
import org.ofdrw.core.basicType.ST_Box;
import org.ofdrw.core.basicType.ST_ID;
import org.ofdrw.core.graph.pathObj.AbbreviatedData;
import org.ofdrw.core.graph.pathObj.CT_Path;
import org.ofdrw.core.pageDescription.clips.CT_Clip;
import org.ofdrw.core.pageDescription.clips.Clips;
import org.ofdrw.core.pageDescription.color.color.CT_Color;
import org.ofdrw.core.text.CT_CGTransform;
import org.ofdrw.core.text.TextCode;
import org.ofdrw.graphics2d.OFDPageGraphics2D;

import java.io.IOException;

import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.NoninvertibleTransformException;
import java.awt.geom.PathIterator;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;

/**
 * 文字 run 构造器：把连续的同字体、同绘制属性的字形组织为一个 OFD 文字对象
 * <p>
 * 几何约定（均以页面 mm 为单位，与 {@code Pg} 的值域一致）：
 * <ul>
 *     <li>{@code Pg}：页面画布的当前变换 {@code Graphics2D#getTransform()}，把 PDF 用户空间（pt、y 向上）映射到 OFD 页面 mm（y 向下）；</li>
 *     <li>{@code TRM}：PDFBox 文字渲染矩阵，把文字空间（em 为单位）映射到 PDF 用户空间；</li>
 *     <li>{@code N = Pg × TRM}，对每个字形：{@code origin = N·(0,0)}、{@code em = |N·(0,1)|}；
 *     {@code linear} 为 {@code N} 的线性部分除以 {@code em}（y 列长度为 1，x 列长度即水平缩放）；</li>
 *     <li>对象坐标系：{@code linear} 把对象坐标系单位（1 em 的字号、以及与页面同单位的位移）
 *     映射到页面 mm；CTM 只写 {@code linear}，字形朝向与缩放由它表达；</li>
 *     <li>{@code Size}、{@code TextCode.X/Y}、{@code DeltaX/DeltaY} 与 {@code Boundary}
 *     一律在对象坐标系中给出（GB/T 33190-2016 表 45、表 46）；</li>
 *     <li>{@code Size} 取页面 em 除以 {@code linear} y 列长度，即对象坐标系里的字号，单位 mm；</li>
 *     <li>Delta 为相邻字形 origin 之差经 {@code linear} 逆变换到对象坐标系的结果；</li>
 *     <li>不写 HScale：非等比缩放已包含在 {@code linear} 的 x 列中，
 *     查看器按 {@code Size × |CTM x 列|} 决定字形可见宽度。</li>
 * </ul>
 *
 * @author 权观宇
 * @since 2.5.1
 */
public final class TextRunBuilder {

    /**
     * 单个文字对象包含的最大字形数，超过后分片
     */
    public static final int MAX_GLYPHS_PER_RUN = Integer.getInteger("ofdrw.textobj.maxGlyphs", 2000);

    /**
     * 缺 ToUnicode 且无法反查时使用的占位符（GB/T 33190-2016 规定）
     */
    static final String PLACEHOLDER = "\u00A4";

    /**
     * 对象坐标系分支中包围盒的最小外扩量，单位同字号（即对象坐标系单位，补偿取整误差）
     */
    private static final double PADDING_MM = 0.01d;

    /**
     * 对象坐标系中 1 个字形占用的宽度，单位同字号
     */
    private static final double OBJECT_EM_WIDTH = 1d;

    /**
     * 包围盒外扩比例（1%），避免查看器因浮点误差裁掉边缘
     */
    private static final double BOUNDARY_PADDING = 0.01;

    /**
     * 文字所在的 PDF 字体
     */
    private final PDFont font;

    /**
     * 该 run 的绘制属性快照
     */
    private final TextRunStyle style;

    /**
     * 页面画布（用于把字形包围盒换算到页面坐标系）
     */
    private final OFDPageGraphics2D pageGraphics;

    /**
     * CGTransform 的 GID 延迟改写登记：PDF 原始 GID 依次对应 {@link #build} 产出的每个 CGTransform 节点
     * <p>
     * 子集化时 old→new 映射在字体写出之后才确定；这里先按 PDF 原始 GID 写出 CGTransform，
     * 同时把节点交给 {@link PdfTextFonts#trackGid}，在 OFD 打包前统一改写为最终 GID。
     */
    private final List<Object[]> pendingGidNodes = new ArrayList<>();

    /**
     * 本 run 生效的裁剪区（页面坐标系，单位 mm，y 向下），null 表示不裁剪
     */
    private Area clipArea = null;

    /**
     * 字形集合
     */
    private final List<Glyph> glyphs = new ArrayList<>();

    /**
     * 字形轮廓在页面毫米下的包围盒并集（minX, minY, maxX, maxY）
     */
    private double minX = Double.MAX_VALUE;
    private double minY = Double.MAX_VALUE;
    private double maxX = -Double.MAX_VALUE;
    private double maxY = -Double.MAX_VALUE;

    /**
     * 字形基线点在对象坐标系下的包围盒并集（仅在有 CTM 时维护）
     */
    private double minObjX = 0d;
    private double maxObjX = 0d;
    private double minObjY = 0d;
    private double maxObjY = 0d;

    /**
     * 字形原点在页面毫米下的包围盒并集（minOriginX, minOriginY, maxOriginX, maxOriginY）
     */
    private double minOriginX = Double.MAX_VALUE;
    private double minOriginY = Double.MAX_VALUE;
    private double maxOriginX = -Double.MAX_VALUE;
    private double maxOriginY = -Double.MAX_VALUE;

    /**
     * run 的首个字形
     */
    private Glyph first;

    /**
     * 字体上伸部（页面 mm，自基线向上），取 run 内最大值
     */
    private double ascent = 0d;

    /**
     * 字体下伸部（页面 mm，自基线向下），取 run 内最大值
     */
    private double descent = 0d;

    /**
     * 创建文字 run
     *
     * @param font  字体
     * @param style 绘制属性快照
     */
    TextRunBuilder(PDFont font, TextRunStyle style, OFDPageGraphics2D pageGraphics) {
        this.font = font;
        this.style = style;
        this.pageGraphics = pageGraphics;
    }

    /**
     * 设置本 run 生效的裁剪区
     *
     * @param clipArea 页面坐标系下的裁剪区（单位 mm，y 向下）；null 表示不裁剪
     */
    void setClipArea(Area clipArea) {
        this.clipArea = clipArea;
    }

    /**
     * 判断当前 run 能否接纳新字形
     * <p>
     * {@code TextObject} 是强约束对象：Size、CTM 与 Fill/FillColor/Stroke/StrokeColor/LineWidth/Alpha
     * 均为对象级属性，由首个字形与构造时的绘制属性决定，对象内所有字形共享；
     * 字形之间的差异只能由 DeltaX/DeltaY 表达，因此一个文字对象只能承载<b>同一基线</b>的一条文字流。
     * <p>
     * 接纳条件逐项对应一个对象级属性：
     * <ul>
     *     <li>字号：对应 {@code Size}；</li>
     *     <li>基线：保证单条文字流（换行必须另起对象），判据在对象坐标系中计算；</li>
     *     <li>线性部分：对应 {@code CTM}；</li>
     *     <li>字形数量：控制单个对象体积。</li>
     * </ul>
     * 绘制属性在构造时已固定（见 {@link #style}），由调用方在构造前用
     * {@link TextRunStyle#sameAs} 比较，不参与本判据。
     *
     * @param glyph 待接纳的字形
     * @return true - 可以接纳
     */
    boolean accepts(Glyph glyph) {
        if (glyph == null) {
            return false;
        }
        if (glyphs.size() >= MAX_GLYPHS_PER_RUN) {
            return false;
        }
        if (first == null) {
            // 空 run 总是接纳首个字形
            return true;
        }
        return sameSize(glyph.em, first.em)
                && sameBaseline(glyph, first)
                && sameLinear(glyph.linear, first.linear);
    }

    /**
     * 判断两个字号是否视为相同
     * <p>
     * 同一字号经不同变换算出的 em 会有末位抖动，故用相对容差 {@code 1e-6} 比较；
     * 真实字号差异（如 24pt 与 10pt）远大于该容差。
     *
     * @param a 字号，单位 mm
     * @param b 字号，单位 mm
     * @return true - 视为同一字号
     */
    private static boolean sameSize(double a, double b) {
        double tol = 1e-6d * Math.max(Math.abs(a), Math.abs(b));
        return Math.abs(a - b) <= tol;
    }

    /**
     * 判断两个字形是否落在同一条基线上
     * <p>
     * 判据在<b>对象坐标系</b>中计算：把字形 origin 的页面位移经 {@code inverse(linear)} 反变换后，
     * 比较其 y 分量。文字对象内部按对象坐标系排版，旋转文字的基线在对象坐标系中恒为 {@code y = 0}，
     * 若在页面坐标系比较 {@code originY}，旋转文字每前进约 0.5 em 就会被判为换行而拆成多个对象。
     * 容差取字号的一半：同一基线上的字形因字距调整或取整会有微小纵向差异，而行间距通常不小于 1 em。
     *
     * @param glyph 待判断的字形
     * @param base  run 的首个字形（对象坐标系原点）
     * @return true - 视为同一行
     */
    private static boolean sameBaseline(Glyph glyph, Glyph base) {
        double dy = linearCoord(base.linear, glyph.originX - base.originX, glyph.originY - base.originY, false);
        return Math.abs(dy) <= Math.abs(base.em) * 0.5d;
    }

    /**
     * 判断两个线性部分是否一致（对应 {@code TextObject.CTM}）
     *
     * @param a 线性部分
     * @param b 线性部分
     * @return true - 视为同一线性变换
     */
    private static boolean sameLinear(AffineTransform a, AffineTransform b) {
        if (a == null || b == null) {
            return a == b;
        }
        /*
         * 容差与 isIdentityLinear 一致，取 1e-3：linear 是“N / em”的归一化结果，各分量量级为 1，
         * 1e-3 对应字形位移上 0.1% 的相对误差，浮点抖动在 1e-5 量级，真实变换差异（如 1° 旋转）远超该值。
         */
        final double tol = 1e-3d;
        return Math.abs(a.getScaleX() - b.getScaleX()) <= tol
                && Math.abs(a.getShearY() - b.getShearY()) <= tol
                && Math.abs(a.getShearX() - b.getShearX()) <= tol
                && Math.abs(a.getScaleY() - b.getScaleY()) <= tol;
    }

    /**
     * 获取已收录的字形数
     *
     * @return 字形数
     */
    int size() {
        return glyphs.size();
    }

    /**
     * 加入一个字形
     *
     * @param glyph 字形（已计算好页面毫米下的 origin 与 em）
     */
    void add(Glyph glyph) {
        if (first == null) {
            first = glyph;
        }
        ascent = Math.max(ascent, glyph.ascent);
        descent = Math.max(descent, glyph.descent);
        glyphs.add(glyph);
        // 累加包围盒：轮廓盒
        if (glyph.box != null) {
            minX = Math.min(minX, glyph.box.getMinX());
            minY = Math.min(minY, glyph.box.getMinY());
            maxX = Math.max(maxX, glyph.box.getMaxX());
            maxY = Math.max(maxY, glyph.box.getMaxY());
        }
        /*
         * 累加对象坐标系基线盒（有 CTM 时用于把 Boundary 换成对象坐标）：
         * 首个字形原点即对象坐标原点；字形占用的 1 em 宽在页面上为 x 列长度，换算回对象坐标系恰为 1。
         */
        try {
            Point2D o = first.linear.createInverse().deltaTransform(
                    new Point2D.Double(glyph.originX - first.originX, glyph.originY - first.originY), null);
            minObjX = Math.min(minObjX, o.getX());
            minObjY = Math.min(minObjY, o.getY());
            maxObjX = Math.max(maxObjX, o.getX() + OBJECT_EM_WIDTH);
            maxObjY = Math.max(maxObjY, o.getY());
        } catch (NoninvertibleTransformException e) {
            // 线性部分不可逆时忽略对象坐标系累计（退化为页面坐标盒）
        }
        // 累加基线盒：为空格等无轮廓字形提供兜底，保证 origin 一定落在盒内
        minOriginX = Math.min(minOriginX, Math.min(glyph.originX, glyph.originX + glyph.em));
        minOriginY = Math.min(minOriginY, glyph.originY);
        maxOriginX = Math.max(maxOriginX, Math.max(glyph.originX, glyph.originX + glyph.em));
        maxOriginY = Math.max(maxOriginY, glyph.originY);
    }

    /**
     * 构造 OFD 文字对象
     * <p>
     * TextObject 不写入文档资源，字体引用、GID 与字体子集化由调用方在写入阶段补齐。
     *
     * @param id               文字对象 ID
     * @param forceCgTransform 是否强制写 CGTransform（CID/Identity 字体总是 true）
     * @return 文字对象
     */
    TextObject build(ST_ID id, boolean forceCgTransform) {
        return build(id, forceCgTransform, null);
    }

    /**
     * 构造 OFD 文字对象（带 CGTransform GID 延迟改写登记）
     *
     * @param id               文字对象 ID
     * @param forceCgTransform 是否强制写 CGTransform（CID/Identity 字体总是 true）
     * @param gidTracker       CGTransform 节点登记函数：{@code (PDF 字体, Glyphs 节点, PDF 原始 GID 列表)}，
     *                         可为 null；子集化时由调用方登记，在 OFD 打包前改写为最终 GID
     * @return 文字对象
     */
    TextObject build(ST_ID id, boolean forceCgTransform, OfdPageDrawer.GidTracker gidTracker) {
        TextObject text = new TextObject(id);
        Glyph g0 = first;
        boolean hasCtm = !isIdentityLinear(g0.linear);

        /*
         * 1. 字号（单位 mm）：Size 与 Boundary、TextCode 一样按对象坐标系给出，
         * 页面上的字号由查看器按 CTM 的缩放把它还原（见 objectSize）。
         */
        double size = objectSize(g0);
        text.setSize(nz(size));

        /*
         * 包围盒：
         * 1) 顶端取 min(字形轮廓顶, 首个字形基线 − 字体 ascent)，既保留基线定位口径，
         *    又保证旋转/缩放后字形向基线之上延伸的部分不被外接矩形裁掉；
         * 2) 底端取 min(字形轮廓底, 基线 + 字体 descent)，保证下伸部不被裁掉；
         * 3) 左右覆盖字形轮廓与全部字形 origin（末位空格）；
         * 4) 四边外扩 1%，吸收浮点误差与查看器的取整差异。
         * 以上均为页面坐标系，仅在无 CTM 时使用。
         */
        double topY = g0.originY - ascent;
        double bottomY = Math.max(maxY, maxOriginY + descent);
        double boxMinX = Math.min(minX, minOriginX);
        double boxMinY = Math.min(minY, topY);
        double boxMaxX = Math.max(maxX, maxOriginX);
        double boxMaxY = Math.max(bottomY, topY);
        double w = boxMaxX - boxMinX;
        double h = boxMaxY - boxMinY;
        double padX = Math.abs(w) * BOUNDARY_PADDING + 1e-4;
        double padY = Math.abs(h) * BOUNDARY_PADDING + 1e-4;

        /*
         * 文字定位：TextCode 的 X/Y 是首个字形原点相对 Boundary 左上角的偏移（表 46）。
         * Boundary 采用当前空间坐标系（GB/T 33190-2016 表 34），即页面的 mm：外接矩形必须覆盖整个字形轮廓，
         * 否则查看器会按外接矩形裁掉字形。两种情形共用同一套页面包围盒。
         */
        double bx = nz(boxMinX - padX);
        double by = nz(boxMinY - padY);
        text.setBoundary(new ST_Box(bx, by, nz(w + 2 * padX), nz(h + 2 * padY)));
        double stampX;
        double stampY;
        if (hasCtm) {
            /*
             * 旋转/镜像/剪切/非等比缩放：CTM 承载<b>纯线性矩阵</b>（表 34：CTM 是对象空间内的图元变换矩阵）。
             * 对象坐标系到页面坐标系的映射为 {@code y 翻转 × ctmLinear}：{@code linear} 自身带着 PDF 的
             * y 轴翻转（普通横排为 {@code (1,0,0,-1)}），而 OFD 不写 CTM 时查看器已按 y 向下排布字形，
             * 该翻转被缺省约定吸收；显式写出时须把它剔除，否则字形上下颠倒。
             */
            ST_Array ctm = ctmLinear(g0.linear);
            text.setCTM(ctm);
            /*
             * X/Y 与 CTM 必须使用同一套对象坐标系：CTM 已剔除 y 翻转（见 ctmLinear），
             * 故页面偏移按其逆变换换算，才能与 CTM 一起还原出正确的页面位置。
             */
            AffineTransform objectToPage = new AffineTransform(
                    ctm.get(0), ctm.get(1), ctm.get(2), ctm.get(3), 0d, 0d);
            stampX = nz(linearCoord(objectToPage, g0.originX - bx, g0.originY - by, true));
            stampY = nz(linearCoord(objectToPage, g0.originX - bx, g0.originY - by, false));
        } else {
            stampX = nz(g0.originX - bx);
            stampY = nz(g0.originY - by);
        }
        Clips textClips = buildClips(bx, by, boxMinX, boxMinY, boxMaxX, boxMaxY);
        if (textClips != null) {
            text.setClips(textClips);
        }

        // 2. TextCode：Unicode 文本 + Delta（相邻字形 origin 之差反变换到对象坐标系）
        StringBuilder content = new StringBuilder();
        List<double[]> positions = new ArrayList<>(glyphs.size());
        for (Glyph g : glyphs) {
            content.append(g.unicode);
            positions.add(new double[]{g.originX, g.originY});
        }
        TextCode code = new TextCode();
        code.setContent(content.toString());
        code.setCoordinate(stampX, stampY);
        if (glyphs.size() > 1) {
            // Delta 表示相邻文字之间的偏移（GB/T 33190-2016 表 46），n 个文字只有 n−1 个间隔
            double[] dx = new double[glyphs.size() - 1];
            double[] dy = new double[glyphs.size() - 1];
            for (int i = 1; i < glyphs.size(); i++) {
                double cx = positions.get(i)[0] - positions.get(i - 1)[0];
                double cy = positions.get(i)[1] - positions.get(i - 1)[1];
                dx[i - 1] = linearCoord(g0.linear, cx, cy, true);
                dy[i - 1] = linearCoord(g0.linear, cx, cy, false);
            }
            code.setDeltaX(toArray(dx));
            code.setDeltaY(toArray(dy));
        }

        /*
         * 子元素顺序按 GB/T 33190-2016 表 16 排列：
         * Clips → FillColor → StrokeColor → CGTransform → TextCode。
         * dom4j 的 add() 只是追加，顺序完全由调用顺序决定；TextCode 必须最后加入，
         * 否则查看器按顺序解析时会在遇到 TextCode 前结束对象，导致文字整体不渲染。
         */
        // 3. 绘制属性（颜色先于文字内容）
        text.setFill(style.fill);
        text.setStroke(style.stroke);
        if (style.fillColor != null) {
            text.setFillColor(style.fillColor());
        }
        if (style.strokeColor != null) {
            text.setStrokeColor(style.strokeColor());
        }
        if (style.stroke) {
            text.setLineWidth(style.lineWidth);
        }
        if (style.alpha < 255) {
            text.setAlpha(style.alpha);
        }

        // 4. CGTransform：按字体给出的最终 GID 写，字符位置为 UTF-16 偏移
        int[] codePositions = new int[glyphs.size()];
        int[] codeCounts = new int[glyphs.size()];
        int pos = 0;
        for (int i = 0; i < glyphs.size(); i++) {
            Glyph g = glyphs.get(i);
            codePositions[i] = pos;
            codeCounts[i] = g.unicode.length();
            pos += g.unicode.length();
        }
        if (forceCgTransform || needsCgTransform(codeCounts)) {
            for (CT_CGTransform transform : makeTransforms(codePositions, codeCounts, glyphs)) {
                text.addCGTransform(transform);
                if (gidTracker != null) {
                    org.dom4j.Element glyphsElement = transform.getOFDElement("Glyphs");
                    if (glyphsElement != null) {
                        gidTracker.track(font, glyphsElement, transform.getGlyphs());
                    }
                }
            }
        }
        // 简单字体且映射一对一、无占位符时不写 CGTransform，由查看器按内嵌字体 cmap 定位

        // 5. TextCode 必须最后写入（表 16 顺序）
        text.addTextCode(code);

        return text;
    }

    /**
     * 把页面坐标系的裁剪区转换为文字对象对象坐标系下的 OFD 裁剪
     * <p>
     * OFD 的 Clips 采用对象空间坐标系，坐标相对文字对象 Boundary 左上角；因此这里把页面裁剪区
     * 平移 {@code (-boundaryX, -boundaryY)}。裁剪路径的 Boundary 原点取 0，路径命令保持对象坐标，
     * 这样“按对象空间解释裁剪数据”的查看器与旧实现都能得到同一裁剪范围。
     * 裁剪区完全覆盖全部字形时不写 Clips，避免 PDF 生成器为每行文字附加的紧贴裁剪框产生冗余。
     *
     * @param boundaryX 文字对象 Boundary 左上角 X，单位 mm
     * @param boundaryY 文字对象 Boundary 左上角 Y，单位 mm
     * @param glyphMinX 字形内容包围盒最小 X，单位 mm
     * @param glyphMinY 字形内容包围盒最小 Y，单位 mm
     * @param glyphMaxX 字形内容包围盒最大 X，单位 mm
     * @param glyphMaxY 字形内容包围盒最大 Y，单位 mm
     * @return OFD 裁剪；无需裁剪时返回 null
     */
    private Clips buildClips(double boundaryX, double boundaryY,
                             double glyphMinX, double glyphMinY, double glyphMaxX, double glyphMaxY) {
        if (clipArea == null || clipArea.isEmpty()) {
            return null;
        }
        Rectangle2D glyphBounds = new Rectangle2D.Double(glyphMinX, glyphMinY,
                glyphMaxX - glyphMinX, glyphMaxY - glyphMinY);
        if (clipArea.contains(glyphBounds)) {
            return null;
        }
        Area objectClip = clipArea.createTransformedArea(
                AffineTransform.getTranslateInstance(-boundaryX, -boundaryY));
        AbbreviatedData data = new AbbreviatedData();
        PathIterator it = objectClip.getPathIterator(null);
        double[] c = new double[6];
        while (!it.isDone()) {
            int seg = it.currentSegment(c);
            switch (seg) {
                case PathIterator.SEG_MOVETO:
                    data.M(nz(c[0]), nz(c[1]));
                    break;
                case PathIterator.SEG_LINETO:
                    data.L(nz(c[0]), nz(c[1]));
                    break;
                case PathIterator.SEG_QUADTO:
                    data.Q(nz(c[0]), nz(c[1]), nz(c[2]), nz(c[3]));
                    break;
                case PathIterator.SEG_CUBICTO:
                    data.B(nz(c[0]), nz(c[1]), nz(c[2]), nz(c[3]), nz(c[4]), nz(c[5]));
                    break;
                case PathIterator.SEG_CLOSE:
                    data.C();
                    break;
                default:
                    break;
            }
            it.next();
        }
        if (data.getRawOptVal().isEmpty()) {
            return null;
        }
        Rectangle2D box = objectClip.getBounds2D();
        // 路径口径的 Boundary 必须以 (0,0) 为原点，宽度/高度取能包住路径的范围
        double width = Math.max(Math.abs(box.getMinX()), Math.abs(box.getMaxX()));
        double height = Math.max(Math.abs(box.getMinY()), Math.abs(box.getMaxY()));
        if (width <= 0d || height <= 0d) {
            return null;
        }
        CT_Path clipPath = new CT_Path()
                .setAbbreviatedData(data)
                .setFill(true)
                .setStroke(false);
        clipPath.setBoundary(new ST_Box(0d, 0d, Math.max(0.001d, nz(width)), Math.max(0.001d, nz(height))));
        clipPath.setObjID(pageGraphics.newObjectId());
        org.ofdrw.core.pageDescription.clips.Area ofdArea = new org.ofdrw.core.pageDescription.clips.Area()
                .setClipObj(clipPath);
        return new Clips(new CT_Clip().addArea(ofdArea));
    }

    /**
     * 判断是否需要写 CGTransform：任意字形对应多个字符或占位符时
     *
     * @param codeCounts 各字形对应的字符数
     * @return true - 需要写 CGTransform
     */
    private static boolean needsCgTransform(int[] codeCounts) {
        for (int count : codeCounts) {
            if (count != 1) {
                return true;
            }
        }
        return false;
    }

    /**
     * 把一组一对一映射拆成多个 CGTransform（每个字形一条）
     *
     * @param codePositions 各字形在 TextCode 中的 UTF-16 起始偏移
     * @param codeCounts    各字形对应的字符数
     * @param glyphs        字形集合
     * @return CGTransform 列表
     */
    private static List<CT_CGTransform> makeTransforms(int[] codePositions, int[] codeCounts, List<Glyph> glyphs) {
        // 合并连续的一对一映射：CodePosition 取区间起点，CodeCount 为区间字符数，Glyphs 依次给出对应 GID
        List<CT_CGTransform> list = new ArrayList<>();
        int i = 0;
        while (i < glyphs.size()) {
            int start = i;
            List<Integer> gids = new ArrayList<>();
            int codes = 0;
            while (i < glyphs.size() && codeCounts[i] == 1) {
                gids.add(glyphs.get(i).gid);
                codes++;
                i++;
            }
            if (codes == 0) {
                // 非一对一映射（连字、多字符），单独成段
                gids.add(glyphs.get(i).gid);
                list.add(new CT_CGTransform()
                        .setCodePosition(codePositions[i])
                        .setCodeCount(codeCounts[i])
                        .setGlyphCount(1)
                        .setGlyphs(new ST_Array(gids.get(0))));
                i++;
                continue;
            }
            list.add(new CT_CGTransform()
                    .setCodePosition(codePositions[start])
                    .setCodeCount(codes)
                    .setGlyphCount(gids.size())
                    .setGlyphs(toArray(gids)));
        }
        return list;
    }

    /**
     * 构造写入 {@code TextObject.CTM} 的线性矩阵
     * <p>
     * {@link Glyph#linear} 是对象坐标系到页面的完整线性映射，其中含 PDF 的 y 轴翻转；
     * OFD 查看器在不写 CTM 时已按 y 向下排布字形（等价于该翻转），因此显式写 CTM 时必须把它剔除：
     * 取 {@code y翻转 × linear}，即左乘 {@code diag(1, -1)}：{@code a} 不变，{@code b}、{@code c}、{@code d} 取反。
     * 普通横排文字的 linear 为 {@code (1,0,0,-1)}，剔除后得到单位矩阵 {@code (1,0,0,1)}；
     * 逆时针 30° 的 linear 为 {@code (0.866,-0.5,-0.5,-0.866)}，剔除后为 {@code (0.866,-0.5,0.5,0.866)}。
     *
     * @param linear 对象坐标系到页面坐标系的线性部分
     * @return CTM 线性部分
     */
    private static ST_Array ctmLinear(AffineTransform linear) {
        // linear 的矩阵为 [[a, c], [b, d]]；左乘 diag(1, -1) 后 b、c、d 取反，a 不变
        return new ST_Array(nz(linear.getScaleX()), nz(-linear.getShearY()),
                nz(linear.getShearX()), nz(-linear.getScaleY()), 0d, 0d);
    }

    /**
     * 计算对象坐标系下的字号
     * <p>
     * {@link Glyph#em} 是 1 em 在页面上的长度，而 {@code linear} 的 y 列把对象坐标系的 1 个字号单位映射为
     * 页面上的 {@code |y 列|} mm，故对象坐标系中的字号为页面 em 除以该长度。
     * 例：CTM {@code 0.3528 0 0 0.3528 0 0}、页面 em 3.726 mm 时对象字号为 10.56 mm，查看器按
     * {@code 10.56 × 0.3528} 得到页面 em。
     * 字形高度只由 y 列决定，故字号取 y 列长度；x 列长度与 y 列不等时，字形宽度差异由 CTM 的 x 列表达
     * （如横向拉宽 1.25 倍时 CTM 形如 {@code 1.25 0 0 1 0 0}）。
     *
     * @param glyph run 的首个字形
     * @return 对象坐标系下的字号，单位 mm；线性部分 y 列退化时返回页面 em
     */
    private static double objectSize(Glyph glyph) {
        double unit = Math.hypot(glyph.linear.getShearX(), glyph.linear.getScaleY());
        return unit > 1e-9d ? glyph.em / unit : glyph.em;
    }

    /**
     * 计算对象坐标系下与页面位移对应的坐标分量：{@code inverse(linear) · (dx, dy)}
     *
     * @param linear 对象坐标系到页面坐标系的线性部分
     * @param dx     页面 x 方向位移，单位 mm
     * @param dy     页面 y 方向位移，单位 mm
     * @param x      为 true 取 x 分量，否则取 y 分量
     * @return 对象坐标系下的分量，单位同字号
     */
    static double linearCoord(AffineTransform linear, double dx, double dy, boolean x) {
        try {
            Point2D p = linear.createInverse().deltaTransform(new Point2D.Double(dx, dy), null);
            return x ? p.getX() : p.getY();
        } catch (NoninvertibleTransformException e) {
            // 线性部分不可逆（退化文字矩阵）时退化为页面位移
            return x ? dx : dy;
        }
    }

    /**
     * 判断线性部分是否表示"无需 CTM 的普通文字朝向"
     * <p>
     * 普通横排文字的线性部分为 {@code (1, 0, 0, -1)}：x 轴向右、y 轴翻转。
     * OFD 文字对象在没有 CTM 时按对象坐标系直接书写，其字号向上方向与页面 y 轴向下相反，
     * 因此 {@code (1, 0, 0, -1)} 与单位矩阵都属于"普通朝向"，不应写 CTM；
     * 只有旋转、剪切、非等比缩放等必须由 CTM 表达的形态才进入 CTM 分支。
     *
     * @param linear 线性部分（无平移）
     * @return true - 普通朝向（单位矩阵或 y 轴翻转的横排）
     */
    static boolean isIdentityLinear(AffineTransform linear) {
        /*
         * 容差取 1e-3：linear 是“N / em”的归一化结果，浮点误差与字体度量取整都会带来 1e-5 量级的抖动，
         * 用过紧的容差会把普通横排误判成需要 CTM（实测 zsbk 等样本的 (1,0,0,-1) 偏差达 1e-4 量级），
         * 进而写出 Boundary=-0.01 的对象坐标系包围盒。
         */
        final double tol = 1e-3;
        boolean identity = Math.abs(linear.getScaleX() - 1) < tol
                && Math.abs(linear.getScaleY() - 1) < tol
                && Math.abs(linear.getShearX()) < tol
                && Math.abs(linear.getShearY()) < tol;
        boolean flipped = Math.abs(linear.getScaleX() - 1) < tol
                && Math.abs(linear.getScaleY() + 1) < tol
                && Math.abs(linear.getShearX()) < tol
                && Math.abs(linear.getShearY()) < tol;
        return identity || flipped;
    }

    /**
     * 数值归一化：保留 3 位小数，避免 -0.0 与过长尾数
     *
     * @param v 数值
     * @return 归一化后的数值
     */
    static double nz(double v) {
        double r = Math.round(v * 1000d) / 1000d;
        return r == 0d ? 0d : r;
    }

    /**
     * double 数组转 OFD 数组
     *
     * @param arr 数值数组
     * @return OFD 数组
     */
    private static ST_Array toArray(double[] arr) {
        Double[] num = new Double[arr.length];
        for (int i = 0; i < arr.length; i++) {
            num[i] = nz(arr[i]);
        }
        return new ST_Array(num);
    }

    /**
     * int 列表转 OFD 数组
     *
     * @param arr 数值列表
     * @return OFD 数组
     */
    private static ST_Array toArray(List<Integer> arr) {
        Integer[] num = new Integer[arr.size()];
        for (int i = 0; i < arr.size(); i++) {
            num[i] = arr.get(i);
        }
        return new ST_Array(num);
    }

    /**
     * 单个字形在页面毫米下的几何与内容信息
     */
    static final class Glyph {
        /**
         * 字形在 TextCode 中的 Unicode 文本（至少 1 个字符）
         */
        final String unicode;
        /**
         * 字体中的原始 GID
         */
        final int gid;
        /**
         * 字形原点在页面坐标系的 x，单位 mm
         */
        final double originX;
        /**
         * 字形原点在页面坐标系的 y，单位 mm
         */
        final double originY;
        /**
         * 1 em 在页面上的长度，单位 mm
         */
        final double em;
        /**
         * 对象坐标系到页面坐标系的线性部分
         */
        final AffineTransform linear;
        /**
         * 字形轮廓在页面坐标系下的包围盒，无轮廓时为空
         */
        final Rectangle2D box;

        /**
         * 字体上伸部在页面上的长度（自基线向上），单位 mm
         */
        final double ascent;

        /**
         * 字体下伸部在页面上的长度（自基线向下，正值），单位 mm
         */
        final double descent;

        Glyph(String unicode, int gid, double originX, double originY, double em,
              AffineTransform linear, Rectangle2D box, double ascent, double descent) {
            this.unicode = unicode;
            this.gid = gid;
            this.originX = originX;
            this.originY = originY;
            this.em = em;
            this.linear = linear;
            this.box = box;
            this.ascent = ascent;
            this.descent = descent;
        }
    }

    /**
     * run 的绘制属性快照
     */
    static final class TextRunStyle {
        /**
         * 是否填充
         */
        final boolean fill;
        /**
         * 是否描边
         */
        final boolean stroke;
        /**
         * 填充色的 RGB 值（0~255）；null 表示非 Device 颜色空间，使用 {@link #fillAwt}
         */
        final float[] fillColor;
        /**
         * 描边色的 RGB 值（0~255）；null 表示非 Device 颜色空间，使用 {@link #strokeAwt}
         */
        final float[] strokeColor;
        /**
         * 填充色的 AWT 近似颜色（仅当 {@link #fillColor} 为 null 时使用）
         */
        final java.awt.Color fillAwt;
        /**
         * 描边色的 AWT 近似颜色（仅当 {@link #strokeColor} 为 null 时使用）
         */
        final java.awt.Color strokeAwt;
        /**
         * 描边线的线宽，单位 mm
         */
        final double lineWidth;
        /**
         * 透明度 0~255
         */
        final int alpha;

        /**
         * 创建绘制属性快照
         *
         * @param fill        是否填充
         * @param stroke      是否描边
         * @param fillColor   填充色
         * @param strokeColor 描边色
         * @param lineWidth   描边线宽，单位 mm
         * @param alpha       透明度 0~255
         */
        TextRunStyle(boolean fill, boolean stroke, PDColor fillColor, PDColor strokeColor,
                     double lineWidth, int alpha) {
            this.fill = fill;
            this.stroke = stroke;
            this.fillColor = rgbOf(fillColor);
            this.strokeColor = rgbOf(strokeColor);
            this.fillAwt = awtApprox(fillColor);
            this.strokeAwt = awtApprox(strokeColor);
            this.lineWidth = lineWidth;
            this.alpha = alpha;
        }

        /**
         * 判断两个绘制属性快照是否等价
         * <p>
         * 逐字段比较写入 {@code TextObject} 的对象级属性：填充/描边开关、颜色、线宽与透明度。
         * 颜色比较按最终写入 OFD 的取整 RGB 进行，避免浮点末位抖动把同一段文字拆散。
         *
         * @param other 另一个快照
         * @return true - 二者渲染结果等价
         */
        boolean sameAs(TextRunStyle other) {
            if (other == null || fill != other.fill || stroke != other.stroke || alpha != other.alpha) {
                return false;
            }
            if (stroke && Math.abs(lineWidth - other.lineWidth) > 1e-6d) {
                return false;
            }
            if (fill && !sameColor(fillColor, fillAwt, other.fillColor, other.fillAwt)) {
                return false;
            }
            return !stroke || sameColor(strokeColor, strokeAwt, other.strokeColor, other.strokeAwt);
        }

        /**
         * 判断两组颜色是否等价
         *
         * @param rgb1   第一组的 RGB 值（0~255），null 表示使用 AWT 近似
         * @param awt1   第一组的 AWT 近似颜色
         * @param rgb2   第二组的 RGB 值（0~255），null 表示使用 AWT 近似
         * @param awt2   第二组的 AWT 近似颜色
         * @return true - 写入 OFD 后的 RGB 值相同
         */
        private static boolean sameColor(float[] rgb1, java.awt.Color awt1, float[] rgb2, java.awt.Color awt2) {
            int[] c1 = ofdRgb(rgb1, awt1);
            int[] c2 = ofdRgb(rgb2, awt2);
            return c1[0] == c2[0] && c1[1] == c2[1] && c1[2] == c2[2];
        }

        /**
         * 取写入 OFD 的 RGB 整数值
         *
         * @param rgb   RGB 值（0~255），null 表示使用 AWT 近似
         * @param approx AWT 近似颜色
         * @return {r, g, b}，各分量 0~255
         */
        private static int[] ofdRgb(float[] rgb, java.awt.Color approx) {
            if (rgb != null) {
                return new int[]{Math.round(rgb[0]), Math.round(rgb[1]), Math.round(rgb[2])};
            }
            return new int[]{approx.getRed(), approx.getGreen(), approx.getBlue()};
        }

        /**
         * 构造 OFD 填充色
         *
         * @return 填充色
         */
        CT_Color fillColor() {
            return toOfdColor(fillColor, fillAwt);
        }

        /**
         * 构造 OFD 描边色
         *
         * @return 描边色
         */
        CT_Color strokeColor() {
            return toOfdColor(strokeColor, strokeAwt);
        }

        /**
         * 生成 OFD 颜色：Device 颜色空间取直接映射值，其它颜色空间取 AWT 近似值
         *
         * @param rgb     RGB 值（0~255），可为 null
         * @param approx  AWT 近似颜色
         * @return OFD 颜色
         */
        private static CT_Color toOfdColor(float[] rgb, java.awt.Color approx) {
            if (rgb != null) {
                return new CT_Color().setValue(new ST_Array(Math.round(rgb[0]), Math.round(rgb[1]), Math.round(rgb[2])));
            }
            return new CT_Color().setValue(new ST_Array(approx.getRed(), approx.getGreen(), approx.getBlue()));
        }

        /**
         * 取颜色的 RGB 值（0~255）
         * <p>
         * DeviceGray/RGB/CMYK 直接映射，其它颜色空间返回 null（由调用方用 AWT 近似）
         *
         * @param color PD 颜色
         * @return {r, g, b}，无法直接映射时返回 null
         */
        private static float[] rgbOf(PDColor color) {
            if (color == null) {
                return null;
            }
            PDColorSpace cs = color.getColorSpace();
            if (cs == null) {
                return null;
            }
            String name = cs.getName();
            float[] comps = color.getComponents();
            if ("DeviceGray".equals(name) && comps.length >= 1) {
                float v = clamp01(comps[0]) * 255f;
                return new float[]{v, v, v};
            }
            if ("DeviceRGB".equals(name) && comps.length >= 3) {
                return new float[]{clamp01(comps[0]) * 255f, clamp01(comps[1]) * 255f, clamp01(comps[2]) * 255f};
            }
            if ("DeviceCMYK".equals(name) && comps.length >= 4) {
                // CMYK -> RGB（与 PDFBox 渲染时的近似公式一致）
                float k = clamp01(comps[3]);
                return new float[]{(1 - clamp01(comps[0])) * (1 - k) * 255f,
                        (1 - clamp01(comps[1])) * (1 - k) * 255f,
                        (1 - clamp01(comps[2])) * (1 - k) * 255f};
            }
            return null;
        }

        /**
         * 用 PDColor 的 toRGB 近似得到 AWT 颜色
         *
         * @param color PD 颜色，可为 null
         * @return AWT 颜色，无法转换时返回黑色
         */
        private static java.awt.Color awtApprox(PDColor color) {
            if (color == null) {
                return java.awt.Color.BLACK;
            }
            try {
                return new java.awt.Color(color.toRGB());
            } catch (IOException | RuntimeException e) {
                float[] rgb = rgbOf(color);
                if (rgb != null) {
                    return new java.awt.Color((int) rgb[0], (int) rgb[1], (int) rgb[2]);
                }
                return java.awt.Color.BLACK;
            }
        }

        /**
         * 把通道值限制在 0~1
         *
         * @param v 通道值
         * @return 限制后的通道值
         */
        private static float clamp01(float v) {
            return v < 0 ? 0 : (v > 1 ? 1 : v);
        }
    }
}

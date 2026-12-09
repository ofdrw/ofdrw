package org.ofdrw.graphics2d;

import org.ofdrw.core.attachment.Attachments;
import org.ofdrw.core.attachment.CT_Attachment;
import org.ofdrw.core.basicStructure.doc.CT_CommonData;
import org.ofdrw.core.basicStructure.doc.CT_PageArea;
import org.ofdrw.core.basicStructure.doc.Document;
import org.ofdrw.core.basicStructure.ofd.DocBody;
import org.ofdrw.core.basicStructure.ofd.OFD;
import org.ofdrw.core.basicStructure.ofd.docInfo.CT_DocInfo;
import org.ofdrw.core.basicStructure.pageTree.Page;
import org.ofdrw.core.basicStructure.pageTree.Pages;
import org.ofdrw.core.basicStructure.res.CT_MultiMedia;
import org.ofdrw.core.basicStructure.res.MediaType;
import org.ofdrw.core.basicType.ST_ID;
import org.ofdrw.core.basicType.ST_Loc;
import org.ofdrw.core.pageDescription.drawParam.CT_DrawParam;
import org.ofdrw.gv.GlobalVar;
import org.ofdrw.pkg.container.*;
import org.bouncycastle.crypto.digests.SM3Digest;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.*;
import java.awt.color.ColorSpace;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 图形OFD文档对象
 *
 * @author 权观宇
 * @since 2023-1-18 09:45:18
 */
public class OFDGraphicsDocument implements Closeable {
    /**
     * 打包后OFD文档存放路径
     */
    private Path outPath;

    /**
     * 打包后OFD文档流
     */
    private OutputStream outputStream;

    /**
     * 文档是否已经关闭
     * true 表示已经关闭，false 表示未关闭
     */
    private boolean closed = false;

    /**
     * OFD 打包
     */
    public final OFDDir ofdDir;

    /**
     * 当前文档中所有对象使用标识的最大值。
     * 初始值为 0。MaxUnitID主要用于文档编辑，
     * 在向文档增加一个新对象时，需要分配一个
     * 新的标识符，新标识符取值宜为 MaxUnitID + 1，
     * 同时需要修改此 MaxUnitID值。
     */
    public final AtomicInteger MaxUnitID;


    /**
     * 文档属性信息，该对象会在初始化是被创建并且添加到文档中
     * 此处只是保留引用，为了方便操作。
     */
    public CT_CommonData cdata;


    /**
     * OFD文档对象
     */
    public final Document document;

    /**
     * 附件列表
     * <p>
     * null表示没有附件
     */
    public Attachments attachments;

    /**
     * 正在操作的文档目录
     */
    public final DocDir docDir;

    /**
     * 资源管理器
     */
    public final ResManager resMgr;

    /**
     * 图片资源内容摘要（格式:SM3）到资源ID的缓存
     * <p>
     * 同一文档内跨页共享，相同内容的图片只写入一份资源。
     */
    private final Map<String, ST_ID> imageResByHash = new HashMap<>();

    /**
     * JPEG 重编码质量
     */
    private static final float JPEG_QUALITY = 0.90f;

    /**
     * 在指定路径位置上创建一个OFD文件
     *
     * @param outPath OFD输出路径
     */
    public OFDGraphicsDocument(Path outPath) {
        this();
        if (outPath == null) {
            throw new IllegalArgumentException("OFD文件存储路径(outPath)为空");
        }
        if (Files.isDirectory(outPath)) {
            throw new IllegalArgumentException("OFD文件存储路径(outPath)不能是目录");
        }
        if (!Files.exists(outPath.toAbsolutePath().getParent())) {
            throw new IllegalArgumentException("OFD文件存储路径(outPath)上级目录 [" + outPath.getParent().toAbsolutePath() + "] 不存在");
        }
        this.outPath = outPath;
    }

    /**
     * 在指定路径位置上创建一个OFD文件流
     *
     * @param outputStream OFD输出流，应由调用者负责关闭。
     */
    public OFDGraphicsDocument(OutputStream outputStream) {
        this();
        if (outputStream == null) {
            throw new IllegalArgumentException("OFD文件流(outputStream)为空");
        }
        this.outputStream = outputStream;
    }

    /**
     * 文档初始化构造器
     */
    private OFDGraphicsDocument() {


        // 初始化文档对象
        CT_DocInfo docInfo = new CT_DocInfo()
                .setDocID(UUID.randomUUID())
                .setCreationDate(LocalDate.now())
                .setCreator("OFD R&W")
                .setCreatorVersion(GlobalVar.Version);
        DocBody docBody = new DocBody()
                .setDocInfo(docInfo)
                .setDocRoot(new ST_Loc("Doc_0/Document.xml"));
        OFD ofd = new OFD().addDocBody(docBody);


        // 创建一个低层次的文档对象
        document = new Document();
        cdata = new CT_CommonData();
        // 默认页面大小为A4
        CT_PageArea defaultPageSize = new CT_PageArea()
                .setPhysicalBox(0, 0, 210d, 297d)
                .setApplicationBox(0, 0, 210d, 297d);
        // 默认使用RGB颜色空间所以此处不设置颜色空间
        // 设置页面属性
        cdata.setPageArea(defaultPageSize);
        document.setCommonData(cdata)
                // 空的页面引用集合，该集合将会在解析虚拟页面时得到填充
                .setPages(new Pages());

        ofdDir = OFDDir.newOFD()
                .setOfd(ofd);
        // 创建一个新的文档
        DocDir docDir = ofdDir.newDoc();
        this.docDir = docDir;
        docDir.setDocument(document);

        MaxUnitID = new AtomicInteger(0);
        this.resMgr = new ResManager(this.docDir, MaxUnitID);
    }

    /**
     * 创建页面，单位毫米
     *
     * @param width  页面宽度，单位：毫米
     * @param height 页面高度，单位：毫米
     * @return 2D图形绘制对象
     */
    public OFDPageGraphics2D newPage(double width, double height) {
        CT_PageArea size = new CT_PageArea()
                .setPhysicalBox(0, 0, width, height)
                .setApplicationBox(0, 0, width, height);
        return newPage(size);
    }

    /**
     * 创建新页面，返回该页面2D图形对象
     *
     * @param pageSize 页面大小配置
     * @return 2D图形绘制对象
     */
    public OFDPageGraphics2D newPage(CT_PageArea pageSize) {
        final Pages pages = document.getPages();
        // 如果存在Pages那么获取，不存在那么创建
        final PagesDir pagesDir = docDir.obtainPages();

        // 创建页面容器
        PageDir pageDir = pagesDir.newPageDir();
        String pageLoc = String.format("Pages/Page_%d/Content.xml", pageDir.getIndex());
        ST_ID pageID = new ST_ID(MaxUnitID.incrementAndGet());
        final Page page = new Page(pageID, ST_Loc.getInstance(pageLoc));
        pages.addPage(page);

        // 创建页面对象
        org.ofdrw.core.basicStructure.pageObj.Page pageObj = new org.ofdrw.core.basicStructure.pageObj.Page();
        if (pageSize != null) {
            pageObj.setArea(pageSize);
        } else {
            pageSize = this.cdata.getPageArea();
        }
        pageDir.setContent(pageObj);

        return new OFDPageGraphics2D(this, pageID, pageDir, pageObj, pageSize.getBox());
    }

    /**
     * 添加图片资源（PNG 编码）
     * <p>
     * 同一张图片在文档内只写入一份资源，重复绘制复用同一资源ID。
     *
     * @param img 图片渲染对象
     * @return 资源ID
     * @throws RuntimeException 图片转写IO异常
     */
    public ST_ID addResImg(Image img) {
        return addResImg(img, null);
    }

    /**
     * 按编码计划添加图片资源
     * <p>
     * 编码计划为空时按 PNG 编码（保留透明通道）；JPEG 直通计划在尺寸一致时直接写入
     * 原始字节，否则回退 PNG；JPEG 重编码计划按 0.90 质量编码。
     * 相同内容的资源在文档内只写入一份。
     *
     * @param img  图片渲染对象
     * @param plan 编码计划，可为 null（表示 PNG）
     * @return 资源ID
     * @throws RuntimeException 图片转写IO异常
     */
    public ST_ID addResImg(Image img, ImageEncodePlan plan) {
        if (img == null) {
            return null;
        }
        try {
            if (plan != null && plan.isRawJpeg()) {
                byte[] raw = plan.getRawBytes();
                if (raw != null && raw.length > 0
                        && plan.getWidth() == img.getWidth(null)
                        && plan.getHeight() == img.getHeight(null)) {
                    return addRawImage(raw, "JPEG");
                }
            }

            // 统一转为位图，供后续编码使用
            BufferedImage bi;
            if (img instanceof BufferedImage) {
                bi = (BufferedImage) img;
            } else {
                bi = new BufferedImage(img.getWidth(null), img.getHeight(null), BufferedImage.TYPE_INT_ARGB);
                Graphics g = bi.getGraphics();
                try {
                    g.drawImage(img, 0, 0, null);
                } finally {
                    g.dispose();
                }
            }

            if (plan != null && plan.isJpegReencode()) {
                try {
                    // 灰度位图输出灰度 JPEG，其余转换为 RGB 并以白色压平透明像素
                    boolean gray = bi.getColorModel().getColorSpace().getType() == ColorSpace.TYPE_GRAY;
                    BufferedImage target = new BufferedImage(bi.getWidth(), bi.getHeight(),
                            gray ? BufferedImage.TYPE_BYTE_GRAY : BufferedImage.TYPE_INT_RGB);
                    Graphics2D g = target.createGraphics();
                    try {
                        if (!gray) {
                            g.setColor(Color.WHITE);
                            g.fillRect(0, 0, bi.getWidth(), bi.getHeight());
                        }
                        g.drawImage(bi, 0, 0, null);
                    } finally {
                        g.dispose();
                    }

                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
                    ImageWriteParam param = writer.getDefaultWriteParam();
                    param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                    param.setCompressionQuality(JPEG_QUALITY);
                    try (ImageOutputStream ios = ImageIO.createImageOutputStream(bos)) {
                        writer.setOutput(ios);
                        writer.write(null, new IIOImage(target, null, null), param);
                    } finally {
                        writer.dispose();
                    }
                    return addRawImage(bos.toByteArray(), "JPEG");
                } catch (IOException e) {
                    // JPEG 编码失败时回退 PNG，保证图片仍可写入
                }
            }

            // PNG 编码保留透明通道
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            ImageIO.write(bi, "png", bos);
            return addRawImage(bos.toByteArray(), "PNG");
        } catch (IOException e) {
            throw new RuntimeException("graphics2d 图片写入IO异常", e);
        }
    }

    /**
     * 写入图片资源并登记到文档资源清单
     * <p>
     * 资源文件按 SM3 摘要命名，相同格式与内容只写入一份资源。
     *
     * @param data   图片字节（已编码）
     * @param format 图片格式，JPEG 或 PNG
     * @return 资源ID
     */
    private ST_ID addRawImage(byte[] data, String format) {
        if (data == null || data.length == 0) {
            throw new IllegalArgumentException("图片数据为空");
        }
        // 计算 SM3 摘要，用于资源命名与内容去重
        SM3Digest digest = new SM3Digest();
        digest.update(data, 0, data.length);
        byte[] out = new byte[digest.getDigestSize()];
        digest.doFinal(out, 0);
        StringBuilder hex = new StringBuilder(out.length * 2);
        for (byte b : out) {
            hex.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
        }
        final String hash = hex.toString();
        final String key = format + ":" + hash;
        ST_ID cached = imageResByHash.get(key);
        if (cached != null) {
            return cached;
        }

        final ResDir resDir = docDir.obtainRes();
        final String fileName = "img_" + hash.substring(0, 16) + ("JPEG".equals(format) ? ".jpg" : ".png");
        try {
            Files.write(resDir.getContainerPath().resolve(fileName), data);
        } catch (IOException e) {
            throw new RuntimeException("graphics2d 图片写入IO异常", e);
        }

        CT_MultiMedia multiMedia = new CT_MultiMedia()
                .setType(MediaType.Image)
                .setFormat(format)
                .setMediaFile(resDir.getAbsLoc().cat(fileName));
        ST_ID id = resMgr.addRawWithCache(multiMedia);
        imageResByHash.put(key, id);
        return id;
    }

    /**
     * 添加绘制参数至资源文件中
     *
     * @param dp 绘制参数
     * @return 资源对象ID
     */
    public ST_ID addDrawParam(CT_DrawParam dp) {
        return resMgr.addRawWithCache(dp);
    }

    /**
     * 生成新的文档内对象ID
     *
     * @return 文档内对象ID
     */
    public ST_ID newID() {
        return new ST_ID(MaxUnitID.incrementAndGet());
    }


    /**
     * 向文档中添加附件文件
     * <p>
     * 如果名称相同原有附件将会被替换
     *
     * @param file 附件文件路径
     * @return 加入后的文件附件对象ID
     * @throws IOException 文件操作异常
     */
    public ST_ID addAttachment(Path file) throws IOException {
        if (file == null || Files.notExists(file)) {
            return null;
        }

        // 创建附件列表文件
        if (attachments == null) {
            attachments = new Attachments();
            docDir.putObj(DocDir.Attachments, attachments);
            document.setAttachments(docDir.getAbsLoc().cat(DocDir.Attachments));
        }

        String fileName = file.getFileName().toString();

        // 计算附件所占用的空间，单位KB。
        double size = (double) Files.size(file) / 1024d;

        CT_Attachment ctAttachment = new CT_Attachment()
                .setAttachmentName(fileName)
                .setCreationDate(LocalDateTime.now())
                .setSize(size);
        ST_ID id = new ST_ID(MaxUnitID.incrementAndGet());
        ctAttachment.setObjID(id);

        // 添加附件到资源
        file = docDir.addResourceWithPath(file);
        // 构造附件文件存放路径
        ST_Loc loc = docDir.getRes().getAbsLoc().cat(file.getFileName().toString());
        ctAttachment.setFileLoc(loc);
        // 加入附件记录到列表文件
        attachments.addAttachment(ctAttachment);
        return id;
    }

    /**
     * 向文档中添加附件文件
     * <p>
     * 如果已经存在同名文件则替换
     *
     * @param attObj 文件名
     * @param input  附件流
     * @return 加入后的文件附件对象ID
     * @throws IOException 文件操作异常
     */
    public ST_ID addAttachment(CT_Attachment attObj, InputStream input) throws IOException {
        if (attObj == null || input == null) {
            return null;
        }

        String filename = attObj.getAttachmentName();
        if (filename == null || filename.length() == 0) {
            return null;
        }

        // 创建附件列表文件
        if (attachments == null) {
            attachments = new Attachments();
            docDir.putObj(DocDir.Attachments, attachments);
            document.setAttachments(ST_Loc.getInstance(DocDir.Attachments));
        }

        // 添加附件到资源
        Path target = docDir.obtainRes().getContainerPath().resolve(filename);
        Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING);
        // 计算附件所占用的空间，单位KB。
        double size = (double) Files.size(target) / 1024d;

        // 构造附件文件存放路径
        ST_Loc loc = docDir.obtainRes().getAbsLoc().cat(filename);
        attObj.setSize(size).setFileLoc(loc);
        ST_ID id = new ST_ID(MaxUnitID.incrementAndGet());
        attObj.setObjID(id);

        // 加入附件记录到列表文件
        attachments.addAttachment(attObj);
        return id;
    }


    @Override
    public void close() throws IOException {
        // 文档已经 close 或者 MaxUnitID == 0 说明没有添加任何对象，不需要生成OFD文档
        if (this.closed || MaxUnitID.get() == 0) {
            return;
        } else {
            closed = true;
        }

        try {
            // 设置最大对象ID
            cdata.setMaxUnitID(MaxUnitID.get());
            // final. 执行打包程序
            if (outPath != null) {
                ofdDir.jar(outPath.toAbsolutePath());
            } else if (outputStream != null) {
                ofdDir.jar(outputStream);
            } else {
                throw new IllegalArgumentException("OFD文档输出地址错误或没有设置输出流");
            }
        } finally {
            if (ofdDir != null) {
                // 清除在生成OFD过程中的工作区产生的文件
                ofdDir.clean();
            }
        }
    }
}

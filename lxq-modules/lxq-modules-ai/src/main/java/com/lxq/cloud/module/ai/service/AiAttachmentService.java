package com.lxq.cloud.module.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.ai.config.AiProperties;
import com.lxq.cloud.module.ai.dto.ChatAttachment;
import com.lxq.common.core.exception.ServiceException;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.graphics.PDXObject;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.extractor.ExtractorFactory;
import org.apache.poi.hssf.extractor.ExcelExtractor;
import org.apache.poi.hssf.usermodel.HSSFPictureData;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.hwpf.extractor.WordExtractor;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.extractor.XSSFExcelExtractor;
import org.apache.poi.xssf.usermodel.XSSFPictureData;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFPictureData;
import org.springframework.ai.content.Media;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Service;
import org.springframework.util.MimeTypeUtils;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * AI 对话附件处理（多模态）：入参校验归一、文档文本抽取（POI/PDFBox）、图片转 Spring AI Media。
 * 附件实体文件由平台文件服务（/file/upload）落盘于 ${file.path}，url 形如 /statics/yyyy/MM/dd/xxx.ext。
 *
 * @author lxq
 */
@Slf4j
@Service
public class AiAttachmentService
{
    private final AiProperties properties;

    private final ObjectMapper objectMapper;

    /** 文件服务存储根目录（与 file 模块 file.path 同源） */
    @Value("${file.path}")
    private String uploadRoot;

    public AiAttachmentService(AiProperties properties, ObjectMapper objectMapper)
    {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    /**
     * 序列化附件列表为 ai_message.attachments JSON（失败返回 null，不阻断对话）
     */
    public String toJson(List<ChatAttachment> attachments)
    {
        if (attachments == null || attachments.isEmpty())
        {
            return null;
        }
        try
        {
            return objectMapper.writeValueAsString(attachments);
        }
        catch (Exception e)
        {
            log.warn("[AI-Chat] 附件序列化失败，按无附件落库: {}", e.getMessage());
            return null;
        }
    }

    /**
     * 入口校验与归一：数量/类型白名单/大小/路径安全。
     * 违规抛 ServiceException（由对话编排转 SSE error），合规返回归一后的新列表。
     */
    public List<ChatAttachment> sanitize(List<ChatAttachment> raw)
    {
        if (raw == null || raw.isEmpty())
        {
            return List.of();
        }
        AiProperties.Attachment conf = properties.getAttachment();
        if (raw.size() > conf.getMaxCount())
        {
            throw new ServiceException("单条消息最多上传 " + conf.getMaxCount() + " 个附件");
        }
        Set<String> imageExts = Set.of(conf.getImageExtensions());
        Set<String> fileExts = Set.of(conf.getFileExtensions());
        List<ChatAttachment> result = new ArrayList<>(raw.size());
        for (ChatAttachment item : raw)
        {
            if (item == null)
            {
                continue;
            }
            String kind = item.getKind() == null ? "" : item.getKind().trim();
            String name = sanitizeName(item.getName());
            String ext = extensionOf(name);
            boolean image = "image".equals(kind);
            if (!image && !"file".equals(kind))
            {
                throw new ServiceException("附件「" + name + "」类型不合法（kind 只能是 image/file）");
            }
            if (image && !imageExts.contains(ext))
            {
                throw new ServiceException("附件「" + name + "」不是支持的图片格式（" + String.join("/", conf.getImageExtensions()) + "）");
            }
            if (!image && !fileExts.contains(ext))
            {
                throw new ServiceException("附件「" + name + "」不是支持的文档格式（" + String.join("/", conf.getFileExtensions()) + "）");
            }
            long size = item.getSize() == null ? 0L : item.getSize();
            if (image && size > conf.getImageMaxSize())
            {
                throw new ServiceException("图片「" + name + "」超过 " + (conf.getImageMaxSize() / 1024 / 1024) + "MB 上限");
            }
            if (!image && size > conf.getFileMaxSize())
            {
                throw new ServiceException("文件「" + name + "」超过 " + (conf.getFileMaxSize() / 1024 / 1024) + "MB 上限");
            }
            ChatAttachment normalized = new ChatAttachment();
            normalized.setKind(kind);
            normalized.setName(name);
            normalized.setUrl(normalizeUrl(item.getUrl()));
            normalized.setSize(size);
            result.add(normalized);
        }
        return result;
    }

    /**
     * url 仅接受本平台文件服务的 /statics/ 前缀相对路径（网关风格 /file/statics/ 归一剥掉 /file），
     * 防止把外链地址或路径穿越串喂给磁盘读取。
     */
    private String normalizeUrl(String url)
    {
        if (url == null)
        {
            throw new ServiceException("附件地址缺失");
        }
        String value = url.trim();
        if (value.startsWith("/file/statics/"))
        {
            value = value.substring("/file".length());
        }
        if (!value.startsWith("/statics/") || value.contains(".."))
        {
            throw new ServiceException("附件地址不合法：" + url);
        }
        return value;
    }

    /** 文件名去路径分隔符并截断，防展示层注入与超长 */
    private String sanitizeName(String name)
    {
        String value = name == null ? "" : name.trim();
        int slash = Math.max(value.lastIndexOf('/'), value.lastIndexOf('\\'));
        if (slash >= 0)
        {
            value = value.substring(slash + 1);
        }
        if (value.isEmpty())
        {
            throw new ServiceException("附件文件名缺失");
        }
        return value.length() > 128 ? value.substring(value.length() - 128) : value;
    }

    private String extensionOf(String name)
    {
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1)
        {
            return "";
        }
        return name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /**
     * 文档附件抽取纯文本（供注入对话上下文）。解析失败记日志返回空串，不中断对话。
     */
    public String extractFileText(ChatAttachment file)
    {
        return extractFileText(resolveLocalPath(file.getUrl()), file.getName());
    }

    /** 接收业务层已校验访问权限的本地文件，私有附件无需复制到公开上传目录。 */
    public String extractFileText(Path path, String fileName)
    {
        File local = path.toFile();
        if (!local.isFile() || local.length() > properties.getAttachment().getFileMaxSize())
        {
            return "";
        }
        String ext = extensionOf(fileName);
        try
        {
            String text = switch (ext)
            {
                case "pdf" -> extractPdf(local);
                case "docx" -> extractDocx(local);
                case "doc" -> extractDoc(local);
                case "xlsx" -> extractXlsx(local);
                case "xls" -> extractXls(local);
                case "ppt", "pptx" -> {
                    try (var extractor = ExtractorFactory.createExtractor(local))
                    {
                        yield extractor.getText();
                    }
                }
                case "csv", "tsv", "txt", "md", "markdown" -> extractPlainText(path);
                default -> "";
            };
            return truncate(text == null ? "" : text.strip(), fileName);
        }
        catch (Exception e)
        {
            log.warn("[AI-Chat] 附件解析失败: {} ({})", fileName, e.getClass().getSimpleName());
            return "";
        }
    }

    /** 校验并归一化文件服务地址（知识库登记文档时用，规则同对话附件） */
    public String requireStaticUrl(String url)
    {
        return normalizeUrl(url);
    }

    /**
     * 知识库入库用的全文抽取：与对话附件不同——不截断，失败抛异常（由调用方落 FAILED + error_msg，不吞）。
     *
     * @param url      /statics/ 相对路径（同样经 {@link #normalizeUrl} 校验，拒绝外链与路径穿越）
     * @param fileName 原文件名，决定按哪种格式解析
     */
    public String extractFullText(String url, String fileName)
    {
        String normalized = normalizeUrl(url);
        Path path = resolveLocalPath(normalized);
        File local = path.toFile();
        if (!local.isFile())
        {
            throw new ServiceException("文件不存在或已被清理：" + normalized);
        }
        String ext = extensionOf(fileName == null ? "" : fileName);
        try
        {
            String text = switch (ext)
            {
                case "pdf" -> extractPdf(local);
                case "docx" -> extractDocx(local);
                case "doc" -> extractDoc(local);
                // Excel 抽成 Markdown 表格（含 ## 工作表名 与表头分隔行）——检索与通用分片策略都能吃到结构
                case "xlsx", "xls" -> extractSpreadsheetMarkdown(path, ext);
                case "txt", "md" -> extractPlainText(path);
                default -> throw new ServiceException("知识库暂不支持的文件类型：" + (ext.isEmpty() ? "无扩展名" : ext));
            };
            return text == null ? "" : text.strip();
        }
        catch (ServiceException e)
        {
            throw e;
        }
        catch (Exception e)
        {
            throw new ServiceException("文件解析失败（" + e.getClass().getSimpleName() + "）：" + e.getMessage());
        }
    }

    /** 提取出的一张文档图片：原文件名（如 image1.png）、MIME、字节内容 */
    public record ExtractedImage(String fileName, String mime, byte[] data)
    {
    }

    /** 浏览器可渲染的位图扩展名 → MIME（wmf/emf/tiff 等矢量或冷门格式跳过，存了也显示不了） */
    private static final Map<String, String> IMAGE_MIMES = Map.of(
            "png", "image/png",
            "jpg", "image/jpeg",
            "jpeg", "image/jpeg",
            "gif", "image/gif",
            "bmp", "image/bmp",
            "webp", "image/webp");

    /** PDF 内嵌图的最小像素：小于它的多为项目符号/装饰小图标，识别纯属浪费 */
    private static final int PDF_IMAGE_MIN_DIMENSION = 50;

    /**
     * 知识库入库用的文档图片抽取。支持 docx / xlsx（OOXML 包级图片部件）、doc / xls（PicturesTable）、
     * pdf（页面资源 XObject，重编码为 PNG——CCITT/JPX 等任何解码得动的格式都归一）；txt/md 返回空列表。
     * 与 {@link #extractFullText} 同一套路径校验；解析失败抛异常。
     * 内容相同的图片可能返回多份（同图多处引用）——去重由索引侧按 content_hash 做。
     */
    public List<ExtractedImage> extractImages(String url, String fileName)
    {
        String normalized = normalizeUrl(url);
        String ext = extensionOf(fileName == null ? "" : fileName);
        if (!Set.of("docx", "xlsx", "xls", "doc", "pdf").contains(ext))
        {
            // 纯文本类没有内嵌图片（不触盘，缺失文件也按空处理）
            return List.of();
        }
        Path path = resolveLocalPath(normalized);
        File local = path.toFile();
        if (!local.isFile())
        {
            throw new ServiceException("文件不存在或已被清理：" + normalized);
        }
        try
        {
            List<ExtractedImage> images = new ArrayList<>();
            switch (ext)
            {
                case "docx" -> {
                    try (XWPFDocument doc = new XWPFDocument(new FileInputStream(local)))
                    {
                        for (XWPFPictureData picture : doc.getAllPictures())
                        {
                            addPicture(images, basenameOf(picture.getFileName()), picture.getData(), picture.suggestFileExtension());
                        }
                    }
                }
                case "xlsx" -> {
                    try (XSSFWorkbook workbook = new XSSFWorkbook(new FileInputStream(local)))
                    {
                        for (XSSFPictureData picture : workbook.getAllPictures())
                        {
                            addPicture(images, null, picture.getData(), picture.suggestFileExtension());
                        }
                    }
                }
                case "xls" -> {
                    try (HSSFWorkbook workbook = new HSSFWorkbook(new FileInputStream(local)))
                    {
                        for (HSSFPictureData picture : workbook.getAllPictures())
                        {
                            addPicture(images, null, picture.getData(), picture.suggestFileExtension());
                        }
                    }
                }
                case "doc" -> {
                    try (HWPFDocument doc = new HWPFDocument(new FileInputStream(local)))
                    {
                        for (org.apache.poi.hwpf.usermodel.Picture picture : doc.getPicturesTable().getAllPictures())
                        {
                            addPicture(images, basenameOf(picture.suggestFullFileName()), picture.getContent(), picture.suggestFileExtension());
                        }
                    }
                }
                case "pdf" -> extractPdfImages(local, images);
                default -> {
                    // 纯文本类没有内嵌图片
                }
            }
            return images;
        }
        catch (ServiceException e)
        {
            throw e;
        }
        catch (Exception e)
        {
            throw new ServiceException("文档图片提取失败（" + e.getClass().getSimpleName() + "）：" + e.getMessage());
        }
    }

    /** 按扩展名白名单收一张图片；矢量/冷门格式与空数据直接丢弃 */
    private static void addPicture(List<ExtractedImage> images, String fileName, byte[] data, String extension)
    {
        String imageExt = extension == null ? "" : extension.toLowerCase(Locale.ROOT);
        String mime = IMAGE_MIMES.get(imageExt);
        if (mime == null || data == null || data.length == 0)
        {
            return;
        }
        images.add(new ExtractedImage(fileName == null || fileName.isBlank() ? "image." + imageExt : fileName, mime, data));
    }

    /** PDF 图片：逐页遍历资源 XObject，解码为 BufferedImage 后重编码 PNG（统一格式、无 JBIG2/CCITT 依赖问题） */
    private void extractPdfImages(File file, List<ExtractedImage> images) throws IOException
    {
        try (PDDocument pdf = Loader.loadPDF(file))
        {
            int pageNumber = 0;
            for (PDPage page : pdf.getPages())
            {
                pageNumber++;
                PDResources resources = page.getResources();
                if (resources == null)
                {
                    continue;
                }
                for (COSName name : resources.getXObjectNames())
                {
                    PDXObject xobject;
                    try
                    {
                        xobject = resources.getXObject(name);
                    }
                    catch (IOException e)
                    {
                        continue;
                    }
                    if (!(xobject instanceof PDImageXObject image))
                    {
                        continue;
                    }
                    BufferedImage bufferedImage;
                    try
                    {
                        bufferedImage = image.getImage();
                    }
                    catch (Exception e)
                    {
                        // JB2/JPX 无解码器等：跳过单张，不影响其余
                        continue;
                    }
                    if (bufferedImage == null
                            || bufferedImage.getWidth() < PDF_IMAGE_MIN_DIMENSION
                            || bufferedImage.getHeight() < PDF_IMAGE_MIN_DIMENSION)
                    {
                        continue;
                    }
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    if (!ImageIO.write(bufferedImage, "png", out) || out.size() == 0)
                    {
                        continue;
                    }
                    images.add(new ExtractedImage("page" + pageNumber + ".png", "image/png", out.toByteArray()));
                }
            }
        }
    }

    /** docx 图片部件名（如 /word/media/image1.png）取末段；取不到就用序号占位 */
    private static String basenameOf(String partName)
    {
        String value = partName == null ? "" : partName.replace('\\', '/');
        int slash = value.lastIndexOf('/');
        if (slash >= 0)
        {
            value = value.substring(slash + 1);
        }
        return value.isBlank() ? "image" : value;
    }

    // ---------------------------------------------------------------- Excel 结构化抽取

    /** 一个工作表：名称 + 全部非空行（含首行表头），单元格为所见即所得的文本 */
    public record ExtractedTable(String sheetName, List<List<String>> rows)
    {
    }

    /** 抽取 Excel 的工作表结构（仅 xlsx/xls，其余返回空列表）；失败抛异常 */
    public List<ExtractedTable> extractTables(String url, String fileName)
    {
        String normalized = normalizeUrl(url);
        String ext = extensionOf(fileName == null ? "" : fileName);
        if (!"xlsx".equals(ext) && !"xls".equals(ext))
        {
            return List.of();
        }
        Path path = resolveLocalPath(normalized);
        File local = path.toFile();
        if (!local.isFile())
        {
            throw new ServiceException("文件不存在或已被清理：" + normalized);
        }
        try
        {
            return readTables(local, ext);
        }
        catch (ServiceException e)
        {
            throw e;
        }
        catch (Exception e)
        {
            throw new ServiceException("表格解析失败（" + e.getClass().getSimpleName() + "）：" + e.getMessage());
        }
    }

    /** 打开工作簿逐表逐行取所见即所得文本（公式取缓存值，日期按显示格式），整行空白的跳过 */
    private List<ExtractedTable> readTables(File local, String ext) throws IOException
    {
        try (Workbook workbook = "xlsx".equals(ext)
                ? new XSSFWorkbook(new FileInputStream(local))
                : new HSSFWorkbook(new FileInputStream(local)))
        {
            DataFormatter formatter = new DataFormatter();
            List<ExtractedTable> tables = new ArrayList<>();
            for (int i = 0; i < workbook.getNumberOfSheets(); i++)
            {
                Sheet sheet = workbook.getSheetAt(i);
                List<List<String>> rows = new ArrayList<>();
                for (Row row : sheet)
                {
                    List<String> cells = new ArrayList<>();
                    int columns = Math.max(row.getLastCellNum(), 0);
                    boolean hasValue = false;
                    for (int c = 0; c < columns; c++)
                    {
                        Cell cell = row.getCell(c);
                        String text = cell == null ? "" : formatter.formatCellValue(cell).strip();
                        hasValue = hasValue || !text.isEmpty();
                        cells.add(text);
                    }
                    if (hasValue)
                    {
                        rows.add(cells);
                    }
                }
                if (!rows.isEmpty())
                {
                    tables.add(new ExtractedTable(sheet.getSheetName(), rows));
                }
            }
            return tables;
        }
    }

    /** Excel → Markdown 文本（## 工作表名 + 表格）：给通用分片策略/原文展示用（EXCEL 策略走结构化通道不走这里） */
    private String extractSpreadsheetMarkdown(Path path, String ext) throws IOException
    {
        List<ExtractedTable> tables = readTables(path.toFile(), ext);
        StringBuilder sb = new StringBuilder();
        for (ExtractedTable table : tables)
        {
            if (sb.length() > 0)
            {
                sb.append("\n\n");
            }
            sb.append("## ").append(escapeCell(table.sheetName())).append("\n\n");
            sb.append(markdownTable(table.rows()));
        }
        return sb.toString();
    }

    /** 行集合 → Markdown 表格（首行为表头，带分隔行） */
    static String markdownTable(List<List<String>> rows)
    {
        int columns = rows.stream().mapToInt(List::size).max().orElse(0);
        StringBuilder sb = new StringBuilder();
        sb.append(markdownRow(rows.get(0), columns)).append('\n');
        StringBuilder separator = new StringBuilder("|");
        for (int c = 0; c < columns; c++)
        {
            separator.append(" --- |");
        }
        sb.append(separator).append('\n');
        for (int i = 1; i < rows.size(); i++)
        {
            sb.append(markdownRow(rows.get(i), columns)).append('\n');
        }
        return sb.toString();
    }

    private static String markdownRow(List<String> cells, int columns)
    {
        StringBuilder sb = new StringBuilder("|");
        for (int c = 0; c < columns; c++)
        {
            sb.append(' ').append(escapeCell(c < cells.size() ? cells.get(c) : "")).append(" |");
        }
        return sb.toString();
    }

    /** 单元格文本进 Markdown 表格的转义：竖线转义、换行折叠为空格 */
    private static String escapeCell(String value)
    {
        return value == null ? "" : value.replace("|", "\\|").replace("\r", " ").replace("\n", " ");
    }

    /** 超长文本截断（按字符，截断后补提示） */
    private String truncate(String text, String name)
    {
        int max = properties.getAttachment().getTextMaxLength();
        if (text.length() <= max)
        {
            return text;
        }
        log.info("[AI-Chat] 附件「{}」文本超长（{} 字符），截断至 {}", name, text.length(), max);
        return text.substring(0, max) + "\n…[内容过长已截断]";
    }

    private String extractPdf(File file) throws IOException
    {
        try (PDDocument document = Loader.loadPDF(file))
        {
            return new PDFTextStripper().getText(document);
        }
    }

    private String extractDocx(File file) throws IOException
    {
        try (XWPFDocument doc = new XWPFDocument(new FileInputStream(file));
             XWPFWordExtractor extractor = new XWPFWordExtractor(doc))
        {
            return extractor.getText();
        }
    }

    private String extractDoc(File file) throws IOException
    {
        try (HWPFDocument doc = new HWPFDocument(new FileInputStream(file));
             WordExtractor extractor = new WordExtractor(doc))
        {
            return extractor.getText();
        }
    }

    private String extractXlsx(File file) throws IOException
    {
        try (XSSFWorkbook workbook = new XSSFWorkbook(new FileInputStream(file));
             XSSFExcelExtractor extractor = new XSSFExcelExtractor(workbook))
        {
            extractor.setIncludeSheetNames(true);
            return extractor.getText();
        }
    }

    private String extractXls(File file) throws IOException
    {
        try (HSSFWorkbook workbook = new HSSFWorkbook(new FileInputStream(file));
             ExcelExtractor extractor = new ExcelExtractor(workbook))
        {
            extractor.setIncludeSheetNames(true);
            return extractor.getText();
        }
    }

    /** 与 IM 上传校验保持一致，支持带 BOM 的 UTF-16、UTF-8 及中文 Excel 导出的 GB18030。 */
    private String extractPlainText(Path path) throws IOException
    {
        byte[] bytes = Files.readAllBytes(path);
        if (bytes.length >= 2 && ((bytes[0] == -1 && bytes[1] == -2) || (bytes[0] == -2 && bytes[1] == -1)))
        {
            return new String(bytes, StandardCharsets.UTF_16);
        }
        String utf8 = new String(bytes, StandardCharsets.UTF_8);
        if (utf8.indexOf('�') >= 0)
        {
            String chinese = new String(bytes, Charset.forName("GB18030"));
            if (chinese.indexOf('�') < 0)
            {
                return chinese;
            }
        }
        return utf8;
    }

    /**
     * 图片附件转 Spring AI Media（OpenAI 兼容端点会转为 base64 image_url）。
     * 以磁盘实读字节数做大小校验（前端元数据仅作初筛）。
     */
    public List<Media> buildImageMedia(List<ChatAttachment> attachments)
    {
        List<Media> media = new ArrayList<>();
        for (ChatAttachment item : attachments)
        {
            if (!"image".equals(item.getKind()))
            {
                continue;
            }
            Path path = resolveLocalPath(item.getUrl());
            if (!path.toFile().isFile())
            {
                throw new ServiceException("图片「" + item.getName() + "」文件已失效，请重新上传");
            }
            byte[] bytes;
            try
            {
                bytes = Files.readAllBytes(path);
            }
            catch (IOException e)
            {
                throw new ServiceException("图片「" + item.getName() + "」读取失败，请重新上传");
            }
            long max = properties.getAttachment().getImageMaxSize();
            if (bytes.length > max)
            {
                throw new ServiceException("图片「" + item.getName() + "」超过 " + (max / 1024 / 1024) + "MB 上限");
            }
            String ext = extensionOf(item.getName());
            String mime = switch (ext)
            {
                case "png" -> "image/png";
                case "jpg", "jpeg" -> "image/jpeg";
                case "webp" -> "image/webp";
                case "bmp" -> "image/bmp";
                case "gif" -> "image/gif";
                default -> "application/octet-stream";
            };
            final String filename = item.getName();
            ByteArrayResource resource = new ByteArrayResource(bytes)
            {
                @Override
                public String getFilename()
                {
                    return filename;
                }
            };
            media.add(new Media(MimeTypeUtils.parseMimeType(mime), resource));
        }
        return media;
    }

    /**
     * ai_message.attachments JSON → 历史上下文占位符（如 "[附件：a.png（图片）、b.xlsx（文件）]"）。
     * 历史轮次附件只保留占位描述，不重复送图片/全文，控制上下文 token。
     */
    public String describeAttachments(String attachmentsJson)
    {
        if (attachmentsJson == null || attachmentsJson.isBlank())
        {
            return "";
        }
        try
        {
            ChatAttachment[] items = objectMapper.readValue(attachmentsJson, ChatAttachment[].class);
            if (items.length == 0)
            {
                return "";
            }
            return Arrays.stream(items)
                    .map(a -> a.getName() + ("image".equals(a.getKind()) ? "（图片）" : "（文件）"))
                    .collect(Collectors.joining("、", "[附件：", "]"));
        }
        catch (Exception e)
        {
            log.warn("[AI-Chat] 附件占位符解析失败: {}", e.getMessage());
            return "";
        }
    }

    /** /statics/... 相对路径 → ${file.path} 下的本地磁盘路径 */
    private Path resolveLocalPath(String url)
    {
        String relative = url.substring("/statics".length()).replace('/', File.separatorChar);
        return Path.of(uploadRoot, relative);
    }
}

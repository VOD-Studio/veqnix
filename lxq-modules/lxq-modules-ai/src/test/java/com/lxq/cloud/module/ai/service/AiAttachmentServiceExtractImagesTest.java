package com.lxq.cloud.module.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.ai.config.AiProperties;
import com.lxq.common.core.exception.ServiceException;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 知识库 docx 图片提取：POI 造真实 docx 后走 extractImages 全链路 */
class AiAttachmentServiceExtractImagesTest
{
    @TempDir
    Path dir;

    private AiAttachmentService service;

    @BeforeEach
    void setUp() throws Exception
    {
        service = new AiAttachmentService(new AiProperties(), new ObjectMapper());
        // uploadRoot 是 @Value 注入字段，单测里反射指到临时目录
        Field field = AiAttachmentService.class.getDeclaredField("uploadRoot");
        field.setAccessible(true);
        field.set(service, dir.toString());
    }

    private void writeDocx(String name, byte[]... pictures) throws Exception
    {
        Path file = dir.resolve(name);
        try (XWPFDocument doc = new XWPFDocument();
             java.io.OutputStream out = Files.newOutputStream(file))
        {
            for (byte[] picture : pictures)
            {
                doc.addPictureData(picture, XWPFDocument.PICTURE_TYPE_PNG);
            }
            doc.write(out);
        }
    }

    @Test
    void extractsEveryEmbeddedRasterImageFromDocx() throws Exception
    {
        writeDocx("a.docx", new byte[]{1, 2, 3}, new byte[]{4, 5, 6});
        List<AiAttachmentService.ExtractedImage> images = service.extractImages("/statics/a.docx", "a.docx");
        assertEquals(2, images.size());
        assertEquals("image/png", images.get(0).mime());
        assertArrayEquals(new byte[]{1, 2, 3}, images.get(0).data());
        assertArrayEquals(new byte[]{4, 5, 6}, images.get(1).data());
        assertTrue(images.get(0).fileName().startsWith("image"), images.get(0).fileName());
    }

    @Test
    void nonDocxDocumentsHaveNoImagesToExtract()
    {
        // 纯文本类直接短路（不触盘）；pdf/xlsx 等支持图片的格式缺失文件按错误处理
        assertTrue(service.extractImages("/statics/a.md", "a.md").isEmpty());
        assertTrue(service.extractImages("/statics/a.txt", "a.txt").isEmpty());
    }

    @Test
    void missingFileIsAServiceError()
    {
        assertThrows(ServiceException.class, () -> service.extractImages("/statics/nope.docx", "nope.docx"));
        assertThrows(ServiceException.class, () -> service.extractImages("/statics/nope.pdf", "nope.pdf"));
    }

    @Test
    void externalAndTraversalUrlsAreRejected()
    {
        assertThrows(ServiceException.class, () -> service.extractImages("https://evil.example/x.docx", "x.docx"));
        assertThrows(ServiceException.class, () -> service.extractImages("/statics/../secret.docx", "secret.docx"));
    }

    @Test
    void corruptDocxIsAServiceErrorNotARawException() throws Exception
    {
        Files.write(dir.resolve("bad.docx"), new byte[]{0x50, 0x4b, 0x03, 0x04, 1, 2, 3});
        assertThrows(ServiceException.class, () -> service.extractImages("/statics/bad.docx", "bad.docx"));
    }

    // ---------------------------------------------------------------- xlsx

    private void writeXlsx(String name, byte[]... pictures) throws Exception
    {
        Path file = dir.resolve(name);
        try (XSSFWorkbook workbook = new XSSFWorkbook();
             java.io.OutputStream out = Files.newOutputStream(file))
        {
            org.apache.poi.ss.usermodel.Sheet sheet = workbook.createSheet("花名册");
            org.apache.poi.ss.usermodel.Row header = sheet.createRow(0);
            header.createCell(0).setCellValue("姓名");
            header.createCell(1).setCellValue("部门");
            org.apache.poi.ss.usermodel.Row row = sheet.createRow(1);
            row.createCell(0).setCellValue("张三");
            row.createCell(1).setCellValue("研发部");
            for (byte[] picture : pictures)
            {
                workbook.addPicture(picture, org.apache.poi.ss.usermodel.Workbook.PICTURE_TYPE_PNG);
            }
            workbook.write(out);
        }
    }

    @Test
    void xlsxEmbeddedPicturesAreExtracted() throws Exception
    {
        writeXlsx("a.xlsx", new byte[]{9, 9, 9});
        List<AiAttachmentService.ExtractedImage> images = service.extractImages("/statics/a.xlsx", "a.xlsx");
        assertEquals(1, images.size());
        assertEquals("image/png", images.get(0).mime());
        assertArrayEquals(new byte[]{9, 9, 9}, images.get(0).data());
    }

    @Test
    void xlsxTablesAreExtractedWithSheetStructure() throws Exception
    {
        writeXlsx("a.xlsx");
        List<AiAttachmentService.ExtractedTable> tables = service.extractTables("/statics/a.xlsx", "a.xlsx");
        assertEquals(1, tables.size());
        assertEquals("花名册", tables.get(0).sheetName());
        assertEquals(2, tables.get(0).rows().size());
        assertEquals(List.of("姓名", "部门"), tables.get(0).rows().get(0));
        assertEquals(List.of("张三", "研发部"), tables.get(0).rows().get(1));
        // 非 Excel 文件没有表格结构
        assertTrue(service.extractTables("/statics/a.pdf", "a.pdf").isEmpty());
    }

    @Test
    void xlsxFullTextIsSpreadsheetMarkdown() throws Exception
    {
        writeXlsx("a.xlsx");
        String text = service.extractFullText("/statics/a.xlsx", "a.xlsx");
        assertTrue(text.contains("## 花名册"), text);
        assertTrue(text.contains("| 姓名 | 部门 |"), text);
        assertTrue(text.contains("| --- | --- |"), text);
        assertTrue(text.contains("| 张三 | 研发部 |"), text);
    }

    // ---------------------------------------------------------------- pdf

    private void writePdfWithImage(String name, int size) throws Exception
    {
        java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(size, size,
                java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D graphics = image.createGraphics();
        graphics.setColor(java.awt.Color.RED);
        graphics.fillRect(0, 0, size, size);
        graphics.dispose();
        Path file = dir.resolve(name);
        try (org.apache.pdfbox.pdmodel.PDDocument pdf = new org.apache.pdfbox.pdmodel.PDDocument())
        {
            org.apache.pdfbox.pdmodel.PDPage page = new org.apache.pdfbox.pdmodel.PDPage(
                    new org.apache.pdfbox.pdmodel.common.PDRectangle(200, 200));
            pdf.addPage(page);
            org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject xobject =
                    org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(pdf, image);
            try (org.apache.pdfbox.pdmodel.PDPageContentStream stream =
                         new org.apache.pdfbox.pdmodel.PDPageContentStream(pdf, page))
            {
                stream.drawImage(xobject, 20, 20, 100, 100);
            }
            pdf.save(file.toFile());
        }
    }

    @Test
    void pdfImagesAreReencodedAsPng() throws Exception
    {
        writePdfWithImage("a.pdf", 80);
        List<AiAttachmentService.ExtractedImage> images = service.extractImages("/statics/a.pdf", "a.pdf");
        assertEquals(1, images.size());
        assertEquals("image/png", images.get(0).mime());
        assertEquals(0x89, images.get(0).data()[0] & 0xFF, "应为 PNG 魔数开头");
        assertEquals('P', images.get(0).data()[1]);
    }

    @Test
    void pdfImagesBelowMinimumDimensionAreSkipped() throws Exception
    {
        writePdfWithImage("small.pdf", 30);
        assertTrue(service.extractImages("/statics/small.pdf", "small.pdf").isEmpty(),
                "30×30 的装饰小图应被过滤");
    }
}

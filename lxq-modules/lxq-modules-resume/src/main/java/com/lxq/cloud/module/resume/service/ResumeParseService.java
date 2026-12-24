package com.lxq.cloud.module.resume.service;

import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.hwpf.extractor.WordExtractor;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;

/**
 * 简历文件解析：PDF 用 PDFBox，Word 用 POI
 */
@Slf4j
@Service
public class ResumeParseService {

    /**
     * 提取简历文本
     *
     * @param filePath 文件路径
     * @param fileType pdf / docx / doc
     * @return 纯文本；解析失败返回空串
     */
    public String extractText(String filePath, String fileType) {
        File file = new File(filePath);
        if (!file.exists()) {
            log.warn("简历文件不存在: {}", filePath);
            return "";
        }
        try {
            return switch (fileType == null ? "" : fileType.toLowerCase()) {
                case "pdf" -> extractPdf(file);
                case "docx" -> extractDocx(file);
                case "doc" -> extractDoc(file);
                default -> {
                    log.warn("不支持的文件类型: {}", fileType);
                    yield "";
                }
            };
        } catch (Exception e) {
            log.error("简历解析失败: {}", filePath, e);
            return "";
        }
    }

    private String extractPdf(File file) throws IOException {
        try (PDDocument document = Loader.loadPDF(file)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            return stripper.getText(document);
        }
    }

    private String extractDocx(File file) throws IOException {
        try (XWPFDocument doc = new XWPFDocument(new FileInputStream(file));
             XWPFWordExtractor extractor = new XWPFWordExtractor(doc)) {
            return extractor.getText();
        }
    }

    private String extractDoc(File file) throws IOException {
        try (HWPFDocument doc = new HWPFDocument(new FileInputStream(file));
             WordExtractor extractor = new WordExtractor(doc)) {
            return extractor.getText();
        }
    }
}

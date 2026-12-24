package com.lxq.cloud.module.resume.service;

import com.lxq.cloud.module.resume.entity.Candidate;
import com.lxq.cloud.module.resume.entity.OfferInfo;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Offer PDF 生成（PDFBox）。
 * 中文字体按顺序尝试加载系统字体（msyh.ttc/simhei.ttf/simsun.ttc），
 * 均不可用时降级为 Helvetica（此时中文无法正常显示，仅英文内容可读）。
 */
@Slf4j
@Service
public class OfferPdfService {

    @Value("${hr.offer.output-dir:./data/offers}")
    private String outputDir;

    /** Windows 常见中文字体候选 */
    private static final String[] FONT_CANDIDATES = {
            "C:/Windows/Fonts/msyh.ttc",
            "C:/Windows/Fonts/simhei.ttf",
            "C:/Windows/Fonts/simsun.ttc",
            "/System/Library/Fonts/PingFang.ttc",
            "/usr/share/fonts/truetype/wqy/wqy-zenhei.ttc"
    };

    /**
     * 生成 Offer PDF
     *
     * @return PDF 文件绝对路径
     */
    public String generate(Candidate candidate, OfferInfo offer) throws IOException {
        Files.createDirectories(Path.of(outputDir));
        String fileName = "Offer-" + candidate.getId() + "-" + candidate.getName() + ".pdf";
        String path = Path.of(outputDir).resolve(fileName).toAbsolutePath().toString();

        try (PDDocument document = new PDDocument()) {
            PDFont font = loadChineseFont(document);
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);

            List<String> lines = buildContent(candidate, offer, font);
            float fontSize = 12;
            float leading = 22;
            float titleY = page.getMediaBox().getHeight() - 72;

            try (PDPageContentStream stream = new PDPageContentStream(document, page)) {
                // 标题
                stream.beginText();
                stream.setFont(font, 18);
                stream.newLineAtOffset(180, titleY);
                stream.showText("录 用 通 知 书 (Offer Letter)");
                stream.endText();
                // 正文
                stream.beginText();
                stream.setFont(font, fontSize);
                stream.newLineAtOffset(72, titleY - 2 * leading);
                for (String line : lines) {
                    stream.showText(line);
                    stream.newLineAtOffset(0, -leading);
                }
                stream.endText();
            }
            document.save(path);
        }
        log.info("Offer PDF 已生成: {}", path);
        return path;
    }

    private List<String> buildContent(Candidate c, OfferInfo offer, PDFont font) {
        boolean chineseOk = !(font instanceof PDType1Font);
        List<String> lines = new ArrayList<>();
        if (!chineseOk) {
            lines.add("(Chinese font not found on server, English only)");
            lines.add("Dear " + c.getName() + ",");
            lines.add("Position: " + offer.getPosition());
            lines.add("Salary: " + offer.getSalary());
            lines.add("Entry Date: " + offer.getEntryDate());
            return lines;
        }
        lines.add("尊敬的 " + c.getName() + " 女士/先生：");
        lines.add("");
        lines.add("    恭喜您通过我司全部面试流程！我们诚挚邀请您加入公司，详情如下：");
        lines.add("");
        lines.add("    录用岗位：" + offer.getPosition());
        lines.add("    薪资待遇：" + offer.getSalary());
        lines.add("    入职日期：" + offer.getEntryDate());
        lines.add("");
        lines.add("    请于入职日期当日携带身份证、学历证书原件办理入职手续。");
        lines.add("    如有疑问请联系 HR。");
        lines.add("");
        lines.add("                                        Spring AI Alibaba 人事部");
        return lines;
    }

    private PDFont loadChineseFont(PDDocument document) {
        for (String path : FONT_CANDIDATES) {
            File file = new File(path);
            if (file.exists()) {
                try {
                    return PDType0Font.load(document, file);
                } catch (Exception e) {
                    log.debug("字体加载失败 {}: {}", path, e.getMessage());
                }
            }
        }
        log.warn("未找到中文字体，Offer PDF 降级为英文内容");
        return new PDType1Font(Standard14Fonts.FontName.HELVETICA);
    }
}

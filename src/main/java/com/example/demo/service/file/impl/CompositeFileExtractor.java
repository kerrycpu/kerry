package com.example.demo.service.file.impl;

import com.example.demo.service.file.FileExtractionService;
import com.example.demo.service.file.SupportedFileTypes;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

/**
 * 按文件后缀分发到对应解析器：txt/md/csv→UTF8，pdf→PDFBox，docx→POI。
 */
@Slf4j
@Service
public class CompositeFileExtractor implements FileExtractionService {

    private static final int MAX_CHARS = 5000;

    private final int maxBytes;

    /**
     * @param maxBytes 允许解析的最大文件字节数
     */
    public CompositeFileExtractor(@Value("${agent.file.max-bytes:10485760}") int maxBytes) {
        this.maxBytes = maxBytes;
    }

    @Override
    public String extract(String fileName, byte[] fileBytes) {
        if (fileName == null || fileBytes == null) {
            return "";
        }
        if (fileBytes.length > maxBytes) {
            return "错误：文件过大（最大 " + (maxBytes / 1024 / 1024) + "MB）";
        }
        if (!SupportedFileTypes.isSupported(fileName)) {
            return "不支持的文件类型：" + fileName;
        }

        String name = fileName.toLowerCase();
        try {
            String text;
            if (name.endsWith(".pdf")) {
                text = extractPdf(fileBytes);
            } else if (name.endsWith(".docx")) {
                text = extractDocx(fileBytes);
            } else if (SupportedFileTypes.isTextFile(name)) {
                text = new String(fileBytes, StandardCharsets.UTF_8);
            } else {
                return "不支持的文件类型：" + fileName;
            }

            log.info("文件解析: {} → {}字", fileName, text.length());
            if (text.length() > MAX_CHARS) {
                text = text.substring(0, MAX_CHARS) + "\n...(内容过长，已截断)";
            }
            return text;

        } catch (Exception e) {
            log.error("文件解析失败: {} - {}", fileName, e.getMessage());
            return "文件解析失败: " + e.getMessage();
        }
    }

    private String extractPdf(byte[] bytes) throws Exception {
        try (PDDocument doc = Loader.loadPDF(bytes)) {
            return new PDFTextStripper().getText(doc);
        }
    }

    private String extractDocx(byte[] bytes) throws Exception {
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(bytes))) {
            StringBuilder sb = new StringBuilder();
            doc.getParagraphs().forEach(p -> sb.append(p.getText()).append("\n"));
            doc.getTables().forEach(table ->
                    table.getRows().forEach(row ->
                            row.getTableCells().forEach(cell -> sb.append(cell.getText()).append("\t"))));
            return sb.toString();
        }
    }
}

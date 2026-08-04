package com.example.demo.agent.memory.rag;

import com.example.demo.service.file.SupportedFileTypes;
import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.splitter.DocumentByParagraphSplitter;
import dev.langchain4j.data.segment.TextSegment;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 文档解析 + 分块服务。
 *
 * <p>使用 PDFBox/POI 提取原始文本，再用 LangChain4j {@link DocumentByParagraphSplitter}
 * 按段落分块（带重叠窗口），输出纯文本片段列表。</p>
 */
@Slf4j
@Service
public class DocumentParserService {

    private final int maxChars;
    private final int overlapChars;

    public DocumentParserService(
            @Value("${agent.rag.chunk.max-chars:500}") int maxChars,
            @Value("${agent.rag.chunk.overlap-chars:50}") int overlapChars) {
        this.maxChars = maxChars;
        this.overlapChars = overlapChars;
    }

    /**
     * 解析文件并分块。
     *
     * @param fileName  文件名（含后缀）
     * @param fileBytes 文件二进制
     * @return 文本片段列表
     */
    public List<String> parseAndChunk(String fileName, byte[] fileBytes) {
        if (fileName == null || fileBytes == null || fileBytes.length == 0) {
            return List.of();
        }
        if (!SupportedFileTypes.isSupported(fileName)) {
            log.warn("不支持的文件类型: {}", fileName);
            return List.of();
        }

        try {
            String rawText = extractText(fileName, fileBytes);
            if (rawText.isBlank()) {
                log.warn("文件解析结果为空: {}", fileName);
                return List.of();
            }

            log.info("文件解析: {} → {} 字", fileName, rawText.length());

            // LangChain4j 分块
            Document document = Document.from(rawText);
            DocumentByParagraphSplitter splitter = new DocumentByParagraphSplitter(maxChars, overlapChars);
            List<TextSegment> segments = splitter.split(document);

            List<String> chunks = new ArrayList<>();
            for (int i = 0; i < segments.size(); i++) {
                String text = segments.get(i).text();
                if (!text.isBlank()) {
                    chunks.add(text);
                }
            }

            log.info("分块完成: {} → {} 块 (max={}字, overlap={}字)",
                    fileName, chunks.size(), maxChars, overlapChars);
            return chunks;

        } catch (Exception e) {
            log.error("文档解析分块失败 {}: {}", fileName, e.getMessage());
            return List.of();
        }
    }

    private String extractText(String fileName, byte[] fileBytes) throws Exception {
        String name = fileName.toLowerCase();
        if (name.endsWith(".pdf")) {
            return extractPdf(fileBytes);
        } else if (name.endsWith(".docx")) {
            return extractDocx(fileBytes);
        } else if (SupportedFileTypes.isTextFile(name)) {
            return new String(fileBytes, StandardCharsets.UTF_8);
        }
        return "";
    }

    private String extractPdf(byte[] bytes) throws Exception {
        try (PDDocument doc = Loader.loadPDF(bytes)) {
            return new PDFTextStripper().getText(doc);
        }
    }

    private String extractDocx(byte[] bytes) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(bytes))) {
            doc.getParagraphs().forEach(p -> sb.append(p.getText()).append("\n"));
            doc.getTables().forEach(table ->
                    table.getRows().forEach(row ->
                            row.getTableCells().forEach(cell -> sb.append(cell.getText()).append("\t"))));
        }
        return sb.toString();
    }
}

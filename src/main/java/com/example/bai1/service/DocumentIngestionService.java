package com.example.bai1.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.markdown.MarkdownDocumentReader;
import org.springframework.ai.reader.markdown.config.MarkdownDocumentReaderConfig;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.FileNotFoundException;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class DocumentIngestionService {

    private final VectorStore vectorStore;

    // Constructor Injection
    public DocumentIngestionService(VectorStore vectorStore) {
        this.vectorStore = vectorStore;
    }

    /**
     * Nạp tài liệu Markdown vào Supabase pgvector
     */
    @Transactional
    public void ingestMarkdownDocument(Resource resource, String category) {
        if (resource == null || !resource.exists()) {
            log.error("[ETL Pipeline] Thất bại: Resource tài liệu không tồn tại hoặc bằng null.");
            return;
        }

        String fileName = resource.getFilename() != null ? resource.getFilename() : "unknown_file.md";
        log.info("[ETL Pipeline] Bắt đầu quá trình nạp tài liệu: '{}' | Category: '{}'", fileName, category);

        try {
            // 1. EXTRACT: Đọc tài liệu Markdown
            MarkdownDocumentReaderConfig config = MarkdownDocumentReaderConfig.builder()
                    .withHorizontalRuleCreateDocument(true)
                    .build();
            MarkdownDocumentReader reader = new MarkdownDocumentReader(resource, config);
            List<Document> rawDocuments = reader.get();

            if (rawDocuments.isEmpty()) {
                log.warn("[ETL Pipeline] Cảnh báo: File '{}' rỗng, không chứa nội dung.", fileName);
                return;
            }

            log.info("[ETL Pipeline] Đã trích xuất thành công {} đoạn nội dung thô từ file Markdown.", rawDocuments.size());

            // 2. TRANSFORM: Bổ sung Metadata động
            for (Document doc : rawDocuments) {
                Map<String, Object> metadata = doc.getMetadata();
                metadata.put("category", category);
                metadata.put("source_file", fileName);
                metadata.put("ingested_at", System.currentTimeMillis());
            }

            // Cấu hình TokenTextSplitter tương thích phiên bản Spring AI 1.0.0-M6
            TokenTextSplitter splitter = new TokenTextSplitter(600, 120, 5, 10000, true);

            List<Document> chunkedDocuments = splitter.apply(rawDocuments);
            log.info("[ETL Pipeline] Đã hoàn thành phân tách tài liệu thành {} chunks tối ưu.", chunkedDocuments.size());

            // 3. LOAD: Nạp vào pgvector store
            vectorStore.add(chunkedDocuments);

            log.info("[ETL Pipeline] THÀNH CÔNG: Đã lưu trữ {} chunks vào Supabase pgvector thành công!", chunkedDocuments.size());

        } catch (Exception e) {
            log.error("[ETL Pipeline] Lỗi nghiêm trọng xảy ra trong quá trình nạp tài liệu '{}': {}", fileName, e.getMessage(), e);
            throw new RuntimeException("Lỗi xử lý ETL Pipeline cho file: " + fileName, e);
        }
    }
}
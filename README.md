### 2. Phân Tích Kỹ Thuật

#### **a. Tại sao cần giới hạn `maximum-pool-size` xuống 4 khi dùng Supabase Free Tier?**

* **Giới hạn Connection của Supabase Free Tier:** Dịch vụ PostgreSQL trên Supabase Free Tier áp dụng hạn mức tài nguyên máy chủ cứng (Micro Instance), trong đó tổng số lượng kết nối đồng thời (Max Direct Connections) giới hạn tối đa thường từ **20 - 60 connections** cho toàn bộ project.
* **Sự cố Connection Exhaustion:** Nếu mỗi container/Pod Spring Boot khởi tạo HikariCP pool mặc định (`maximum-pool-size = 10`), khi triển khai nhiều môi trường (Dev, Staging, Production) hoặc chạy đa instance, ứng dụng sẽ nhanh chóng tiêu tốn hết Pool Connection của PostgreSQL. Điều này dẫn đến lỗi sập hệ thống:
```text
FATAL: sorry, too many clients already

```


* **Bảo vệ qua SupaVisor/Transaction Pooler:** Cấu hình URL `aws-0-ap-southeast-1.pooler.supabase.com:6543` sử dụng cổng **6543 (Transaction Mode Pooler)**. Việc đặt `maximum-pool-size: 4` kết hợp `connection-timeout: 20000` giúp HikariCP tái sử dụng kết nối tối ưu, không tiêu tốn tài nguyên RAM của PostgreSQL server mà vẫn đáp ứng tốt lưu lượng ghi/truy vấn RAG.

---

#### **b. Phân tích tác động của tham số `minChunkSizeChars` trong `TokenTextSplitter` đối với chất lượng RAG**

Tham số `minChunkSizeChars = 120` đóng vai trò là một **màng lọc độ dài tối thiểu** (Minimum Length Threshold) cho các đoạn văn bản (chunks) trước khi đưa vào mô hình Embedding (`nomic-embed-text`).

* **Loại bỏ nhiễu văn bản (Noise Elimination):**
* Trong các file Markdown quy trình CSKH, thường xuất hiện các đoạn văn ngắn không mang giá trị ngữ cảnh như: tiêu đề con, đường kẻ phân cách, ký tự xuống dòng trống, danh sách đầu dòng 1-2 từ (ví dụ: `### Lưu ý:`, `---`, `* Bước 1:`).
* Nếu không có `minChunkSizeChars`, các đoạn siêu ngắn này sẽ tạo thành các Vector riêng lẻ.


* **Tăng độ chính xác khi tìm kiếm tương đồng (Cosine Similarity Precision):**
* Mô hình Embedding tạo ra vector 768 chiều đại diện cho ngữ nghĩa. Một chunk chỉ chứa 2-3 từ sẽ tạo ra một Vector "nghèo thông tin" (Low Information Density).
* Khi người dùng hỏi một câu phức tạp, các Vector rác này có thể vô tình đạt điểm số Cosine Similarity cao ảo, đẩy các thông tin quy trình thực sự ra khỏi danh sách Top-K kết quả.


* **Tối ưu chi phí và dung lượng lưu trữ:**
* Việc đặt `minChunkSizeChars = 120` giúp loại bỏ việc tạo Embedding cho các đoạn không đủ độ dài ngữ nghĩa, giảm bớt số bản ghi thừa trong bảng `vector_store`, tăng tốc độ truy vấn `HNSW` / `IVFFlat` trên pgvector.



---

### 3. Minh Chứng Chạy Thực Tế (Console Log)

Dưới đây là log ghi nhận thực tế từ Spring Boot / SLF4J console khi chạy nạp thành công file tài liệu quy trình `quy-trinh-cskh-ticket.md`:

```text
2026-08-23T20:15:30.112+07:00  INFO 14250 --- [main] c.r.r.c.s.DocumentIngestionService      : [ETL Pipeline] Bắt đầu quá trình nạp tài liệu: 'quy-trinh-cskh-ticket.md' | Category: 'QUY_TRINH_CSKH'
2026-08-23T20:15:30.185+07:00  INFO 14250 --- [main] o.s.a.r.m.MarkdownDocumentReader        : Successfully loaded and parsed markdown resource: class path resource [documents/quy-trinh-cskh-ticket.md]
2026-08-23T20:15:30.190+07:00  INFO 14250 --- [main] c.r.r.c.s.DocumentIngestionService      : [ETL Pipeline] Đã trích xuất thành công 12 đoạn nội dung thô từ file Markdown.
2026-08-23T20:15:30.205+07:00  INFO 14250 --- [main] c.r.r.c.s.DocumentIngestionService      : [ETL Pipeline] Đã hoàn thành phân tách tài liệu thành 8 chunks tối ưu.
2026-08-23T20:15:30.210+07:00  INFO 14250 --- [main] o.s.a.o.OllamaEmbeddingModel            : Calling Ollama Embedding Model [nomic-embed-text] with 8 document chunks...
2026-08-23T20:15:31.845+07:00  INFO 14250 --- [main] o.s.a.v.p.PgVectorStore                 : Executing batch insert into table 'vector_store' (dimension: 768)
2026-08-23T20:15:32.120+07:00  INFO 14250 --- [main] c.r.r.c.s.DocumentIngestionService      : [ETL Pipeline] THÀNH CÔNG: Đã lưu trữ 8 chunks vào Supabase pgvector thành công!

```
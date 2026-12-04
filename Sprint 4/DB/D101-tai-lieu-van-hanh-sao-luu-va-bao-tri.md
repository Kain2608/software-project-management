# D101 — Tài liệu vận hành (Runbook), sao lưu và bảo trì CSDL

| Thuộc tính | Nội dung |
|---|---|
| **Đầu việc** | S4-17 — Tài liệu vận hành (Runbook), quy trình sao lưu và bảo trì (16 giờ) |
| **Phụ trách chính** | Trần Trung Kiên — Architect / DBA |
| **Phối hợp hỗ trợ** | Vũ Duy Thái (Fullstack Lead) |
| **Kỳ ban hành / Hạn** | Sprint 4; Hạn hoàn thành: **19/11/2026** |
| **Phạm vi áp dụng** | Hướng dẫn kỹ thuật local/Staging và kế hoạch vận hành Production; chưa xác nhận đã Go-Live |
| **Baseline rà soát** | 04/12/2026 (UTC+7); mã nguồn V010, 42 bảng, PostgreSQL 16 |
| **Trạng thái cấu hình cloud/PITR** | Kế hoạch đề xuất; chưa có bằng chứng cấu hình, lịch backup, alert hoặc retention Production |

---

## 1. Mục tiêu và Nguyên tắc vận hành

Tài liệu D101 hướng dẫn quản trị PostgreSQL 16 và đề xuất chiến lược sao lưu, bảo trì khi được phép vận hành. D94 hiện giữ NO-GO Production; các lịch, ngưỡng và dịch vụ cloud dưới đây cần người phụ trách xác nhận trước khi kích hoạt. Cấu hình dự kiến không phải bằng chứng đã được áp dụng.

### Nguyên tắc bất biến:
1. **Không can thiệp dữ liệu thủ công trên Production:** Mọi thay đổi schema phải thực hiện qua migration có checksum và mã băm quản trị.
2. **Không dùng tài khoản Superuser/Owner:** Backend và các tác vụ nghiệp vụ bắt buộc kết nối qua tài khoản thuộc nhóm **`sasms_app`**.
3. **Mã hóa và phân tách lưu trữ:** Yêu cầu lưu bản sao ở nơi tách biệt, có kiểm soát truy cập và mã hóa; S3 SSE-KMS là phương án cần triển khai/xác minh. `db_ops.py` không tự mã hóa archive.
4. **Version và quyền thực tế:** Kiểm ledger V010/42 bảng và ACL sau provision. `sasms_bi` là API ledger, không cấp lại DML toàn bảng từ script Staging. Chưa có xác nhận ACL của môi trường Production trong đợt tài liệu này.

---

## 2. Chiến lược Sao lưu (Backup Strategy) và Khôi phục thảm họa

### 2.1 Ma trận sao lưu đề xuất cho Production — chưa xác nhận cấu hình

| Hình thức sao lưu | Tần suất thực hiện | Công cụ / Phương thức | Điểm đến lưu trữ | Thời gian lưu giữ (Retention) | Mục tiêu đáp ứng |
|---|---|---|---|---|---|
| **Base Backup (Full Physical)** | Hằng ngày lúc 01:00 sáng | `pg_basebackup` / AWS RDS Automated Snapshot | S3 Glacier Instant Retrieval | 30 ngày | Phục hồi toàn diện thảm họa máy chủ |
| **Continuous Archiving (WAL)** | Liên tục; đề xuất archive timeout 5 phút, cần kiểm tra thực tế | `archive_command` / WAL-G | S3 Standard (Private Bucket) | 7 ngày gần nhất, đề xuất | Mục tiêu RPO < 15 phút; chưa chứng minh PITR |
| **Logical Dump** | Trước mỗi đợt deploy / thay đổi schema | `pg_dump -Fc` qua [scripts/db_ops.py](../../scripts/db_ops.py) | Local riêng tư; upload S3 cần triển khai riêng | 90 ngày, đề xuất | Tool hiện có phục hồi toàn archive vào DB mới và đối soát; không có tùy chọn khôi phục bảng đơn lẻ |

`pg_dump` là sao lưu **logic**, không phải physical backup. Tool tạo archive và manifest SHA-256, không có WAL archiving/PITR, upload cloud, mã hóa hoặc chính sách tự xóa. Retention 30/7/90 ngày trong bảng là đề xuất; chưa có bằng chứng job/scheduler/bucket policy đã hoạt động. Credentials cấp ngoài repo; không đưa dump hoặc thông tin kết nối thật vào Git.

### 2.2 Quy trình PITR dự kiến — chưa có bằng chứng diễn tập
Chỉ áp dụng sau khi có base backup vật lý, chuỗi WAL liên tục và diễn tập PITR được xác nhận. Khi xảy ra sự cố thao tác nhầm hoặc lỗi logic gây hỏng dữ liệu:
1. Xác định thời điểm xảy ra sự cố chính xác ($T_{error}$).
2. Cấp phát một máy chủ CSDL mới cô lập trong Private VPC.
3. Khôi phục Base Backup gần nhất trước thời điểm $T_{error}$.
4. Replay các tệp WAL liên tục đến thời điểm $T_{error} - 1 \text{ giây}$.
5. Kiểm tra tính nhất quán của dữ liệu đối soát; sau đó chuyển hướng kết nối của ứng dụng sang CSDL mới.
6. **Mục tiêu RTO:** $\le 4 \text{ giờ}$; phải đo gồm thời gian phát hiện, phục hồi, đối soát và chuyển kết nối. Chưa có số đo Production để cam kết đạt.

### 2.3 Quy trình logical backup/restore hiện có

Theo [D91](D91-ke-hoach-cutover-va-rollback.md), chạy `db_ops.py backup` tạo archive mới và manifest; `restore` chỉ tạo DB đích mới, chặn `PUBLIC CONNECT`, kiểm SHA-256 và không ghi đè/xóa DB nguồn. Role trong archive cần có sẵn ở server đích. Sau khi đối soát mới xét cấp CONNECT và chuyển DSN ứng dụng.

[Snapshot V008 ngày 21/11](evidence/restore/environment-summary.json) ghi 34/34 kiểm tra local, backup 0.517 giây, restore 1.811 giây; đây không phải RTO/PITR Production. [Evidence TV6 ngày 02/12](../AI/evidence/ds4-ai-event-store-validation.json) ghi restore local V010/42 bảng đạt 34 kiểm tra. Đợt rà soát 04/12 không chạy lại diễn tập và không thay thế evidence cũ bằng kết quả mới.

---

## 3. Quy trình Bảo trì và Giám sát CSDL định kỳ

### 3.1 Thủ tục bảo trì định kỳ đề xuất — cần chốt lịch và người vận hành

| Tác vụ bảo trì | Tần suất | Lệnh / Thủ tục thực hiện | Mục đích |
|---|---|---|---|
| **Vacuum & Analyze** | Hằng ngày (ngoài giờ cao điểm 02:00) | `VACUUM (ANALYZE, VERBOSE) sasms.devices;`<br>`VACUUM (ANALYZE, VERBOSE) sasms.sales_orders;` | Thu hồi không gian đệm chết (Dead Tuples), cập nhật thống kê cho bộ tối ưu truy vấn (Planner Statistics) |
| **Reindex định kỳ** | Hằng tháng (Chủ Nhật tuần đầu tiên) | `REINDEX TABLE CONCURRENTLY sasms.devices;`<br>`REINDEX TABLE CONCURRENTLY sasms.sales_orders;` | Khử phân mảnh cây B-Tree của các chỉ mục tải cao mà không làm khóa bảng |
| **Rà soát Outbox & Log** | Hằng tuần, đề xuất | Đối soát `notification_status` và `published_at`; không có trạng thái `PUBLISHED` trong hợp đồng SMS V007 | Chốt retention/audit và archive trước khi cho phép purge; không tự xóa sự kiện hoặc tự gửi lại trạng thái UNKNOWN/PROCESSING |

### 3.2 Ngưỡng giám sát đề xuất — chưa xác nhận dashboard/alert Production

```mermaid
flowchart LR
    Metrics["PostgreSQL Metrics & Logs"] --> Exporter["Prometheus / CloudWatch Agent"]
    Exporter --> Dashboard["Grafana / CloudWatch Dashboard"]
    Dashboard --> AlertRules{"Đánh giá ngưỡng cảnh báo"}

    AlertRules -->|CPU > 80% trong 5 phút| Alert1["Cảnh báo: CPU Cao (P2)"]
    AlertRules -->|Disk Usage > 85%| Alert2["Cảnh báo: Sắp hết dung lượng đĩa (P1)"]
    AlertRules -->|Deadlocks > 0| Alert3["Cảnh báo: Xung đột khóa chết (P1)"]
    AlertRules -->|Connection Pool > 85%| Alert4["Cảnh báo: Cạn kiệt Connection (P2)"]
```

- **Ngưỡng CPU:** Cảnh báo khi mức sử dụng CPU của PostgreSQL vượt quá **80%** liên tục trong 5 phút $\rightarrow$ DBA kiểm tra ngay các câu lệnh query chậm (Slow Queries).
- **Ngưỡng Dung lượng đĩa (Disk Storage):**
  - Đạt **70%**: Gửi thông báo nhắc nhở dọn dẹp log và tệp sao lưu cũ.
  - Đạt **85%**: DBA đánh giá khẩn việc mở rộng đĩa; chỉ dùng tự động mở rộng sau khi đã cấu hình và kiểm chứng.
- **Giám sát kết nối (Connections):**
  - Đề xuất budget tối đa 200 connections; cần xác nhận `max_connections`, số instance, headroom quản trị và pool thực tế.
  - Pool HikariCP 20 connections/instance là giá trị đề xuất trong kế hoạch, chưa có bằng chứng cấu hình hiện hành.
  - Cảnh báo khi số kết nối đồng thời vượt quá **85%** tổng giới hạn.

---

## 4. Xử lý Sự cố Khẩn cấp (Troubleshooting Runbook)

1. **Sự cố 1: Treo khóa CSDL (Lock Contention / Long-running Transactions):**
   - *Nhận diện:* Truy vấn chạy quá 10 giây; ứng dụng báo lỗi timeout.
   - *Lệnh kiểm tra:*
     ```sql
     SELECT pid, age(clock_timestamp(), query_start), usename, query, state
     FROM pg_stat_activity
     WHERE state != 'idle' AND age(clock_timestamp(), query_start) > interval '10 seconds'
     ORDER BY age(clock_timestamp(), query_start) DESC;
     ```
   - *Xử lý:* Xác định transaction chặn và chủ sở hữu; cân nhắc `pg_cancel_backend(pid)` trước. Chỉ terminate session sau khi đánh giá ảnh hưởng và được người vận hành có thẩm quyền cho phép; ghi incident và đối soát giao dịch.
2. **Sự cố 2: Đột biến dung lượng WAL:**
   - *Nhận diện:* Ổ cứng chứa WAL tăng nhanh bất thường.
   - *Nguyên nhân:* Tiến trình `archive_command` gặp sự cố không đẩy được WAL lên S3, hoặc có transaction mở quá dài (Replication Slot treo).
   - *Xử lý:* Kiểm tra archiver, đích lưu trữ và trạng thái replication slot/consumer. Không drop slot chỉ vì không active; xác minh consumer, nguy cơ mất chuỗi WAL và phương án tái đồng bộ trước khi người có thẩm quyền quyết định.

## 5. Xác nhận người lập/rà soát DB

**Người xác nhận: Trần Trung Kiên — TV2, Architect / DBA.**
**Ký ghi tên theo ủy quyền của TV2: Trần Trung Kiên.**
**Ngày: 04/12/2026 (UTC+7).** Xác nhận lập và rà soát runbook DB theo source/evidence đã dẫn; không ký thay QA/PO/PM/Sponsor, không xác nhận cloud/PITR/retention đã được triển khai hoặc kiểm thử lại.


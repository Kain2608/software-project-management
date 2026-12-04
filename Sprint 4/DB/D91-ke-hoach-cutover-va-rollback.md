# D91 — Kế hoạch chuyển đổi Go-Live (Cutover) và quay lui (Rollback)

| Thuộc tính | Nội dung |
|---|---|
| **Đầu việc** | S4-08 (TSK-04-07), S4-14; tổng 44 giờ chuyên môn |
| **Phụ trách chính** | Trần Trung Kiên — Architect / DBA |
| **Phối hợp hỗ trợ** | Vũ Duy Thái (Fullstack Lead), Trịnh Quốc An (PM / Scrum Master) |
| **Minh chứng đi kèm** | [Snapshot V008 ngày 21/11](evidence/restore/environment-summary.json): 34/34 checks; [tham chiếu V010 của TV6 ngày 02/12](../AI/evidence/ds4-ai-event-store-validation.json) |
| **Mục tiêu RTO / RPO** | RTO < 4 giờ, RPO < 15 phút là mục tiêu kế hoạch; chưa xác minh trên Production/PITR |
| **Trạng thái 04/12/2026** | **NO-GO Production** theo D94; lịch cutover tháng 11 là baseline chưa được xác nhận kích hoạt |

---

## 1. Kế hoạch chuyển đổi Go-Live (Cutover Plan)

Quy trình dưới đây là phương án dự kiến; chỉ thực hiện sau D94 Go, QA/PO xác nhận và PM/Sponsor chốt cửa sổ mới. Không có bằng chứng trong hồ sơ DB rằng lịch cutover 18/11 đã diễn ra. Phải dừng ghi và đối soát trước chuyển kết nối; không cam kết không mất giao dịch khi chưa xác minh archive/WAL và thời điểm khôi phục.

```mermaid
sequenceDiagram
    autonumber
    actor PM as Trịnh Quốc An (PM)
    actor DBA as Trần Trung Kiên (DBA)
    actor Dev as Vũ Duy Thái (Dev Lead)
    participant Cloud as AWS / Vercel Production
    participant DB as PostgreSQL 16 Production

    PM->>DBA: Lệnh cutover sau phê duyệt Go và chốt cửa sổ mới
    DBA->>DB: Khóa kết nối ghi ngoài (Maintenance Mode)
    DBA->>DB: Logical backup và manifest SHA-256
    Note over DBA,DB: Kiểm tra tính toàn vẹn và SHA-256 của bản sao lưu
    DBA->>DB: Chạy migration đã review đến V010
    DB-->>DBA: Đối soát ledger V010 và 42 bảng
    DBA->>DB: Cấp quyền runtime cho nhóm sasms_app
    DBA-->>Dev: CSDL sẵn sàng, bàn giao kết nối cho Backend
    Dev->>Cloud: Kích hoạt triển khai Backend container & Frontend Web
    Cloud-->>Dev: Triển khai hoàn tất, Health Check = UP
    Dev->>PM: Xác nhận Smoke Test thành công
    PM->>Cloud: Chỉ mở cổng khi các bằng chứng và phê duyệt đủ
```

### Các bước thực thi chi tiết:
1. **Bước 1 (T-60 phút):** Treo thông báo bảo trì trên toàn bộ các kênh trực tuyến; tạm dừng nhận các yêu cầu tạo đơn mới.
2. **Bước 2 (T-45 phút):** DBA thực hiện bản sao lưu toàn vẹn (Full Quiescent Backup) bằng lệnh `pg_dump` định dạng custom format `.dump`, lưu trữ tại vùng đệm an toàn kèm mã băm SHA-256.
3. **Bước 3 (T-30 phút, dự kiến):** Áp dụng [scripts/migrate_db.py](../../scripts/migrate_db.py) theo commit release đã chốt, hiện có V001…V010. Với DB đã nâng cấp, chỉ áp dụng migration còn thiếu; không nạp lại schema/seed. Kiểm tra `sasms_meta.schema_migrations`, checksum, version 10 và 42 bảng. V008/41 bảng chỉ là snapshot lịch sử.
4. **Bước 4 (T-15 phút, dự kiến):** Cấu hình login runtime thuộc `sasms_app` và cấp secret qua kênh bảo mật. Kiểm tra quyền bảng/cột/membership và ba hàm `sasms_bi` sau mọi bước provision. [provision_staging_e2e.sql](../../scripts/provision_staging_e2e.sql) có grant DML rộng đã được [TV6 ghi là known_gap](../AI/evidence/ds4-ai-event-store-validation.json); chưa có bằng chứng xử lý trên Staging/Production, nên chưa xác nhận giới hạn ledger V010 ở môi trường đích.
5. **Bước 5 (T-00 phút):** Kích hoạt bộ điều khiển [infra/sprint4/release.py](../../infra/sprint4/release.py), hoàn tất triển khai ứng dụng và kiểm tra các endpoint `/actuator/health`, `/api/pos/status`.

---

## 2. Kết quả diễn tập sao lưu và khôi phục (Restore Drill Evidence)

Để chứng minh năng lực sẵn sàng phục hồi khi gặp sự cố, Kiên đã trực tiếp tiến hành **diễn tập khôi phục CSDL trên môi trường cô lập** vào ngày **21/11/2026**.

Toàn bộ quá trình được ghi nhận tự động tại [evidence/restore/environment-summary.json](evidence/restore/environment-summary.json) và [environment-validation.log](evidence/restore/environment-validation.log):
- **Tổng số hạng mục kiểm tra:** **34/34 kiểm tra đạt 100% (passed: true)**.
- **Tính toàn vẹn của dữ liệu sau khôi phục:**
  - Đối chiếu toàn bộ 41 bảng nghiệp vụ, dữ liệu dòng và cấu trúc cột: **Khớp 100%**.
  - Kiểm tra hệ thống khóa ngoại (FK), chỉ mục (Indexes), ràng buộc (Constraints) và Stored Functions: **Bảo toàn nguyên vẹn**.
  - Quyền truy cập runtime của `sasms_app` được tái thiết lập chuẩn xác.
  - Cổng kết nối công cộng `PUBLIC CONNECT` bị chặn thành công trên CSDL phục hồi.
- **Thời gian ghi trong snapshot:** logical backup **0.517 giây**; restore vào DB mới **1.811 giây**. Đây là hai thao tác local, không phải tổng RTO Production.
- **Giới hạn:** PostgreSQL 16.11, V008/41 bảng, logical backup trên nguồn đã dừng ghi; không có cloud, WAL/PITR hoặc phép đo RPO. Hash runtime roles và validator hiện tại đã khác snapshot, nên không gán 34/34 này cho mã nguồn hiện tại.
- **Tham chiếu hiện hành:** [evidence V010 của TV6 ngày 02/12](../AI/evidence/ds4-ai-event-store-validation.json) ghi PostgreSQL 16.15, V010/42 bảng và 34 kiểm tra restore local đạt; không có thời gian restore chi tiết trong bản tóm tắt. Đợt rà soát 04/12 không chạy lại diễn tập.

---

## 3. Kế hoạch quay lui (Rollback Plan)

Trong trường hợp xảy ra sự cố nghiêm trọng không thể khắc phục trong cửa sổ bảo trì (ví dụ: migration bị lỗi nửa chừng, ứng dụng không thể khởi động, phát hiện sai lệch số liệu tài chính):

```mermaid
flowchart TD
    Incident["Phát hiện sự cố nghiêm trọng trong quá trình Cutover"] --> Decision{"Hội đồng kỹ thuật họp khẩn"}
    Decision -->|Không thể sửa trong 30 phút| TriggerRollback["Quyết định: KÍCH HOẠT ROLLBACK"]

    TriggerRollback --> Step1["1. Dừng ngay toàn bộ container Backend mới"]
    Step1 --> Step2["2. Giữ nguyên DB nguồn, kiểm tra archive và manifest"]
    Step2 --> Step3["3. Khôi phục vào DB mới, riêng tư; không ghi đè DB hiện hữu"]
    Step3 --> Step4["4. Khởi động lại phiên bản Backend và Frontend ổn định trước đó"]
    Step4 --> Step5["5. Xác minh dữ liệu đối soát và mở lại hệ thống cho người dùng"]
```

### Kịch bản quay lui CSDL chi tiết:
1. **Dừng ghi:** Đóng toàn bộ pool kết nối của ứng dụng tới CSDL.
2. **Khôi phục CSDL:** [db_ops.py](../../scripts/db_ops.py) yêu cầu PostgreSQL 16 client/server, archive custom và file `.manifest.json` cùng tên; các role tham chiếu trong archive phải có sẵn. Công cụ chỉ tạo **DB mới, riêng tư**, kiểm checksum trước tạo DB và không cấp `PUBLIC CONNECT`. Không DROP hoặc ghi đè Production. Ví dụ PowerShell chạy từ root repo trên môi trường cô lập, DSN được cấp riêng qua biến môi trường/PGPASSFILE:

   ```powershell
   python scripts/db_ops.py backup --dsn $env:DATABASE_URL --output ./private-backups/pre_cutover_20261204.dump
   python scripts/db_ops.py restore --maintenance-dsn $env:DB_MAINTENANCE_DSN --target-db sasms_restore_20261204 --input ./private-backups/pre_cutover_20261204.dump
   ```

   Dùng tên archive và target chưa tồn tại cho mỗi lần chạy. Không commit dump, manifest chứa metadata nội bộ hoặc credential vào repo. Đây là cú pháp tham khảo, không phải lệnh đã thực thi trong đợt tài liệu này.

   Sau restore, đối chiếu ledger/schema/dữ liệu/ACL; chỉ cấp CONNECT cho runtime và đổi DSN ứng dụng khi người có thẩm quyền cho phép. Giữ DB nguồn để điều tra và đối soát giao dịch phát sinh sau snapshot. Nếu restore lỗi, DB mới được giữ lại để kiểm tra, không tự xóa.
3. **Thời gian thực hiện rollback:** **15 phút là mục tiêu dự kiến**; cần diễn tập đúng quy mô và môi trường để xác nhận. Logical dump không thực hiện WAL archiving/PITR và chưa chứng minh RPO < 15 phút.
4. **Thông báo và họp rút kinh nghiệm:** PM Trịnh Quốc An phát đi thông báo hoãn đợt phát hành, triệu tập cuộc họp CCB bất thường để phân tích nguyên nhân gốc rễ và lập kế hoạch cho đợt Cutover tiếp theo.

## 4. Xác nhận người lập/rà soát DB

**Người xác nhận: Trần Trung Kiên — TV2, Architect / DBA.**
**Ký ghi tên theo ủy quyền của TV2: Trần Trung Kiên.**
**Ngày: 04/12/2026 (UTC+7).** Xác nhận lập và rà soát kế hoạch cutover/rollback DB theo nguồn đã dẫn; không ký thay QA/PO/PM/Sponsor, không xác nhận đã triển khai Production hoặc đã chạy lại restore.


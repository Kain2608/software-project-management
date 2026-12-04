# Review kỹ thuật TV4 và xác nhận phối hợp DB của TV2 — Sprint 4

| Thuộc tính | Nội dung |
|---|---|
| Dự án / nhóm | SASMS — Nhóm 5, INT1450 |
| Người rà soát | Trần Trung Kiên — TV2, Architect / DBA |
| Phối hợp | Vũ Duy Thái — TV4, Fullstack |
| Bản review gốc / ngày đính chính | 23/11/2026 / 04/12/2026 (UTC+7) |
| Baseline đối chiếu | c89a573; nguồn hiện có V001–V010 |
| Kết luận | **APPROVED WITH TECHNICAL NOTES** đối với kế hoạch phối hợp DB; còn điều kiện kỹ thuật mở, **NO-GO Production** |

## 1. Phạm vi và căn cứ

TV2 rà soát giao tiếp DB, quyền runtime, số liệu truy vấn, vòng đời giữ chỗ và phối hợp rollback/Hypercare. Đây là xác nhận hồ sơ và kế hoạch phối hợp, không phải chứng nhận toàn bộ đóng góp TV4 đã qua E2E/UAT.

Căn cứ: [runtime roles](../../database/runtime-roles.sql), [migration V004](../../database/migrations/V004__pos_lease_lifecycle.sql), [V010 ledger](../../database/migrations/V010__ai_interaction_ledger.sql), [D81](D81-bao-cao-ra-soat-bao-mat.md), [D91](D91-ke-hoach-cutover-va-rollback.md), [D101](D101-tai-lieu-van-hanh-sao-luu-va-bao-tri.md), [D100 TV4](../Fullstack/TV4/D100_HYPERCARE_SLA_TV4.md) và [quyết định kế hoạch Hypercare của PM](../PM/QUYET_DINH_KIEN_TRUC_FEATURE_FLAG_D100_VA_NGHIEM_THU_TV4.md).

## 2. Runtime role và Staging: phân biệt thiết kế với môi trường thật

- Nhóm sasms_app là role NOLOGIN. Backend cần một LOGIN riêng, không superuser, được cấp membership; số LOGIN hiện có phụ thuộc môi trường, không suy từ định nghĩa group role.
- [Provisioning SQL](../../scripts/provision_staging_e2e.sql) và [script container](../../scripts/create_staging_e2e_container.ps1) là công cụ được bàn giao; có script không chứng minh Staging đang chạy đúng quyền hoặc đã bàn giao kết nối.
- [Evidence event-store ngày 02/12](../AI/evidence/ds4-ai-event-store-validation.json) chỉ rõ provisioning SQL còn cấp INSERT/UPDATE/DELETE trên mọi bảng và EXECUTE trên mọi hàm cho sasms_app. Nếu áp dụng lên V010, quyền này làm mất cơ chế chỉ ghi ledger qua hàm. **Còn mở: thu hẹp quyền, chạy lại ACL checks và xác nhận trên Staging thực tế.**
- Bản review này đã bỏ mật khẩu dạng rõ của bản trước. Credential từng xuất hiện trong Git cần được luân chuyển tại môi trường liên quan; đợt cập nhật tài liệu này chưa thực hiện hoặc xác nhận luân chuyển. Cấp credential qua kênh an toàn, không qua Markdown/Git.
- 41 bảng/V008 là baseline lịch sử. Nguồn hiện hành có V009/V010, 42 bảng theo evidence local PostgreSQL 16.15 ngày 02/12; không dùng thông số V008 để xác nhận ledger hiện hành.

## 3. Dashboard và AI event ledger

Snapshot [benchmark ngày 21/11](../../database/evidence/sprint4/summary.json) ghi p95 bi_summary 1,860 ms ở tầng SQL sau V008, so với 342,392 ms trước tối ưu. Không suy số đo này thành cam kết làm mới Dashboard toàn luồng hoặc latency HTTP/LLM.

Quyền ghi telemetry hiện hành phải theo [V010](../../database/migrations/V010__ai_interaction_ledger.sql) và runtime roles, không cấp INSERT/UPDATE/DELETE toàn bảng làm đường ghi thay thế. Evidence ngày 02/12 có 23 assertions cho ledger và [45/45 đối soát Dashboard](../AI/evidence/ds4-ai-dashboard-reconciliation.json); QA browser retest TC-AI-018 trên Staging vẫn chưa được xác nhận trong evidence đó.

## 4. Khóa giao dịch và thời hạn giữ chỗ

Lấy khóa thiết bị theo thứ tự nhất quán là biện pháp giảm nguy cơ deadlock; không bảo đảm mọi giao dịch, mọi thứ tự khóa ở các lớp đều không thể deadlock. Cần theo dõi log và kiểm thử đồng thời trên bản triển khai.

Mã SQLSTATE dùng trong hồ sơ phối hợp: 40P01 là deadlock_detected, 55P03 là lock_not_available, P0002 là no_data_found. D100 đã có đính chính các mã này; không coi P0002 là bằng chứng deadlock.

[V004](../../database/migrations/V004__pos_lease_lifecycle.sql) quy định thời hạn đơn **POS 10 phút / ONLINE 30 phút**, không phải 15 phút như bản review cũ. Chức năng hết hạn cần được QA retest theo D78/D80; có logic thời hạn trong migration không tự chứng minh job giải phóng giữ chỗ đã vận hành đúng trên Staging.

## 5. Đối chiếu D100, D91 và D101

| Nội dung | Xác nhận / đính chính của TV2 |
|---|---|
| D100 Hypercare | Phê duyệt kế hoạch sẵn sàng có điều kiện; chỉ kích hoạt sau các cổng QA/UAT và quyết định PM. Không xác nhận ca trực đã diễn ra. |
| Loại backup | pg_dump là **logical backup**, không phải phục hồi vật lý. Những chỗ D100 còn ghi “vật lý pg_dump” cần TV4 đồng bộ theo D91/D101 đã đính chính. |
| Restore lịch sử | [Summary V008 ngày 21/11](evidence/restore/environment-summary.json): 34/34 checks, restore vào database mới **1,811 giây**, backup 0,517 giây. Không phải 0,48 giây và không chứng minh RTO/RPO Production. |
| Rollback DB | Khôi phục vào database mới cô lập bằng db_ops.py, kiểm tra dữ liệu/ACL rồi đề xuất chuyển kết nối. Không hướng dẫn xóa hoặc ghi đè database Production đang dùng. |
| RACI DB | TV2 chịu trách nhiệm kỹ thuật DB/restore; TV4 phối hợp ứng dụng; PM quyết định kích hoạt và chấp nhận tác động. |
| RACI ứng dụng | TV4 thực thi rollback Backend/Frontend và feature flags; TV2 phối hợp kiểm tra tương thích schema. |
| Ngưỡng và thời gian | Các ngưỡng trong kế hoạch là ngưỡng xử lý sự cố, không phải kết quả đo Production; PM/TV4 cần chốt cửa sổ thực thi và lịch trực trước kích hoạt. |

## 6. Kết luận và xác nhận

TV2 xác nhận cung cấp hồ sơ DB và kế hoạch phối hợp cho TV4 trong phạm vi trên. Quyết định **APPROVED WITH TECHNICAL NOTES** chỉ áp dụng cho kế hoạch; các điểm staging ACL, credential, QA retest và chữ ký UAT còn chờ, không được coi là đã hoàn tất toàn diện.

- **Người rà soát / phụ trách DB:** Trần Trung Kiên — TV2.
- **Chữ ký (ghi tên theo ủy quyền): Trần Trung Kiên.**
- **Ngày xác nhận bản đính chính:** 04/12/2026 (UTC+7).
- Trạng thái phát hành theo [D94](../PM/D94_Bien_Ban_Go_No_Go_SASMS.docx): **NO-GO Production**.

# Sprint 4 — TV2 / DB, Trần Trung Kiên

**Dự án:** SASMS — Nhóm 5. **Nhánh:** DB. **Ngày bổ sung hồ sơ:** 04/12/2026 (UTC+7).
Kỳ kế hoạch Sprint 4: 08/11–20/11/2026; mốc M6 theo kế hoạch: 20/11/2026.

**Trạng thái hiện hành: bàn giao hồ sơ DB giai đoạn 1 có điều kiện — NO-GO Production**, theo [D94 của PM](../PM/D94_Bien_Ban_Go_No_Go_SASMS.docx). Hồ sơ DB không thay thế retest QA, UAT hoặc quyết định Go-Live.

## 1. Hồ sơ cần đọc để rà soát TV2

- [Danh mục bàn giao và xác nhận TV2](TV2-danh-muc-ban-giao-va-xac-nhan.md): 18 đầu việc chính từ Tiền Sprint đến Sprint 4, liên kết đầu ra và trạng thái bàn giao; phụ lục cho D95.
- [D131 — Hồ sơ DB cho M6](D131-ho-so-review-DB-M6.md): bảng DoD đã đính chính P1/P2, UAT, Cloud và phạm vi kết quả SQL.
- [Review kỹ thuật TV4 của TV2](TV4-S4-REVIEW-APPROVAL-KIEN.md): phiên bản đã đính chính credential, quyền staging, lease, restore và phạm vi Hypercare.
- [D95 — Biên bản bàn giao](../Test/D95_Bien_Ban_Ban_Giao_He_Thong_SASMS.docx): có xác nhận cung cấp hồ sơ DB của TV2; bên nhận và các phần toàn hệ thống vẫn chờ xác nhận.

## 2. Đối chiếu 6 đầu việc chính Sprint 4

Căn cứ [bảng phân công gốc](inputs/phan-cong-sprint-4.csv): 6 đầu việc, **116 giờ kế hoạch**. Giờ kế hoạch không phải timesheet xác nhận thực tế.

| Mã việc | Nội dung / giờ kế hoạch | Tài liệu đầu ra và phạm vi bằng chứng |
|---|---|---|
| S4-04 | Tối ưu truy vấn tổng hợp kho Serial/IMEI — 20h | [DS4](DS4-thiet-ke-va-ban-giao-DB.md); snapshot benchmark V008 ngày 21/11 |
| S4-07 | Tối ưu độ trễ QR/AI — 24h | [DS4](DS4-thiet-ke-va-ban-giao-DB.md); số đo SQL, chưa chứng minh SLA toàn luồng |
| S4-13 | Rà soát bảo mật — 12h | [D81](D81-bao-cao-ra-soat-bao-mat.md); kết quả quét giới hạn, còn điểm mở provisioning/credential |
| S4-08 | CI/CD và kế hoạch deploy AWS/Vercel — 20h | [D91](D91-ke-hoach-cutover-va-rollback.md), [release controller](../../infra/sprint4/release.py), [workflow kiểm chứng](../../.github/workflows/sprint4.yml), [workflow cloud](../../.github/workflows/sprint4-cloud.yml); chưa xác nhận Production đã triển khai |
| S4-14 | Release Plan, Cutover/Rollback, diễn tập restore — 24h | [D90](D90-ke-hoach-phat-hanh.md), [D91](D91-ke-hoach-cutover-va-rollback.md); diễn tập logical restore local |
| S4-17 | Runbook, backup, bảo trì — 16h | [D101](D101-tai-lieu-van-hanh-sao-luu-va-bao-tri.md); cấu hình Cloud/PITR là kế hoạch, cần xác minh khi triển khai |

TV2 hỗ trợ S4-03 (BI/AI), S4-06 (sửa lỗi), S4-11 (hiệu năng) và S4-18 (bàn giao). Việc cung cấp truy vấn, evidence và runbook không thay thế xác nhận đóng lỗi của QA hoặc biên bản tiếp nhận của bên nhận.

## 3. Phiên bản và bằng chứng

| Phạm vi | Phiên bản / thời điểm | Nguồn |
|---|---|---|
| Benchmark DB lịch sử | V008 / 41 bảng; 21/11/2026 | [summary.json](../../database/evidence/sprint4/summary.json) |
| Security snapshot | 21/11/2026; application dependencies và limited source scan | [security summary](evidence/security/summary.json) |
| Restore DB lịch sử | V008 / 41 bảng; 34 checks; restore 1,811 giây | [restore summary](evidence/restore/environment-summary.json) |
| Mã nguồn hiện hành đối chiếu | Baseline c89a573; V001–V010; 42 bảng theo evidence 02/12 | [migrations](../../database/migrations), [event-store validation](../AI/evidence/ds4-ai-event-store-validation.json) |
| Bổ sung kỹ thuật local | PostgreSQL 16.15; V010; 23 ledger assertions và 34 restore checks | [event-store validation](../AI/evidence/ds4-ai-event-store-validation.json) |
| Đối soát Dashboard local | 45/45, ngày 02/12/2026 | [reconciliation](../AI/evidence/ds4-ai-dashboard-reconciliation.json) |

Các evidence trên được lưu từ trước. Đợt ngày 04/12 đối chiếu và bổ sung tài liệu, không ghi nhận một lượt chạy lại kiểm thử. Snapshot V008 không được đổi nhãn thành kết quả V010. Kết quả local không thay QA browser retest hoặc UAT.

## 4. Các phần còn chờ

TV2 cần xác minh khắc phục quyền staging quá rộng của provision_staging_e2e.sql và luân chuyển credential từng công khai; xem [D81](D81-bao-cao-ra-soat-bao-mat.md). QA cần chốt D78/D80/D79; PO và các bên cần thực thi, ký D83; PM/Sponsor cần quyết định D94 mới trước khi kích hoạt phát hành. Danh sách chi tiết nằm trong [D131](D131-ho-so-review-DB-M6.md).

## 5. Xác nhận hồ sơ TV2

- **Người lập / phụ trách:** Trần Trung Kiên — TV2, Architect / DBA.
- **Chữ ký (ghi tên theo ủy quyền): Trần Trung Kiên.**
- **Ngày:** 04/12/2026 (UTC+7).
- Xác nhận phạm vi tài liệu DB; các bên tiếp nhận, QA/PO/PM/Sponsor xác nhận riêng.


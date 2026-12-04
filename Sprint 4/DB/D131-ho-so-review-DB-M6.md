# D131 — Hồ sơ kỹ thuật DB cho Quality Gate M6

| Thuộc tính | Nội dung |
|---|---|
| Dự án / thành viên | SASMS — Nhóm 5; TV2 Trần Trung Kiên — Architect / DBA |
| Mốc kế hoạch ban đầu | M6, 20/11/2026; đây là mốc kế hoạch, không xác nhận Go-Live đã diễn ra |
| Ngày rà soát bổ sung | 04/12/2026, UTC+7 |
| Baseline mã nguồn đối chiếu | c89a5734a7c47bc1b3e70935dd92b67217b22789; nhánh DB đã lấy main trước đợt bổ sung hồ sơ |
| Phạm vi xác nhận | Hồ sơ thiết kế, migration, bằng chứng kỹ thuật và kế hoạch vận hành do TV2 phụ trách |
| Kết luận | **BÀN GIAO HỒ SƠ DB GIAI ĐOẠN 1 CÓ ĐIỀU KIỆN — NO-GO PRODUCTION** |

## 1. Căn cứ và giới hạn xác nhận

Trạng thái toàn dự án tuân theo [D94 — Go/No-Go](../PM/D94_Bien_Ban_Go_No_Go_SASMS.docx), [D131 của PM](../PM/D131_Bien_Ban_Quality_Gate_M6_Final_Handover.docx) và [D142 — Nghiệm thu, đóng dự án](../PM/D142_Bien_Ban_Nghiem_Thu_Va_Dong_Du_An.docx). Các hồ sơ này ghi nhận bàn giao học phần có điều kiện và **NO-GO Production**. Xác nhận của TV2 trong tài liệu này không thay thế quyết định PM/Sponsor hoặc nghiệm thu QA/PO.

Bản rà soát ngày 04/12 bổ sung đối chiếu tài liệu và bằng chứng đã lưu; không phải một lượt chạy lại benchmark, quét bảo mật, restore hay UAT. Không dùng thời gian truy vấn SQL để kết luận SLA HTTP, trình duyệt, POS hoặc LLM.

## 2. Bằng chứng DB đã có

| Hạng mục | Bằng chứng trong repository | Kết quả được phép ghi nhận / giới hạn |
|---|---|---|
| Tối ưu truy vấn V008 | [Benchmark 21/11](../../database/evidence/sprint4/summary.json), [DS4](DS4-thiet-ke-va-ban-giao-DB.md) | Snapshot PostgreSQL 16, 41 bảng, 50 clients: p95 QR 0,926 ms; AI stock 0,249 ms; BI summary 1,860 ms; inventory stock 3,278 ms. Đây là số đo SQL trên bộ dữ liệu thử, không phải SLA E2E hoặc kết quả của bản nguồn hiện tại. |
| Rà soát bảo mật 21/11 | [Security summary](evidence/security/summary.json), [D81](D81-bao-cao-ra-soat-bao-mat.md) | Snapshot quét 91 backend packages, npm dependencies và limited secret scan 300 tệp ghi PASS. Không chứng nhận không còn secret trong toàn bộ Git history, không thay DAST/cloud/IdP audit và không tự gia hạn PASS cho mã nguồn đã thay đổi. |
| Logical backup/restore V008, 21/11 | [Restore summary](evidence/restore/environment-summary.json), [D91](D91-ke-hoach-cutover-va-rollback.md) | 34/34 checks; 41 bảng, 8 migrations. Thao tác restore vào database mới mất **1,811 giây**; backup mất 0,517 giây. Không phải PITR hoặc đo RTO/RPO Production. |
| Bổ sung event ledger V009/V010 | [Event-store validation 02/12](../AI/evidence/ds4-ai-event-store-validation.json) | Evidence local PostgreSQL 16.15 ghi schema V010 / 42 bảng, 33 query/ACL assertions, 23 ledger assertions và restore V010 34 checks. Giữ nguyên phạm vi local, không nhận là lượt chạy ngày 04/12 hoặc QA Staging. |
| Đối soát Dashboard bổ sung | [Dashboard reconciliation](../AI/evidence/ds4-ai-dashboard-reconciliation.json) | Evidence ngày 02/12 ghi 45/45 trên PostgreSQL 16.15; chưa thay cho ảnh trình duyệt hoặc chữ ký nghiệm thu. |
| Công cụ và tài liệu bàn giao | [D90](D90-ke-hoach-phat-hanh.md), [D91](D91-ke-hoach-cutover-va-rollback.md), [D101](D101-tai-lieu-van-hanh-sao-luu-va-bao-tri.md), [Danh mục TV2](TV2-danh-muc-ban-giao-va-xac-nhan.md) | Có kế hoạch phát hành, rollback, runbook và danh mục hồ sơ; có file workflow không đồng nghĩa đã deploy Cloud Production thành công. |

**Phân biệt phiên bản:** V008/41 bảng là baseline của snapshot DB ngày 21/11; [V009](../../database/migrations/V009__ai_recommendation_events.sql) thêm bảng sự kiện và [V010](../../database/migrations/V010__ai_interaction_ledger.sql) hoàn thiện ledger. Bản nguồn đối chiếu hiện có V001–V010, 42 bảng theo evidence bổ sung ngày 02/12. Không sửa ngược kết quả lịch sử V008 thành V010.

## 3. Bảng đối chiếu DoD cổng M6

| STT | Tiêu chí | Đánh giá trong phạm vi TV2 | Trạng thái toàn hệ thống / bên xác nhận |
|---|---|---|---|
| 1 | Deploy tự động lên Cloud Production | Đã có workflow và release controller; hồ sơ kế hoạch sẵn sàng | **CHƯA XÁC NHẬN** triển khai Production; cần run/URL/build được phê duyệt và quyết định D94 của PM/Sponsor |
| 2 | Không còn lỗi P1/P2 trong Bug Log | Có bằng chứng kiểm thử DB trong các snapshot nêu trên; không đủ để đóng lỗi nghiệp vụ | **CHƯA ĐẠT THEO HỒ SƠ PM; CHỜ QA** retest, xác nhận D78/D80; không ghi Zero P1/P2 |
| 3 | QR < 1s, POS < 2s, AI < 3s, Dashboard ≤ 1 phút | Đạt các phép đo SQL trong snapshot; SQL chỉ là một phần độ trễ | **CHỜ QA** xác nhận hiệu năng và E2E toàn luồng trong D79/D78 |
| 4 | Rà soát bảo mật không có lỗi nghiêm trọng | D81 có kết quả quét giới hạn ngày 21/11; phát hiện khoảng trống staging nêu ở mục 4 | **CHƯA ĐỦ CƠ SỞ KẾT LUẬN TOÀN HỆ THỐNG**; cần khắc phục provisioning, xác nhận credential và kiểm tra lại trên bản bàn giao |
| 5 | Runbook, backup/restore, danh mục DB | **ĐÃ CUNG CẤP HỒ SƠ TV2** và evidence diễn tập local; xem D91/D101, phụ lục D95 | Bên nhận chưa xác nhận tiếp nhận; RTO/RPO, PITR và cấu hình Cloud còn cần chứng cứ môi trường thật |
| 6 | UAT được đại diện người dùng và Sponsor ký | TV2 cung cấp dữ liệu/migration và hỗ trợ kỹ thuật khi có lịch | **CHƯA ĐẠT; CHỜ PO/QA/NGƯỜI DÙNG/SPONSOR**: [D83](../BA/D83_Bien_ban_nghiem_thu_UAT_SASMS_MAU_CHO_XAC_NHAN.docx) vẫn là mẫu, 9/9 kịch bản chưa chạy, chữ ký chờ xác nhận |

## 4. Điểm mở và điều kiện xem xét lại

1. **TV2 — quyền staging và credential:** evidence event-store ngày 02/12 ghi rõ [provision_staging_e2e.sql](../../scripts/provision_staging_e2e.sql) cấp DML trên mọi bảng và EXECUTE trên mọi hàm, có thể làm mất ràng buộc truy cập ledger qua hàm của V010. Cần thu hẹp quyền, kiểm tra runtime ACL và luân chuyển credential từng xuất hiện trong hồ sơ/script tại môi trường thật. Đợt bổ sung tài liệu này chưa thực hiện hoặc xác nhận các thao tác đó.
2. **TV3/TV4/TV6 — kiểm thử và đóng lỗi:** cần QA retest trên Staging, cập nhật D78/D80 và TC-AI-018. Evidence local hoặc kiểm tra code không tự chuyển lỗi sang VERIFIED.
3. **TV5 và các bên nghiệm thu — UAT:** thực thi, điền minh chứng và ký D83; TV2 không ký thay các bên này.
4. **TV1/Sponsor — phát hành:** chỉ kích hoạt D90/D91/Hypercare và đổi trạng thái Go-Live sau quyết định D94 mới. Các mốc tháng 11 là kế hoạch gốc, chưa phải biên bản thực thi.

## 5. Hồ sơ cung cấp để bàn giao

Danh mục xuyên suốt 18 đầu việc chính của TV2 nằm tại [TV2 — Danh mục bàn giao và xác nhận](TV2-danh-muc-ban-giao-va-xac-nhan.md). Phần ký của TV2 và phụ lục DB đã được bổ sung trong [D95 — Biên bản bàn giao](../Test/D95_Bien_Ban_Ban_Giao_He_Thong_SASMS.docx); chỉ xác nhận cung cấp hồ sơ DB, chưa xác nhận bên nhận đã nghiệm thu hoặc nhận credential/dump.

## 6. Xác nhận của TV2

Tôi xác nhận đã lập và rà soát hồ sơ DB trong phạm vi nêu trên, đính chính kết luận P1/P2, UAT, Go-Live và số liệu restore của bản D131 trước. Kết luận hiện hành là **bàn giao hồ sơ DB giai đoạn 1 có điều kiện; NO-GO Production**.

- **Người lập / phụ trách:** Trần Trung Kiên — TV2, Architect / DBA.
- **Chữ ký (ghi tên theo ủy quyền): Trần Trung Kiên.**
- **Ngày xác nhận hồ sơ:** 04/12/2026 (UTC+7).
- Phần nghiệm thu QA, PO, người dùng, PM và Sponsor giữ trạng thái chờ trong hồ sơ của từng bên.


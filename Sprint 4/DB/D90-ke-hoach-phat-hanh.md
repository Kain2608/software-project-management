# D90 — Kế hoạch phát hành chính thức (Release Plan)

| Thuộc tính | Nội dung |
|---|---|
| **Đầu việc** | S4-14 — Hoàn thiện Release Plan, Cutover và Rollback; diễn tập khôi phục (24 giờ) |
| **Phụ trách kỹ thuật** | Trần Trung Kiên — Architect / DBA |
| **Chủ trì quản lý** | Trịnh Quốc An (PM / Scrum Master), Vũ Duy Thái (Fullstack Lead) |
| **Kỳ kế hoạch / Hạn** | Baseline Sprint 4: hạn 17/11/2026, mục tiêu Go-Live 20/11/2026; không phải ngày thực tế đã phát hành |
| **Cột mốc mục tiêu** | **M6 — Full System Go-Live & Handover (20/11/2026)** |
| **Phiên bản phát hành** | **SASMS Release v1.0.0 (Production Candidate)** |
| **Trạng thái rà soát 04/12/2026** | **NO-GO Production** theo D94; lịch dưới đây chưa được xác nhận kích hoạt |
| **Phạm vi TV2** | Kế hoạch kỹ thuật DB; chờ phê duyệt phát hành của PM/Sponsor và xác nhận QA/PO |

---

## 1. Mục tiêu và Căn cứ phát hành

Văn bản D90 lưu lộ trình dự kiến và các điều kiện bắt buộc trước khi đưa SASMS từ Staging lên Production. Các ngày tháng 11 là baseline kế hoạch, không xác nhận đã deploy, đã Go-Live hoặc đã được Sponsor phê duyệt. D94/D131 là căn cứ kiểm tra quyết định hiện tại.

### Căn cứ và hồ sơ bắt buộc trước phát hành:
1. Bản phân công Sprint 4 tại [inputs/phan-cong-sprint-4.csv](inputs/phan-cong-sprint-4.csv).
2. Cần QA xác nhận E2E đạt tỷ lệ pass $\ge 95\%$, đóng/retest P1/P2 và cung cấp D78/Bug Log cùng phiên bản môi trường.
3. Cần kết quả an ninh của phiên bản phát hành. [D81](D81-bao-cao-ra-soat-bao-mat.md) hiện lưu quét giới hạn ngày 21/11; không thay thế đánh giá hiện tại hoặc pentest/cloud.
4. Cần D83 có kết quả UAT và chữ ký người có thẩm quyền; TV2 không ký thay người dùng/PO/Sponsor.
5. Cần quyết định Go mới theo [D94 PM](../PM/D94_Bien_Ban_Go_No_Go_SASMS.docx). Hiện giữ **NO-GO Production**; không suy ra quyết định phát hành từ pipeline hoặc SQL test local.

Baseline V008 có 41 bảng. Mã nguồn hiện tại đã có [V009](../../database/migrations/V009__ai_recommendation_events.sql) và [V010](../../database/migrations/V010__ai_interaction_ledger.sql), tổng 42 bảng. Nếu mở lại cửa sổ phát hành, phải chốt commit/tag, migration ledger đến V010, credential qua kênh bảo mật và lịch mới; không tái sử dụng lịch baseline như biên bản triển khai thực tế.

---

## 2. Phạm vi phiên bản phát hành v1.0.0

Phạm vi dự kiến của candidate v1.0.0 gồm 6 module dưới đây. Danh sách phạm vi không đồng nghĩa tất cả module đã được nghiệm thu:
- **Module 1 (Quản trị danh mục & Kho):** Quản lý sản phẩm, định danh duy nhất Serial/IMEI theo quy tắc D35, nhập kho theo lô chống trùng.
- **Module 2 (Bán lẻ tại quầy POS):** Tìm kiếm và khóa chọn Serial chống bán trùng (Two-phase locking), in hóa đơn nhiệt và tem QR bảo hành tức thì.
- **Module 3 (AI Recommendation):** Gợi ý sản phẩm bán kèm (Cross-sell) với thời gian phản hồi < 3 giây và luồng dự phòng DB.
- **Module 4 (Bán hàng trực tuyến & Điều phối giao lắp):** Giữ hàng online 30 phút, lập lịch giao hàng và điều phối kỹ thuật viên với đệm 30 phút.
- **Module 5 (Bảo hành điện tử & CRM Đổi trả):** Kích hoạt bảo hành điện tử đa kênh, gửi tin nhắn SMS thương hiệu tự động, tra cứu lịch sử vòng đời Serial và xử lý đổi trả hàng.
- **Module 6 (BI Analytics Dashboard):** Thống kê doanh thu, tồn kho và hiệu quả bán lẻ với tốc độ làm mới $\le 1$ phút.

---

## 3. Lịch trình baseline chưa kích hoạt (Release Milestones)

| Thời gian dự kiến baseline (UTC+7) | Mốc công việc | Thành phần dự kiến | Tiêu chí cần xác nhận |
|---|---|---|---|
| **17/11/2026 17:00** | Chốt Release Candidate & Đóng mã nguồn | Toàn bộ nhóm | Merge toàn bộ PR vào `main`, gắn tag `v1.0.0-rc1` |
| **18/11/2026 09:00** | Họp Hội đồng Go/No-Go | Sponsor, PM, Lead các bộ phận | Ký biên bản Go/No-Go (D94), phê duyệt mở cửa sổ phát hành |
| **18/11/2026 22:00** | Mở Cửa sổ bảo trì Cutover (Maintenance Window) | Kiên, Thái, An | Treo thông báo bảo trì, chặn lưu lượng ghi bên ngoài |
| **18/11/2026 22:15** | Sao lưu chốt dữ liệu trước Cutover | Trần Trung Kiên | Tạo snapshot Logical & Physical Backup, xác minh checksum |
| **18/11/2026 22:45** | Áp dụng Migration CSDL Production (V001 $\rightarrow$ V008) | Trần Trung Kiên | Migration hoàn tất đến V008, nạp danh mục và quyền runtime |
| **18/11/2026 23:15** | Triển khai Backend API & Frontend Web | Vũ Duy Thái, Kiên | Deploy container lên AWS App Runner và static lên Vercel |
| **18/11/2026 23:45** | Chạy kịch bản Smoke Test Production | Phát, Thái, Kiên | Kiểm tra đăng nhập, quét Serial, tạo đơn mẫu, test outbox SMS |
| **19/11/2026 00:30** | Mở luồng lưu lượng chính thức (Go-Live) | Toàn nhóm | Tháo biển bảo trì, mở kết nối Internet công cộng |
| **19/11 – 20/11/2026** | Giai đoạn Hypercare (Giám sát tăng cường) | Cả nhóm | Trực kỹ thuật 24/7 theo quy trình SLA (D100) |
| **20/11/2026 15:30** | Quality Gate M6 & Nghiệm thu đóng dự án | Sponsor, PM, Cả nhóm | Ký biên bản M6 (D131) và Biên bản bàn giao hệ thống (D95) |

---

## 4. Điều kiện Tiên quyết và Kế hoạch ứng phó rủi ro

1. **Điều kiện tiên quyết để bấm nút Release:**
   - Pipeline CI/CD [.github/workflows/sprint4.yml](../../.github/workflows/sprint4.yml) trên `main` đạt trạng thái xanh (Success).
   - Bản sao lưu CSDL trước release đã được kiểm tra khôi phục thử thành công trên môi trường cô lập.
   - Tài khoản kết nối CSDL của Backend đã cấu hình chính xác nhóm `sasms_app`.
   - Có D94 Go, UAT đã ký, QA retest và bằng chứng phê duyệt đúng commit/môi trường; hiện các điều kiện này chưa được TV2 xác nhận.
   - Audit đặc quyền thực tế sau provision: [scripts/provision_staging_e2e.sql](../../scripts/provision_staging_e2e.sql) cấp DML trên mọi bảng, có thể phá ràng buộc V010 chỉ ghi ledger qua hàm. Cần xử lý và retest riêng trước mở cổng; đợt bổ sung tài liệu này không sửa provisioning/credential hoặc xác nhận đã rotate.
   - Evidence restore DB hiện hành, thời gian chuyển đổi, grant runtime và giám sát phải được lưu cho chính môi trường release. [Evidence V010 của TV6](../AI/evidence/ds4-ai-event-store-validation.json) chỉ là local cô lập ngày 02/12.
2. **Kế hoạch ứng phó rủi ro (Contingency Plan):**
   - Nếu migration thất bại: dừng ghi, đánh giá ledger và phục hồi archive đã kiểm tra vào DB mới theo D91. **15 phút là mục tiêu kế hoạch**, chưa có phép đo xác nhận thời gian rollback Production.
   - Nếu Backend không thể kết nối hoặc lỗi dịch vụ: Kích hoạt Rollback phiên bản container trên AWS App Runner về phiên bản trước đó.
   - Chi tiết phương án ứng phó được quy định cụ thể tại văn bản [D91 — Kế hoạch Cutover và Rollback](D91-ke-hoach-cutover-va-rollback.md).

## 5. Xác nhận người lập/rà soát DB

**Người xác nhận: Trần Trung Kiên — TV2, Architect / DBA.**
**Ký ghi tên theo ủy quyền của TV2: Trần Trung Kiên.**
**Ngày: 04/12/2026 (UTC+7).** Xác nhận lập và rà soát kế hoạch kỹ thuật DB; không ký thay QA/PO/PM/Sponsor, không xác nhận lịch baseline đã kích hoạt hoặc Production đã được duyệt.


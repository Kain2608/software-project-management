# DS4 — Thiết kế và bàn giao phần DB Sprint 4

| Thuộc tính | Nội dung |
|---|---|
| **Phụ trách** | Trần Trung Kiên — Architect / DBA |
| **Đầu việc chính** | S4-04 (TSK-04-03), S4-07 (TSK-04-06), S4-13, S4-08, S4-14, S4-17; tổng 116 giờ |
| **Đầu việc hỗ trợ** | S4-03 (Vũ AI), S4-06 (Thái), S4-11 (Phát), S4-18 (Phát) |
| **Kỳ Sprint / Mốc** | Sprint 4, 08/11/2026 – 20/11/2026 (Tuần 10–11); M6 (20/11/2026) |
| **Nhánh / Baseline** | `DB`; snapshot đo V007 → V008 có 41 bảng; mã nguồn hiện hành đến V010 có 42 bảng |
| **Phạm vi tài liệu** | Tối ưu truy vấn V008 và bàn giao bổ sung V009/V010; kết quả cũ được giữ theo đúng ngày và môi trường |
| **Ngày rà soát** | 04/12/2026 (UTC+7); rà soát tài liệu và nguồn đã lưu, không chạy lại kiểm thử |
| **Quyết định phát hành** | **NO-GO Production** theo D94; hồ sơ DB không thay thế phê duyệt QA, PO, PM hoặc Sponsor |

---

## 1. Căn cứ và Phạm vi nâng cấp CSDL Sprint 4

Theo kế hoạch Sprint 4, M6 ngày 20/11/2026 là mốc mục tiêu Go-Live. Đây là baseline kế hoạch; chưa có căn cứ xác nhận đã mở Production. Các mục tiêu trọng yếu bao gồm:
- **US-12 (Should):** Tra cứu lịch sử vòng đời Serial và xử lý đổi trả hàng (CRM / Returns).
- **US-13:** Quản lý và kích hoạt bảo hành điện tử đa kênh.
- **US-14:** Báo cáo quản trị BI Dashboard (doanh thu, xuất/nhập/tồn kho, hiệu quả AI) với yêu cầu làm mới $\le$ 1 phút.
- **US-15:** Tối ưu hóa hiệu năng toàn diện: quét QR < 1 giây, POS < 2 giây, AI < 3 giây.
- **US-16:** Sẵn sàng Go-Live Production và bàn giao hệ thống.

Để đáp ứng các yêu cầu tải cao và dữ liệu tăng trưởng lớn mà **không làm thay đổi cấu trúc bảng nghiệp vụ (41 bảng)** và **không sửa đổi lịch sử migration đã áp dụng**, Kiên đã thiết kế và triển khai bản nâng cấp **Migration `V008__sprint4_query_optimization.sql`**.

---

## 2. Thiết kế Tối ưu hóa Chỉ mục (Migration V008)

Migration `V008` bổ sung 5 chỉ mục chuyên biệt (Partial & Covering Indexes) nhắm trực tiếp vào các đường dẫn truy vấn đọc nặng nhất của hệ thống:

```sql
-- 1. Tối ưu báo cáo doanh thu theo cửa hàng và khoảng thời gian (S4-04 / S4-03)
CREATE INDEX ix_sales_orders_s4_paid_store_date
 ON sasms.sales_orders(store_id, paid_at, id) INCLUDE(total_amount)
 WHERE status='PAID';

-- 2. Tối ưu quét biến động kho (S4-04 / BI Dashboard)
CREATE INDEX ix_movements_s4_warehouse_date
 ON sasms.inventory_movements(warehouse_id, created_at) INCLUDE(kind);

-- 3. Tối ưu kiểm tra tồn khả dụng cho AI gợi ý và Dashboard (S4-07 / S4-03)
CREATE INDEX ix_devices_s4_sellable
 ON sasms.devices(warehouse_id, product_id) WHERE status='IN_STOCK';

-- 4. Tối ưu tra cứu lịch sử đổi trả theo thiết bị (US-12 / CRM)
CREATE INDEX ix_return_items_s4_device
 ON sasms.return_items(device_id, return_id);

-- 5. Tối ưu tra cứu nhiệm vụ giao hàng theo thiết bị (US-13 / Logistics)
CREATE INDEX ix_delivery_items_s4_device
 ON sasms.delivery_items(device_id, delivery_id);
```

### Điểm đặc thù kiến trúc:
1. **Partial Index (`WHERE status='PAID'` / `WHERE status='IN_STOCK'`):** Chỉ lập chỉ mục trên tập dữ liệu cần truy vấn. Chưa có số đo dung lượng để khẳng định tỷ lệ giảm kích thước hoặc chi phí ghi.
2. **Covering Index (`INCLUDE(total_amount)` / `INCLUDE(kind)`):** Tạo điều kiện cho Index-Only Scan; kế hoạch thực tế và Heap Fetch còn phụ thuộc thống kê, visibility map và dữ liệu.

---

## 3. Kết quả đo lường Benchmark thực nghiệm (S4-04 & S4-07)

Snapshot ngày **21/11/2026** ghi nhận kiểm chứng bằng [scripts/validate_sprint4.py](../../scripts/validate_sprint4.py) trên PostgreSQL 16 cô lập: **100.000 thiết bị**, **50.000 đơn hàng**, **100.000 biến động kho**, 20 cửa hàng, **50 client đồng thời**, 30 mẫu/client. Script và một số JDBC hiện tại đã thay đổi so với hash snapshot; kết quả dưới đây là lịch sử của V008.

Dữ liệu trích từ [database/evidence/sprint4/summary.json](../../database/evidence/sprint4/summary.json). Phạm vi đo là thời gian thực thi SQL, loại trừ kết nối, mạng, HTTP/JWT, trình duyệt và LLM; không xác nhận SLA QR/POS/AI/Dashboard từ đầu đến cuối.

| Kịch bản truy vấn | Luồng được hỗ trợ | Trước tối ưu (V007) - p95 | Sau tối ưu (V008) - p95 | Mức độ cải thiện | Phạm vi kết quả |
|---|---|---|---|---|---|
| **`qr`** (Tra cứu Serial / QR token) | S4-07 | **1.159 ms** | **0.926 ms** | Giảm khoảng 20% thời gian | p95 SQL của snapshot |
| **`ai_stock`** (Kiểm tra tồn khả dụng cho AI) | S4-07 | **1.965 ms** | **0.249 ms** | Khoảng 7.9 lần | p95 SQL, không gồm gọi LLM |
| **`bi_summary`** (Tổng hợp doanh thu & xuất/nhập/tồn) | S4-04 | **342.392 ms** | **1.860 ms** | Khoảng 184 lần | p95 SQL, không gồm chu kỳ làm mới UI |
| **`inventory_stock`** (Truy vấn tồn kho siêu thị) | S4-04 | **4.553 ms** | **3.278 ms** | Giảm khoảng 28% thời gian | p95 SQL, không phải giao dịch POS |

```mermaid
xychart-beta
    title "So sánh thời gian truy vấn p95 trước và sau tối ưu V008 (mili-giây)"
    x-axis ["Quét QR", "AI Stock Check", "BI Dashboard Summary", "Tồn kho Siêu thị"]
    y-axis "Thời gian p95 (ms)" 0 --> 350
    bar [1.16, 1.97, 342.39, 4.55]
    bar [0.93, 0.25, 1.86, 3.28]
```

---

## 4. Hợp đồng truy vấn với Fullstack và BI Dashboard

### 4.1 Hợp đồng BI Analytics Dashboard (Nguyễn Tiến Vũ / S4-03)
- **Truy vấn doanh thu theo cửa hàng:** Sử dụng điều kiện `WHERE status='PAID' AND store_id = ? AND paid_at >= ? AND paid_at < ?`. Index `ix_sales_orders_s4_paid_store_date` hỗ trợ tổng tiền PAID và số đơn; không dùng số này làm doanh thu thuần sau hoàn trả.
- **Truy vấn thống kê biến động xuất nhập:** Sử dụng điều kiện `WHERE warehouse_id = ? AND created_at >= ? AND created_at < ?`. Index `ix_movements_s4_warehouse_date` nhóm các biến động theo `kind` (`RECEIVE`, `SALE`, `RETURN`) trong một lần scan duy nhất.

### 4.2 Hợp đồng Module CRM tra cứu lịch sử vòng đời Serial (Nguyễn Quang Huy / S4-02)
- Khi nhân viên chăm sóc khách hàng tiếp nhận Serial để kiểm tra điều kiện đổi trả:
  1. Kiểm tra trạng thái thiết bị trong `sasms.devices` (bằng unique index `serial`).
  2. Lấy lịch sử giao hàng qua `ix_delivery_items_s4_device`.
  3. Lấy lịch sử đổi trả qua `ix_return_items_s4_device`.
  4. Lấy trạng thái bảo hành qua `sasms.warranties` (liên kết `device_id`).
  Chưa có phép đo toàn chuỗi CRM trong snapshot benchmark này; không suy ra độ trễ vòng đời thiết bị từ bốn truy vấn SQL đã đo.

---

## 5. Kết luận bàn giao CSDL Sprint 4

1. Snapshot V008 ngày 21/11 có **41 bảng**, giữ nguyên để truy vết kết quả đo lịch sử.
2. Mã nguồn hiện tại dùng **V010, 42 bảng**. Benchmark SQL hỗ trợ công việc DB; QA vẫn cần xác nhận E2E và các SLA của hệ thống.
3. Bàn giao hồ sơ kỹ thuật DB để đối soát. **Chưa cho phép Go-Live Production** khi các điều kiện D94/D131 còn thiếu.

## 6. Phụ lục bàn giao V009/V010 hiện hành

| Thành phần | Hợp đồng bàn giao | Nguồn |
|---|---|---|
| V009 | Thêm bảng `sasms.ai_recommendation_events`, nâng số bảng lên 42; ghi nhận sự kiện gợi ý POS | [V009](../../database/migrations/V009__ai_recommendation_events.sql) |
| V010 | Bổ sung `recommendation_id`, `issued_source`, unique `(recommendation_id,event_type)` và schema `sasms_bi`; không thêm bảng | [V010](../../database/migrations/V010__ai_interaction_ledger.sql) |
| API DB cho AI/BI | `sasms_bi.issue`, `record_event`, `interaction_metrics`; kiểm tra actor/store/warehouse, quyền `ai.use`/`reports.read`, SHOWN trước ACCEPTED và retry không ghi trùng | [Kiểm thử SQL ledger](../../database/tests/sprint4/ai_recommendation_events.sql) |
| ACL hiện hành | `sasms_app` dùng hàm ledger, không đọc/ghi trực tiếp bảng sự kiện; cần audit quyền cột kế thừa và script provision của môi trường đích trước khi xác nhận | [Báo cáo D81](D81-bao-cao-ra-soat-bao-mat.md) |
| Artifacts | DBML, ERD và từ điển dữ liệu được bàn giao cho 42 bảng | [Thư mục schema Sprint 4](../../database/sprint4/) |

[Evidence V010 của TV6 ngày 02/12/2026](../AI/evidence/ds4-ai-event-store-validation.json) ghi PostgreSQL 16.15 local cô lập, 23 assertions ledger và 34 kiểm tra restore đạt; [đối soát Dashboard](../AI/evidence/ds4-ai-dashboard-reconciliation.json) ghi 45/45. Đây là tham chiếu evidence đã lưu của TV6, không phải lần chạy mới của TV2 ngày 04/12, không chứng minh Staging/Production hoặc QA retest TC-AI-018.

## 7. Xác nhận người lập/rà soát DB

**Người xác nhận: Trần Trung Kiên — TV2, Architect / DBA.**
**Ký ghi tên theo ủy quyền của TV2: Trần Trung Kiên.**
**Ngày: 04/12/2026 (UTC+7).** Xác nhận lập và rà soát phần hồ sơ DB theo nguồn đã dẫn; không ký thay QA/PO/PM/Sponsor, không xác nhận đã chạy lại kiểm thử hoặc đã phê duyệt Production.


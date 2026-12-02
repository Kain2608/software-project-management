# DS4 — Phần mềm Tăng trưởng Sprint 4: BI Analytics Dashboard (Doanh thu, Kho, Hiệu quả AI)

| Thuộc tính | Giá trị |
| --- | --- |
| Mã sản phẩm bàn giao | **DS4** (phần Phân hệ AI / BI) |
| Tên tài liệu / sản phẩm | Phần mềm tăng trưởng Sprint 4 (bản phát hành) — **TSK-04-02 BI Analytics Dashboard doanh thu, kho, hiệu quả AI** |
| Mã công việc | **S4-03** (Giai đoạn 5. Lập trình — Sprint 4), hạn 12/11/2026 |
| Người thực hiện chính | **Nguyễn Tiến Vũ — Data / AI Lead** (hỗ trợ theo workbook: **Trần Trung Kiên**) |
| Việc hỗ trợ cùng Sprint | S4-06 (sửa lỗi P1/P2 — Thái), S4-07 (tối ưu AI < 3 s — Kiên), S4-11 (báo cáo hiệu năng — Phát): xem mục 9 |
| Căn cứ đầu vào | [D51 Thiết kế CSDL](../../Sprint%200/DB/D51-thiet-ke-co-so-du-lieu.md) · [D55 §8 Dashboard vận hành AI (FR-15, BR-10)](../../Sprint%200/AI/D55-thiet-ke-ai-prompt-rag-cache-fallback.md) · [Từ điển dữ liệu Sprint 4](../../database/sprint4/data-dictionary.md) · [DS2 AI Engine](../../Sprint%202/AI/DS2-phan-mem-tang-truong-ai-sprint2.md) · [DS3 Tóm tắt thông số](../../Sprint%203/AI/DS3-phan-mem-tang-truong-ai-sprint3.md) |
| Kỳ Sprint | Sprint 4 (08/11/2026 – 20/11/2026); DS4 hạn 18/11/2026; Review 20/11/2026 |
| Tiêu chí minh chứng theo workbook | **Ảnh Dashboard; số liệu khớp dữ liệu nguồn; làm mới ≤ 1 phút** (mẫu: log deploy Production; PO ký Review) |
| Trạng thái | **Code + đối soát số liệu trên PostgreSQL thật + kiểm thử tự động: ĐÃ CÓ.** **Ảnh Dashboard, log deploy Production, PR merge, chữ ký PO: CHƯA CÓ** (mục 10). |
| Minh chứng chính | [`ds4-ai-dashboard-reconciliation.json`](evidence/ds4-ai-dashboard-reconciliation.json) · [`ds4-ai-crosssell-latency-benchmark.json`](evidence/ds4-ai-crosssell-latency-benchmark.json) · [`ds4-ai-crosssell-demo-scenarios.json`](evidence/ds4-ai-crosssell-demo-scenarios.json) · [`ds4-ai-crosssell-source.log`](evidence/ds4-ai-crosssell-source.log) · [`ds4-ai-engine-summary.json`](evidence/ds4-ai-engine-summary.json) · [`ds4-ai-event-store-validation.json`](evidence/ds4-ai-event-store-validation.json) (V009 + V010, PG 16) |

> **Điều cần biết ngay (cập nhật 02/12/2026, nhánh `dev_vu`, sau review PR #59).** Sự kiện POS giờ đi qua **sổ ghi gợi ý** (migration **V010**, schema `sasms_bi`): mỗi gợi ý được cấp một `recommendation_id`; `SHOWN`/`ACCEPTED` chỉ được ghi cho đúng mã đó, đúng thu ngân, cửa hàng và kho; `ACCEPTED` phải có `SHOWN` trước; mỗi mã chỉ ghi một lần mỗi loại (gửi lặp → `DUPLICATE`). Vì vậy **tỷ lệ chấp nhận = ACCEPTED / SHOWN không thể vượt 100 %**. Dashboard chỉ trả tỷ lệ khi trạng thái là `MEASURED`; các trạng thái khác (`N/A_NO_SHOWN_EVENTS`, `N/A_EVENT_STORE_UNAVAILABLE`, `N/A_INCONSISTENT_COUNTS`) luôn hiển thị `N/A`. **Doanh thu có gợi ý AI** vẫn là **ước lượng quy gán** (mục 4; `ai_recommendations` không gắn đơn/cửa hàng/phiên). Gợi ý bán kèm dùng **Gemini thật khi có `SASMS_AI_GEMINI_API_KEY`** (mục 8a). QA cần retest `TC-AI-018`.

---

## 1. Mục tiêu và mức đạt

| Yêu cầu | Căn cứ | Mức | Hiện trạng |
| --- | --- | :---: | --- |
| Dashboard doanh thu | Workbook S4-03 | ✔ | Đã có từ trước (`/api/v1/reports/store-summary`); S4-03 **đối soát** với dữ liệu nguồn (mục 6) |
| Dashboard kho | Workbook S4-03 | ✔ | Thiết bị sẵn bán theo store, đếm nhập/bán/trả trong kỳ |
| Dashboard hiệu quả AI | D55 §8.2, FR-15, BR-10 | ✔ (chờ QA retest) | Doanh thu quy gán (ước lượng) + phân bổ nguồn (LLM/CACHE/RULE) + tỷ trọng; **tỷ lệ chấp nhận từ sổ ghi gợi ý SHOWN/ACCEPTED** (V009 + V010, mục 4a) |
| Biên: chia cho 0 → `N/A` | AC-15-3 | ✔ | `revenue_share_percent = null` khi doanh thu gộp = 0 (có test) |
| Số liệu khớp dữ liệu nguồn | Workbook | ✔ (PG 16.15) | 45/45 phép đối soát trên PostgreSQL 16.15 (mục 6), gồm 5 phép kiểm sổ ghi V010 (gọi đúng các hàm `sasms_bi` mà backend gọi) và 5 phép kiểm danh sách sản phẩm gửi cho Gemini. Sổ ghi riêng: 23/23 (mục 4a) |
| Làm mới ≤ 1 phút | Workbook | ✔ | Tự gọi lại API mỗi 60 s + truy vấn trực tiếp, không cache (mục 7) |
| Ảnh Dashboard | Workbook | ✘ | Chưa chụp (mục 10) |
| AI < 3 s (p95) | DoD Sprint 4 | ✔ (mô phỏng) | p95 2.510 ms sau thay đổi engine (mục 8) |

---

## 2. Hiện trạng trước S4-03 và những gì đã thay đổi

**Phát hiện khi khảo sát (đều kiểm chứng trên mã nguồn):**

1. `StoreDashboardResponse` có `ai_acceptance_rate` cố định `null` và `"N/A_NO_ACCEPTANCE_EVENTS"` — không có số liệu AI nào.
2. **Không có đoạn mã nào ghi bảng `sasms.ai_recommendations`** (D55 §8.1 mới chỉ là thiết kế). Có dashboard cũng không có dữ liệu để đo.
3. Role runtime `sasms_app` chỉ có `SELECT` trên `ai_recommendations`.
4. Feature flag `sasms.features.store-dashboard-api.enabled` **mặc định `false`**.

**Thay đổi trong S4-03:**

| Hạng mục | Tệp chính | Nội dung |
| --- | --- | --- |
| Ghi `ai_recommendations` bất đồng bộ | `AiRecommendationRecorder`, `JdbcAiRecommendationRecorder`, `AiCrossSellService.recordAsync` | Mỗi gợi ý đã xác minh ghi các dòng *(sản phẩm trong giỏ → sản phẩm gợi ý)* với `source` ∈ LLM/CACHE/RULE. Một luồng ghi, hàng đợi 256; **lỗi ghi chỉ log, không bao giờ làm hỏng phản hồi POS** |
| Quyền ghi | `database/runtime-roles.sql` | `GRANT INSERT (…6 cột…) ON sasms.ai_recommendations TO sasms_app` — chỉ INSERT, không UPDATE/DELETE |
| Chỉ số hiệu quả AI | `JdbcStoreDashboardDataAccess.AI_SQL`, `AiEffectivenessRecord`, `StoreDashboardResponse.ai_effectiveness` | Quy gán doanh thu theo đơn PAID của đúng store (mục 4) |
| Giao diện | `StoreDashboardPage.jsx`, `dashboardView.js` | Khối "Hiệu quả AI gợi ý bán kèm", tự làm mới 60 s, hiển thị "cập nhật lúc / x giây trước" |
| Chống bão request LLM | `AiSingleFlight` | Dùng chung một lần gọi LLM cho các request trùng khóa (mục 8) |

---

## 3. Kiến trúc dữ liệu

```mermaid
flowchart LR
    POS["POS: giỏ hàng"] -->|POST /ai/cross-sell| ENG["AiCrossSellService<br/>(JWT + ai.use + store)"]
    ENG -->|trả gợi ý đã xác minh từ DB| POS
    ENG -.->|bất đồng bộ, best-effort| REC[("sasms.ai_recommendations<br/>source_product → recommended_product<br/>source = LLM / CACHE / RULE")]
    POS2["POS: chốt đơn PAID"] --> ORD[("sales_orders + sales_order_items")]
    REC --> Q["AI_SQL: ghép gợi ý với dòng hàng<br/>trong đơn PAID của store"]
    ORD --> Q
    Q --> API["GET /api/v1/reports/store-summary<br/>(JWT + reports.read tại store)"]
    API --> UI["Dashboard React<br/>tự làm mới 60 s"]
```

Phạm vi store của chỉ số AI được lấy **từ đơn hàng** (`sales_orders.store_id`), không từ tham số của client, vì `ai_recommendations` không có cột store.

---

## 4. Định nghĩa chỉ số hiệu quả AI

Một **dòng hàng** của đơn `PAID` (trong store, `paid_at` ∈ [from, to) nửa mở) được tính là *có gợi ý AI* khi thỏa **tất cả**:

1. Tồn tại bản ghi `ai_recommendations` với `recommended_product_id` = sản phẩm của dòng hàng đó;
2. `source_product_id` là sản phẩm của **một dòng hàng khác** trong cùng đơn;
3. `created_at` của gợi ý nằm trong khoảng **từ lúc mở đơn đến lúc thanh toán** (`o.created_at ≤ r.created_at ≤ o.paid_at`).

Nếu có nhiều gợi ý khớp, lấy gợi ý **sớm nhất** → mỗi dòng hàng được đếm đúng một lần và gán đúng một nguồn.

| Trường API (`ai_effectiveness`) | Ý nghĩa |
| --- | --- |
| `attributed_order_count`, `attributed_item_count` | Số đơn / số dòng hàng có gợi ý AI |
| `attributed_revenue` | Tổng `line_total` các dòng đó |
| `revenue_share_percent` | `attributed_revenue / gross_paid_revenue × 100` (2 chữ số); `null` (→ `N/A`) nếu doanh thu gộp = 0 |
| `source_breakdown` | Số dòng theo nguồn gợi ý sớm nhất: `LLM`, `CACHE`, `RULE` |
| `state` | `ATTRIBUTION_ESTIMATE` hoặc `NO_ATTRIBUTED_SALES` |
| `ai_acceptance_rate` (cấp trên) | `ACCEPTED / SHOWN × 100` (2 chữ số) trong store và kỳ `created_at` ∈ [from, to); `null` (→ `N/A`) khi trạng thái khác `MEASURED` |
| `ai_acceptance_state` (cấp trên) | `MEASURED` · `N/A_NO_SHOWN_EVENTS` (kỳ chưa có SHOWN) · `N/A_EVENT_STORE_UNAVAILABLE` (chưa có V010 hoặc chưa bật flag) · `N/A_INCONSISTENT_COUNTS` (ACCEPTED > SHOWN, không hiển thị tỷ lệ) |

**Doanh thu quy gán là ước lượng, không phải xác nhận.** Truy vấn này không dùng sự kiện POS; nó chỉ biết món đó được gợi ý trước khi đơn thanh toán và sau đó có trong đơn. Nhân viên có thể đã thêm món đó vì lý do khác. Việc nhân viên *nhìn thấy* / *bấm* gợi ý được đo riêng bằng tỷ lệ chấp nhận (mục 4a).

### 4a. Sổ ghi gợi ý: hiển thị / chấp nhận (BUG-D73-01, V009 + V010)

| Thành phần | Nội dung |
| --- | --- |
| Cấp mã | Mỗi câu trả lời bán kèm gọi `sasms_bi.issue(actor, store, warehouse, products[], source)`: một `recommendation_id` cho mỗi sản phẩm gợi ý; trả về trong `recommendation_ids` của `/api/v1/ai/cross-sell` (cần `SASMS_FEATURES_AI_INTERACTIONS_ENABLED=true`). Hàm kiểm `ai.use` tại cửa hàng, kho thuộc cửa hàng, sản phẩm tồn tại, tối đa 20 sản phẩm |
| Gửi từ POS | `aiPosService.js`: `SHOWN` khi gợi ý hiển thị, `ACCEPTED` khi thu ngân bấm **+ Thêm vào giỏ**, mỗi sự kiện mang `recommendation_id`. Lỗi gửi không chặn POS |
| API | `POST /api/v1/ai/events` → `sasms_bi.record_event(...)`. Trả `RECORDED`, `DUPLICATE` (gửi lặp, không ghi thêm) hoặc `UNTRACKED` (không có `recommendation_id`, không lưu gì). Mã lạ hoặc của người/cửa hàng/kho khác → 404; `ACCEPTED` trước `SHOWN` hoặc mã quá 1 ngày → 409; thiếu `ai.use` → 403; sai dữ liệu → 400 |
| Lưu trữ | `sasms.ai_recommendation_events` (V009) thêm `recommendation_id`, `issued_source` (V010); dòng `ISSUED`/`SHOWN`/`ACCEPTED`; **chỉ mục duy nhất (recommendation_id, event_type)** chống ghi trùng giữa các request. `sasms_app` **không còn quyền INSERT/SELECT trực tiếp**, chỉ được `EXECUTE` 3 hàm `SECURITY DEFINER`; không có cột khách hàng |
| Đọc | `sasms_bi.interaction_metrics(actor, store, from, to)` (cần `reports.read`): đếm gợi ý **SHOWN** trong kỳ và trong số đó bao nhiêu đã **ACCEPTED**, theo nguồn (`AI`/`CACHE`/`RULE_FALLBACK`). Vì ACCEPTED chỉ đếm cho gợi ý đã SHOWN nên **ACCEPTED ≤ SHOWN** |
| Trạng thái trên Dashboard | `MEASURED` (có tỷ lệ) · `N/A_NO_SHOWN_EVENTS` · `N/A_EVENT_STORE_UNAVAILABLE` (chưa có V010 hoặc chưa bật) · `N/A_INCONSISTENT_COUNTS` (phòng thủ: ACCEPTED > SHOWN thì không hiển thị tỷ lệ). Frontend chỉ hiện con số khi trạng thái là `MEASURED` và giá trị nằm trong 0–100 |
| Kiểm chứng CSDL | PostgreSQL 16 (container cách ly): `validate_sprint4.py` qua V007→V010 với `--benchmark --clients 50 --samples 30` như CI, 33 phép kiểm S4 + **23 phép kiểm sổ ghi** (idempotent, ACCEPTED cần SHOWN, mã của người khác/kho khác, quyền, append-only, ACCEPTED ≤ SHOWN); diễn tập sao lưu/khôi phục 34/34; `database/sprint4/*` sinh lại (42 bảng). HTTP đầu-cuối cục bộ với Gemini thật: 409/RECORDED/DUPLICATE/404/403/UNTRACKED đúng, Dashboard `MEASURED` 50 %. Xem [`ds4-ai-event-store-validation.json`](evidence/ds4-ai-event-store-validation.json) |

---

## 5. Đặc tả API

`GET /api/v1/reports/store-summary?store_id=<uuid>&from=<ISO-8601>&to=<ISO-8601>` — JWT bắt buộc, quyền `reports.read` tại store.

```json
{
  "store_id": "<uuid>", "from": "2026-11-01T00:00:00Z", "to": "2026-12-01T00:00:00Z",
  "generated_at": "2026-11-20T03:12:45Z",
  "gross_paid_revenue": 62390000.00, "paid_order_count": 4,
  "available_device_count": 7,
  "received_movement_count": 0, "sold_movement_count": 0, "returned_movement_count": 0,
  "ai_acceptance_rate": 25.00, "ai_acceptance_state": "MEASURED",
  "top_products": [ { "product_id": "<uuid>", "sku": "DSAI-CASE", "name": "…", "quantity": 4, "amount": 1800000.00 } ],
  "ai_effectiveness": {
    "state": "ATTRIBUTION_ESTIMATE",
    "attributed_order_count": 2, "attributed_item_count": 3,
    "attributed_revenue": 1490000.00, "revenue_share_percent": 2.39,
    "source_breakdown": { "LLM": 1, "CACHE": 1, "RULE": 1 }
  }
}
```

Các giá trị `ai_effectiveness` ở ví dụ lấy từ fixture đối soát (mục 6); `ai_acceptance_rate` minh họa 4 SHOWN / 1 ACCEPTED như phép kiểm sổ ghi V010. Lỗi: 400 (khoảng thời gian sai), 401, 403 (thiếu `reports.read` tại store), 404 (khi flag tắt).

**Cấu hình bắt buộc để dùng:** bật `sasms.features.store-dashboard-api.enabled=true` (mặc định đang `false`, giao diện sẽ báo *"Dashboard đang tắt chờ duyệt hợp đồng"*). Vai trò có `reports.read` theo seed hiện tại: **`STORE_MANAGER`**.

---

## 6. Minh chứng 1 — Số liệu khớp dữ liệu nguồn (PostgreSQL thật)

**Phương pháp.** Script `scripts/validate_ai_sprint34.py` trích **nguyên văn các câu SQL từ mã Java** (không sao chép tay, tránh lệch), dựng một fixture nhỏ có đáp án tính tay trong **một transaction rồi `ROLLBACK`** (kiểm tra sau chạy: 0 dòng còn sót), chạy các truy vấn dưới role `sasms_app`, so với giá trị kỳ vọng. Môi trường: **PostgreSQL 16.15** (container `postgres:16` tạm, cùng phiên bản chính với CI), schema dự án 42 bảng (`schema.sql` + `seed.sql` + V001–V010 + `realtime_stock_and_locking.sql` + `runtime-roles.sql`), DB cô lập đã xoá sau khi chạy. Kết quả: **45/45 đạt** (`ds4-ai-dashboard-reconciliation.json`, chạy ngày 02/12/2026 trên nhánh `dev_vu`). Lần chạy 21/11/2026 là 35/35 trên PostgreSQL 18.7, khi đó chưa có sổ ghi.

Fixture: 2 store, 7 đơn (4 PAID trong kỳ của store A; 1 DRAFT; 1 PAID tháng sau; 1 PAID của store B), 8 gợi ý, tồn kho theo từng kho, sự kiện sổ ghi V010 (store A: 4 gợi ý SHOWN, 1 ACCEPTED, kèm 1 SHOWN lặp và 1 ACCEPTED lặp; store B: 1 SHOWN).

| Nhóm | Phép kiểm | Kỳ vọng = thực tế |
| --- | --- | --- |
| **Doanh thu** | Doanh thu PAID gộp store A trong kỳ | 62.390.000 (O1+O2+O3+O4; loại DRAFT, tháng khác, store khác) |
| | Số đơn PAID store A | 4 |
| | Sản phẩm bán nhiều nhất | CASE 4 · PHONE 3 · CHARGER 1 |
| **Kho** | Thiết bị sẵn bán store A | 7 (chỉ `IN_STOCK` đúng kho) |
| | Bộ đếm nhập/bán/trả trong kỳ | 0 / 0 / 0 (fixture không tạo chuyển động kho) |
| **Hiệu quả AI** | Đơn / dòng hàng có gợi ý (store A) | 2 / 3 |
| | Doanh thu quy gán | 1.490.000 (= 450.000 + 450.000 + 590.000) |
| | Phân bổ nguồn LLM/CACHE/RULE | 1 / 1 / 1 — dòng có 2 gợi ý (CACHE rồi LLM) chỉ đếm một lần, gán **CACHE** (sớm nhất) |
| | Loại đúng các ca không quy gán | gợi ý tạo **trước** khi mở đơn; sản phẩm nguồn không có trong đơn; đơn DRAFT; ngoài kỳ |
| | Cách ly store | Store B: 1 đơn / 1 dòng / 450.000, không lẫn vào store A |
| **Quyền & phạm vi** | `ai.use` theo store (3 người × 2 store + kiểm tra toàn cục) | cashier A chỉ store A; cashier B chỉ store B; vai trò gán toàn cục dùng được cả hai; vai trò theo store **không** thỏa kiểm tra toàn cục |
| | `reports.read` | thu ngân không có |
| | `ADMIN` đơn lẻ | **không** có `ai.use` (V005/D34) |
| **Gợi ý bán kèm (SQL S2-08, lần đầu chạy trên PG thật)** | Kho thuộc store | kho A ∈ store A đúng; kho B ∉ store A |
| | Tồn theo kho | kho A: CASE = 3 (không phải 12); kho B: CASE = 9 |
| | Lọc sản phẩm | chỉ SKU đang bán và còn hàng; loại hết hàng, ngừng bán |
| | Giá | = `products.list_price` |
| | Tiêm SQL qua SKU | trả 0 dòng, không lỗi |
| **Tóm tắt thông số (SQL S3-03)** | Đọc sản phẩm/ngành hàng/thông số | đúng; JSON tiếng Việt và dấu nháy nguyên vẹn |
| **Ghi nhận AI** | `sasms_app` INSERT `ai_recommendations` | thành công |
| | `sasms_app` UPDATE `ai_recommendations` | **bị từ chối** (`insufficient_privilege`) |
| **Tỷ lệ chấp nhận (V010, BUG-D73-01)** | `sasms_bi.issue` → `record_event` dưới `sasms_app`, đếm bằng `sasms_bi.interaction_metrics` (store A); sự kiện lặp bị bỏ qua | 4 SHOWN / 1 ACCEPTED → **25,00%**; theo nguồn AI 1/2, CACHE 0/1, RULE_FALLBACK 0/1 |
| | Cách ly store | Store B: 1 SHOWN / 0 ACCEPTED, không lẫn vào store A |
| | Khoảng nửa mở | Kỳ không chứa sự kiện: không có dòng → Dashboard trả `N/A_NO_SHOWN_EVENTS`, không chia cho 0 |

**Script có bắt được lỗi thật:** khi tạm bỏ điều kiện `r.created_at >= o.created_at` khỏi `AI_SQL`, 4 phép kiểm lập tức thất bại (đơn 3 thay vì 2, dòng 4 thay vì 3, doanh thu 1.940.000 thay vì 1.490.000, nguồn `[3,0,1]`); mã nguồn đã khôi phục sau thử nghiệm.

**Phát hiện phụ trong lúc đối soát (cần Kiên/PO biết):** theo V005 (D34), `ADMIN` chỉ còn `iam.manage` và `audit.read`; `ai.use` thuộc `CASHIER`, `SALES`, `SALES_STAFF`, `CUSTOMER_SERVICE`; `reports.read` thuộc `STORE_MANAGER`. Hệ quả: `POST /api/v1/ai/simulate` (yêu cầu `ai.use` **toàn cục**) chỉ dùng được nếu một vai trò nghiệp vụ được gán với `store_id = NULL`.

---

## 7. Minh chứng 2 — Làm mới ≤ 1 phút

| Thành phần | Cơ chế | Kiểm chứng |
| --- | --- | --- |
| Backend | Mỗi lần gọi chạy truy vấn trực tiếp trên PostgreSQL; **không có cache** ở tầng báo cáo; trả `generated_at` | Mã nguồn `StoreDashboardService` / `JdbcStoreDashboardDataAccess` |
| Giao diện | Sau lần tải đầu, `setInterval` gọi lại API mỗi **60.000 ms** (bỏ qua khi tab bị ẩn); hiển thị "Cập nhật lúc … (x giây trước)"; khi làm mới thất bại giữ số liệu cũ và báo rõ | Hằng số `REFRESH_INTERVAL_MS = 60_000`, test `refresh interval satisfies the one-minute criterion` |
| Độ cũ tối đa | ≤ 60 s + thời gian truy vấn | Suy ra từ cơ chế |

**Thời gian truy vấn phía DB** (đo thật bởi Kiên, S4-04/S4-07, PostgreSQL, 1.500 mẫu, 50 client, 100.000 thiết bị / 50.000 đơn; nguồn `database/evidence/sprint4/summary.json`; phạm vi do chính tài liệu đó nêu: *chỉ SQL, không phải SLA đầu-cuối*):

| Truy vấn | Trước V008 (p95) | Sau V008 (p95) |
| --- | ---: | ---: |
| `bi_summary` (tổng hợp dashboard) | 342,392 ms | **1,860 ms** |
| `ai_stock` (kiểm tồn gợi ý AI) | 1,965 ms | **0,249 ms** |

Chưa đo đầu-cuối HTTP + trình duyệt. Hai truy vấn mới của S4-03 (`AI_SQL` và ghi `ai_recommendations`) **chưa được benchmark ở quy mô lớn**; trên fixture nhỏ chúng chạy đúng nhưng thời gian không có ý nghĩa. `AI_SQL` dựa vào chỉ mục `ix_ai_product_expiry (source_product_id, expires_at)` và khóa chính của `sales_order_items`; nếu `ai_recommendations` lớn, Kiên nên đo và cân nhắc chỉ mục `(recommended_product_id, created_at)`.

---

## 8. Minh chứng 3 — AI < 3 giây sau thay đổi engine

S4-03 sửa `AiCrossSellService` (ghi `ai_recommendations`, single-flight), nên benchmark bán kèm của Sprint 2 được **chạy lại** để chứng minh không thoái lui (100 request, 50 luồng; LLM mô phỏng 700–1.400 ms, 10 request có LLM treo 5 s; `ds4-ai-crosssell-latency-benchmark.json`):

| Chỉ số | Sprint 2 (DS2) | Sau S4-03 |
| --- | ---: | ---: |
| p50 / p90 | 1.053 / 1.066 ms | 1.003 / 1.074 ms |
| **p95** | 2.510 ms | **2.510 ms** (< 3.000) |
| p99 / max | 2.513 / 2.516 ms | 2.513 / 2.513 ms |
| Nguồn AI / CACHE / RULE | 46 / 44 / 10 | 57 / 33 / 10 |
| Số lần gọi LLM thực sự | *không đo* | **15** (= 15 khóa cache khác nhau) |
| 10 kịch bản demo | 10/10 | 10/10 |

**Cách đọc đúng:**

- **p95 không đổi** vì nó bị chặn dưới bởi timeout 2,5 s của 10 % request có LLM treo — đây là hành vi mong muốn, không phải tốc độ LLM.
- Tỷ lệ `CACHE` giảm 44 → 33 **không phải thoái lui**: các request đến cùng lúc nay chờ kết quả của lần gọi đầu (tính là `AI`) thay vì mỗi request tự gọi LLM rồi sau đó mới trúng cache. **Chỉ số `CACHE %` không còn phản ánh đúng hiệu quả; chỉ số đúng là số lần gọi LLM** — nay bằng số khóa khác nhau (15/15).
- Trước single-flight, với bộ minh chứng của DS3 (cùng cấu trúc tải), 100 request đồng thời cho 6 sản phẩm làm tràn bulkhead và mở breaker, chỉ 31 request nhận kết quả AI; sau đó 0 request bị `CIRCUIT_OPEN`/`LLM_BULKHEAD_FULL` (xem DS3 §7.4). Lần chạy "trước" không được lưu tệp.

### 8a. Gemini thật cho gợi ý bán kèm (02/12/2026; nhánh `dev_vu`)

**Quyết định:** OpenAI không có adapter thật (API của OpenAI phải trả phí trước). Gemini gọi API thật qua gói miễn phí bằng `GeminiLiveAdapter`. **Chỉ cần đặt `SASMS_AI_GEMINI_API_KEY`**: có key thì bean này được tạo và POS dùng Gemini thật; không có key thì không có adapter thật và POS luôn dùng gợi ý theo luật. Adapter mô phỏng (`OpenAiAdapter`, `GeminiAdapter`) chỉ tồn tại ở profile `local-demo` và **không bao giờ trả lời POS**, chỉ phục vụ `/api/v1/ai/simulate`.

| Biến môi trường | Ý nghĩa |
| --- | --- |
| `SASMS_AI_GEMINI_API_KEY` | **Biến duy nhất cần đặt.** Chỉ đặt trong biến môi trường hoặc kho bí mật, không ghi vào code/tệp cấu hình |
| `SASMS_AI_GEMINI_MODEL` | Mặc định `gemini-3.5-flash-lite` |
| `SASMS_AI_GEMINI_MAX_CALLS_PER_MINUTE` | Mặc định 60 mỗi instance; vượt mức → `LLM_QUOTA_GUARD`, chuyển luật, không gọi mạng |
| `SASMS_FEATURES_AI_INTERACTIONS_ENABLED` | Bật sổ ghi gợi ý (mục 4a); mặc định tắt như các flag khác |

**Chế độ** (trả trong `GET /api/v1/ai/status` trường `provider_mode` và ghi trong log `[AI-AUDIT] ... mode=`): `LIVE` (có key, gọi Gemini thật), `MOCK` (chỉ có adapter mô phỏng của local-demo; POS vẫn dùng luật), `UNCONFIGURED` (không adapter nào; POS dùng luật). `RULE_FALLBACK` là **nguồn của từng câu trả lời** (khi model lỗi/chậm/hết lượt), không phải chế độ.

**Cách hoạt động:**

- Trước khi gọi Gemini, backend lấy từ CSDL tối đa 50 sản phẩm **đang bán, còn hàng trong kho đó, không có trong giỏ** (`OPTIONS_SQL`), kèm tên và ngành hàng của sản phẩm trong giỏ (`CART_PRODUCTS_SQL`).
- Gemini chỉ được chọn trong danh sách đó: `responseSchema` liệt kê đúng các SKU này (enum), adapter loại SKU ngoài danh sách, và bước kiểm giá/tồn kho cũ vẫn chạy sau cùng.
- **Dữ liệu gửi đi chỉ có SKU, tên và ngành hàng**; không có giá, số tồn, khách hàng hay người dùng. Key chỉ nằm trong header `x-goog-api-key`, không ghi log.
- **Giới hạn 2.500 ms tính từ đầu request**: thời gian kiểm tra đầu vào và đọc danh mục được trừ vào thời gian chờ model (test: model chậm 6 s → request kết thúc < 2,9 s; đọc danh mục 1,5 s + model 1,5 s → chuyển luật). Bước kiểm giá/tồn sau khi có câu trả lời là truy vấn có chỉ mục, **không nằm trong** 2.500 ms và được báo trong `took_ms`.
- Lỗi mạng, HTTP 429/5xx, quá hạn hoặc trả sai định dạng: POS nhận gợi ý theo luật. Log khởi động có `AI mode LIVE` hoặc `SASMS_AI_GEMINI_API_KEY is not set`. `/simulate` không bao giờ gọi Gemini thật nên không tốn quota.

**Mẫu đo cục bộ** (`ds4-ai-gemini-live-sample.json`; 20 lần gọi tuần tự, máy cá nhân, gói miễn phí, **không phải số chính thức**):

| Chỉ số | Giá trị |
| --- | ---: |
| p50 / p95 / max | 784 / **1.056** / 1.147 ms |
| Nguồn AI / CACHE / RULE_FALLBACK | 14 / 1 / 5 |
| Vượt 2,5 s | 0 |

Giỏ có Tivi: Gemini chỉ chọn phụ kiện Tivi (cáp HDMI 2.1, giá treo, soundbar), không chọn 2 sản phẩm gây nhiễu (ốp lưng điện thoại, chuột) và không gợi ý lại món đã có trong giỏ. Giỏ chỉ có ốp lưng điện thoại: Gemini trả rỗng vì kho không có món phù hợp, hệ thống chuyển sang luật.

---

## 9. Đóng góp cho các việc hỗ trợ cùng Sprint

| Việc | Chủ trì | Phần của Data/AI Lead |
| --- | --- | --- |
| **S4-07** Tối ưu AI < 3 s | Kiên | `AiSingleFlight` (mục 8); số đo p95 trước/sau của engine; ghi nhận rõ giới hạn của mô phỏng. Báo cáo số đo SQL thuộc Kiên |
| **S4-11** Báo cáo hiệu năng (D79) | Phát | Cung cấp bảng ở mục 8 và `ds3-ai-summary-latency-benchmark.json`; lưu ý p95 AI ≈ 2,5 s là sàn timeout với LLM mô phỏng — **số p95 của LLM thật phải đo lại** |
| **S4-06** Sửa lỗi P1/P2 | Thái | Lỗi phát hiện từ phía AI trong Sprint này: log `store_id` thô do client gửi (đã loại, tránh chèn log); bão request LLM khi cache nguội (đã sửa); `ai_recommendations` không bao giờ được ghi (đã sửa). Chưa có sổ lỗi D80 chính thức để ghi mã lỗi |

---

## 10. Minh chứng Sprint 4 đi kèm — trạng thái thực tế

| Thành phần theo workbook | Trạng thái | Ghi chú |
| --- | :---: | --- |
| Số liệu khớp dữ liệu nguồn | **CÓ** (PG 16.15) | Mục 6 |
| Làm mới ≤ 1 phút | **CÓ** (cơ chế + test) | Mục 7; chưa đo đầu-cuối trình duyệt |
| **Ảnh Dashboard** | **CHƯA CÓ** | Cần chạy backend + frontend với flag bật và dữ liệu thật; không dùng ảnh dựng giả |
| Log deploy Production | **CHƯA CÓ** | Thuộc S4-08 (Kiên) |
| PR đã merge | **CHƯA CÓ** | PR #59 (`Vu_AI`) đã merge nhưng hỏng; bản sửa trên nhánh `dev_vu`, chờ PR và duyệt V010 (Kiên) |
| PO ký Review | **CHƯA CÓ** | Biên bản mẫu bên dưới để trống |

**Cách chụp ảnh Dashboard (khi đã có môi trường):** (1) bật `SASMS_FEATURES_STORE_DASHBOARD_API_ENABLED=true`; (2) áp dụng `database/runtime-roles.sql` mới; (3) đăng nhập tài khoản `STORE_MANAGER` của store; (4) áp dụng migration đến V010, bật `SASMS_FEATURES_AI_INTERACTIONS_ENABLED=true`, chạy vài lượt bán kèm tại POS (hiển thị gợi ý, bấm "+ Thêm vào giỏ") để có `ai_recommendations` và sự kiện SHOWN/ACCEPTED, chốt đơn PAID; (5) mở trang Dashboard, chọn kỳ, chụp toàn bộ khối "Hiệu quả AI" và dòng "Cập nhật lúc"; (6) chạy `scripts/validate_ai_sprint34.py` trên DB cách ly và đính kèm kết quả để chứng minh số liệu khớp.

### Biên bản ký duyệt Sprint 4 Review — phần AI/BI (mẫu, **chưa ký**)

| Hạng mục | Kết quả | Ghi chú của PO |
| --- | --- | --- |
| Dashboard hiển thị doanh thu, kho | ☐ Đạt ☐ Không đạt | |
| Khối hiệu quả AI, chấp nhận nhãn "ước lượng" | ☐ Đạt ☐ Không đạt | |
| Số liệu khớp dữ liệu nguồn | ☐ Đạt ☐ Không đạt | |
| Làm mới ≤ 1 phút | ☐ Đạt ☐ Không đạt | |
| AI < 3 s | ☐ Đạt ☐ Không đạt | |

| Vai trò | Họ tên | Chữ ký | Ngày |
| --- | --- | --- | --- |
| Product Owner | Nguyễn Quang Huy | | |
| Data / AI Lead | Nguyễn Tiến Vũ | | |

---

## 11. Giới hạn và điều chưa được kiểm chứng

1. **Sổ ghi gợi ý (V009 + V010) đã kiểm trên PostgreSQL 16 và qua HTTP cục bộ, nhưng QA chưa xác nhận trên Staging.** `BUG-D73-01` cần retest `TC-AI-018` trên Staging có V010, flag `SASMS_FEATURES_AI_INTERACTIONS_ENABLED=true` và OIDC frontend. V010 là thay đổi schema, **cần Kiên duyệt**. "ACCEPTED" nghĩa là thu ngân bấm thêm vào giỏ, chưa chắc khách mua.
   **Lưu ý Staging:** `scripts/provision_staging_e2e.sql` cấp `INSERT/UPDATE/DELETE` trên **mọi bảng** `sasms` và `EXECUTE` mọi hàm cho `sasms_app`. Trên DB dựng bằng script này, quyền không còn ép "chỉ ghi qua hàm `sasms_bi`" (CI và `runtime-roles.sql` không dùng script đó). Cần Kiên thu hẹp quyền của script.
2. **Phân bổ nguồn chỉ tính trên dòng đã bán** (không phải trên mọi gợi ý đã sinh), vì `ai_recommendations` không có cột store nên không thể lọc theo store cho gợi ý chưa chuyển đổi mà không lộ dữ liệu liên store.
3. **`score` là điểm xếp hạng** (1,0 giảm dần 0,1/vị trí, tối thiểu 0,1), **không phải độ tin cậy của mô hình**; cột `NOT NULL` buộc phải có giá trị.
4. **`expires_at` = 60 phút** (hằng số `EXPIRY_MINUTES`) chỉ là hạn lưu vết; điều kiện quy gán dùng `created_at`, không dùng `expires_at`.
5. **Mỗi lần gọi bán kèm ghi tối đa 100 dòng** (giỏ × gợi ý), có thể ghi lặp khi giỏ đổi; truy vấn quy gán xử lý trùng nhưng bảng sẽ lớn dần — cần chính sách dọn dữ liệu cũ (Kiên).
6. **Khoảng quy gán dựa trên `sales_orders.created_at`**: nếu POS chỉ tạo đơn lúc chốt, gợi ý tạo trước thời điểm đó sẽ không được quy gán. Cần xác nhận với Thái cách POS tạo đơn DRAFT.
7. **Đối soát DS4 chạy tay trên PostgreSQL 16.15 (45/45, 02/12/2026)**; `validate_ai_sprint34.py` **chưa nằm trong CI**. Sổ ghi V010 và hồi quy Sprint 4 nằm trong CI `sprint4.yml` (V010/42 bảng) và đã chạy đạt trên máy với cùng tham số; chưa chạy trên GitHub.
8. **Gemini đã gọi thật (gói miễn phí), OpenAI không có adapter thật** (mục 8a). Mẫu p95 1.056 ms chỉ là 20 lần gọi tuần tự trên máy cá nhân, chưa đo đồng thời, chưa đo trên Staging, chưa đo với danh mục cỡ thật (prompt mang tối đa 50 sản phẩm, xếp theo SKU, chưa xếp theo mức liên quan). Giới hạn 60 lượt/phút là theo từng instance, không phải toàn hệ thống. Gói miễn phí giới hạn lượt gọi/ngày và Google được dùng nội dung để cải thiện sản phẩm; cần An/PO ghi nhận quyết định gửi SKU/tên sản phẩm ra dịch vụ ngoài.
9. **Dashboard mặc định tắt** (flag) và chỉ `STORE_MANAGER` có `reports.read`; ngoài `ai.use`/`reports.read` còn phụ thuộc cách gán vai trò (mục 6, phát hiện phụ).
10. Chưa kiểm thử giao diện bằng trình duyệt thật; 118 test Node + `vite build` đều đạt nhưng chưa có test render component.
11. **Doanh thu quy gán (`ai_effectiveness`) là ước lượng**: `ai_recommendations` không có cột đơn hàng/cửa hàng/phiên, nên quy gán dựa trên sản phẩm + khoảng thời gian đơn mở. Nhãn `ATTRIBUTION_ESTIMATE` giữ nguyên; muốn quy gán chính xác cần nối với sổ ghi V010 (ACCEPTED theo cửa hàng, thu ngân, thời gian đơn) — đề xuất cho Sprint sau, cần thống nhất với Thái/Kiên.

---

## 12. Kết quả kiểm thử tự động

| Bộ kiểm thử | Pass | Ghi chú |
| --- | :---: | --- |
| `AiSingleFlightTest` | 4/4 | Gộp request, khóa độc lập, follower timeout, leader lỗi |
| `AiRecommendationRecordingTest` | 5/5 | Nguồn LLM/CACHE/RULE, lỗi ghi không hại POS, không ghi khi rỗng |
| `JdbcAiRecommendationRecorderTest` | 1/1 | Cột INSERT khớp danh sách GRANT |
| `StoreDashboardServiceTest` | 10/10 | Tỷ trọng 12,50 %; doanh thu 0 → `N/A`; 5/20 = 25 % `MEASURED`; sổ ghi không khả dụng → `N/A_EVENT_STORE_UNAVAILABLE`; không SHOWN → `N/A_NO_SHOWN_EVENTS`; ACCEPTED > SHOWN → `N/A_INCONSISTENT_COUNTS` không có tỷ lệ; chặn trước truy vấn khi thiếu quyền |
| `JdbcStoreDashboardDataAccessTest` | 3/3 | Cấu trúc `AI_SQL` (mô phỏng nhận theo `model_version LIKE 'mock-%'`) |
| `StoreDashboardControllerTest` | 2/2 | |
| `AiCrossSellServiceResilienceTest` / `AiCrossSellControllerTest` / `AiSprint2EvidenceTest` | 8 + 16 + 1 | Hồi quy bán kèm; `/status` trả `provider_mode` |
| `GeminiLiveAdapterTest` | 10/10 | Máy chủ giả trên loopback: key chỉ ở header; enum SKU = danh sách còn hàng; loại SKU bịa/trùng/lý do rỗng; 429 và JSON hỏng → ném lỗi (không lộ key); không có lựa chọn/không có danh mục → không gọi mạng; giới hạn lượt/phút; chặn HTTP ngoài loopback; bean chỉ tạo khi có key |
| `AiCrossSellLiveProviderTest` | 8/8 | Chế độ LIVE/MOCK/UNCONFIGURED; model thật nhận đúng danh sách còn hàng và vẫn qua kiểm giá; adapter mô phỏng không trả lời POS; model chậm bị cắt ở hạn request (< 2,9 s); thời gian đọc danh mục trừ vào thời gian chờ model; vượt quota → luật, không gọi; `/simulate` không tốn quota; trạng thái `DUPLICATE`/`UNTRACKED` |
| Frontend (`npm test`) | 118/118 | Gồm `dashboardView.test.js` (chỉ hiện tỷ lệ khi `MEASURED` và trong 0–100; ghi chú cho từng trạng thái) và `aiPosService.test.js` (gửi SHOWN/ACCEPTED kèm `recommendation_id`); `vite build` thành công |
| **Toàn bộ backend** (02/12/2026, `dev_vu`) | **485 PASS · 0 FAIL · 21 SKIPPED** (506 test) | 21 là test tích hợp/bằng chứng cần biến môi trường; `mvn verify` đóng gói jar thành công |
| **Đối soát PostgreSQL** | **45/45** | `ds4-ai-dashboard-reconciliation.json` (PG 16.15) |
| **Sổ ghi V009 + V010 trên PostgreSQL 16** | **23/23** + 33 hồi quy S4 + benchmark CI + 34 khôi phục | `ds4-ai-event-store-validation.json` |

---

## 13. Bàn giao và việc tiếp theo

| Người nhận | Việc |
| --- | --- |
| **Trần Trung Kiên** | **Duyệt V010 `sasms_bi`** (hàm `SECURITY DEFINER`, thu hồi INSERT/SELECT trực tiếp) và các thay đổi `runtime-roles.sql`, `validate_sprint4*.py`, `sprint4.yml`, `database/sprint4/*`, `package_sprint3_db.py`, `baseline_queries.json`; **thu hẹp quyền trong `scripts/provision_staging_e2e.sql`**; cân nhắc đưa `scripts/validate_ai_sprint34.py` vào CI; chính sách dọn `ai_recommendations` |
| **Vũ Duy Thái** | Review phần AI trên `dev_vu` (thiết kế PR #58 được giữ, Gemini thật gắn vào); bật `SASMS_FEATURES_AI_INTERACTIONS_ENABLED` và flag dashboard ở Staging; xác nhận POS tạo đơn DRAFT trước khi gọi bán kèm; thống nhất cách quy gán doanh thu chính xác (mục 11.11) |
| **Nguyễn Quang Huy** | Chấp nhận định nghĩa tỷ lệ chấp nhận (ACCEPTED = bấm thêm vào giỏ) và nhãn "ước lượng" cho doanh thu quy gán; chốt vai trò được xem dashboard; ký biên bản |
| **Phạm Đại Phát** | Retest `TC-AI-018` (`BUG-D73-01`) trên Staging có V010 (gồm gửi lặp → `DUPLICATE`, ACCEPTED trước SHOWN → 409); đưa các kịch bản mục 4a/6/8 vào D73/D79 và báo cáo E2E; ghi lỗi vào D80 |
| **Nguyễn Tiến Vũ** | PR `dev_vu` (sửa merge PR #59, V010, Gemini thật, 2 lỗi DB CI); chụp ảnh Dashboard khi có Staging; đo p95 Gemini đồng thời trên Staging; xin An/PO ghi nhận quyết định dùng gói miễn phí |

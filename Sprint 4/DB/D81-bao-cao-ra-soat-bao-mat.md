# D81 — Báo cáo rà soát bảo mật toàn diện (Sprint 4)

| Thuộc tính | Nội dung |
|---|---|
| **Đầu việc** | S4-13 — Hoàn tất rà soát bảo mật và xử lý lỗ hổng (12 giờ theo kế hoạch) |
| **Phụ trách chính** | Trần Trung Kiên — Architect / DBA |
| **Phối hợp hỗ trợ** | Vũ Duy Thái (Fullstack Lead), Nguyễn Tiến Vũ (Data / AI Lead) |
| **Kỳ báo cáo / Hạn** | Sprint 4; Hạn hoàn thành: **16/11/2026** |
| **Minh chứng đi kèm** | [evidence/security/summary.json](evidence/security/summary.json); log kiểm thử Backend & Frontend |
| **Kết quả snapshot** | **PASS trong phạm vi quét ngày 21/11/2026; chưa xác nhận trạng thái an ninh của mã nguồn/môi trường hiện tại** |
| **Ngày rà soát hồ sơ** | 04/12/2026 (UTC+7), không chạy lại scanner hoặc kiểm thử |

---

## 1. Căn cứ và Phạm vi rà soát

Thực hiện theo phân công S4-13, tài liệu tổng hợp kết quả quét đã lưu và các giới hạn cần xử lý trước phát hành. Lỗi nghiệp vụ P1/P2 trong Bug Log và mức độ CVE là hai thước đo khác nhau; kết quả quét dependency không đóng lỗi P1/P2.

Snapshot ngày 21/11/2026 từ [scripts/security_sprint4.py](../../scripts/security_sprint4.py) có phạm vi `APPLICATION_DEPENDENCIES_AND_LIMITED_SOURCE_SCAN`:
1. **Phụ thuộc ứng dụng Backend (Java / Spring Boot / Maven).**
2. **Phụ thuộc ứng dụng Frontend (React / Vite / NPM Graph).**
3. **Mã nguồn và tệp cấu hình (Secret & Sensitive Data Leakage).**
4. **ACL CSDL được đối chiếu riêng với source/evidence DB; không nằm trong kết luận quét dependency.**

Đây là kết quả lịch sử của dependency tree và file được quét tại thời điểm đó. Chưa có lần quét mới cho commit hiện tại trong đợt rà soát 04/12. Không bao gồm plugin Maven, JDK, OS/container/cloud, DAST, pentest, TLS/IdP/rate-limit hoặc chấp thuận Production.

---

## 2. Kết quả rà soát chi tiết

### 2.1 Quét phụ thuộc Backend (OSV-Scanner / Maven)
- **Công cụ:** OSV-Scanner phân tích cây phụ thuộc Maven đã phân giải hoàn chỉnh (Resolved Maven Dependency Tree gồm 91 packages, bao gồm cả test scope).
- **Kết quả rà soát:**
  ```json
  "backend": {
    "status": "PASS",
    "packages": 91,
    "counts": {
      "LOW": 0,
      "MODERATE": 0,
      "HIGH": 0,
      "CRITICAL": 0,
      "UNKNOWN": 0
    }
  }
  ```
- **Giới hạn:** 91 packages và các số 0 là kết quả của cây Maven snapshot đã lưu; không suy rộng thành không còn CVE ở toàn hệ thống hoặc mã nguồn hiện tại.

### 2.2 Quét phụ thuộc Frontend (NPM Audit)
- **Công cụ:** `npm audit --json` trên toàn bộ đồ thị `package-lock.json` của thư mục `frontend/`, bao gồm cả dependencies và devDependencies.
- **Kết quả rà soát:**
  ```json
  "frontend": {
    "status": "PASS",
    "exit_code": 0,
    "counts": {
      "info": 0, "low": 0, "moderate": 0, "high": 0, "critical": 0, "total": 0
    }
  }
  ```
- **Đánh giá snapshot:** npm audit không ghi nhận lỗ hổng trong lock graph được quét ngày 21/11; cần quét lại dependency hiện hành trước quyết định phát hành.

### 2.3 Quét rò rỉ mã bí mật (Limited Secret Scan)
- **Phạm vi:** Quét tự động **300 tệp tin** mã nguồn, cấu hình, migration và script trong kho lưu trữ repository.
- **Mẫu nhận diện (Patterns):**
  - Khóa riêng tư (`private_key`)
  - Mã truy cập GitHub (`github_token`)
  - Khóa truy cập AWS (`aws_access_key_id`)
  - Mã định danh dịch vụ SMS / LLM (`provider_token`)
- **Kết quả snapshot:** **0 phát hiện theo bốn mẫu (`matches: []`)**. Công cụ không quét entropy, lịch sử Git, file Office hay secret runtime, nên không chứng minh toàn repo/lịch sử không có secret.

### 2.4 Bảo mật và phân quyền CSDL (PostgreSQL Runtime ACL)
- **Quy tắc vận hành:** Backend dùng login thuộc nhóm `sasms_app` không có superuser; quyền owner/migration tách khỏi credential ứng dụng. Quyền thực tế của môi trường đích vẫn cần kiểm tra.
- **Snapshot V008 ngày 21/11:** [Restore evidence](evidence/restore/environment-summary.json) xác nhận so sánh ACL và `PUBLIC CONNECT` của DB phục hồi cô lập; không kiểm tra cloud/Production hiện tại. Hash `database/runtime-roles.sql` và validator restore hiện tại đã khác snapshot này.
- **Bổ sung V009/V010:** [V009](../../database/migrations/V009__ai_recommendation_events.sql) thêm bảng sự kiện; [V010](../../database/migrations/V010__ai_interaction_ledger.sql) thu hồi quyền đọc/ghi trực tiếp và mở ba hàm `sasms_bi` có kiểm tra quyền nghiệp vụ, actor/store/warehouse và `SET search_path`. [Evidence TV6 ngày 02/12](../AI/evidence/ds4-ai-event-store-validation.json) ghi các phép thử ledger/ACL local đạt.
- **Điểm cần kiểm tra trước phát hành:** [scripts/provision_staging_e2e.sql](../../scripts/provision_staging_e2e.sql) cấp SELECT và INSERT/UPDATE/DELETE trên mọi bảng `sasms`, có thể mở lại truy cập ledger. V009 còn cấp INSERT theo cột; cần kiểm cả quyền bảng, quyền cột, membership và đặc quyền kế thừa sau provision. Không dùng script này làm bằng chứng môi trường đã tuân thủ V010.

---

## 3. Bảng tổng hợp kết quả và Kết luận

| Lớp bảo mật | Tiêu chí đánh giá | Số lượng kiểm tra | Kết quả ghi nhận | Trạng thái |
|---|---|---|---|---|
| **Backend Dependencies** | CVE trong tree đã quét | 91 packages | 0 phát hiện | PASS snapshot 21/11 |
| **Frontend Dependencies** | Advisory trong lock graph | Đồ thị npm lock | 0 phát hiện | PASS snapshot 21/11 |
| **Source & Config Secrets** | Bốn mẫu token/key | 300 tệp | 0 phát hiện theo mẫu | PASS giới hạn 21/11 |
| **Database Access Control** | Đối soát ACL/membership môi trường đích | V008: 41 bảng; V010: 42 bảng | Có evidence local, còn kiểm tra provision/quyền cột | Chưa xác nhận Production |

**Kết luận của Architect / DBA:**
Hồ sơ có kết quả PASS của các phép quét giới hạn ngày 21/11 và evidence ACL local được dẫn riêng. Chưa đủ bằng chứng kết luận mã nguồn hiện tại hoặc Production sạch lỗ hổng; tiếp tục **NO-GO Production** theo D94 cho đến khi người có thẩm quyền chốt các điều kiện còn thiếu.

## 4. Xác nhận người lập/rà soát DB

**Người xác nhận: Trần Trung Kiên — TV2, Architect / DBA.**
**Ký ghi tên theo ủy quyền của TV2: Trần Trung Kiên.**
**Ngày: 04/12/2026 (UTC+7).** Xác nhận lập và rà soát phần hồ sơ DB theo evidence đã dẫn; không ký thay QA/PO/PM/Sponsor và không xác nhận đã quét lại hoặc đã phê duyệt Production.


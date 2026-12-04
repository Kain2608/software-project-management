# TV2 — Danh mục bàn giao và xác nhận hồ sơ kiến trúc/DB

| Thuộc tính | Nội dung |
|---|---|
| Dự án / nhóm | SASMS — Hệ thống Quản lý Siêu thị Điện máy Thông minh; Nhóm 5 |
| Người phụ trách | Trần Trung Kiên — TV2, Architect / DBA |
| Ngày rà soát và xác nhận | 04/12/2026 (UTC+7) |
| Nguồn tích hợp trước lần bổ sung | `c89a5734a7c47bc1b3e70935dd92b67217b22789` — [source trên GitHub](https://github.com/Kain2608/software-project-management/tree/c89a5734a7c47bc1b3e70935dd92b67217b22789) |
| Nhánh thực hiện | `DB`; phiên bản bổ sung được xác định bằng commit bàn giao thực tế |
| Phạm vi | Hồ sơ TV2 từ Tiền Sprint đến Sprint 4, truy vết phân công, đầu vào D95 và xác nhận của người lập |
| Quyết định hệ thống | **NO-GO Production** theo [D94 của PM](../PM/D94_Bien_Ban_Go_No_Go_SASMS.docx); [D131 DB](D131-ho-so-review-DB-M6.md) cung cấp phần đối chiếu kỹ thuật |

Đây là danh mục hồ sơ và xác nhận phần TV2. Ngày Sprint trong phân công là mốc kế hoạch lịch sử; ngày chạy log, ngày rà soát và ngày ký được đọc riêng. Các log kiểm chứng đang lưu chỉ chứng minh source hash, dữ liệu, công cụ và môi trường của chính lượt chạy đó. Lần bổ sung tài liệu này không tạo kết quả kiểm thử mới hoặc xác nhận đã triển khai Production.

## 1. Căn cứ phân công và phạm vi

Đã đối chiếu các bản phân công lưu tại [Tiền Sprint](../../Ti%E1%BB%81n%20Sprint/DB/inputs/phan-cong-tien-sprint.xlsx), [Sprint 0](../../Sprint%200/DB/inputs/phan-cong-sprint-0.xlsx), [Sprint 1](../../Sprint%201/DB/inputs/phan-cong-sprint-1.xlsx), [Sprint 2](../../Sprint%202/DB/inputs/phan-cong-sprint-2.csv), [Sprint 3](../../Sprint%203/DB/inputs/phan-cong-sprint-3.csv) và [Sprint 4](inputs/phan-cong-sprint-4.csv). TV2 có **18 đầu việc chính, 380 giờ dự kiến** trong các phân công này. Giờ dự kiến riêng TV2 không phải nhật ký giờ thực tế hoặc xác nhận chi phí đã phát sinh.

Bộ hồ sơ có đủ đường dẫn đầu ra chính trong bảng dưới. Việc có tài liệu, migration hoặc workflow chưa đồng nghĩa mọi tiêu chí triển khai, nhận bàn giao, nghiệm thu story và gate đã được các bên xác nhận.

## 2. Danh mục 18 đầu việc chính của TV2

| Giai đoạn / mã việc | Giờ dự kiến | Artifact bàn giao | Phạm vi đã có và điều kiện còn chờ |
|---|---:|---|---|
| Tiền Sprint / **KD-10** | 12 | [D21 thiết bị](../../Ti%E1%BB%81n%20Sprint/DB/D21-ke-hoach-mua-sam-thiet-bi.md), [dự toán D21](../../Ti%E1%BB%81n%20Sprint/DB/D21-du-toan-thiet-bi.xlsx), [D22 môi trường/CI/CD](../../Ti%E1%BB%81n%20Sprint/DB/D22-ke-hoach-moi-truong-va-CICD.md) | Có kế hoạch và evidence môi trường được dẫn; mua sắm, nhận thiết bị, cấp hạ tầng và phê duyệt ngân sách theo người có thẩm quyền. |
| Sprint 0 / **S0-17** | 48 | [D50 kiến trúc hệ thống](../../Sprint%200/DB/D50-kien-truc-he-thong.md) | Có thiết kế, ranh giới hệ thống và trách nhiệm dữ liệu; Dev Lead/PM xác nhận baseline riêng. |
| Sprint 0 / **S0-18** | 56 | [D51 thiết kế DB](../../Sprint%200/DB/D51-thiet-ke-co-so-du-lieu.md), [D57 lược đồ/kiểm thử](../../Sprint%200/DB/D57-luoc-do-va-kiem-thu.md), [từ điển S0](../../Sprint%200/DB/D51-tu-dien-du-lieu.md) | Snapshot S0 dựng lại 37 bảng, SQL/DBML/ERD và evidence theo phiên bản; BA/Sponsor phê duyệt nghiệp vụ/baseline riêng. |
| Sprint 0 / **S0-21** | 16 | [D54 bảo mật/phân quyền](../../Sprint%200/DB/D54-bao-mat-phan-quyen.md) | Có ma trận và đối chiếu role BA/V005; xác thực HTTP, cấu hình triển khai và ký nghiệm thu thuộc các phần phối hợp. |
| Sprint 1 / **S1-03** | 16 | [DS1 thiết kế/bàn giao DB](../../Sprint%201/DB/DS1-thiet-ke-va-ban-giao-DB.md), [migration](../../database/migrations) | Có schema danh mục/SKU và migration; snapshot Sprint 1 V001/V002 có 39 bảng, bằng chứng Staging cần đối chiếu riêng. |
| Sprint 1 / **S1-06** | 20 | [DS1](../../Sprint%201/DB/DS1-thiet-ke-va-ban-giao-DB.md), [D35 định danh](../../Sprint%201/DB/D35-hop-dong-quy-tac-dinh-danh.md) | Có ràng buộc/chống trùng và test hai phiên; hợp đồng Serial/IMEI hiện hành theo V003, cấu hình SKU và nghiệm thu ứng dụng theo BA/QA. |
| Sprint 1 / **S1-10** | 8 | [DS1 users/roles](../../Sprint%201/DB/DS1-thiet-ke-va-ban-giao-DB.md), [runtime roles S1](../../database/sprint1/runtime-roles.sql) | Có dữ liệu quyền và cơ chế DB; mapping role BA hiện hành theo V005, review JWT/session/endpoint thuộc Fullstack/QA. |
| Sprint 2 / **S2-03** | 24 | [DS2 khóa Serial](../../Sprint%202/DB/DS2-thiet-ke-va-ban-giao-DB.md), [SQL Sprint 2](../../database/sprint2/realtime_stock_and_locking.sql) | Có transaction/ACL và evidence hai kết nối; ca SQL riêng không thay demo hai máy POS hoặc browser E2E. |
| Sprint 2 / **S2-12** | 16 | [D22 môi trường Sprint 2](../../Sprint%202/DB/D22-ke-hoach-moi-truong-va-CICD-sprint2.md), [workflow Staging](../../.github/workflows/sprint2-staging.yml) | Có thiết kế, CI và readiness; hồ sơ lịch sử ghi `NOT_DEPLOYED`, cần log deploy/health thật để xác nhận môi trường tương ứng. |
| Sprint 2 / **S2-06** | 16 | [DS2 tồn kho real-time](../../Sprint%202/DB/DS2-thiet-ke-va-ban-giao-DB.md), [runbook DB S2](../../database/sprint2/README.md) | Có view/trạng thái tồn và kiểm delta khi commit; độ trễ hiển thị UI/API và nghiệm thu story cần QA/PO xác nhận. |
| Sprint 3 / **S3-08** | 16 | [DS3 SMS adapter](../../Sprint%203/DB/DS3-SMS-adapter-va-ban-giao.md), [manifest mã DB](../../Sprint%203/DB/code-manifest.json) | Có adapter/worker/outbox và kết quả MOCK theo lựa chọn bàn giao trước; hợp đồng/gói thử và nhận SMS thật vẫn là phần tích hợp riêng. |
| Sprint 3 / **S3-11** | 16 | [D81 bảo mật Sprint 3](../../Sprint%203/DB/D81-bao-cao-ra-soat-bao-mat.md) | Có phát hiện, sửa JWT và bằng chứng local; các mục mở về triển khai, quota/rate limit, kiểm thử Staging và QA giữ nguyên người xử lý. |
| Sprint 4 / **S4-04** | 20 | [DS4 tối ưu DB](DS4-thiet-ke-va-ban-giao-DB.md), [V008](../../database/migrations/V008__sprint4_query_optimization.sql) | Có index và số đo trước/sau trên dữ liệu thử; số đo SQL không thay số đo Dashboard toàn đường. |
| Sprint 4 / **S4-07** | 24 | [DS4 hiệu năng](DS4-thiet-ke-va-ban-giao-DB.md), [benchmark S4](../../database/evidence/sprint4/summary.json) | Có số đo lớp DB phục vụ QR/AI; tiêu chí QR/POS/AI toàn ứng dụng cần phép đo đúng NFR và QA xác nhận. |
| Sprint 4 / **S4-13** | 12 | [D81 bảo mật Sprint 4](D81-bao-cao-ra-soat-bao-mat.md), [summary scan](evidence/security/summary.json) | Có báo cáo quét ở snapshot được lưu; không suy thành chứng nhận an toàn toàn bộ source và hạ tầng hiện tại. |
| Sprint 4 / **S4-08** | 20 | [D91 cutover/rollback](D91-ke-hoach-cutover-va-rollback.md), [workflow cloud](../../.github/workflows/sprint4-cloud.yml), [release controller](../../infra/sprint4/release.py) | Có công cụ/pipeline triển khai; Production thành công phải có run/URL/health và phê duyệt phát hành tương ứng. |
| Sprint 4 / **S4-14** | 24 | [D90 release plan](D90-ke-hoach-phat-hanh.md), [D91 cutover/rollback](D91-ke-hoach-cutover-va-rollback.md), [restore summary](evidence/restore/environment-summary.json) | Có kế hoạch và diễn tập logical restore local; lịch phát hành cần Sponsor duyệt, PITR/RPO/RTO Production cần bằng chứng riêng. |
| Sprint 4 / **S4-17** | 16 | [D101 runbook/sao lưu/bảo trì](D101-tai-lieu-van-hanh-sao-luu-va-bao-tri.md) | Có hướng dẫn vận hành/backup/restore; người vận hành xác nhận cấu hình, quyền truy cập, lịch backup và diễn tập trên môi trường nhận. |

## 3. Đóng góp hỗ trợ và hồ sơ review

| Giai đoạn | Đầu vào hỗ trợ và hồ sơ đối chiếu |
|---|---|
| Tiền Sprint | [KD-02/KD-04/KD-09](../../Ti%E1%BB%81n%20Sprint/DB/KD-02-04-09-dong-gop-kien-truc-va-du-lieu.md), [D132 phần Kiên](../../Ti%E1%BB%81n%20Sprint/DB/D132-ho-so-kien-cho-cong-khoi-dong.md). |
| Sprint 0 | [Phụ lục bàn giao BA/API/AI/Dev](../../Sprint%200/DB/bo-sung/README.md), [D126 phần Kiên](../../Sprint%200/DB/D126-ho-so-review-M1.md). |
| Sprint 1 | Tám đầu việc hỗ trợ được liệt kê ở [README DB S1](../../Sprint%201/DB/README.md); [D127 phần DB](../../Sprint%201/DB/D127-ho-so-review-DB-M2.md) tách xác nhận TV2 khỏi review/nghiệm thu của các bên. |
| Sprint 2 | Hỗ trợ S2-08, S2-15, S2-14 theo [README DB S2](../../Sprint%202/DB/README.md); [D128 M3](../../Sprint%202/DB/D128-ho-so-review-DB-M3.md), [D129 M4](../../Sprint%202/DB/D129-ho-so-review-DB-M4.md) cung cấp phần kỹ thuật DB. |
| Sprint 3 | [DS3 hợp đồng DB](../../Sprint%203/DB/DS3-thiet-ke-va-ban-giao-DB.md) hỗ trợ S3-02/05/06/07; [S3-14 refinement](../../Sprint%203/DB/S3-14-dau-vao-refinement-sprint4.md). |
| Sprint 4 | Hỗ trợ S4-03/06/11/18 theo [README DB S4](README.md); [review kỹ thuật TV4](TV4-S4-REVIEW-APPROVAL-KIEN.md), [D131 phần DB cho M6](D131-ho-so-review-DB-M6.md). |

PM quản lý biên bản và quyết định gate chính thức. TV2 xác nhận hồ sơ do mình lập; QA xác nhận kết quả kiểm thử/đóng lỗi, PO xác nhận story/UAT, Sponsor và PM xác nhận phát hành theo thẩm quyền. D02/D18/D60/D93 và các hồ sơ do thành viên khác chủ trì không trở thành tài liệu thiếu của TV2 chỉ vì xuất hiện trong danh sách rà soát chung.

## 4. Phụ lục đầu vào DB cho biên bản bàn giao D95

Người chủ trì [D95](../Test/D95_Bien_Ban_Ban_Giao_He_Thong_SASMS.docx) dùng danh mục này để kiểm đếm và ghi xác nhận của bên nhận. Trạng thái **đã chuẩn bị bởi TV2** ở đây chưa thay cho chữ ký nhận bàn giao trong D95.

| Hạng mục | Đường dẫn/thông tin bàn giao | Trạng thái và việc bên nhận cần xác nhận |
|---|---|---|
| Repository và phiên bản | [Repository GitHub](https://github.com/Kain2608/software-project-management); baseline nguồn `c89a5734a7c47bc1b3e70935dd92b67217b22789`, bổ sung theo commit bàn giao thực tế của nhánh `DB` | TV2 đã lập danh mục; bên nhận ghi SHA cuối và quyền truy cập thực tế vào D95. |
| Mã DB và migration | [database](../../database), [migrations](../../database/migrations), [runner migration](../../scripts/migrate_db.py), [đối chiếu V010](../AI/evidence/ds4-ai-event-store-validation.json) | Có bộ nguồn hiện hành V010/42 bảng và bằng chứng local ngày 02/12/2026. Bên nhận kiểm ledger/checksum và migration đã áp dụng trên DB nhận. Snapshot S0 là 37 bảng, S1 V002 là 39 bảng, V005–V008 là 41 bảng; giữ riêng các snapshot này, không gán evidence V008 cho DB V010. |
| Thiết kế và hợp đồng | D50/D51/D54/D57, D35, DS1–DS4 và các runbook được liên kết trong mục 2 | TV2 đã chuẩn bị; bên nhận xác nhận đúng phiên bản sử dụng và các điều kiện mở còn phải xử lý. |
| Phân quyền và tài khoản | [runtime roles](../../database/runtime-roles.sql), các bản runtime roles theo Sprint; nhóm `sasms_app` và worker SMS tách nhau | Nhóm quyền `NOLOGIN` không phải credential đăng nhập. DBA/môi trường cấp user LOGIN và thông tin kết nối qua kênh bí mật được nhóm thống nhất; D95 chỉ ghi mã tham chiếu, người cấp/nhận và kết quả kiểm quyền. Chưa xác nhận đã cấp hoặc luân chuyển credential chỉ từ tài liệu này. |
| Sao lưu/khôi phục | [D91](D91-ke-hoach-cutover-va-rollback.md), [D101](D101-tai-lieu-van-hanh-sao-luu-va-bao-tri.md), [summary diễn tập](evidence/restore/environment-summary.json) | Có runbook và evidence local lịch sử; bên nhận cần vị trí backup thực tế, owner, retention, khả năng lấy bản sao và kết quả diễn tập trên môi trường nhận. |
| Bằng chứng DB | [S0](../../database/evidence/summary.json), [S1](../../database/evidence/sprint1/summary.json), [S2](../../database/evidence/sprint2/summary.json), [S3](../../database/evidence/sprint3/summary.json), [benchmark S4/V008](../../database/evidence/sprint4/summary.json), [event ledger/restore V010](../AI/evidence/ds4-ai-event-store-validation.json) | Bằng chứng AI/DB V010 ngày 02/12/2026 ghi 23 kiểm tra ledger và 34/34 kiểm tra restore local. TV2 dẫn artifact đúng snapshot; bên nhận kiểm source hash/ngày chạy/phạm vi, không coi đây là lượt retest mới ngày 04/12 hoặc kết quả restore Production. |
| Hạ tầng/CI/CD | [infra runbook](../../infra/README.md), [workflows](../../.github/workflows), [release controller](../../infra/sprint4/release.py) | Có mã/cấu hình; bên nhận kiểm môi trường được cấp, quyền điều khiển, run triển khai thật và health. |
| Đầu mối và điều kiện còn mở | TV2: Trần Trung Kiên — kiến trúc/DB; TV4: ứng dụng; TV3: QA; TV5: nghiệp vụ/PO; TV1: PM và điều phối phê duyệt | PM ghi kênh liên hệ, thời gian tiếp nhận và hạn xử lý đã được các bên xác nhận; trạng thái Production tiếp tục theo D94. |

## 5. Xác nhận hồ sơ của TV2

Trần Trung Kiên xác nhận đã rà soát danh mục, bổ sung phần xác nhận của người lập trên 20 hồ sơ DB trước Sprint 4 và bàn giao các đường dẫn trong phạm vi TV2 để nhóm kiểm đếm. Các hồ sơ này mang khối **“Xác nhận hồ sơ của TV2 — 04/12/2026”**; các bảng có nhiều người xác nhận được tách phần TV2 khỏi các bên còn chờ.

Xác nhận này áp dụng cho nội dung hồ sơ và phần đóng góp TV2. Kết quả kỹ thuật tiếp tục theo log gốc; các lỗi đang chờ QA verify, UAT, chữ ký người nhận và quyết định Go/No-Go do đúng người phụ trách xác nhận. Chữ ký ghi tên dưới đây được thực hiện theo ủy quyền của người dùng trong phiên làm việc ngày 04/12/2026, không mô phỏng chữ ký tay, chữ ký số hoặc sự kiện họp/nghiệm thu lịch sử.

**Chữ ký (ghi tên theo ủy quyền): Trần Trung Kiên**

**Vai trò:** TV2 — Architect / DBA, Nhóm 5.

**Ngày xác nhận:** 04/12/2026 (UTC+7).

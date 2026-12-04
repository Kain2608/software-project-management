# D127 — Hồ sơ phần DB cho review M2

| Thuộc tính | Nội dung |
|---|---|
| Phụ trách phần hồ sơ | Trần Trung Kiên — Architect / DBA |
| Sprint / mốc trong nguồn | Sprint 1, 27/09–10/10/2026; M2 dự kiến 10/10/2026 |
| Ngày chuẩn bị hồ sơ | 07/11/2026 |
| Rà soát tài liệu | 20/11/2026, nguồn `main` tại `6544a00`; ngày này không phải ngày chạy SQL hoặc ký M2 |
| Nhánh | `DB`; bản gốc `Kien` giữ provenance |
| Trạng thái | Hồ sơ kỹ thuật để review; chưa phải quyết định thông qua M2 của PM/PO |

## 1. Phạm vi và căn cứ

[Workbook Sprint 1](inputs/phan-cong-sprint-1.xlsx), sheet “Theo người” dòng 22–24, giao Kiên ba đầu việc chính S1-03/S1-06/S1-10; dòng 25 liệt kê tám đầu việc hỗ trợ. M2 trong sheet “Checklist”, dòng 17, yêu cầu Serial nhập chuẩn và QR dưới một giây. Bộ hồ sơ này tập hợp phần DB để người có thẩm quyền review cùng ứng dụng và kết quả QA.

## 2. Truy vết bằng chứng

| Yêu cầu / đầu việc | Artifact bàn giao | Bằng chứng kỹ thuật cần đối chiếu | Phần cần người khác xác nhận |
|---|---|---|---|
| S1-03 danh mục/SKU | [V001 catalog/IAM](../../database/migrations/V001__catalog_and_iam.sql), [DS1](DS1-thiet-ke-va-ban-giao-DB.md) | FK/UNIQUE/CHECK, chuẩn hóa SKU, revision, audit; upgrade giữ dữ liệu cũ | Review/CI đúng SHA sau merge và chạy Staging; Thái review API tích hợp |
| S1-06 Serial/IMEI | [Migrations](../../database/migrations), [D35 contract](D35-hop-dong-quy-tac-dinh-danh.md) | Chống trùng giữa phiên, trong lô; rollback nguyên tử; request key đúng payload | Huy/kho xác nhận định dạng hãng và mức đủ M2 |
| S1-10 users/roles | [V001](../../database/migrations/V001__catalog_and_iam.sql), [DS1 mục 4](DS1-thiet-ke-va-ban-giao-DB.md#4-usersroles--s1-10-và-hỗ-trợ-en-01) | Snapshot V002 có 9 mã role/17 permission; hiện hành V005 dùng chín role D34 và giữ alias legacy | Đối chiếu assignment/scope thực tế; Thái kiểm JWT/session/endpoint; không lấy mapping legacy làm phê duyệt D34 |
| Nâng cấp/retry | [migrate_db.py](../../scripts/migrate_db.py) | Ledger/checksum; apply lần hai no-op; thay file cũ bị từ chối; lỗi không commit dở | DBA/Dev Lead xác nhận quy trình phát hành |
| Kiểm chứng PostgreSQL | [validate_sprint1.py](../../scripts/validate_sprint1.py), [evidence](../../database/evidence/sprint1) | Phiên bản, lệnh, source hash và kết quả thực tế | QA review độc lập và tích hợp vào D75 |
| M2 toàn hệ thống | [DS1](DS1-thiet-ke-va-ban-giao-DB.md), ứng dụng/QA do chủ sở hữu cung cấp | DB hỗ trợ dữ liệu chính xác và lookup | NFR-01: p95 <1s từ decode thành công đến hiển thị, 100 lượt Chrome mobile/Wi-Fi ổn định, không gồm lấy nét; browser E2E và PO/PM ký gate |

Đường dẫn script không tự chứng minh đã chạy. Chỉ ghi đạt theo log thực tế cùng nguồn đã được hash. Lịch sử Git có merge PR #29 DB (`06423f0`) và PR #33 TV4 (`4f5df6f`); kết quả local không phải bằng chứng merge, và merge không phải bằng chứng deployment Staging hoặc ký nghiệm thu.

## 3. Phiếu kết quả thực tế

| Mục | Kết quả cần đối chiếu |
|---|---|
| PostgreSQL / môi trường | 16.16, container Linux riêng, database kiểm thử cô lập; phạm vi DB, không có claim HTTP/camera/provider |
| Hash nguồn và thời gian chạy | 17/11/2026; regression snapshot V002; timestamp UTC và SHA-256 tại [summary.json](../../database/evidence/sprint1/summary.json) |
| Regression baseline | 56 assertions ràng buộc/lifecycle và 7 assertions ACL đạt trước nâng cấp |
| Nạp mới và nâng cấp dữ liệu có sẵn | Đạt: dựng baseline rồi nâng cấp khi có dữ liệu; giữ 112 dòng của 37 bảng cũ, gồm thiết bị nhập trước upgrade |
| Chạy migration lần hai / checksum | Hai migration áp dụng; reapply no-op; checksum bị đổi bị từ chối; ca lỗi làm rollback toàn bộ DDL và ledger của các migration chờ |
| Catalog, revision, IAM và nhập lô | 76 assertions Sprint 1 đạt, gồm tạo/sửa/soft delete, stale revision, active actor và scope |
| Hai phiên cùng Serial / cùng IMEI | Mỗi ca dùng hai PO độc lập: một thành công, một lỗi `23505`; đúng một device/batch/RECEIVE/audit/outbox commit |
| Hai phiên cùng request key | Cả hai thành công và nhận cùng ID; đúng một device và một batch |
| Thu hồi quyền / đường gọi riêng | Grant `SALES`/`ai.use` đã thu hồi trước upgrade vẫn vắng; custom caller không còn gọi được hàm nhập cũ không kiểm quyền |
| Runtime, demo và fixtures | [Provision runtime](../../database/sprint1/runtime-roles.sql) và [demo DB](../../database/sprint1/demo.sql) đạt; dọn fixtures theo ID riêng, snapshot toàn bộ 39 bảng khớp trước test |
| Mô hình sinh | [Log parser lịch sử](../../database/evidence/sprint1/artifacts-validation.json) ghi 39 bảng/67 FK tại hash tương ứng; không chứng nhận lại các Markdown đã thay đổi |
| Merge / Staging / mobile QR | Nguồn đã có merge PR #29/#33; chưa có bằng chứng Staging, browser/camera E2E và PO ký trong hồ sơ DB |
| Người review dự án | TV2 xác nhận hồ sơ ngày 04/12/2026 bằng tên theo ủy quyền; Thái/Huy/QA/PM xác nhận riêng theo vai trò còn chờ |

[validation.log](../../database/evidence/sprint1/validation.log) lưu đầu ra thực tế tương ứng. Các kết quả do công cụ chạy không thay review độc lập hoặc chữ ký dự án. Helper/quyền trong hàm được áp dụng cho catalog và nhập kho của Sprint 1; các hàm POS kế thừa chưa được gia cố authorization trong increment này. Backend vẫn chịu trách nhiệm xác thực JWT và kiểm quyền/scope cho mọi endpoint.

## 4. Các điểm mở trước khi ký

| Mã | Nội dung cần chốt | Chủ sở hữu cần xác nhận |
|---|---|---|
| M2-DB01 | D34 đã có; đối chiếu AC chính thức với ứng dụng và QA, không suy toàn hệ thống từ test DB | Huy / PO |
| M2-DB02 | D35 BA đã có; V003 dùng generic/explicit SKU profile, multi-IMEI và Luhn; QA retest đúng source | Huy, đại diện kho, PM |
| M2-DB03 | D34 chốt chín role canonical; V005 giữ alias lịch sử, không tự cấp ADMIN quyền nghiệp vụ; API catalog cần scope phù hợp | Huy, Kiên, PM |
| M2-DB04 | Actor JWT phải được backend xác thực; không tin actor hoặc scope từ request body | Thái |
| M2-DB05 | Lưu review/CI đúng SHA sau merge; bổ sung deployment Staging và smoke test thực tế | Kiên, Thái, người quản trị môi trường |
| M2-DB06 | Test DB không thay báo cáo 35 case kho/QR, browser E2E hoặc phép đo NFR-01 từ decode đến hiển thị | Phát, Thái, Huy |
| M2-DB07 | Phương án scanner/printer, chứng từ mua và biên bản nhận thiết bị thuộc S1-14 | An |

## 5. Review và ký duyệt

| Nội dung | Người nhận / review | Trạng thái |
|---|---|---|
| Hồ sơ SQL, migration, integrity và evidence DB do TV2 lập | Trần Trung Kiên — TV2 | Đã xác nhận hồ sơ ngày 04/12/2026; chữ ký ghi tên theo ủy quyền ở cuối tài liệu |
| Review SQL/API và khả năng tích hợp | Vũ Duy Thái — TV4 | Chờ review riêng theo vai trò |
| D35 và quy tắc nghiệp vụ | Huy, đại diện kho | Nguồn BA đã có; chờ xác nhận cấu hình SKU, bản tích hợp và ký review |
| Test tích hợp và D75 | Phát, Thái | Chờ kiểm chứng ứng dụng |
| Nghiệm thu story và M2 | Huy / PO, PM và các vai trò theo phân công | Chưa có biên bản hoặc chữ ký cho bản này |

PM bổ sung ngày/hình thức review, người tham dự thực tế, phiên bản artifact, ý kiến, lỗi cần sửa, quyết định và chữ ký sau buổi review. Hồ sơ không tự ghi có cuộc họp, PO nghiệm thu hoặc M2 đã qua khi chưa có bằng chứng.


## Xác nhận hồ sơ của TV2 — 04/12/2026

Trần Trung Kiên xác nhận rà soát và bàn giao phần nội dung kiến trúc/DB của tài liệu này theo nguồn tích hợp `c89a5734a7c47bc1b3e70935dd92b67217b22789`. Các mốc kế hoạch, snapshot và kết quả kỹ thuật lịch sử tiếp tục áp dụng đúng ngày, phiên bản và giới hạn đã nêu; lượt xác nhận này không tạo kết quả kiểm thử mới.

Xác nhận của TV2 chỉ áp dụng cho hồ sơ do mình lập. Người nhận, Fullstack, BA/PO, QA, PM và Sponsor xác nhận riêng các phần thuộc trách nhiệm của họ; các điều kiện mở, quyết định gate và nghiệm thu hệ thống giữ nguyên theo bằng chứng. Danh mục bàn giao hiện tại đọc tại [hồ sơ tổng TV2](../../Sprint%204/DB/TV2-danh-muc-ban-giao-va-xac-nhan.md).

**Chữ ký (ghi tên theo ủy quyền): Trần Trung Kiên**

**Vai trò:** TV2 — Architect / DBA, Nhóm 5.

**Ngày xác nhận:** 04/12/2026 (UTC+7); ghi tên theo ủy quyền của người dùng trong phiên làm việc, không hồi tố chữ ký về kỳ Sprint.

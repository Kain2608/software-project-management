# D132 — Hồ sơ Kiên đóng góp cho Cổng khởi động

**Phân loại:** tập hồ sơ kỹ thuật để PM/Sponsor review. Đây chưa phải biên bản họp, quyết định cho phép triển khai hoặc kết luận Cổng khởi động đã thông qua.

| Thuộc tính | Nội dung |
|---|---|
| Người chuẩn bị phần Kiên | Trần Trung Kiên — Architect / DBA |
| Giai đoạn trong phân công | 05/09–18/09/2026; cổng dự kiến 18/09/2026 |
| Ngày chuẩn bị bản bổ sung | 07/11/2026 |
| Phiên bản / ngày rà soát | 1.1 — 20/11/2026; cập nhật truy vết evidence, không ghi thêm lượt test hoặc chữ ký |
| Nhánh nguồn bản gốc | `Kien`; phiên bản được review phải ghi commit thực tế, không suy theo tên nhánh cũ |
| Trạng thái ký | TV2 xác nhận hồ sơ ngày 04/12/2026 bằng tên theo ủy quyền; review của các bên và quyết định gate còn chờ |

## 1. Phạm vi review

[Workbook tiền Sprint](inputs/phan-cong-tien-sprint.xlsx), “Theo người” dòng 24–27, giao Kiên KD-10 và hỗ trợ KD-02/04/09. “Phân chia công việc” dòng 18 giao PM làm chính D132; Kiên cung cấp bằng chứng phần kiến trúc/dữ liệu, không thay PM tổ chức gate. Các đầu ra Charter, Scope, stakeholder, lịch/chi phí/nguồn lực/RACI/rủi ro thuộc người sở hữu ghi trong workbook.

## 2. Gói bằng chứng phần Kiên

| Hạng mục | Người review mở artifact | Điều kiện chấp nhận và trạng thái |
|---|---|---|
| KD-10 / D21 | [Kế hoạch mua sắm](D21-ke-hoach-mua-sam-thiet-bi.md) | Có nhu cầu/tiêu chí/nguồn ngân sách/kiểm nhận rõ; PM/Sponsor duyệt trước chi. Chưa suy ra có mua hoặc nhận thiết bị |
| KD-10 / D22 | [Môi trường và CI/CD](D22-ke-hoach-moi-truong-va-CICD.md) | Có sơ đồ, quyền/config, build/test/release, backup/restore và trách nhiệm; triển khai thực tế cần log tương ứng |
| Hỗ trợ KD-02 | [Mục Charter/phạm vi](KD-02-04-09-dong-gop-kien-truc-va-du-lieu.md#1-kd-02--nội-dung-kỹ-thuật-cho-charter-và-phạm-vi) | PM/Huy xác nhận ranh giới dữ liệu, NFR và phần còn thiếu trước baseline |
| Hỗ trợ KD-04 | [Mục khả thi](KD-02-04-09-dong-gop-kien-truc-va-du-lieu.md#2-kd-04--đánh-giá-khả-thi-và-đối-chiếu-business-case) | Hòa giải ngân sách 500 triệu/5.220h và mô hình Lean; không tạo kết quả ROI hoặc báo giá giả |
| Hỗ trợ KD-09 | [Mục CCB/PMP](KD-02-04-09-dong-gop-kien-truc-va-du-lieu.md#3-kd-09--đóng-góp-cho-ccb-và-pmp) | Có phiếu đánh giá dữ liệu/migration/quyền/khôi phục để gắn vào CR; PM quyết định theo thẩm quyền |
| Minh chứng kỹ thuật | [Evidence](evidence) | Đối chiếu commit, hash nguồn, thời gian và kết quả CI/diễn tập. Chỉ ghi đạt theo lần chạy thật |

## 3. Sổ kiểm chứng kỹ thuật

| Nội dung | Bằng chứng / giới hạn cần đối chiếu |
|---|---|
| CI baseline và Sprint 1 đã có | Commit `d28c95a`; run [42340988289](https://github.com/Kain2608/software-project-management/actions/runs/42340988289) và [42340988364](https://github.com/Kain2608/software-project-management/actions/runs/42340988364) hoàn thành thành công ngày 07/11/2026; snapshot API trong evidence cần ghi thời điểm lấy |
| Bản bổ sung tiền Sprint | [Snapshot GitHub CI](evidence/ci-runs.json) ghi đúng SHA và trạng thái từng workflow; đối chiếu mã được review với nguồn đã kiểm, không hồi tố run tháng 11 thành ngày tháng 9 |
| Backup/restore | [Summary](evidence/environment-summary.json), [log](evidence/environment-validation.log) hiện lưu lần **17/11/2026, 08:09:08–08:09:15 (UTC+7)**, PostgreSQL/clients **16.16**, **41 kiểm tra đạt**; đối chiếu hash nguồn trong summary với mã phát hành |
| Dữ liệu và quyền sau restore | **41 bảng nghiệp vụ / 5 migration** và ledger khớp; **285 cột, 243 constraints, 112 indexes, 24 routines, 10 triggers, 2 views và 71 mục ACL** được đối chiếu; target mới không có PUBLIC CONNECT |
| Hành vi và nhánh từ chối | Runtime replay trả UUID cũ/không nhân bản; chặn ghi đè archive, restore vào target đã có và archive sai checksum; dữ liệu nguồn không đổi, fixtures nguồn được dọn |
| Staging/Prod | Cần host, cấu hình secret/quyền, release log và kiểm nhận môi trường thật; CI/restore local không chứng minh triển khai remote |
| Thiết bị | Cần báo giá/đơn mua/biên bản nhận và test thực tế nếu được duyệt; D21 là kế hoạch, chưa thay các chứng từ này |
| NFR / gate | Số đo DB không chứng minh NFR-01 từ decode QR thành công tới hiển thị, API, SLA uptime hoặc PO ký nghiệm thu |

Ngày kiểm chứng tháng 11 không được đổi thành ngày 18/09/2026. Kết quả do công cụ thực thi không phải chữ ký của Kiên, PM hoặc Sponsor.

Bản trước dẫn đường dẫn summary/log này cho lần **07/11, PostgreSQL 16.15, 40 kiểm tra, 39 bảng**. Đường dẫn hiện lưu lần 17/11; số cũ chỉ là lịch sử và không được chứng minh bằng file hiện tại. Muốn đưa lần 07/11 vào hồ sơ review phải gắn đúng artifact/commit riêng. Các run CI ngày 07/11 ở bảng là bằng chứng độc lập, không đổi ngày để khớp diễn tập restore.

## 4. Các quyết định chờ trước khi đóng gate

| Mã | Điểm cần quyết định | Người sở hữu |
|---|---|---|
| KO-01 | Danh tính Sponsor và quyền ký; không dùng “Nguyễn Văn A” như danh tính đã xác minh | An / Sponsor |
| KO-02 | Danh mục mã D05/D06 thống nhất với nội dung Scope/Charter thực tế | An |
| KO-03 | Baseline 500 triệu VNĐ/5.220 giờ hay mô hình Lean $100–150/540 giờ; nguồn chi thiết bị riêng | An / Sponsor, Kiên và Vũ tư vấn phần liên quan |
| KO-04 | Phạm vi tiền Sprint tháng 9 so với cập nhật CR máy in tháng 10 và demo hiện tại | An / Huy / Thái |
| KO-05 | D21 thiết bị, phương án dùng lại/mượn/mua và trần ngân sách được duyệt | An / Sponsor; Kiên tư vấn tương thích |
| KO-06 | D22 host, owner vận hành, credential, backup ngoài máy, RPO/RTO và cửa sổ phát hành | Kiên / Thái / An / chủ hệ thống |
| KO-07 | FRS/quy tắc định danh, phạm vi quyền và kế hoạch E2E đủ cơ sở đóng baseline | Huy / Thái / Phát |
| KO-08 | Phân biệt Cổng khởi động 18/09 và M1 25/09; cập nhật lịch chính thức nếu cần | An |

## 5. Mẫu ghi nhận review và ký — chưa điền quyết định

| Thông tin cuộc review | Chờ người chủ trì ghi |
|---|---|
| Ngày/giờ, địa điểm/hình thức | Chưa ghi nhận |
| Người tham dự thực tế | Chờ xác nhận; không điền sẵn 6/6 thành viên |
| Phiên bản tài liệu/commit được review | Chờ xác nhận tại cuộc review |
| Ý kiến và điều kiện phải sửa | Chờ review |
| Quyết định cho D21/D22 | Chưa có quyết định ký duyệt bản mới |
| Quyết định Cổng khởi động | PM/Sponsor ghi trong biên bản chính thức |
| Người xử lý, hạn và bằng chứng đóng điều kiện | Chờ ghi theo quyết định thật |

| Phạm vi ký / xác nhận | Người dự kiến theo vai trò | Trạng thái |
|---|---|---|
| Nội dung hồ sơ thiết bị/môi trường/dữ liệu do TV2 lập | Trần Trung Kiên — TV2 | Đã xác nhận hồ sơ ngày 04/12/2026; chữ ký ghi tên theo ủy quyền ở cuối tài liệu |
| Khả năng tích hợp và kiểm nhận thực tế thiết bị/môi trường | Thái; các bên kiểm nhận thực tế | Chờ review/kiểm nhận; xác nhận hồ sơ của TV2 chưa chứng minh đã có thiết bị hoặc môi trường được nghiệm thu |
| Phạm vi và tiêu chí nghiệp vụ | Huy / PO | Chờ xác nhận |
| Kiểm nhận/test và hồ sơ chất lượng | Phát / QA | Chờ xác nhận |
| Tích hợp kế hoạch và trình gate | An / PM | Chờ review/ký |
| Cho phép triển khai và ngân sách | Sponsor có danh tính được xác minh | Chờ quyết định/ký |

PM đính kèm các Charter/Scope, lịch, chi phí, nguồn lực, RACI và rủi ro đã ký khi ban hành D132. Hồ sơ Kiên không tự thay thế các chữ ký đó hoặc tạo một sự kiện họp lịch sử.


## Xác nhận hồ sơ của TV2 — 04/12/2026

Trần Trung Kiên xác nhận rà soát và bàn giao phần nội dung kiến trúc/DB của tài liệu này theo nguồn tích hợp `c89a5734a7c47bc1b3e70935dd92b67217b22789`. Các mốc kế hoạch, snapshot và kết quả kỹ thuật lịch sử tiếp tục áp dụng đúng ngày, phiên bản và giới hạn đã nêu; lượt xác nhận này không tạo kết quả kiểm thử mới.

Xác nhận của TV2 chỉ áp dụng cho hồ sơ do mình lập. Người nhận, Fullstack, BA/PO, QA, PM và Sponsor xác nhận riêng các phần thuộc trách nhiệm của họ; các điều kiện mở, quyết định gate và nghiệm thu hệ thống giữ nguyên theo bằng chứng. Danh mục bàn giao hiện tại đọc tại [hồ sơ tổng TV2](../../Sprint%204/DB/TV2-danh-muc-ban-giao-va-xac-nhan.md).

**Chữ ký (ghi tên theo ủy quyền): Trần Trung Kiên**

**Vai trò:** TV2 — Architect / DBA, Nhóm 5.

**Ngày xác nhận:** 04/12/2026 (UTC+7); ghi tên theo ủy quyền của người dùng trong phiên làm việc, không hồi tố chữ ký về kỳ Sprint.

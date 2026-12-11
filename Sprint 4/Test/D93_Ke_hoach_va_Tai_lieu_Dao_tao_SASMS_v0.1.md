# D93 — Kế hoạch và tài liệu đào tạo người dùng SASMS

**Phiên bản 0.1 · 11/12/2026 · Đã lập kế hoạch, chờ duyệt và tổ chức**

Kế hoạch phục vụ bàn giao học phần. Đào tạo trên bản build đã kiểm tra và dữ liệu mẫu. Ngày, địa điểm, người hướng dẫn và người tham dự do PM/QA xác nhận trước buổi đào tạo.

## Chương trình dự kiến (75 phút)

| Thời lượng | Nội dung | Đầu ra thực hành |
|---|---|---|
| 10 phút | Giới thiệu phạm vi bản build, đăng nhập và phân quyền | Người học đăng nhập đúng vai trò và nhận diện chức năng được phép. |
| 15 phút | Danh mục sản phẩm và nhập kho | Chọn SKU, nhập Serial/IMEI hợp lệ, tra QR và đối chiếu trạng thái. |
| 20 phút | Bán POS và tra cứu tồn | Chọn đúng thiết bị, kiểm tra hóa đơn mẫu và so sánh tồn trước/sau. |
| 15 phút | Xử lý ngoại lệ | Nhận biết Serial trùng, mã QR không hợp lệ, lỗi in và trạng thái cần báo QA. |
| 15 phút | Bài thực hành, phản hồi và tổng kết | Nộp kết quả theo vai trò, ghi nhận lỗi và câu hỏi còn mở. |

## Phiếu thực hành theo vai trò

| Vai trò | Bài thực hành | Bằng chứng cần lưu |
|---|---|---|
| ADMIN | Kiểm tra tài khoản mẫu và quyền tương ứng. | Vai trò đã cấp và kết quả thử một thao tác ngoài quyền. |
| CATALOG_MANAGER | Tra cứu SKU, kiểm tra thông tin sản phẩm và thử dữ liệu trùng trên bản build cho phép. | SKU mẫu và kết quả xác thực. |
| WAREHOUSE_STAFF | Nhập thiết bị có Serial/IMEI mẫu, tra bằng QR và thử Serial trùng. | Mã phiếu, kết quả tra và thông báo lỗi. |
| CASHIER | Chọn đúng Serial trên POS, thực hành thanh toán theo chế độ đã duyệt và kiểm tra hóa đơn. | Mã đơn mẫu, Serial và trạng thái đơn/tồn. |
| SALES_STAFF | Tra cứu tồn theo cửa hàng và kiểm tra phạm vi xem. | Kết quả tra hợp lệ và một trường hợp ngoài phạm vi. |

Năm vai trò trên bám theo D92. Các vai trò điều phối, kỹ thuật viên, chăm sóc khách hàng và quản lý cửa hàng chỉ đưa vào buổi thực hành mở rộng sau khi QA/PO xác nhận môi trường, tính năng và dữ liệu đủ dùng.

## Hồ sơ cần thu sau buổi đào tạo

Ghi ngày và giờ, môi trường/build, người phụ trách, danh sách tham dự theo vai trò, kết quả từng bài thực hành và vấn đề còn mở. Người tổ chức và đại diện người học xác nhận hồ sơ sau buổi đào tạo.

| Hạng mục | Trạng thái |
|---|---|
| Kế hoạch và phiếu thực hành | Đã có bản 0.1 |
| Duyệt lịch và phạm vi đào tạo | Chờ PM/QA xác nhận |
| Tổ chức, danh sách tham dự và kết quả thực hành | Chưa ghi nhận |
| Xác nhận của người tổ chức và đại diện người học | Chờ xác nhận |

Tài liệu sử dụng gồm [D92 – Hướng dẫn sử dụng](D92_Huong_Dan_Su_Dung_SASMS_5_Vai_Tro.docx), [D101 – Runbook](../DB/D101-tai-lieu-van-hanh-sao-luu-va-bao-tri.md) và [D95 – Biên bản bàn giao](D95_Bien_Ban_Ban_Giao_He_Thong_SASMS.docx). Trạng thái phát hành theo [D94](../PM/D94_Bien_Ban_Go_No_Go_SASMS.docx).

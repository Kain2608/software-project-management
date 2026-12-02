import { AlertCircleIcon } from '../../shared/components/Icons.jsx'

export default function SerialImeiPanel() {
  return (
    <section className="inventory-page" aria-labelledby="serial-page-title">
      <div className="inventory-page__toolbar">
        <div>
          <h2 id="serial-page-title">Quản lý Serial / IMEI thiết bị</h2>
          <p className="inventory-page__timestamp">
            Việc chọn và khóa Serial khi bán hàng hiện được thực hiện trực tiếp trong bước thanh toán tại quầy POS.
          </p>
        </div>
      </div>

      <div className="sasms-banner sasms-banner--warn" role="status">
        <AlertCircleIcon size={17} />
        <span>
          Màn hình nhập kho Serial/IMEI độc lập chưa kích hoạt do chờ phân quyền Thủ kho và API danh sách phiếu nhập hàng. Vui lòng dùng “Quét QR &amp; Bảo hành” hoặc “Lịch sử thiết bị” để tra cứu thiết bị.
        </span>
      </div>
    </section>
  )
}

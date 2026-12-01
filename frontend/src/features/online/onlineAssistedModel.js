export const ONLINE_PAYMENT_METHODS = Object.freeze([
  { value: 'BANK_TRANSFER', label: 'Chuyển khoản ngân hàng (Sandbox)' },
  { value: 'CARD', label: 'Thẻ thanh toán nội địa / quốc tế (Sandbox)' },
])

export function canStaffAssistOnline(userRole) {
  return userRole === 'CASHIER'
}

export function canBrowseOnlineCatalog(userRole) {
  return (
    userRole === 'CASHIER' ||
    userRole === 'STORE_MANAGER' ||
    userRole === 'CUSTOMER_SERVICE' ||
    userRole === 'SALES_STAFF' ||
    userRole === 'SALES'
  )
}

export function resolveOnlineOrderModeCopy(userRole) {
  if (canStaffAssistOnline(userRole)) {
    return {
      modeBadge: 'Hỗ trợ đặt hàng trực tuyến tại quầy',
      detail:
        'Cổng khách hàng tự đặt hàng và đối tác thanh toán trực tuyến chưa kích hoạt. Thu ngân có thể lập đơn kênh trực tuyến (giữ hàng 30 phút) và mô phỏng thanh toán thử nghiệm cho khách hàng có sẵn.',
    }
  }
  return {
    modeBadge: 'Chế độ chỉ xem danh mục & tồn kho',
    detail:
      'Tài khoản hiện tại chỉ xem sản phẩm, tồn kho và thông số kỹ thuật. Chỉ Thu ngân được quyền lập đơn giữ hàng trực tuyến và xác nhận giao dịch.',
  }
}

export function computeCartTotals(cartItems = []) {
  return cartItems.reduce(
    (acc, item) => {
      const qty = Math.max(0, Number(item.quantity) || 0)
      const price = Math.max(0, Number(item.price) || 0)
      return {
        totalUnits: acc.totalUnits + qty,
        totalAmount: acc.totalAmount + qty * price,
      }
    },
    { totalUnits: 0, totalAmount: 0 },
  )
}

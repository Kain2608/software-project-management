export function classifyApiError(error, defaultMessage = 'Không thể tải dữ liệu từ máy chủ.') {
  if (error?.message === 'AUTHENTICATION_REQUIRED') {
    return { state: 'auth-required', message: 'Phiên đăng nhập không hợp lệ hoặc đã hết hạn.' }
  }
  const status = error?.response?.status
  const backendMessage = error?.response?.data?.message
  const code = error?.response?.data?.code

  if (status === 401) {
    return { state: 'auth-required', message: 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.' }
  }
  if (status === 403) {
    return {
      state: 'forbidden',
      message: 'Tài khoản hiện tại không có quyền thực hiện thao tác hoặc truy cập phạm vi cửa hàng này.',
    }
  }
  if (status === 404) {
    return { state: 'error', message: 'Không tìm thấy bản ghi yêu cầu hoặc phân hệ API chưa được bật.' }
  }
  if (status === 409) {
    if (code === 'SCHEDULE_CONFLICT') {
      return {
        state: 'error',
        message: 'Kỹ thuật viên đang có lịch trùng hoặc vi phạm khoảng đệm tối thiểu 30 phút giữa hai ca.',
      }
    }
    return {
      state: 'error',
      message: backendMessage && backendMessage !== 'Resource state does not allow this operation'
        ? backendMessage
        : 'Trạng thái dữ liệu hiện tại không cho phép thực hiện thao tác này (hoặc hết tồn kho khả dụng).',
    }
  }
  if (status === 422 || status === 400) {
    return {
      state: 'error',
      message: backendMessage || 'Dữ liệu gửi lên không hợp lệ hoặc chưa đáp ứng điều kiện nghiệp vụ.',
    }
  }
  return { state: 'error', message: defaultMessage }
}

export function authHeaders(accessToken, extraHeaders = {}) {
  if (typeof accessToken !== 'string' || !accessToken.trim()) {
    throw new Error('AUTHENTICATION_REQUIRED')
  }
  return {
    Authorization: `Bearer ${accessToken}`,
    ...extraHeaders,
  }
}

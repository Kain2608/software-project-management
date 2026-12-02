import { useEffect, useMemo, useRef, useState } from 'react'

import {
  classifyCheckoutError,
  classifyPosError,
  completeCashPayment,
  createDraftOrder,
  getReceipt,
  releaseDevice,
  reserveOrder,
  selectDevice,
} from './posApi.js'
import CrossSellWidget from './CrossSellWidget.jsx'
import PosCart from './PosCart.jsx'
import ReceiptPreview from './ReceiptPreview.jsx'
import {
  buildReceiptItemLookup,
  buildRequiredSerialSlots,
  countSerialProgress,
  findDuplicateLockedSerial,
  serialSlotKey,
} from './posCheckoutModel.js'
import { addCartItem, toCrossSellCartItems } from './posCartModel.js'
import {
  createLatestRequestGate,
  createPosContext,
  isRequestCurrentForContext,
  isSamePosContext,
  retainCartForContext,
} from './posCartContext.js'
import {
  AlertCircleIcon,
  AlertTriangleIcon,
  BarcodeIcon,
  CheckCircleIcon,
  CloseIcon,
  InfoIcon,
  PrinterIcon,
  ReceiptIcon,
  SearchIcon,
} from '../../shared/components/Icons.jsx'

function shortIdentifier(value) {
  if (typeof value !== 'string' || value.length < 16) return value ?? '—'
  return `${value.slice(0, 8)}…${value.slice(-6)}`
}

const vnd = new Intl.NumberFormat('vi-VN', {
  style: 'currency',
  currency: 'VND',
  maximumFractionDigits: 0,
})

const CHECKOUT_STEPS = [
  { id: 'draft', label: '1. Đơn nháp' },
  { id: 'device_selection', label: '2. Gán Serial' },
  { id: 'reserving', label: '3. Giữ hàng' },
  { id: 'payment', label: '4. Tiền mặt' },
  { id: 'completed', label: '5. Hóa đơn / QR' },
]

function stepRank(step) {
  if (step === 'draft') return 0
  if (step === 'device_selection') return 1
  if (step === 'reserving') return 2
  if (step === 'payment' || step === 'paying') return 3
  if (step === 'completed') return 4
  return -1
}

export default function PosPage({
  accessToken = null,
  storeId = null,
  warehouseId = null,
  userRole = null,
  cartItems: providedCartItems = null,
  onCartItemsChange = null,
}) {
  const [orderIdInput, setOrderIdInput] = useState('')
  const [receipt, setReceipt] = useState(null)
  const [receiptState, setReceiptState] = useState('idle')
  const [receiptMessage, setReceiptMessage] = useState('')
  const [localCartItems, setLocalCartItems] = useState([])
  const [cartMessage, setCartMessage] = useState('')
  const [catalogCache, setCatalogCache] = useState([])

  // Checkout modal and multi-step flow
  const [checkoutModalOpen, setCheckoutModalOpen] = useState(false)
  const [checkoutStep, setCheckoutStep] = useState('idle') // 'idle' | 'draft' | 'device_selection' | 'reserving' | 'payment' | 'paying' | 'completed' | 'error'
  const [draftOrder, setDraftOrder] = useState(null)
  const [reservedOrder, setReservedOrder] = useState(null)
  const [cashierConfirmed, setCashierConfirmed] = useState(false)
  const [receiptFetchError, setReceiptFetchError] = useState('')
  const [serialInputs, setSerialInputs] = useState({})
  const [deviceLocks, setDeviceLocks] = useState({})
  const [lockingSlots, setLockingSlots] = useState({})
  const [paidResult, setPaidResult] = useState(null)
  const [completedReceipt, setCompletedReceipt] = useState(null)
  const [checkoutError, setCheckoutError] = useState('')
  const [cashAmountInput, setCashAmountInput] = useState('')

  const authenticated = typeof accessToken === 'string' && accessToken.trim().length > 0
  const canCheckout = !userRole || userRole === 'CASHIER'
  const controlled = Array.isArray(providedCartItems) && typeof onCartItemsChange === 'function'
  const currentContext = createPosContext({ accessToken, storeId, warehouseId })
  const previousContext = useRef(currentContext)
  const latestContext = useRef(currentContext)
  const receiptContext = useRef(null)
  const receiptRequestGate = useRef(null)
  const checkoutInFlightRef = useRef(false)
  if (receiptRequestGate.current === null) receiptRequestGate.current = createLatestRequestGate()
  latestContext.current = currentContext

  const storedCartItems = controlled ? providedCartItems : localCartItems
  const cartItems = retainCartForContext(storedCartItems, previousContext.current, currentContext)
  const visibleReceipt = isSamePosContext(receiptContext.current, currentContext) ? receipt : null
  const crossSellCartItems = useMemo(() => toCrossSellCartItems(cartItems), [cartItems])

  const receiptItemLookup = useMemo(
    () => buildReceiptItemLookup(draftOrder?.items, cartItems, catalogCache),
    [draftOrder, cartItems, catalogCache],
  )

  const serialProgress = useMemo(
    () => countSerialProgress(draftOrder?.items || [], deviceLocks),
    [draftOrder, deviceLocks],
  )

  const requiredSerialSlots = useMemo(
    () => buildRequiredSerialSlots(draftOrder?.items || []),
    [draftOrder],
  )

  const anySlotBusy = useMemo(
    () => Object.values(lockingSlots).some(Boolean),
    [lockingSlots],
  )

  const isCriticalMutationInFlight =
    checkoutStep === 'draft' || checkoutStep === 'reserving' || checkoutStep === 'paying'

  useEffect(() => {
    if (isSamePosContext(previousContext.current, currentContext)) return
    previousContext.current = currentContext
    if (controlled) onCartItemsChange([])
    else setLocalCartItems([])
    receiptRequestGate.current.invalidate()
    receiptContext.current = null
    setCartMessage('Phiên, cửa hàng hoặc kho đã thay đổi. Giỏ hàng tạm thời đã được làm mới.')
    setReceipt(null)
    setReceiptState('idle')
    setReceiptMessage('')
    setCatalogCache([])
    if (checkoutModalOpen) {
      setCheckoutModalOpen(false)
      setCheckoutStep('idle')
      setDraftOrder(null)
      setReservedOrder(null)
      setDeviceLocks({})
      setSerialInputs({})
      setCheckoutError('')
    }
  }, [accessToken, storeId, warehouseId, controlled, onCartItemsChange])

  useEffect(() => () => receiptRequestGate.current.invalidate(), [])

  useEffect(() => {
    if (!checkoutModalOpen) return undefined
    const onKeyDown = (event) => {
      if (event.key === 'Escape' && !isCriticalMutationInFlight) {
        closeCheckout()
      }
    }
    window.addEventListener('keydown', onKeyDown)
    return () => window.removeEventListener('keydown', onKeyDown)
  }, [checkoutModalOpen, isCriticalMutationInFlight])

  function changeCart(nextItems) {
    if (controlled) onCartItemsChange?.(nextItems)
    else setLocalCartItems(nextItems)
  }

  function handleCatalogLoaded(products) {
    if (!Array.isArray(products) || products.length === 0) return
    setCatalogCache((prev) => {
      const merged = new Map(prev.map((p) => [p.productId.toLowerCase(), p]))
      for (const product of products) {
        if (product?.productId) merged.set(product.productId.toLowerCase(), product)
      }
      return Array.from(merged.values())
    })
  }

  function addVerifiedSuggestion(suggestion) {
    try {
      changeCart(addCartItem(cartItems, suggestion))
      setCartMessage(`Đã thêm "${suggestion.name}" vào giỏ hàng. Giá và tồn sẽ được kiểm tra lại khi tạo đơn.`)
      return true
    } catch {
      setCartMessage('Không thể thêm sản phẩm gợi ý vì dữ liệu không hợp lệ hoặc đã vượt tồn khả dụng.')
      return false
    }
  }

  async function startCheckout() {
    if (checkoutInFlightRef.current) return
    if (!canCheckout) {
      setCartMessage('Tài khoản hiện tại không có quyền tạo đơn và thu tiền tại quầy (dành cho Thu ngân).')
      return
    }
    if (!authenticated || !storeId || !warehouseId) {
      setCartMessage('Cần phiên đăng nhập, cửa hàng và kho bán hàng hợp lệ để tạo đơn.')
      return
    }
    if (cartItems.length === 0) {
      setCartMessage('Giỏ hàng đang trống.')
      return
    }

    checkoutInFlightRef.current = true
    setCheckoutModalOpen(true)
    setCheckoutStep('draft')
    setCheckoutError('')
    setDraftOrder(null)
    setReservedOrder(null)
    setCashierConfirmed(false)
    setReceiptFetchError('')
    setSerialInputs({})
    setDeviceLocks({})
    setLockingSlots({})
    setPaidResult(null)
    setCompletedReceipt(null)
    setCashAmountInput('')

    try {
      const idempotencyKey = typeof crypto !== 'undefined' && crypto.randomUUID ? crypto.randomUUID() : null
      const order = await createDraftOrder(
        {
          storeId,
          warehouseId,
          items: cartItems,
          idempotencyKey,
        },
        accessToken,
      )
      setDraftOrder(order)
      setCheckoutStep('device_selection')
    } catch (err) {
      const classified = classifyCheckoutError(err, 'draft')
      setCheckoutError(classified.message)
      setCheckoutStep('error')
    } finally {
      checkoutInFlightRef.current = false
    }
  }

  async function handleLockSerial(orderItemId, slotKey) {
    if (lockingSlots[slotKey] || deviceLocks[slotKey]) return
    const serial = serialInputs[slotKey]?.trim()
    if (!serial) {
      setCheckoutError('Vui lòng nhập số Serial / IMEI của thiết bị trước khi gán.')
      return
    }

    const duplicate = findDuplicateLockedSerial(serial, deviceLocks, slotKey)
    if (duplicate) {
      setCheckoutError(`Serial "${serial}" đã được gán cho một thiết bị khác trong đơn hàng này.`)
      return
    }

    setCheckoutError('')
    setLockingSlots((prev) => ({ ...prev, [slotKey]: true }))
    try {
      const targetOrderId = draftOrder.id || draftOrder.order_id
      const res = await selectDevice(
        {
          orderId: targetOrderId,
          orderItemId,
          storeId,
          serial,
        },
        accessToken,
      )
      setDeviceLocks((prev) => ({
        ...prev,
        [slotKey]: {
          deviceId: res.device_id,
          status: res.status || 'SELECTED',
          serial,
          orderItemId,
        },
      }))
    } catch (err) {
      const classified = classifyCheckoutError(err, 'device_selection')
      setCheckoutError(classified.message)
    } finally {
      setLockingSlots((prev) => ({ ...prev, [slotKey]: false }))
    }
  }

  async function handleReleaseSerial(slotKey) {
    const lock = deviceLocks[slotKey]
    if (!lock?.deviceId || lockingSlots[slotKey]) return
    setCheckoutError('')
    setLockingSlots((prev) => ({ ...prev, [slotKey]: true }))
    try {
      const targetOrderId = draftOrder.id || draftOrder.order_id
      await releaseDevice({ orderId: targetOrderId, deviceId: lock.deviceId }, accessToken)
      setDeviceLocks((prev) => {
        const next = { ...prev }
        delete next[slotKey]
        return next
      })
    } catch (err) {
      const classified = classifyCheckoutError(err, 'device_selection')
      setCheckoutError(classified.message)
    } finally {
      setLockingSlots((prev) => ({ ...prev, [slotKey]: false }))
    }
  }

  async function handleReserveOrder() {
    if (checkoutInFlightRef.current || anySlotBusy) return
    if (!serialProgress.complete) {
      setCheckoutError(
        `Cần gán đủ ${serialProgress.total} Serial/IMEI trước khi giữ hàng (hiện đã gán ${serialProgress.assigned}/${serialProgress.total}).`,
      )
      return
    }

    checkoutInFlightRef.current = true
    setCheckoutError('')
    setCheckoutStep('reserving')
    try {
      const targetOrderId = draftOrder.id || draftOrder.order_id
      const reserveResult = await reserveOrder(targetOrderId, accessToken)
      setReservedOrder(reserveResult)
      const authoritativeTotal = Number(reserveResult.total_amount) || 0
      setCashAmountInput(String(authoritativeTotal))
      setCashierConfirmed(false)
      setCheckoutStep('payment')
    } catch (err) {
      const classified = classifyCheckoutError(err, 'reserving')
      setCheckoutError(classified.message)
      setCheckoutStep('device_selection')
    } finally {
      checkoutInFlightRef.current = false
    }
  }

  const authoritativeAmount = Number(reservedOrder?.total_amount)
  const parsedCashAmount = Number(cashAmountInput)
  const isCashAmountValid =
    typeof cashAmountInput === 'string' &&
    cashAmountInput.trim() !== '' &&
    !Number.isNaN(parsedCashAmount) &&
    parsedCashAmount > 0 &&
    reservedOrder?.total_amount != null &&
    Math.abs(parsedCashAmount - authoritativeAmount) < 0.001

  async function handleCompleteCashPayment() {
    if (checkoutInFlightRef.current) return
    if (!isCashAmountValid || !cashierConfirmed) {
      setCheckoutError('Số tiền thu không khớp hoặc thu ngân chưa xác nhận đã kiểm đếm đủ tiền mặt.')
      return
    }
    checkoutInFlightRef.current = true
    setCheckoutError('')
    setCheckoutStep('paying')
    try {
      const targetOrderId = draftOrder.id || draftOrder.order_id
      const paid = await completeCashPayment({ orderId: targetOrderId, amount: parsedCashAmount }, accessToken)
      setPaidResult(paid)

      setReceiptFetchError('')
      try {
        const rcpt = await getReceipt(targetOrderId, accessToken)
        setCompletedReceipt(rcpt)
      } catch {
        setCompletedReceipt(null)
        setReceiptFetchError('Đã ghi nhận thanh toán thành công nhưng chưa tải được biên nhận. Vui lòng bấm "Tải lại biên nhận".')
      }

      changeCart([])
      setCheckoutStep('completed')
    } catch (err) {
      const classified = classifyCheckoutError(err, 'payment')
      setCheckoutError(classified.message)
      setCheckoutStep('payment')
    } finally {
      checkoutInFlightRef.current = false
    }
  }

  async function handleRetryFetchReceipt() {
    setReceiptFetchError('')
    const targetOrderId = draftOrder?.id || draftOrder?.order_id || paidResult?.order_id
    if (!targetOrderId) return
    try {
      const rcpt = await getReceipt(targetOrderId, accessToken)
      setCompletedReceipt(rcpt)
    } catch {
      setCompletedReceipt(null)
      setReceiptFetchError('Chưa thể tải biên nhận từ máy chủ. Vui lòng thử lại.')
    }
  }

  function closeCheckout() {
    if (isCriticalMutationInFlight) return
    setCheckoutModalOpen(false)
    setCheckoutStep('idle')
    setDraftOrder(null)
    setReservedOrder(null)
    setCashierConfirmed(false)
    setCheckoutError('')
    setReceiptFetchError('')
    setPaidResult(null)
    setCompletedReceipt(null)
    setDeviceLocks({})
    setSerialInputs({})
    setLockingSlots({})
  }

  async function loadReceipt(event) {
    event.preventDefault()
    receiptRequestGate.current.invalidate()
    receiptContext.current = null
    setReceipt(null)
    if (!authenticated) {
      setReceiptState('auth-required')
      setReceiptMessage('Cần phiên đăng nhập hợp lệ trước khi tra cứu hóa đơn.')
      return
    }
    const trimmedOrderId = orderIdInput.trim()
    if (!trimmedOrderId) {
      setReceiptState('error')
      setReceiptMessage('Vui lòng nhập mã UUID đơn hàng đã thanh toán.')
      return
    }
    const requestContext = createPosContext({ accessToken, storeId, warehouseId })
    const request = receiptRequestGate.current.start()
    setReceiptState('loading')
    setReceiptMessage('Đang tải biên nhận đơn hàng…')
    try {
      const loadedReceipt = await getReceipt(trimmedOrderId, accessToken, request.signal)
      if (!isRequestCurrentForContext(receiptRequestGate.current, request, requestContext, latestContext.current)) return
      receiptContext.current = requestContext
      setReceipt(loadedReceipt)
      setReceiptState('success')
      setReceiptMessage('Đã tải biên nhận bán hàng hợp lệ.')
    } catch (requestError) {
      if (!isRequestCurrentForContext(receiptRequestGate.current, request, requestContext, latestContext.current)) return
      const classified = classifyPosError(requestError)
      setReceiptState(classified.state)
      setReceiptMessage(classified.message)
    }
  }

  const currentRank = stepRank(checkoutStep)

  return (
    <section
      className={`pos-module${checkoutModalOpen ? ' pos-module--checkout-open' : ''}`}
      aria-labelledby="pos-title"
    >
      <h2 id="pos-title" className="sr-only">
        Không gian bán hàng tại quầy
      </h2>

      {!canCheckout && (
        <div className="sasms-banner sasms-banner--info pos-role-banner" role="status">
          <InfoIcon size={17} />
          <span>
            <strong>Chế độ xem — Quản lý cửa hàng:</strong> Bạn có thể tra cứu danh mục, tồn kho và hóa đơn đã thanh toán. Thao tác tạo đơn, giữ Serial và thu tiền mặt thuộc quyền Thu ngân.
          </span>
        </div>
      )}

      <PosCart
        accessToken={accessToken}
        storeId={storeId}
        warehouseId={warehouseId}
        items={cartItems}
        onItemsChange={changeCart}
        message={cartMessage}
        onMessageChange={setCartMessage}
        onCheckout={startCheckout}
        onCatalogLoaded={handleCatalogLoaded}
        canCheckout={canCheckout}
        checkoutDisabledReason="Vai trò Quản lý cửa hàng không có quyền thu ngân tại quầy."
      />

      <div className="pos-followup">
        <CrossSellWidget
          accessToken={accessToken}
          storeId={storeId}
          warehouseId={warehouseId}
          cartItems={crossSellCartItems}
          userRole={userRole}
          onReviewSuggestion={addVerifiedSuggestion}
        />

        <section className="pos-receipt-panel" aria-labelledby="pos-receipt-title">
          <div className="pos-receipt-panel__header">
            <ReceiptIcon size={18} />
            <div>
              <h3 id="pos-receipt-title" className="pos-receipt-panel__heading">
                Tra cứu &amp; In lại hóa đơn
              </h3>
              <p className="pos-receipt-panel__description">
                Nhập mã định danh đơn hàng đã thanh toán để xem lại biên nhận và mã QR bảo hành.
              </p>
            </div>
          </div>

          <form className="receipt-form" onSubmit={loadReceipt}>
            <div className="receipt-form__row">
              <label htmlFor="receipt-order-id" className="sr-only">
                Mã đơn hàng đã thanh toán
              </label>
              <input
                id="receipt-order-id"
                value={orderIdInput}
                onChange={(event) => setOrderIdInput(event.target.value)}
                placeholder="Nhập mã đơn hàng đã thanh toán…"
                required
              />
              <button type="submit" disabled={receiptState === 'loading'}>
                <SearchIcon size={15} />
                <span>{receiptState === 'loading' ? 'Đang tải…' : 'Tra cứu'}</span>
              </button>
            </div>
          </form>

          {receiptMessage && (
            <p className={`receipt-message receipt-message--${receiptState}`} role="status">
              {receiptMessage}
            </p>
          )}

          {visibleReceipt && (
            <div className="pos-receipt-preview-wrap">
              <ReceiptPreview
                receipt={visibleReceipt}
                itemLookup={receiptItemLookup}
                ariaLabel="Bản xem trước hóa đơn tra cứu"
              />
            </div>
          )}
        </section>
      </div>

      {checkoutModalOpen && (
        <div
          className="pos-checkout-backdrop"
          role="dialog"
          aria-modal="true"
          aria-labelledby="pos-checkout-title"
          onClick={(e) => {
            if (e.target === e.currentTarget && !isCriticalMutationInFlight) closeCheckout()
          }}
        >
          <div className="pos-checkout-dialog">
            <header className="pos-checkout-dialog__header">
              <div>
                <h3 id="pos-checkout-title">Thanh toán đơn hàng tại quầy</h3>
                <p>Xác nhận đơn hàng, gán Serial từng thiết bị, giữ hàng và thu tiền mặt.</p>
              </div>
              <button
                type="button"
                className="pos-checkout-dialog__close"
                onClick={closeCheckout}
                disabled={isCriticalMutationInFlight}
                aria-label="Đóng cửa sổ thanh toán"
                title={isCriticalMutationInFlight ? 'Đang xử lý giao dịch, vui lòng đợi…' : 'Đóng'}
              >
                <CloseIcon size={18} />
              </button>
            </header>

            <nav className="pos-checkout-steps" aria-label="Tiến trình thanh toán">
              {CHECKOUT_STEPS.map((stepObj, idx) => {
                const isDone = checkoutStep === 'completed'
                  ? idx < 4
                  : currentRank > idx
                const isActive = checkoutStep === 'completed'
                  ? idx === 4
                  : currentRank === idx
                return (
                  <span
                    key={stepObj.id}
                    className={`pos-checkout-step${isActive ? ' pos-checkout-step--active' : ''}${isDone ? ' pos-checkout-step--done' : ''}`}
                    aria-current={isActive ? 'step' : undefined}
                  >
                    {stepObj.label}
                  </span>
                )
              })}
            </nav>

            <div className="pos-checkout-dialog__body">
              {checkoutError && (
                <div className="sasms-banner sasms-banner--danger pos-checkout-notice-print-hide" role="alert">
                  <AlertCircleIcon size={17} />
                  <div>
                    <strong>Không thể thực hiện:</strong> {checkoutError}
                  </div>
                </div>
              )}

              {checkoutStep === 'draft' && (
                <div className="pos-checkout-loading">
                  <span className="pos-checkout-spinner" aria-hidden="true" />
                  <strong>Đang khởi tạo đơn hàng nháp…</strong>
                  <p>Hệ thống đang kiểm tra lại giá niêm yết và hiệu lực sản phẩm trong danh mục.</p>
                </div>
              )}

              {checkoutStep === 'device_selection' && draftOrder && (
                <>
                  <div className="pos-checkout-order-summary">
                    <div>
                      <small>Mã đơn hàng</small>
                      <strong>{draftOrder.code || shortIdentifier(draftOrder.id || draftOrder.order_id)}</strong>
                    </div>
                    <div>
                      <small>Tiến độ gán Serial</small>
                      <strong className={serialProgress.complete ? 'text-success' : ''}>
                        {serialProgress.assigned} / {serialProgress.total} thiết bị
                      </strong>
                    </div>
                    <div>
                      <small>Tổng tiền dự kiến</small>
                      <strong className="tabular-nums">{vnd.format(draftOrder.total_amount)}</strong>
                    </div>
                  </div>

                  <div className="pos-serial-section-head">
                    <div>
                      <h4>Gán Serial / IMEI thiết bị vật lý</h4>
                      <p>Nhập hoặc quét Serial cho từng thiết bị trong đơn, sau đó bấm “Gán Serial” trước khi giữ hàng.</p>
                    </div>
                    {serialProgress.complete ? (
                      <span className="sasms-badge sasms-badge--success">
                        <CheckCircleIcon size={13} /> Đã đủ thiết bị
                      </span>
                    ) : (
                      <span className="sasms-badge sasms-badge--warn">
                        Còn thiếu {serialProgress.total - serialProgress.assigned} Serial
                      </span>
                    )}
                  </div>

                  <div className="pos-serial-list">
                    {(draftOrder.items || []).map((item, idx) => {
                      const itemId = item.order_item_id || item.id || `item-${idx}`
                      const qty = Number.isInteger(item.quantity) && item.quantity > 0 ? item.quantity : 1
                      const itemSlots = Array.from({ length: qty }, (_, slotIndex) => ({
                        slotIndex,
                        slotKey: serialSlotKey(itemId, slotIndex),
                      }))

                      return (
                        <div key={itemId} className="pos-serial-item">
                          <div className="pos-serial-item__header">
                            <div>
                              <strong>{item.product_name || item.name || 'Sản phẩm chưa rõ tên'}</strong>
                              <small className="pos-serial-item__sku">
                                SKU: <code>{item.sku || '—'}</code> · Số lượng: {qty}
                              </small>
                            </div>
                            <span className="pos-serial-item__amount tabular-nums">
                              {vnd.format(item.line_total || item.unit_price * qty)}
                            </span>
                          </div>

                          <div className="pos-serial-slots">
                            {itemSlots.map(({ slotIndex, slotKey }) => {
                              const lock = deviceLocks[slotKey]
                              const slotBusy = Boolean(lockingSlots[slotKey])
                              return (
                                <div key={slotKey} className="pos-serial-slot">
                                  {qty > 1 && (
                                    <span className="pos-serial-slot__label">
                                      Thiết bị #{slotIndex + 1}/{qty}
                                    </span>
                                  )}
                                  <div className="pos-serial-item__controls">
                                    <div className="pos-serial-input-wrap">
                                      <BarcodeIcon size={16} />
                                      <input
                                        type="text"
                                        aria-label={`Serial cho ${item.product_name || item.sku} thiết bị ${slotIndex + 1}`}
                                        placeholder="Nhập hoặc quét Serial / IMEI trên thiết bị…"
                                        value={serialInputs[slotKey] || ''}
                                        onChange={(e) => {
                                          const val = e.target.value
                                          setSerialInputs((prev) => ({ ...prev, [slotKey]: val }))
                                        }}
                                        onKeyDown={(e) => {
                                          if (e.key === 'Enter' && !lock && !slotBusy) {
                                            e.preventDefault()
                                            void handleLockSerial(itemId, slotKey)
                                          }
                                        }}
                                        disabled={Boolean(lock) || slotBusy}
                                      />
                                    </div>
                                    {lock ? (
                                      <>
                                        <span className="sasms-badge sasms-badge--success">
                                          <CheckCircleIcon size={13} /> Đã khóa ({lock.serial})
                                        </span>
                                        <button
                                          type="button"
                                          className="pos-checkout-btn-ghost"
                                          onClick={() => handleReleaseSerial(slotKey)}
                                          disabled={slotBusy}
                                        >
                                          {slotBusy ? 'Đang gỡ…' : 'Đổi Serial'}
                                        </button>
                                      </>
                                    ) : (
                                      <button
                                        type="button"
                                        className="pos-checkout-btn-secondary"
                                        onClick={() => handleLockSerial(itemId, slotKey)}
                                        disabled={slotBusy}
                                      >
                                        {slotBusy ? 'Đang kiểm tra…' : 'Gán Serial'}
                                      </button>
                                    )}
                                  </div>
                                </div>
                              )
                            })}
                          </div>
                        </div>
                      )
                    })}
                  </div>
                </>
              )}

              {checkoutStep === 'reserving' && (
                <div className="pos-checkout-loading">
                  <span className="pos-checkout-spinner" aria-hidden="true" />
                  <strong>Đang giữ hàng và khóa thiết bị…</strong>
                  <p>Hệ thống đang xác nhận giữ tồn kho 10 phút và tính tổng tiền chính thức.</p>
                </div>
              )}

              {['payment', 'paying'].includes(checkoutStep) && (draftOrder || reservedOrder) && (
                <>
                  <div className="pos-checkout-order-summary">
                    <div>
                      <small>Đơn hàng đã giữ (10 phút)</small>
                      <strong>{draftOrder?.code || shortIdentifier(reservedOrder?.order_id)}</strong>
                    </div>
                    <div>
                      <small>Số thiết bị đã giữ</small>
                      <strong>{requiredSerialSlots.length} thiết bị</strong>
                    </div>
                    <div>
                      <small>Số tiền cần thu</small>
                      <strong className="pos-checkout-amount-due tabular-nums">
                        {vnd.format(authoritativeAmount || 0)}
                      </strong>
                    </div>
                  </div>

                  <div className="pos-reserved-devices-summary">
                    <h5>Danh sách thiết bị đã khóa giữ</h5>
                    <ul>
                      {requiredSerialSlots.map((slot) => {
                        const lock = deviceLocks[slot.key]
                        return (
                          <li key={slot.key}>
                            <span>
                              <strong>{slot.productName}</strong>{' '}
                              <small>({slot.sku})</small>
                            </span>
                            <code>{lock?.serial || '—'}</code>
                          </li>
                        )
                      })}
                    </ul>
                  </div>

                  <div className="pos-cash-confirm">
                    <div className="pos-cash-confirm__head">
                      <h4>Xác nhận thanh toán tiền mặt</h4>
                      <span className="sasms-badge sasms-badge--info">Thu ngân đối soát trực tiếp</span>
                    </div>
                    <p>
                      Số tiền thu thực tế phải khớp chính xác tổng giá trị đơn hàng đã giữ:{' '}
                      <strong className="tabular-nums">{vnd.format(authoritativeAmount || 0)}</strong>.
                    </p>
                    <label className="pos-cash-confirm__amount-field">
                      <span>Số tiền mặt thu từ khách (VNĐ)</span>
                      <input
                        type="number"
                        inputMode="numeric"
                        value={cashAmountInput}
                        onChange={(e) => {
                          setCashAmountInput(e.target.value)
                          setCashierConfirmed(false)
                        }}
                        placeholder="Nhập chính xác số tiền cần thu"
                        disabled={checkoutStep === 'paying'}
                      />
                    </label>
                    {!isCashAmountValid && cashAmountInput.trim() !== '' && (
                      <p className="pos-cash-confirm__mismatch" role="alert">
                        <AlertTriangleIcon size={15} />
                        <span>
                          Số tiền nhập chưa khớp với tổng tiền chính thức ({vnd.format(authoritativeAmount || 0)}).
                        </span>
                      </p>
                    )}
                    <label
                      className={`pos-cash-confirm__checkbox-label${!isCashAmountValid ? ' pos-cash-confirm__checkbox-label--disabled' : ''}`}
                    >
                      <input
                        type="checkbox"
                        checked={cashierConfirmed}
                        onChange={(e) => setCashierConfirmed(e.target.checked)}
                        disabled={!isCashAmountValid || checkoutStep === 'paying'}
                      />
                      <span>
                        Tôi xác nhận đã kiểm đếm và nhận đủ{' '}
                        <strong className="tabular-nums">{vnd.format(authoritativeAmount || 0)}</strong>{' '}
                        tiền mặt từ khách hàng.
                      </span>
                    </label>
                  </div>
                </>
              )}

              {checkoutStep === 'completed' && paidResult && (
                <>
                  <div className="sasms-banner sasms-banner--success pos-checkout-notice-print-hide" role="status">
                    <CheckCircleIcon size={18} />
                    <div>
                      <strong>Thanh toán hoàn tất!</strong> Đơn hàng đã thanh toán thành công và thiết bị đã ghi nhận xuất bán.
                    </div>
                  </div>

                  {receiptFetchError && (
                    <div className="sasms-banner sasms-banner--danger pos-checkout-notice-print-hide" role="alert">
                      <AlertCircleIcon size={18} />
                      <div style={{ display: 'grid', gap: 8 }}>
                        <span>{receiptFetchError}</span>
                        <button
                          type="button"
                          className="pos-checkout-btn-secondary"
                          onClick={handleRetryFetchReceipt}
                          style={{ justifySelf: 'start' }}
                        >
                          Tải lại biên nhận
                        </button>
                      </div>
                    </div>
                  )}

                  {completedReceipt && (
                    <ReceiptPreview
                      receipt={completedReceipt}
                      orderCode={draftOrder?.code}
                      invoiceNumber={paidResult.invoice_number}
                      paymentMethod={paidResult.payment_method || 'CASH'}
                      paidAt={paidResult.paid_at || paidResult.captured_at}
                      itemLookup={receiptItemLookup}
                      showPrintButton={false}
                      ariaLabel="Biên nhận bán hàng đã thanh toán"
                    />
                  )}
                </>
              )}
            </div>

            <footer className="pos-checkout-dialog__footer">
              {checkoutStep === 'device_selection' && (
                <>
                  <button
                    type="button"
                    className="pos-checkout-btn-secondary"
                    onClick={closeCheckout}
                    disabled={anySlotBusy}
                  >
                    Hủy bỏ
                  </button>
                  <button
                    type="button"
                    className="pos-checkout-btn-primary"
                    onClick={handleReserveOrder}
                    disabled={!serialProgress.complete || anySlotBusy}
                    title={
                      serialProgress.complete
                        ? 'Khóa giữ thiết bị trong 10 phút'
                        : `Cần gán đủ ${serialProgress.total} thiết bị trước khi giữ hàng`
                    }
                  >
                    Xác nhận giữ hàng ({serialProgress.assigned}/{serialProgress.total})
                  </button>
                </>
              )}

              {checkoutStep === 'payment' && (
                <>
                  <button
                    type="button"
                    className="pos-checkout-btn-secondary"
                    onClick={closeCheckout}
                    title="Đơn hàng đang được giữ trong 10 phút; đóng cửa sổ để giữ nguyên giỏ hoặc tạo giao dịch khác"
                  >
                    Đóng (giữ trạng thái đơn)
                  </button>
                  <button
                    type="button"
                    className="pos-checkout-btn-primary"
                    onClick={handleCompleteCashPayment}
                    disabled={!isCashAmountValid || !cashierConfirmed}
                  >
                    Xác nhận thu tiền &amp; Hoàn tất
                  </button>
                </>
              )}

              {checkoutStep === 'paying' && (
                <button type="button" className="pos-checkout-btn-primary" disabled>
                  Đang ghi nhận thanh toán…
                </button>
              )}

              {checkoutStep === 'completed' && (
                <>
                  {completedReceipt && (
                    <button
                      type="button"
                      className="pos-checkout-btn-secondary"
                      onClick={() => window.print()}
                    >
                      <PrinterIcon size={15} />
                      <span>In hóa đơn (80mm)</span>
                    </button>
                  )}
                  <button type="button" className="pos-checkout-btn-primary" onClick={closeCheckout}>
                    Tạo đơn hàng mới
                  </button>
                </>
              )}

              {checkoutStep === 'error' && (
                <button type="button" className="pos-checkout-btn-primary" onClick={closeCheckout}>
                  Đóng
                </button>
              )}
            </footer>
          </div>
        </div>
      )}
    </section>
  )
}

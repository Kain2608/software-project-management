import { useEffect, useMemo, useRef, useState } from 'react'

import { browseCatalogForPos, classifyCartApiError } from './posCartApi.js'
import {
  MAX_CART_QUANTITY,
  addCartItem,
  calculateCartTotal,
  removeCartItem,
  updateCartItemQuantity,
} from './posCartModel.js'
import {
  createLatestRequestGate,
  createPosContext,
  isSamePosContext,
  shouldInvalidateCartForApiState,
} from './posCartContext.js'
import {
  AlertCircleIcon,
  BarcodeIcon,
  CloseIcon,
  MinusIcon,
  PlusIcon,
  RefreshIcon,
  SearchIcon,
  ShoppingBagIconFallback,
  TrashIcon,
} from './PosInlineIconHelpers.jsx'
import { ProductCategoryArtwork } from '../../shared/components/ProductArtwork.jsx'
import './posCart.css'

const vnd = new Intl.NumberFormat('vi-VN', {
  style: 'currency',
  currency: 'VND',
  maximumFractionDigits: 0,
})

function cartMessage(error) {
  if (error?.message === 'OUT_OF_STOCK') return 'Sản phẩm hiện không còn tồn khả dụng tại kho này.'
  if (error?.message === 'QUANTITY_EXCEEDS_STOCK') return 'Số lượng vượt tồn khả dụng tại kho hoặc giới hạn tối đa 99 sản phẩm.'
  return 'Không thể cập nhật giỏ hàng với dữ liệu hiện tại.'
}

function stockBadgeInfo(quantity) {
  if (quantity <= 0) return { label: 'Hết hàng', tone: 'danger' }
  if (quantity <= 2) return { label: `Còn ${quantity} · Sắp hết`, tone: 'warn' }
  return { label: `Còn ${quantity} chiếc`, tone: 'success' }
}

export default function PosCart({
  accessToken,
  storeId,
  warehouseId,
  items,
  onItemsChange,
  message,
  onMessageChange,
  onCheckout,
  onCatalogLoaded,
  canCheckout = true,
  checkoutDisabledReason = '',
}) {
  const [query, setQuery] = useState('')
  const [stockFilter, setStockFilter] = useState('all') // 'all' | 'in-stock' | 'out-of-stock'
  const [results, setResults] = useState([])
  const [searchState, setSearchState] = useState('idle')
  const requestGate = useRef(null)
  const resultsContext = useRef(null)
  if (requestGate.current === null) requestGate.current = createLatestRequestGate()

  const authenticated = typeof accessToken === 'string' && accessToken.trim().length > 0
  const hasWarehouse = typeof warehouseId === 'string' && warehouseId.length > 0
  const ready = authenticated && hasWarehouse && typeof storeId === 'string' && storeId.length > 0
  const total = calculateCartTotal(items)
  const totalUnits = items.reduce((sum, item) => sum + item.quantity, 0)
  const currentSearchContext = createPosContext({ accessToken, storeId, warehouseId })
  const latestSearchContext = useRef(currentSearchContext)
  const previousSearchContext = useRef(currentSearchContext)
  latestSearchContext.current = currentSearchContext
  const visibleResults = isSamePosContext(resultsContext.current, currentSearchContext) ? results : []

  async function runCatalogLoad(searchQuery, { silentEmptyMessage = false } = {}) {
    if (!ready) {
      setSearchState('auth-required')
      onMessageChange('Cần đăng nhập và chọn đúng kho bán hàng trước khi tra cứu sản phẩm.')
      return
    }
    const requestContext = createPosContext({ accessToken, storeId, warehouseId })
    const request = requestGate.current.start()
    setSearchState('loading')
    try {
      const products = await browseCatalogForPos({
        query: searchQuery,
        accessToken,
        storeId,
        warehouseId,
        signal: request.signal,
      })
      if (!requestGate.current.isCurrent(request) || !isSamePosContext(requestContext, latestSearchContext.current)) {
        return
      }
      resultsContext.current = requestContext
      setResults(products)
      onCatalogLoaded?.(products)
      setSearchState(products.length ? 'success' : 'empty')
      if (!silentEmptyMessage || products.length === 0) {
        onMessageChange(
          products.length
            ? `Hiển thị ${products.length} sản phẩm trong danh mục cửa hàng.`
            : 'Không tìm thấy sản phẩm phù hợp với từ khóa đã nhập.',
        )
      }
    } catch (error) {
      if (!requestGate.current.isCurrent(request)) return
      const classified = classifyCartApiError(error)
      resultsContext.current = null
      setResults([])
      setSearchState(classified.state)
      onMessageChange(classified.message)
      if (shouldInvalidateCartForApiState(classified.state)) onItemsChange([])
    }
  }

  useEffect(() => {
    const contextChanged = !isSamePosContext(previousSearchContext.current, currentSearchContext)
    previousSearchContext.current = currentSearchContext
    requestGate.current.invalidate()
    resultsContext.current = null
    setResults([])
    setQuery('')
    setStockFilter('all')
    if (!ready) {
      setSearchState('auth-required')
      if (contextChanged) {
        onMessageChange('Cần đăng nhập và chọn đúng kho bán hàng trước khi tìm sản phẩm.')
      }
      return
    }
    if (contextChanged) {
      onMessageChange('Phiên hoặc phạm vi cửa hàng đã thay đổi. Đang tải lại danh mục hiện tại…')
    }
    void runCatalogLoad('', { silentEmptyMessage: true })
  }, [accessToken, storeId, warehouseId, ready])

  useEffect(() => () => requestGate.current.invalidate(), [])

  const cartQuantityByProduct = useMemo(() => {
    const map = new Map()
    for (const item of items) {
      map.set(item.productId, item.quantity)
    }
    return map
  }, [items])

  const filteredResults = useMemo(() => {
    if (stockFilter === 'in-stock') return visibleResults.filter((p) => p.availableQuantity > 0)
    if (stockFilter === 'out-of-stock') return visibleResults.filter((p) => p.availableQuantity <= 0)
    return visibleResults
  }, [visibleResults, stockFilter])

  const inStockCount = useMemo(
    () => visibleResults.filter((p) => p.availableQuantity > 0).length,
    [visibleResults],
  )
  const outOfStockCount = visibleResults.length - inStockCount

  function search(event) {
    event.preventDefault()
    void runCatalogLoad(query)
  }

  function clearSearch() {
    setQuery('')
    setStockFilter('all')
    void runCatalogLoad('')
  }

  function add(product) {
    try {
      onItemsChange(addCartItem(items, product))
      onMessageChange(`Đã thêm "${product.name}" vào giỏ hàng.`)
    } catch (error) {
      onMessageChange(cartMessage(error))
    }
  }

  function update(productId, nextQty) {
    if (!Number.isFinite(nextQty)) return
    if (nextQty <= 0) {
      onItemsChange(removeCartItem(items, productId))
      onMessageChange('Đã xóa sản phẩm khỏi giỏ hàng.')
      return
    }
    try {
      onItemsChange(updateCartItemQuantity(items, productId, nextQty))
      onMessageChange('Đã cập nhật số lượng trong giỏ hàng.')
    } catch (error) {
      onMessageChange(cartMessage(error))
    }
  }

  return (
    <section className="pos-cart" aria-labelledby="pos-cart-title">
      <div className="pos-cart__products">
        <div className="pos-cart__heading">
          <div>
            <h3 id="pos-cart-title">Danh mục sản phẩm tại kho</h3>
            <p>Tìm nhanh theo tên thiết bị hoặc mã SKU, kiểm tra tồn khả dụng trước khi thêm vào giỏ.</p>
          </div>
          {ready && (
            <button
              type="button"
              className="pos-cart__refresh-btn"
              onClick={() => runCatalogLoad(query)}
              disabled={searchState === 'loading'}
              title="Làm mới danh mục và số lượng tồn kho"
            >
              <RefreshIcon size={15} />
              <span>Làm mới tồn</span>
            </button>
          )}
        </div>

        {!ready && (
          <div className="sasms-banner sasms-banner--warn pos-cart__auth-banner" role="status">
            <AlertCircleIcon size={17} />
            <span>Chưa có phiên đăng nhập và kho bán hàng hợp lệ. Tra cứu danh mục và tồn kho đang được khóa an toàn.</span>
          </div>
        )}

        <form className="pos-cart__search" onSubmit={search} role="search">
          <div className="pos-cart__search-field">
            <label htmlFor="pos-product-query" className="sr-only">
              Tìm tên sản phẩm hoặc SKU
            </label>
            <SearchIcon size={18} className="pos-cart__search-icon" />
            <input
              id="pos-product-query"
              type="search"
              value={query}
              onChange={(event) => setQuery(event.target.value)}
              placeholder="Tìm theo tên sản phẩm hoặc mã hàng (VD: Tivi, Cáp HDMI)…"
              maxLength={100}
              disabled={!ready || searchState === 'loading'}
            />
            {query && (
              <button
                type="button"
                className="pos-cart__clear-query"
                onClick={clearSearch}
                aria-label="Xóa từ khóa tìm kiếm"
                disabled={searchState === 'loading'}
              >
                <CloseIcon size={15} />
              </button>
            )}
          </div>
          <button
            type="submit"
            className="pos-cart__search-submit"
            disabled={!ready || searchState === 'loading'}
          >
            {searchState === 'loading' ? 'Đang tìm…' : 'Tìm kiếm'}
          </button>
        </form>

        {visibleResults.length > 0 && (
          <div className="pos-cart__filter-bar" role="group" aria-label="Lọc theo tình trạng tồn kho">
            <button
              type="button"
              className={`pos-filter-pill${stockFilter === 'all' ? ' pos-filter-pill--active' : ''}`}
              onClick={() => setStockFilter('all')}
            >
              Tất cả ({visibleResults.length})
            </button>
            <button
              type="button"
              className={`pos-filter-pill${stockFilter === 'in-stock' ? ' pos-filter-pill--active' : ''}`}
              onClick={() => setStockFilter('in-stock')}
            >
              Còn hàng ({inStockCount})
            </button>
            <button
              type="button"
              className={`pos-filter-pill${stockFilter === 'out-of-stock' ? ' pos-filter-pill--active' : ''}`}
              onClick={() => setStockFilter('out-of-stock')}
            >
              Hết hàng ({outOfStockCount})
            </button>
          </div>
        )}

        {message && (
          <p className={`pos-cart__message pos-cart__message--${searchState}`} aria-live="polite">
            {message}
          </p>
        )}

        {searchState === 'loading' ? (
          <div className="pos-cart__skeleton-grid" aria-label="Đang tải danh mục sản phẩm">
            {[1, 2, 3, 4].map((slot) => (
              <div key={slot} className="pos-product-skeleton">
                <div className="sasms-skeleton" style={{ width: 52, height: 52, borderRadius: 10 }} />
                <div style={{ display: 'grid', gap: 8, flex: 1 }}>
                  <div className="sasms-skeleton" style={{ height: 15, width: '75%' }} />
                  <div className="sasms-skeleton" style={{ height: 12, width: '42%' }} />
                  <div className="sasms-skeleton" style={{ height: 16, width: '35%' }} />
                </div>
              </div>
            ))}
          </div>
        ) : filteredResults.length > 0 ? (
          <ul className="pos-cart__results" aria-label="Danh sách sản phẩm">
            {filteredResults.map((product) => {
              const badge = stockBadgeInfo(product.availableQuantity)
              const inCartQty = cartQuantityByProduct.get(product.productId) || 0
              const maxAllowed = Math.min(product.availableQuantity, MAX_CART_QUANTITY)
              const atLimit = product.availableQuantity < 1 || inCartQty >= maxAllowed
              return (
                <li
                  key={product.productId}
                  className={`pos-product-card${product.availableQuantity < 1 ? ' pos-product-card--oos' : ''}`}
                >
                  <div className="pos-product-card__top">
                    <ProductCategoryArtwork sku={product.sku} name={product.name} size={40} />
                    <div className="pos-product-card__info">
                      <div className="pos-product-card__sku-row">
                        <code className="pos-product-card__sku">{product.sku}</code>
                        <span className={`sasms-badge sasms-badge--${badge.tone}`}>{badge.label}</span>
                      </div>
                      <strong className="pos-product-card__name">{product.name}</strong>
                    </div>
                  </div>

                  <div className="pos-product-card__bottom">
                    <div className="pos-product-card__price-wrap">
                      <span className="pos-product-card__price tabular-nums">{vnd.format(product.unitPrice)}</span>
                      {inCartQty > 0 && (
                        <small className="pos-product-card__in-cart">Trong giỏ: {inCartQty}</small>
                      )}
                    </div>
                    <button
                      type="button"
                      className="pos-product-card__add-btn"
                      onClick={() => add(product)}
                      disabled={atLimit}
                    >
                      {product.availableQuantity < 1 ? (
                        <span>Hết hàng</span>
                      ) : inCartQty >= maxAllowed ? (
                        <span>Đã đủ tồn</span>
                      ) : (
                        <>
                          <PlusIcon size={15} />
                          <span>Thêm vào giỏ</span>
                        </>
                      )}
                    </button>
                  </div>
                </li>
              )
            })}
          </ul>
        ) : (
          <div className="pos-cart__empty-search">
            <span className="pos-cart__empty-search-icon" aria-hidden="true">
              <SearchIcon size={22} />
            </span>
            <strong>
              {!ready
                ? 'Chờ phiên bán hàng hợp lệ'
                : visibleResults.length > 0
                  ? 'Không có sản phẩm nào khớp bộ lọc tồn kho'
                  : 'Không tìm thấy sản phẩm phù hợp'}
            </strong>
            <span>
              {!ready
                ? 'Kết quả sản phẩm và tồn kho chỉ hiển thị sau khi xác thực cửa hàng.'
                : visibleResults.length > 0
                  ? 'Hãy chuyển bộ lọc về "Tất cả" để xem lại toàn bộ sản phẩm đã tải.'
                  : 'Thử từ khóa khác hoặc bấm "Xem toàn bộ danh mục" để nạp lại sản phẩm khả dụng.'}
            </span>
            {ready && (query || stockFilter !== 'all') && (
              <button type="button" className="pos-cart__reset-filter" onClick={clearSearch}>
                Xem toàn bộ danh mục
              </button>
            )}
          </div>
        )}

        <p className="pos-cart__catalog-note">
          <BarcodeIcon size={14} />
          <span>Mỗi đơn vị sản phẩm sẽ được gắn và khóa Serial/IMEI cụ thể ở bước thanh toán.</span>
        </p>
      </div>

      <aside className="pos-cart__checkout" aria-label="Giỏ hàng bán tại quầy">
        <div className="pos-cart__checkout-title">
          <div>
            <h3>Giỏ hàng tại quầy</h3>
            <small>{items.length ? `${items.length} mặt hàng · ${totalUnits} thiết bị` : 'Chưa có sản phẩm'}</small>
          </div>
          {items.length > 0 && (
            <button
              type="button"
              className="pos-cart__clear-cart"
              onClick={() => {
                onItemsChange([])
                onMessageChange('Đã làm trống giỏ hàng.')
              }}
              title="Xóa toàn bộ giỏ hàng"
            >
              Xóa hết
            </button>
          )}
        </div>

        <div className="pos-cart__lines">
          {items.length === 0 ? (
            <div className="pos-cart__empty" role="status">
              <ShoppingBagIconFallback />
              <strong>Giỏ hàng đang trống</strong>
              <span>Chọn sản phẩm còn hàng từ danh mục bên trái để lập đơn tại quầy.</span>
            </div>
          ) : (
            <ul>
              {items.map((item) => {
                const maxQty = Math.min(item.availableQuantity, MAX_CART_QUANTITY)
                return (
                  <li key={item.productId} className="pos-cart__line-item">
                    <div className="pos-cart__line-heading">
                      <div>
                        <strong>{item.name}</strong>
                        <small>{item.sku} · Đơn giá {vnd.format(item.unitPrice)}</small>
                      </div>
                      <button
                        type="button"
                        className="pos-cart__remove-btn"
                        aria-label={`Xóa ${item.name} khỏi giỏ`}
                        onClick={() => onItemsChange(removeCartItem(items, item.productId))}
                      >
                        <TrashIcon size={15} />
                      </button>
                    </div>

                    {item.quantity > 1 && (
                      <div className="pos-cart__serial-hint">
                        Cần nhập {item.quantity} Serial/IMEI riêng biệt ở bước thanh toán
                      </div>
                    )}

                    <div className="pos-cart__line-controls">
                      <div className="pos-qty-stepper" role="group" aria-label={`Điều chỉnh số lượng ${item.name}`}>
                        <button
                          type="button"
                          onClick={() => update(item.productId, item.quantity - 1)}
                          aria-label={`Giảm số lượng ${item.name}`}
                          disabled={item.quantity <= 1}
                        >
                          <MinusIcon size={14} />
                        </button>
                        <input
                          aria-label={`Số lượng ${item.name}`}
                          type="number"
                          min="1"
                          max={maxQty}
                          value={item.quantity}
                          onChange={(event) => update(item.productId, Number(event.target.value))}
                        />
                        <button
                          type="button"
                          onClick={() => update(item.productId, item.quantity + 1)}
                          aria-label={`Tăng số lượng ${item.name}`}
                          disabled={item.quantity >= maxQty}
                        >
                          <PlusIcon size={14} />
                        </button>
                      </div>

                      <strong className="pos-cart__line-total tabular-nums">
                        {vnd.format(item.unitPrice * item.quantity)}
                      </strong>
                    </div>
                  </li>
                )
              })}
            </ul>
          )}
        </div>

        <footer className="pos-cart__summary">
          <div className="pos-cart__summary-row">
            <span>Số lượng thiết bị</span>
            <strong className="tabular-nums">{totalUnits}</strong>
          </div>
          <div className="pos-cart__summary-total">
            <span>Tạm tính</span>
            <strong className="tabular-nums">{vnd.format(total)}</strong>
          </div>
          <button
            className="pos-cart__checkout-button"
            type="button"
            onClick={onCheckout}
            disabled={!ready || items.length === 0 || !canCheckout}
            title={
              !canCheckout
                ? checkoutDisabledReason || 'Tài khoản hiện tại không có quyền thanh toán tại quầy'
                : ready && items.length > 0
                  ? 'Tạo đơn nháp, gán Serial và thanh toán tiền mặt'
                  : 'Cần đăng nhập và có sản phẩm trong giỏ'
            }
          >
            {!canCheckout
              ? 'Chỉ Thu ngân có quyền tạo đơn'
              : ready && items.length > 0
                ? `Thanh toán (${vnd.format(total)})`
                : 'Tiếp tục thanh toán'}
          </button>
          <p className="pos-cart__summary-note">
            Giá bán và tồn kho chính thức sẽ được kiểm tra lại với máy chủ khi tạo đơn và giữ hàng.
          </p>
        </footer>
      </aside>
    </section>
  )
}

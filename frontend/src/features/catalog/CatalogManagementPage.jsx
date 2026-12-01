import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import '../inventory/inventoryOverview.css'
import {
  buildEditProductDraft,
  canManageCatalogRole,
  classifyCatalogError,
  createCatalogProduct,
  deactivateCatalogProduct,
  formatCategoryLabel,
  loadCatalogBrands,
  loadCatalogCategories,
  loadCatalogProducts,
  resolveProductActive,
  updateCatalogProduct,
} from './catalogApi.js'
import { ProductCategoryArtwork } from '../../shared/components/ProductArtwork.jsx'
import {
  formatSpecificationLabel,
  formatSpecificationValue,
  formatVnNumber,
} from '../../shared/utils/specLabels.js'
import {
  AlertCircleIcon,
  AlertTriangleIcon,
  BoxesIcon,
  CheckCircleIcon,
  ChevronLeftIcon,
  ChevronRightIcon,
  CloseIcon,
  PlusIcon,
  RefreshIcon,
  SearchIcon,
  ShieldCheckIcon,
  TrashIcon,
} from '../../shared/components/Icons.jsx'
import './catalogManagement.css'

const vnd = new Intl.NumberFormat('vi-VN', {
  style: 'currency',
  currency: 'VND',
  maximumFractionDigits: 0,
})

const dateTimeFmt = new Intl.DateTimeFormat('vi-VN', {
  dateStyle: 'short',
  timeStyle: 'short',
})

function formatDateTimeSafe(value) {
  if (!value) return 'Chưa ghi nhận'
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? 'Chưa ghi nhận' : dateTimeFmt.format(date)
}

function normalizeDraftForDirtyCheck(draft) {
  if (!draft) return ''
  const cleanRows = (draft.specRows || [])
    .map((r) => ({
      key: String(r?.key ?? '').trim(),
      value: String(r?.value ?? '').trim(),
    }))
    .filter((r) => r.key || r.value)
  return JSON.stringify({
    sku: String(draft.sku ?? '').trim(),
    brandId: String(draft.brandId ?? ''),
    categoryId: String(draft.categoryId ?? ''),
    name: String(draft.name ?? '').trim(),
    price: String(draft.price ?? '').trim(),
    warrantyMonths: String(draft.warrantyMonths ?? '').trim(),
    active: Boolean(draft.active),
    specRows: cleanRows,
  })
}

function emptyCreateForm(brands = [], categories = []) {
  return {
    sku: '',
    brandId: brands[0]?.brand_id || '',
    categoryId: categories[0]?.category_id || '',
    name: '',
    price: '',
    warrantyMonths: '12',
    active: true,
    specRows: [{ key: '', value: '' }],
  }
}

export default function CatalogManagementPage({
  accessToken = null,
  storeId = null,
  userRole = null,
}) {
  const canWrite = canManageCatalogRole(userRole)
  const authenticated = typeof accessToken === 'string' && accessToken.trim().length > 0

  const [query, setQuery] = useState('')
  const [activeFilter, setActiveFilter] = useState('all') // 'all' | 'true' | 'false'
  const [brandFilter, setBrandFilter] = useState('all')
  const [categoryFilter, setCategoryFilter] = useState('all')
  const [limit, setLimit] = useState(20)
  const [offset, setOffset] = useState(0)

  const [state, setState] = useState('idle') // 'idle' | 'loading' | 'success' | 'forbidden' | 'auth-required' | 'error'
  const [message, setMessage] = useState('')
  const [items, setItems] = useState([])
  const [brands, setBrands] = useState([])
  const [categories, setCategories] = useState([])
  const [metadataError, setMetadataError] = useState('')
  const [detailProduct, setDetailProduct] = useState(null)

  const [modalMode, setModalMode] = useState(null) // null | 'create' | 'edit'
  const [editingProduct, setEditingProduct] = useState(null)
  const [formState, setFormState] = useState(() => emptyCreateForm())
  const [initialFormState, setInitialFormState] = useState(null)
  const [formErrors, setFormErrors] = useState({})
  const [submitState, setSubmitState] = useState('idle') // 'idle' | 'saving' | 'error' | 'revision-conflict' | 'duplicate'
  const [submitMessage, setSubmitMessage] = useState('')
  const [editConfirmChecked, setEditConfirmChecked] = useState(false)
  const [unsavedConfirmOpen, setUnsavedConfirmOpen] = useState(false)

  const [deactivateTarget, setDeactivateTarget] = useState(null)
  const [deactivateBusy, setDeactivateBusy] = useState(false)
  const [actionBanner, setActionBanner] = useState(null)

  const listAbortRef = useRef(null)
  const metaAbortRef = useRef(null)
  const submitLockRef = useRef(false)
  const lastTriggerRef = useRef(null)
  const detailCloseBtnRef = useRef(null)
  const modalBodyRef = useRef(null)
  const firstInputRef = useRef(null)

  const fetchMetadata = useCallback(async () => {
    if (!authenticated) {
      setBrands([])
      setCategories([])
      setMetadataError('')
      return
    }
    metaAbortRef.current?.abort()
    const controller = new AbortController()
    metaAbortRef.current = controller
    setMetadataError('')
    try {
      const [brandRes, categoryRes] = await Promise.all([
        loadCatalogBrands({ accessToken, storeId, signal: controller.signal }),
        loadCatalogCategories({ accessToken, storeId, signal: controller.signal }),
      ])
      if (controller.signal.aborted) return
      setBrands(brandRes.items)
      setCategories(categoryRes.items)
      setFormState((prev) => ({
        ...prev,
        brandId: prev.brandId || brandRes.items[0]?.brand_id || '',
        categoryId: prev.categoryId || categoryRes.items[0]?.category_id || '',
      }))
    } catch (error) {
      if (controller.signal.aborted) return
      const classified = classifyCatalogError(error, 'read')
      setMetadataError(classified.message)
    }
  }, [accessToken, authenticated, storeId])

  const fetchProducts = useCallback(
    async ({
      targetQuery = query,
      targetActive = activeFilter,
      targetBrand = brandFilter,
      targetCategory = categoryFilter,
      targetLimit = limit,
      targetOffset = offset,
    } = {}) => {
      if (!authenticated) {
        setState('auth-required')
        setItems([])
        setMessage('Cần phiên đăng nhập hợp lệ để xem và quản trị danh mục sản phẩm.')
        return
      }
      listAbortRef.current?.abort()
      const controller = new AbortController()
      listAbortRef.current = controller
      setState('loading')
      setMessage('')

      const parsedActive = targetActive === 'true' ? true : targetActive === 'false' ? false : null
      try {
        const res = await loadCatalogProducts({
          accessToken,
          storeId,
          query: targetQuery,
          active: parsedActive,
          brandId: targetBrand !== 'all' ? targetBrand : null,
          categoryId: targetCategory !== 'all' ? targetCategory : null,
          limit: targetLimit,
          offset: targetOffset,
          signal: controller.signal,
        })
        if (controller.signal.aborted) return
        setItems(res.items)
        setState('success')
      } catch (error) {
        if (controller.signal.aborted) return
        const classified = classifyCatalogError(error, 'read')
        setItems([])
        setState(classified.state)
        setMessage(classified.message)
      }
    },
    [accessToken, authenticated, storeId, query, activeFilter, brandFilter, categoryFilter, limit, offset],
  )

  useEffect(() => {
    void fetchMetadata()
    void fetchProducts({
      targetQuery: '',
      targetActive: 'all',
      targetBrand: 'all',
      targetCategory: 'all',
      targetLimit: 20,
      targetOffset: 0,
    })
    return () => {
      listAbortRef.current?.abort()
      metaAbortRef.current?.abort()
    }
  }, [accessToken, storeId])

  const isFormDirty = useMemo(
    () => Boolean(modalMode && initialFormState && normalizeDraftForDirtyCheck(formState) !== normalizeDraftForDirtyCheck(initialFormState)),
    [modalMode, formState, initialFormState],
  )

  const forceCloseModal = useCallback(() => {
    setModalMode(null)
    setUnsavedConfirmOpen(false)
    setInitialFormState(null)
    requestAnimationFrame(() => {
      lastTriggerRef.current?.focus?.()
    })
  }, [])

  const requestCloseModal = useCallback(() => {
    if (submitState === 'saving') return
    if (isFormDirty) {
      setUnsavedConfirmOpen(true)
      return
    }
    forceCloseModal()
  }, [submitState, isFormDirty, forceCloseModal])

  const closeDetailDrawer = useCallback(() => {
    setDetailProduct(null)
    requestAnimationFrame(() => {
      lastTriggerRef.current?.focus?.()
    })
  }, [])

  useEffect(() => {
    if (detailProduct) {
      detailCloseBtnRef.current?.focus?.()
    }
  }, [detailProduct])

  useEffect(() => {
    if (modalMode) {
      firstInputRef.current?.focus?.()
    }
  }, [modalMode])

  useEffect(() => {
    const onKeyDown = (event) => {
      if (event.key !== 'Escape') return
      if (deactivateTarget && !deactivateBusy) setDeactivateTarget(null)
      else if (modalMode) requestCloseModal()
      else if (detailProduct) closeDetailDrawer()
    }
    window.addEventListener('keydown', onKeyDown)
    return () => window.removeEventListener('keydown', onKeyDown)
  }, [deactivateTarget, deactivateBusy, modalMode, detailProduct, requestCloseModal, closeDetailDrawer])

  const brandMap = useMemo(() => new Map(brands.map((b) => [b.brand_id, b.name])), [brands])
  const categoryMap = useMemo(() => new Map(categories.map((c) => [c.category_id, c])), [categories])
  const getCategoryDisplayName = useCallback(
    (categoryId) => {
      const cat = categoryMap.get(categoryId)
      return cat ? formatCategoryLabel(cat, categoryMap) : 'Danh mục chưa xác định'
    },
    [categoryMap],
  )

  function handleSearchSubmit(event) {
    event.preventDefault()
    setOffset(0)
    void fetchProducts({
      targetQuery: query,
      targetActive: activeFilter,
      targetBrand: brandFilter,
      targetCategory: categoryFilter,
      targetLimit: limit,
      targetOffset: 0,
    })
  }

  function handleActiveFilterChange(nextActive) {
    setActiveFilter(nextActive)
    setOffset(0)
    void fetchProducts({
      targetQuery: query,
      targetActive: nextActive,
      targetBrand: brandFilter,
      targetCategory: categoryFilter,
      targetLimit: limit,
      targetOffset: 0,
    })
  }

  function handleBrandFilterChange(nextBrand) {
    setBrandFilter(nextBrand)
    setOffset(0)
    void fetchProducts({
      targetQuery: query,
      targetActive: activeFilter,
      targetBrand: nextBrand,
      targetCategory: categoryFilter,
      targetLimit: limit,
      targetOffset: 0,
    })
  }

  function handleCategoryFilterChange(nextCategory) {
    setCategoryFilter(nextCategory)
    setOffset(0)
    void fetchProducts({
      targetQuery: query,
      targetActive: activeFilter,
      targetBrand: brandFilter,
      targetCategory: nextCategory,
      targetLimit: limit,
      targetOffset: 0,
    })
  }

  function handleLimitChange(nextLimit) {
    setLimit(nextLimit)
    setOffset(0)
    void fetchProducts({
      targetQuery: query,
      targetActive: activeFilter,
      targetBrand: brandFilter,
      targetCategory: categoryFilter,
      targetLimit: nextLimit,
      targetOffset: 0,
    })
  }

  function goToPage(nextOffset) {
    const clamped = Math.max(0, nextOffset)
    setOffset(clamped)
    void fetchProducts({
      targetQuery: query,
      targetActive: activeFilter,
      targetBrand: brandFilter,
      targetCategory: categoryFilter,
      targetLimit: limit,
      targetOffset: clamped,
    })
  }

  function openCreateModal(triggerEl = null) {
    if (!canWrite) return
    lastTriggerRef.current = triggerEl || document.activeElement
    const draft = emptyCreateForm(brands, categories)
    setEditingProduct(null)
    setFormState(draft)
    setInitialFormState(draft)
    setFormErrors({})
    setSubmitState('idle')
    setSubmitMessage('')
    setEditConfirmChecked(false)
    setUnsavedConfirmOpen(false)
    setModalMode('create')
  }

  function openEditModal(product, triggerEl = null) {
    if (!canWrite || !product) return
    const draft = buildEditProductDraft(product)
    if (draft.active === null) {
      setActionBanner({
        tone: 'danger',
        text: `Không thể mở chỉnh sửa sản phẩm "${product.name}" vì dữ liệu trạng thái kinh doanh không hợp lệ.`,
      })
      return
    }
    lastTriggerRef.current = triggerEl || document.activeElement
    setEditingProduct(product)
    setFormState(draft)
    setInitialFormState(draft)
    setFormErrors({})
    setSubmitState('idle')
    setSubmitMessage('')
    setEditConfirmChecked(false)
    setUnsavedConfirmOpen(false)
    setModalMode('edit')
  }

  function updateSpecRow(index, field, value) {
    setFormState((prev) => ({
      ...prev,
      specRows: prev.specRows.map((row, i) => (i === index ? { ...row, [field]: value } : row)),
    }))
  }

  function addSpecRow() {
    setFormState((prev) => ({
      ...prev,
      specRows: [...prev.specRows, { key: '', value: '' }],
    }))
  }

  function removeSpecRow(index) {
    setFormState((prev) => ({
      ...prev,
      specRows: prev.specRows.length <= 1 ? [{ key: '', value: '' }] : prev.specRows.filter((_, i) => i !== index),
    }))
  }

  async function handleSaveProduct(event) {
    event.preventDefault()
    if (!canWrite || submitLockRef.current || submitState === 'saving') return
    if (modalMode === 'edit' && !editConfirmChecked) {
      setSubmitState('error')
      setSubmitMessage('Vui lòng đánh dấu xác nhận cập nhật thông tin và trạng thái sản phẩm trước khi lưu.')
      return
    }

    submitLockRef.current = true
    setSubmitState('saving')
    setSubmitMessage('')
    setFormErrors({})
    setActionBanner(null)

    try {
      if (modalMode === 'create') {
        await createCatalogProduct({ accessToken, input: formState })
        forceCloseModal()
        setActionBanner({
          tone: 'success',
          text: `Đã tạo sản phẩm mới thành công (SKU: ${formState.sku.trim().toUpperCase()}).`,
        })
      } else if (modalMode === 'edit' && editingProduct) {
        const res = await updateCatalogProduct({
          accessToken,
          productId: editingProduct.product_id,
          expectedRevision: editingProduct.revision,
          input: formState,
        })
        forceCloseModal()
        const statusSummary = res.active ? 'Đang kinh doanh' : 'Ngừng kinh doanh'
        setActionBanner({
          tone: 'success',
          text: `Đã cập nhật "${formState.name.trim()}" (${statusSummary}, phiên bản #${res.revision}).`,
        })
      }
      await fetchProducts({
        targetQuery: query,
        targetActive: activeFilter,
        targetBrand: brandFilter,
        targetCategory: categoryFilter,
        targetLimit: limit,
        targetOffset: offset,
      })
    } catch (error) {
      if (error?.validationErrors) {
        setFormErrors(error.validationErrors)
        setSubmitState('error')
        setSubmitMessage('Một số trường dữ liệu chưa hợp lệ. Vui lòng kiểm tra lại các mục đánh dấu đỏ.')
        requestAnimationFrame(() => {
          modalBodyRef.current?.querySelector('[aria-invalid="true"]')?.focus?.()
        })
        return
      }
      const classified = classifyCatalogError(error, 'write')
      setSubmitState(classified.state)
      setSubmitMessage(classified.message)
    } finally {
      submitLockRef.current = false
    }
  }

  async function confirmDeactivate() {
    if (!canWrite || !deactivateTarget || deactivateBusy) return
    setDeactivateBusy(true)
    setActionBanner(null)
    try {
      const res = await deactivateCatalogProduct({
        accessToken,
        productId: deactivateTarget.product_id,
        expectedRevision: deactivateTarget.revision,
      })
      setActionBanner({
        tone: 'success',
        text: `Đã chuyển sản phẩm "${deactivateTarget.name}" (${deactivateTarget.sku}) sang trạng thái Ngừng kinh doanh (phiên bản #${res.revision}).`,
      })
      setDeactivateTarget(null)
      await fetchProducts({
        targetQuery: query,
        targetActive: activeFilter,
        targetBrand: brandFilter,
        targetCategory: categoryFilter,
        targetLimit: limit,
        targetOffset: offset,
      })
    } catch (error) {
      const classified = classifyCatalogError(error, 'write')
      setActionBanner({ tone: 'danger', text: classified.message })
      setDeactivateTarget(null)
    } finally {
      setDeactivateBusy(false)
    }
  }

  const pageNumber = Math.floor(offset / limit) + 1
  const hasPrevPage = offset > 0
  const hasNextPage = items.length === limit

  return (
    <section className="catalog-page" aria-labelledby="catalog-page-title">
      <div className="catalog-page__header">
        <div>
          <h2 id="catalog-page-title">Quản trị danh mục sản phẩm</h2>
          <p>
            Tìm kiếm theo tên hoặc SKU, kiểm tra thông số kỹ thuật, giá niêm yết, thời hạn bảo hành và trạng thái kinh doanh.
          </p>
        </div>

        <div className="catalog-page__actions">
          <button
            type="button"
            className="inv-btn inv-btn--secondary"
            onClick={() => {
              void fetchMetadata()
              void fetchProducts({
                targetQuery: query,
                targetActive: activeFilter,
                targetBrand: brandFilter,
                targetCategory: categoryFilter,
                targetLimit: limit,
                targetOffset: offset,
              })
            }}
            disabled={!authenticated || state === 'loading'}
          >
            <RefreshIcon size={15} />
            <span>Tải lại</span>
          </button>

          {canWrite && (
            <button
              type="button"
              className="inv-btn inv-btn--primary"
              onClick={(e) => openCreateModal(e.currentTarget)}
            >
              <PlusIcon size={16} />
              <span>Thêm sản phẩm</span>
            </button>
          )}
        </div>
      </div>

      {!canWrite && authenticated && (
        <div className="sasms-banner sasms-banner--info" role="status">
          <ShieldCheckIcon size={17} />
          <span>
            <strong>Chế độ chỉ đọc:</strong> Tài khoản hiện tại chỉ có quyền xem danh mục; chỉ tài khoản <strong>Quản trị danh mục</strong> mới có quyền thêm, sửa hoặc ngừng kinh doanh sản phẩm.
          </span>
        </div>
      )}

      {metadataError && state !== 'forbidden' && state !== 'auth-required' && (
        <div className="sasms-banner sasms-banner--warn" role="alert">
          <AlertCircleIcon size={17} />
          <span>
            <strong>Không thể tải đầy đủ danh mục thương hiệu / nhóm hàng:</strong> {metadataError}
          </span>
        </div>
      )}

      {actionBanner && (
        <div
          className={`sasms-banner sasms-banner--${actionBanner.tone === 'success' ? 'success' : 'danger'}`}
          role={actionBanner.tone === 'success' ? 'status' : 'alert'}
        >
          {actionBanner.tone === 'success' ? <CheckCircleIcon size={17} /> : <AlertCircleIcon size={17} />}
          <span>{actionBanner.text}</span>
        </div>
      )}

      {state === 'forbidden' || state === 'auth-required' ? (
        <div className="sasms-banner sasms-banner--danger" role="alert">
          <AlertCircleIcon size={18} />
          <span>{message}</span>
        </div>
      ) : (
        <>
          <div className="catalog-filters">
            <form className="catalog-search-form" onSubmit={handleSearchSubmit} role="search">
              <div className="catalog-search-input">
                <SearchIcon size={17} />
                <input
                  value={query}
                  onChange={(e) => setQuery(e.target.value)}
                  placeholder="Tìm theo tên sản phẩm hoặc mã SKU…"
                  aria-label="Tìm theo tên sản phẩm hoặc mã SKU"
                />
              </div>
              <button type="submit" className="inv-btn inv-btn--primary" disabled={state === 'loading'}>
                Tìm kiếm
              </button>
            </form>

            <div className="catalog-filter-controls">
              <div className="inventory-filter-pills" role="group" aria-label="Trạng thái kinh doanh">
                {[
                  { id: 'all', label: 'Tất cả' },
                  { id: 'true', label: 'Đang kinh doanh' },
                  { id: 'false', label: 'Ngừng kinh doanh' },
                ].map((pill) => (
                  <button
                    key={pill.id}
                    type="button"
                    className={`pos-filter-pill${activeFilter === pill.id ? ' pos-filter-pill--active' : ''}`}
                    onClick={() => handleActiveFilterChange(pill.id)}
                  >
                    {pill.label}
                  </button>
                ))}
              </div>

              <select
                className="catalog-select"
                aria-label="Lọc theo thương hiệu"
                value={brandFilter}
                onChange={(e) => handleBrandFilterChange(e.target.value)}
              >
                <option value="all">Tất cả thương hiệu ({brands.length})</option>
                {brands.map((brand) => (
                  <option key={brand.brand_id} value={brand.brand_id}>
                    {brand.name}
                  </option>
                ))}
              </select>

              <select
                className="catalog-select"
                aria-label="Lọc theo danh mục"
                value={categoryFilter}
                onChange={(e) => handleCategoryFilterChange(e.target.value)}
              >
                <option value="all">Tất cả danh mục ({categories.length})</option>
                {categories.map((cat) => (
                  <option key={cat.category_id} value={cat.category_id}>
                    {formatCategoryLabel(cat, categoryMap)}
                  </option>
                ))}
              </select>
            </div>
          </div>

          {state === 'error' && message && (
            <div className="sasms-banner sasms-banner--danger" role="alert">
              <AlertCircleIcon size={17} />
              <span>{message}</span>
            </div>
          )}

          {state === 'loading' ? (
            <div className="inventory-skeletons" aria-label="Đang tải danh mục sản phẩm">
              {[1, 2, 3, 4].map((row) => (
                <div key={row} className="sasms-skeleton" style={{ height: 54 }} />
              ))}
            </div>
          ) : items.length === 0 ? (
            <div className="inventory-empty">
              <BoxesIcon size={24} />
              <strong>Chưa có sản phẩm phù hợp với bộ lọc</strong>
              <span>Thử xóa từ khóa hoặc chuyển bộ lọc trạng thái về “Tất cả”.</span>
              {(query || activeFilter !== 'all' || brandFilter !== 'all' || categoryFilter !== 'all') && (
                <button
                  type="button"
                  className="inv-btn inv-btn--secondary"
                  onClick={() => {
                    setQuery('')
                    setActiveFilter('all')
                    setBrandFilter('all')
                    setCategoryFilter('all')
                    setOffset(0)
                    void fetchProducts({
                      targetQuery: '',
                      targetActive: 'all',
                      targetBrand: 'all',
                      targetCategory: 'all',
                      targetLimit: limit,
                      targetOffset: 0,
                    })
                  }}
                >
                  Xóa bộ lọc
                </button>
              )}
            </div>
          ) : (
            <div className="inventory-table-wrap">
              <table className="inventory-table">
                <thead>
                  <tr>
                    <th>Sản phẩm</th>
                    <th>Mã SKU</th>
                    <th>Thương hiệu / Nhóm</th>
                    <th className="num">Giá niêm yết</th>
                    <th className="num">Bảo hành</th>
                    <th>Trạng thái</th>
                    <th className="num">Phiên bản</th>
                    <th className="num">Thao tác</th>
                  </tr>
                </thead>
                <tbody>
                  {items.map((product) => {
                    const isActive = resolveProductActive(product) === true
                    return (
                      <tr key={product.product_id}>
                        <td>
                          <div className="inv-product-cell">
                            <ProductCategoryArtwork sku={product.sku} name={product.name} size={32} />
                            <div>
                              <strong>{product.name}</strong>
                              <small>
                                {product.specifications && typeof product.specifications === 'object'
                                  ? `${formatVnNumber(Object.keys(product.specifications).length)} thông số kỹ thuật`
                                  : 'Chưa có thông số'}
                              </small>
                            </div>
                          </div>
                        </td>
                        <td>
                          <code className="inv-sku">{product.sku}</code>
                        </td>
                        <td>
                          <div className="catalog-meta-cell">
                            <strong>{brandMap.get(product.brand_id) || 'Thương hiệu chưa xác định'}</strong>
                            <span>{getCategoryDisplayName(product.category_id)}</span>
                          </div>
                        </td>
                        <td className="num tabular-nums">{vnd.format(Number(product.price) || 0)}</td>
                        <td className="num tabular-nums">{formatVnNumber(product.warranty_months)} tháng</td>
                        <td>
                          <span className={`sasms-badge sasms-badge--${isActive ? 'success' : 'neutral'}`}>
                            {isActive ? 'Đang kinh doanh' : 'Ngừng kinh doanh'}
                          </span>
                        </td>
                        <td className="num tabular-nums">#{formatVnNumber(product.revision)}</td>
                        <td className="num">
                          <div className="catalog-row-actions">
                            <button
                              type="button"
                              className="inv-detail-btn"
                              onClick={(e) => {
                                lastTriggerRef.current = e.currentTarget
                                setDetailProduct(product)
                              }}
                            >
                              Thông số
                            </button>
                            {canWrite && (
                              <>
                                <button
                                  type="button"
                                  className="inv-detail-btn"
                                  onClick={(e) => openEditModal(product, e.currentTarget)}
                                >
                                  Sửa
                                </button>
                                {isActive && (
                                  <button
                                    type="button"
                                    className="catalog-btn-danger-outline"
                                    onClick={() => setDeactivateTarget(product)}
                                  >
                                    Ngừng bán
                                  </button>
                                )}
                              </>
                            )}
                          </div>
                        </td>
                      </tr>
                    )
                  })}
                </tbody>
              </table>
            </div>
          )}

          <div className="catalog-pagination">
            <div className="catalog-pagination__info">
              Trang <strong>{formatVnNumber(pageNumber)}</strong> ·{' '}
              {items.length > 0 ? (
                <>
                  Hiển thị <strong>{formatVnNumber(offset + 1)}</strong>–
                  <strong>{formatVnNumber(offset + items.length)}</strong> ({formatVnNumber(items.length)} sản phẩm)
                </>
              ) : (
                <>Không còn sản phẩm ở trang này</>
              )}
            </div>
            <div className="catalog-pagination__controls">
              <label className="catalog-page-size">
                <span>Số dòng:</span>
                <select value={limit} onChange={(e) => handleLimitChange(Number(e.target.value))}>
                  <option value={10}>10</option>
                  <option value={20}>20</option>
                  <option value={50}>50</option>
                </select>
              </label>
              <button
                type="button"
                className="inv-btn inv-btn--secondary"
                disabled={!hasPrevPage || state === 'loading'}
                onClick={() => goToPage(offset - limit)}
              >
                <ChevronLeftIcon size={15} />
                <span>Trang trước</span>
              </button>
              <button
                type="button"
                className="inv-btn inv-btn--secondary"
                disabled={!hasNextPage || state === 'loading'}
                onClick={() => goToPage(offset + limit)}
              >
                <span>Trang sau</span>
                <ChevronRightIcon size={15} />
              </button>
            </div>
          </div>
        </>
      )}

      {detailProduct && (
        <div
          className="inv-drawer-backdrop"
          role="dialog"
          aria-modal="true"
          aria-labelledby="catalog-detail-title"
          onClick={(e) => {
            if (e.target === e.currentTarget) closeDetailDrawer()
          }}
        >
          <div className="inv-drawer">
            <div className="inv-drawer__header">
              <div>
                <code className="inv-sku">{detailProduct.sku}</code>
                <h3 id="catalog-detail-title">{detailProduct.name}</h3>
              </div>
              <button
                ref={detailCloseBtnRef}
                type="button"
                className="catalog-close-btn"
                onClick={closeDetailDrawer}
                aria-label="Đóng chi tiết sản phẩm"
              >
                <CloseIcon size={18} />
              </button>
            </div>
            <div className="inv-drawer__body">
              <div className="catalog-drawer__hero">
                <div>
                  <small>Giá niêm yết</small>
                  <div className="catalog-drawer__price tabular-nums">
                    {vnd.format(Number(detailProduct.price) || 0)}
                  </div>
                </div>
                <span
                  className={`sasms-badge sasms-badge--${
                    resolveProductActive(detailProduct) ? 'success' : 'neutral'
                  }`}
                >
                  {resolveProductActive(detailProduct) ? 'Đang kinh doanh' : 'Ngừng kinh doanh'}
                </span>
              </div>

              <div className="catalog-drawer__facts">
                <div className="catalog-drawer__fact">
                  <small>Thương hiệu</small>
                  <strong>{brandMap.get(detailProduct.brand_id) || 'Thương hiệu chưa xác định'}</strong>
                </div>
                <div className="catalog-drawer__fact">
                  <small>Danh mục</small>
                  <strong>{getCategoryDisplayName(detailProduct.category_id)}</strong>
                </div>
                <div className="catalog-drawer__fact">
                  <small>Thời hạn bảo hành</small>
                  <strong className="tabular-nums">{formatVnNumber(detailProduct.warranty_months)} tháng</strong>
                </div>
                <div className="catalog-drawer__fact">
                  <small>Phiên bản</small>
                  <strong className="tabular-nums">#{formatVnNumber(detailProduct.revision)}</strong>
                </div>
                <div className="catalog-drawer__fact">
                  <small>Cập nhật gần nhất</small>
                  <strong>{formatDateTimeSafe(detailProduct.updated_at)}</strong>
                </div>
                <div className="catalog-drawer__fact">
                  <small>Quy trình giao nhận / lắp đặt</small>
                  <strong>Mặc định theo cấu hình hệ thống</strong>
                </div>
              </div>

              <div className="inv-specs-box">
                <h4>Thông số kỹ thuật chi tiết</h4>
                {Object.keys(detailProduct.specifications || {}).length === 0 ? (
                  <p className="inv-specs-empty">Sản phẩm chưa có thông số kỹ thuật chi tiết.</p>
                ) : (
                  <dl className="inv-specs-list">
                    {Object.entries(detailProduct.specifications).map(([k, v]) => (
                      <div key={k}>
                        <dt title={k}>{formatSpecificationLabel(k)}</dt>
                        <dd>{formatSpecificationValue(v)}</dd>
                      </div>
                    ))}
                  </dl>
                )}
              </div>
            </div>

            <div className="catalog-drawer__footer">
              <button type="button" className="inv-btn inv-btn--secondary" onClick={closeDetailDrawer}>
                Đóng
              </button>
              {canWrite && (
                <button
                  type="button"
                  className="inv-btn inv-btn--primary"
                  onClick={() => {
                    const target = detailProduct
                    setDetailProduct(null)
                    openEditModal(target, lastTriggerRef.current)
                  }}
                >
                  Chỉnh sửa sản phẩm
                </button>
              )}
            </div>
          </div>
        </div>
      )}

      {modalMode && canWrite && (
        <div
          className="catalog-modal-backdrop"
          role="dialog"
          aria-modal="true"
          aria-labelledby="catalog-form-title"
          onClick={(e) => {
            if (e.target === e.currentTarget) requestCloseModal()
          }}
        >
          <form className="catalog-modal" onSubmit={handleSaveProduct} noValidate>
            <div className="catalog-modal__header">
              <div>
                <small>
                  {modalMode === 'create'
                    ? 'Tạo mới trong danh mục'
                    : `Mã SKU: ${editingProduct?.sku} · Phiên bản hiện tại #${formatVnNumber(editingProduct?.revision)}`}
                </small>
                <h3 id="catalog-form-title">
                  {modalMode === 'create' ? 'Thêm sản phẩm mới' : `Chỉnh sửa: ${editingProduct?.name}`}
                </h3>
              </div>
              <button
                type="button"
                className="catalog-close-btn"
                disabled={submitState === 'saving'}
                onClick={requestCloseModal}
                aria-label="Đóng biểu mẫu"
              >
                <CloseIcon size={18} />
              </button>
            </div>

            {unsavedConfirmOpen && (
              <div className="catalog-dirty-confirm" role="alertdialog" aria-label="Xác nhận hủy thay đổi">
                <span>Bạn đang có thay đổi chưa lưu. Bạn muốn hủy bỏ các chỉnh sửa vừa nhập?</span>
                <div className="catalog-dirty-confirm__actions">
                  <button
                    type="button"
                    className="inv-btn inv-btn--secondary"
                    onClick={() => setUnsavedConfirmOpen(false)}
                  >
                    Tiếp tục chỉnh sửa
                  </button>
                  <button type="button" className="catalog-btn-danger" onClick={forceCloseModal}>
                    Hủy thay đổi &amp; đóng
                  </button>
                </div>
              </div>
            )}

            <div className="catalog-modal__body" ref={modalBodyRef}>
              {submitMessage && (
                <div className="sasms-banner sasms-banner--danger" role="alert">
                  <AlertCircleIcon size={17} />
                  <div style={{ display: 'flex', gap: 10, alignItems: 'center', flexWrap: 'wrap' }}>
                    <span>{submitMessage}</span>
                    {submitState === 'revision-conflict' && (
                      <button
                        type="button"
                        className="inv-btn inv-btn--secondary"
                        onClick={async () => {
                          forceCloseModal()
                          await fetchProducts({
                            targetQuery: query,
                            targetActive: activeFilter,
                            targetBrand: brandFilter,
                            targetCategory: categoryFilter,
                            targetLimit: limit,
                            targetOffset: offset,
                          })
                        }}
                      >
                        Tải lại dữ liệu mới nhất
                      </button>
                    )}
                  </div>
                </div>
              )}

              <div className="catalog-form-grid">
                <label className={`catalog-field${formErrors.sku ? ' catalog-field--error' : ''}`}>
                  <span>Mã SKU *</span>
                  <input
                    ref={modalMode === 'create' ? firstInputRef : undefined}
                    value={formState.sku}
                    disabled={modalMode === 'edit' || submitState === 'saving'}
                    aria-invalid={Boolean(formErrors.sku)}
                    onChange={(e) => setFormState((prev) => ({ ...prev, sku: e.target.value }))}
                    placeholder="VD: TV-SAMSUNG-55Q"
                  />
                  {formErrors.sku && <small className="catalog-field__error">{formErrors.sku}</small>}
                </label>

                <label className={`catalog-field${formErrors.name ? ' catalog-field--error' : ''}`}>
                  <span>Tên sản phẩm *</span>
                  <input
                    ref={modalMode === 'edit' ? firstInputRef : undefined}
                    value={formState.name}
                    disabled={submitState === 'saving'}
                    aria-invalid={Boolean(formErrors.name)}
                    onChange={(e) => setFormState((prev) => ({ ...prev, name: e.target.value }))}
                    placeholder="Nhập tên sản phẩm thương mại"
                  />
                  {formErrors.name && <small className="catalog-field__error">{formErrors.name}</small>}
                </label>

                <label className={`catalog-field${formErrors.brandId ? ' catalog-field--error' : ''}`}>
                  <span>Thương hiệu *</span>
                  <select
                    aria-label="Thương hiệu"
                    aria-invalid={Boolean(formErrors.brandId)}
                    value={formState.brandId}
                    disabled={modalMode === 'edit' || submitState === 'saving' || brands.length === 0}
                    onChange={(e) => setFormState((prev) => ({ ...prev, brandId: e.target.value }))}
                  >
                    {brands.length === 0 ? (
                      <option value={formState.brandId || ''}>
                        {formState.brandId
                          ? brandMap.get(formState.brandId) || 'Chưa tải được danh sách thương hiệu'
                          : 'Chưa có thương hiệu khả dụng'}
                      </option>
                    ) : (
                      brands.map((brand) => (
                        <option key={brand.brand_id} value={brand.brand_id}>
                          {brand.name}
                        </option>
                      ))
                    )}
                  </select>
                  {modalMode === 'edit' && (
                    <small className="catalog-field__hint">Thương hiệu cố định theo SKU khi chỉnh sửa.</small>
                  )}
                  {formErrors.brandId && <small className="catalog-field__error">{formErrors.brandId}</small>}
                </label>

                <label className={`catalog-field${formErrors.categoryId ? ' catalog-field--error' : ''}`}>
                  <span>Danh mục *</span>
                  <select
                    aria-label="Danh mục"
                    aria-invalid={Boolean(formErrors.categoryId)}
                    value={formState.categoryId}
                    disabled={modalMode === 'edit' || submitState === 'saving' || categories.length === 0}
                    onChange={(e) => setFormState((prev) => ({ ...prev, categoryId: e.target.value }))}
                  >
                    {categories.length === 0 ? (
                      <option value={formState.categoryId || ''}>
                        {formState.categoryId
                          ? getCategoryDisplayName(formState.categoryId)
                          : 'Chưa có danh mục khả dụng'}
                      </option>
                    ) : (
                      categories.map((cat) => (
                        <option key={cat.category_id} value={cat.category_id}>
                          {formatCategoryLabel(cat, categoryMap)}
                        </option>
                      ))
                    )}
                  </select>
                  {modalMode === 'edit' && (
                    <small className="catalog-field__hint">Danh mục cố định theo SKU khi chỉnh sửa.</small>
                  )}
                  {formErrors.categoryId && <small className="catalog-field__error">{formErrors.categoryId}</small>}
                </label>

                <label className={`catalog-field${formErrors.price ? ' catalog-field--error' : ''}`}>
                  <span>Giá niêm yết (VND) *</span>
                  <input
                    type="number"
                    min="0"
                    step="1000"
                    disabled={submitState === 'saving'}
                    aria-invalid={Boolean(formErrors.price)}
                    value={formState.price}
                    onChange={(e) => setFormState((prev) => ({ ...prev, price: e.target.value }))}
                  />
                  {formErrors.price && <small className="catalog-field__error">{formErrors.price}</small>}
                </label>

                <label className={`catalog-field${formErrors.warrantyMonths ? ' catalog-field--error' : ''}`}>
                  <span>Thời hạn bảo hành (tháng) *</span>
                  <input
                    type="number"
                    min="0"
                    max="120"
                    disabled={submitState === 'saving'}
                    aria-invalid={Boolean(formErrors.warrantyMonths)}
                    value={formState.warrantyMonths}
                    onChange={(e) => setFormState((prev) => ({ ...prev, warrantyMonths: e.target.value }))}
                  />
                  {formErrors.warrantyMonths && <small className="catalog-field__error">{formErrors.warrantyMonths}</small>}
                </label>
              </div>

              {modalMode === 'edit' && (
                <div
                  className={`catalog-status-panel${
                    formState.active !== initialFormState?.active ? ' catalog-status-panel--changed' : ''
                  }`}
                >
                  <div className="catalog-status-panel__head">
                    <strong>Trạng thái kinh doanh</strong>
                    <span className={`sasms-badge sasms-badge--${formState.active ? 'success' : 'neutral'}`}>
                      {formState.active ? 'Đang kinh doanh' : 'Ngừng kinh doanh'}
                    </span>
                  </div>
                  <label className="catalog-checkbox__trigger">
                    <input
                      type="checkbox"
                      checked={Boolean(formState.active)}
                      disabled={submitState === 'saving'}
                      onChange={(e) => {
                        const checked = e.target.checked
                        setFormState((prev) => ({ ...prev, active: checked }))
                        setEditConfirmChecked(false)
                      }}
                    />
                    <span>Cho phép kinh doanh sản phẩm này trên POS và danh mục</span>
                  </label>
                  {formState.active !== initialFormState?.active && (
                    <p className="catalog-status-panel__warn" role="status">
                      {formState.active
                        ? 'Cảnh báo thay đổi trạng thái: Sản phẩm sẽ được kích hoạt kinh doanh trở lại.'
                        : 'Cảnh báo thay đổi trạng thái: Sản phẩm sẽ chuyển sang Ngừng kinh doanh và ngừng bán mới.'}
                    </p>
                  )}
                  {formErrors.active && <small className="catalog-field__error">{formErrors.active}</small>}
                </div>
              )}

              <p className="catalog-system-note">
                Lưu ý hệ thống: Sản phẩm mới được áp dụng quy trình giao nhận và lắp đặt mặc định của cửa hàng; tùy chỉnh bật hoặc tắt yêu cầu lắp đặt theo từng sản phẩm chưa được hỗ trợ ở phiên bản hiện tại.
              </p>

              <div className="catalog-specs-editor">
                <div className="catalog-specs-editor__head">
                  <strong>Thông số kỹ thuật</strong>
                  <button
                    type="button"
                    className="inv-btn inv-btn--secondary"
                    disabled={submitState === 'saving'}
                    onClick={addSpecRow}
                  >
                    <PlusIcon size={14} />
                    <span>Thêm dòng thông số</span>
                  </button>
                </div>
                {formErrors.specifications && (
                  <small className="catalog-field__error">{formErrors.specifications}</small>
                )}
                {formState.specRows.map((row, index) => (
                  <div key={index} className="catalog-spec-row">
                    <input
                      value={row.key}
                      disabled={submitState === 'saving'}
                      placeholder="Tên thông số (VD: resolution)"
                      onChange={(e) => updateSpecRow(index, 'key', e.target.value)}
                    />
                    <input
                      value={row.value}
                      disabled={submitState === 'saving'}
                      placeholder="Giá trị (VD: 4K)"
                      onChange={(e) => updateSpecRow(index, 'value', e.target.value)}
                    />
                    <button
                      type="button"
                      className="catalog-icon-btn"
                      disabled={submitState === 'saving'}
                      onClick={() => removeSpecRow(index)}
                      aria-label="Xóa dòng thông số"
                    >
                      <TrashIcon size={15} />
                    </button>
                  </div>
                ))}
              </div>

              {modalMode === 'edit' && (
                <label className="catalog-confirm-check">
                  <input
                    type="checkbox"
                    checked={editConfirmChecked}
                    disabled={submitState === 'saving'}
                    onChange={(e) => setEditConfirmChecked(e.target.checked)}
                  />
                  <span>
                    {formState.active !== initialFormState?.active
                      ? `Tôi xác nhận cập nhật thông tin và đổi trạng thái sang "${formState.active ? 'Đang kinh doanh' : 'Ngừng kinh doanh'}" theo phiên bản #${editingProduct?.revision}.`
                      : `Tôi xác nhận cập nhật sản phẩm này theo phiên bản #${editingProduct?.revision} và giữ nguyên trạng thái "${formState.active ? 'Đang kinh doanh' : 'Ngừng kinh doanh'}".`}
                  </span>
                </label>
              )}
            </div>

            <div className="catalog-modal__footer">
              <button
                type="button"
                className="inv-btn inv-btn--secondary"
                disabled={submitState === 'saving'}
                onClick={requestCloseModal}
              >
                Hủy
              </button>
              <button
                type="submit"
                className="inv-btn inv-btn--primary"
                disabled={
                  submitState === 'saving' ||
                  (modalMode === 'create' && (brands.length === 0 || categories.length === 0))
                }
              >
                {submitState === 'saving'
                  ? 'Đang lưu…'
                  : modalMode === 'create'
                    ? 'Tạo sản phẩm'
                    : 'Lưu thay đổi'}
              </button>
            </div>
          </form>
        </div>
      )}

      {deactivateTarget && canWrite && (
        <div
          className="catalog-modal-backdrop"
          role="dialog"
          aria-modal="true"
          aria-labelledby="catalog-deactivate-title"
          onClick={(e) => {
            if (e.target === e.currentTarget && !deactivateBusy) setDeactivateTarget(null)
          }}
        >
          <div className="catalog-confirm-dialog">
            <div className="catalog-confirm-dialog__head">
              <AlertTriangleIcon size={20} />
              <h3 id="catalog-deactivate-title">Xác nhận ngừng kinh doanh sản phẩm</h3>
            </div>
            <p>
              Sản phẩm <strong>{deactivateTarget.name}</strong> (SKU: <code>{deactivateTarget.sku}</code>, phiên bản{' '}
              <code>#{deactivateTarget.revision}</code>) sẽ chuyển sang trạng thái Ngừng kinh doanh và ẩn khỏi danh mục bán mới.
            </p>
            <p className="catalog-confirm-dialog__note">
              Dữ liệu giao dịch, hóa đơn và bảo hành đã phát sinh trước đây vẫn được bảo toàn nguyên vẹn.
            </p>
            <div className="catalog-modal__footer">
              <button
                type="button"
                className="inv-btn inv-btn--secondary"
                disabled={deactivateBusy}
                onClick={() => setDeactivateTarget(null)}
              >
                Giữ nguyên
              </button>
              <button
                type="button"
                className="catalog-btn-danger"
                disabled={deactivateBusy}
                onClick={confirmDeactivate}
              >
                {deactivateBusy ? 'Đang xử lý…' : 'Xác nhận ngừng kinh doanh'}
              </button>
            </div>
          </div>
        </div>
      )}
    </section>
  )
}

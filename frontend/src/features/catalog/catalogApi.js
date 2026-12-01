import { httpClient } from '../../shared/api/httpClient.js'

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i
const MAX_PRICE = 999999999999.99
const MAX_SPEC_BYTES = 65536

export function isCanonicalUuid(value) {
  return typeof value === 'string' && UUID_PATTERN.test(value.trim())
}

/** Per V005__frs_business_roles.sql only CATALOG_MANAGER holds catalog.write globally. */
export function canManageCatalogRole(role) {
  return role === 'CATALOG_MANAGER'
}

export function validateCreateProductInput(input) {
  const errors = {}
  const sku = typeof input?.sku === 'string' ? input.sku.trim().toUpperCase() : ''
  if (!sku) errors.sku = 'Mã SKU không được để trống.'
  else if (sku.length > 64 || /\s/.test(sku)) {
    errors.sku = 'Mã SKU tối đa 64 ký tự và không chứa khoảng trắng.'
  }

  const brandId = typeof input?.brandId === 'string' ? input.brandId.trim() : ''
  if (!isCanonicalUuid(brandId)) {
    errors.brandId = 'Mã thương hiệu (UUID) chưa hợp lệ.'
  }

  const categoryId = typeof input?.categoryId === 'string' ? input.categoryId.trim() : ''
  if (!isCanonicalUuid(categoryId)) {
    errors.categoryId = 'Mã danh mục (UUID) chưa hợp lệ.'
  }

  validateMutableFields(input, errors)
  return {
    valid: Object.keys(errors).length === 0,
    errors,
    payload: Object.keys(errors).length === 0
      ? {
          sku,
          brand_id: brandId,
          category_id: categoryId,
          name: input.name.trim(),
          specifications: buildSpecificationsObject(input.specRows),
          price: Number(input.price),
          warranty_months: Number(input.warrantyMonths),
        }
      : null,
  }
}

export function resolveProductActive(product) {
  if (typeof product?.active === 'boolean') return product.active
  if (typeof product?.is_active === 'boolean') return product.is_active
  return null
}

export function buildEditProductDraft(product) {
  const active = resolveProductActive(product)
  return {
    sku: product?.sku || '',
    brandId: product?.brand_id || '',
    categoryId: product?.category_id || '',
    name: product?.name || '',
    price: product?.price === null || product?.price === undefined ? '' : String(product.price),
    warrantyMonths:
      product?.warranty_months === null || product?.warranty_months === undefined
        ? '12'
        : String(product.warranty_months),
    active,
    specRows: specsToEditableRows(product?.specifications),
  }
}

export function validateUpdateProductInput(input, expectedRevision) {
  const errors = {}
  if (!Number.isInteger(expectedRevision) || expectedRevision < 0) {
    errors.revision = 'Thiếu mã phiên bản sản phẩm hợp lệ.'
  }
  if (typeof input?.active !== 'boolean') {
    errors.active = 'Thiếu trạng thái kinh doanh hợp lệ của sản phẩm.'
  }
  validateMutableFields(input, errors)
  return {
    valid: Object.keys(errors).length === 0,
    errors,
    payload: Object.keys(errors).length === 0
      ? {
          expected_revision: expectedRevision,
          name: input.name.trim(),
          specifications: buildSpecificationsObject(input.specRows),
          price: Number(input.price),
          warranty_months: Number(input.warrantyMonths),
          active: input.active,
        }
      : null,
  }
}

function validateMutableFields(input, errors) {
  const name = typeof input?.name === 'string' ? input.name.trim() : ''
  if (!name) errors.name = 'Tên sản phẩm không được để trống.'
  else if (Array.from(name).length > 200) {
    errors.name = 'Tên sản phẩm không được vượt quá 200 ký tự.'
  }

  const priceNum = Number(input?.price)
  if (input?.price === '' || input?.price === null || input?.price === undefined || !Number.isFinite(priceNum)) {
    errors.price = 'Giá niêm yết phải là số hợp lệ.'
  } else if (priceNum < 0 || priceNum > MAX_PRICE) {
    errors.price = 'Giá niêm yết phải nằm trong khoảng 0 đến 999.999.999.999,99 VND.'
  }

  const warrantyNum = Number(input?.warrantyMonths)
  if (!Number.isInteger(warrantyNum) || warrantyNum < 0 || warrantyNum > 120) {
    errors.warrantyMonths = 'Thời hạn bảo hành phải là số nguyên từ 0 đến 120 tháng.'
  }

  try {
    const specsObj = buildSpecificationsObject(input?.specRows)
    const encoded = new TextEncoder().encode(JSON.stringify(specsObj))
    if (encoded.byteLength > MAX_SPEC_BYTES) {
      errors.specifications = 'Tổng kích thước thông số kỹ thuật vượt quá giới hạn 64 KB.'
    }
  } catch (err) {
    errors.specifications = err?.message || 'Thông số kỹ thuật không hợp lệ.'
  }
}

export function buildSpecificationsObject(specRows) {
  if (!Array.isArray(specRows)) return {}
  const result = {}
  const seenKeys = new Set()
  for (const row of specRows) {
    const key = typeof row?.key === 'string' ? row.key.trim() : ''
    const rawVal = row?.value === undefined || row?.value === null ? '' : String(row.value).trim()
    if (!key && !rawVal) continue
    if (!key) throw new Error('Tên thông số không được để trống khi đã nhập giá trị.')
    if (seenKeys.has(key)) throw new Error(`Thông số "${key}" đang bị trùng tên.`)
    seenKeys.add(key)
    if (rawVal === 'true') result[key] = true
    else if (rawVal === 'false') result[key] = false
    else if (rawVal !== '' && /^-?\d+(\.\d+)?$/.test(rawVal) && Number.isSafeInteger(Number(rawVal))) {
      result[key] = Number(rawVal)
    } else {
      result[key] = rawVal
    }
  }
  return result
}

export function specsToEditableRows(specifications) {
  if (!specifications || typeof specifications !== 'object' || Array.isArray(specifications)) {
    return [{ key: '', value: '' }]
  }
  const entries = Object.entries(specifications)
  if (entries.length === 0) return [{ key: '', value: '' }]
  return entries.map(([key, value]) => ({
    key,
    value: value === null || value === undefined ? '' : String(value),
  }))
}

export function formatCategoryLabel(category, categoriesById) {
  if (!category || typeof category.name !== 'string') return 'Danh mục chưa xác định'
  if (category.parent_id && categoriesById instanceof Map) {
    const parent = categoriesById.get(category.parent_id)
    if (parent?.name) return `${parent.name} / ${category.name}`
  }
  return category.name
}

export async function loadCatalogBrands(
  { accessToken, storeId = null, signal },
  client = httpClient,
) {
  if (typeof accessToken !== 'string' || !accessToken.trim()) {
    throw new Error('AUTHENTICATION_REQUIRED')
  }
  const params = {}
  if (isCanonicalUuid(storeId)) params.store_id = storeId.trim()

  const { data } = await client.get('/v1/brands', {
    headers: { Authorization: `Bearer ${accessToken}` },
    params,
    signal,
  })
  return {
    items: Array.isArray(data?.items) ? data.items : [],
    count: Number.isInteger(data?.count) ? data.count : 0,
  }
}

export async function loadCatalogCategories(
  { accessToken, storeId = null, signal },
  client = httpClient,
) {
  if (typeof accessToken !== 'string' || !accessToken.trim()) {
    throw new Error('AUTHENTICATION_REQUIRED')
  }
  const params = {}
  if (isCanonicalUuid(storeId)) params.store_id = storeId.trim()

  const { data } = await client.get('/v1/categories', {
    headers: { Authorization: `Bearer ${accessToken}` },
    params,
    signal,
  })
  return {
    items: Array.isArray(data?.items) ? data.items : [],
    count: Number.isInteger(data?.count) ? data.count : 0,
  }
}

export async function loadCatalogProducts(
  { accessToken, storeId = null, query = '', active = null, brandId = null, categoryId = null, limit = 20, offset = 0, signal },
  client = httpClient,
) {
  if (typeof accessToken !== 'string' || !accessToken.trim()) {
    throw new Error('AUTHENTICATION_REQUIRED')
  }
  const params = { limit, offset }
  if (typeof query === 'string' && query.trim()) params.query = query.trim()
  if (typeof active === 'boolean') params.active = active
  if (isCanonicalUuid(brandId)) params.brand_id = brandId.trim()
  if (isCanonicalUuid(categoryId)) params.category_id = categoryId.trim()
  if (isCanonicalUuid(storeId)) params.store_id = storeId.trim()

  const { data } = await client.get('/v1/products', {
    headers: { Authorization: `Bearer ${accessToken}` },
    params,
    signal,
  })
  return {
    items: Array.isArray(data?.items) ? data.items : [],
    limit: Number.isInteger(data?.limit) ? data.limit : limit,
    offset: Number.isInteger(data?.offset) ? data.offset : offset,
    count: Number.isInteger(data?.count) ? data.count : 0,
  }
}

export async function createCatalogProduct({ accessToken, input, signal }, client = httpClient) {
  if (typeof accessToken !== 'string' || !accessToken.trim()) {
    throw new Error('AUTHENTICATION_REQUIRED')
  }
  const check = validateCreateProductInput(input)
  if (!check.valid) {
    const err = new Error('CLIENT_VALIDATION_FAILED')
    err.validationErrors = check.errors
    throw err
  }
  const { data } = await client.post('/v1/products', check.payload, {
    headers: { Authorization: `Bearer ${accessToken}` },
    signal,
  })
  return data
}

export async function updateCatalogProduct(
  { accessToken, productId, expectedRevision, input, signal },
  client = httpClient,
) {
  if (typeof accessToken !== 'string' || !accessToken.trim()) {
    throw new Error('AUTHENTICATION_REQUIRED')
  }
  if (!isCanonicalUuid(productId)) {
    throw new Error('INVALID_PRODUCT_ID')
  }
  const check = validateUpdateProductInput(input, expectedRevision)
  if (!check.valid) {
    const err = new Error('CLIENT_VALIDATION_FAILED')
    err.validationErrors = check.errors
    throw err
  }
  const { data } = await client.put(`/v1/products/${encodeURIComponent(productId)}`, check.payload, {
    headers: { Authorization: `Bearer ${accessToken}` },
    signal,
  })
  return data
}

export async function deactivateCatalogProduct(
  { accessToken, productId, expectedRevision, signal },
  client = httpClient,
) {
  if (typeof accessToken !== 'string' || !accessToken.trim()) {
    throw new Error('AUTHENTICATION_REQUIRED')
  }
  if (!isCanonicalUuid(productId) || !Number.isInteger(expectedRevision) || expectedRevision < 0) {
    throw new Error('INVALID_PRODUCT_STATE')
  }
  const { data } = await client.delete(`/v1/products/${encodeURIComponent(productId)}`, {
    headers: { Authorization: `Bearer ${accessToken}` },
    params: { expected_revision: expectedRevision },
    signal,
  })
  return data
}

export function extractCatalogMetadataOptions(items) {
  const brandIds = new Set()
  const categoryIds = new Set()
  for (const item of items || []) {
    if (typeof item?.brand_id === 'string' && item.brand_id) brandIds.add(item.brand_id)
    if (typeof item?.category_id === 'string' && item.category_id) categoryIds.add(item.category_id)
  }
  return {
    brandIds: Array.from(brandIds).sort(),
    categoryIds: Array.from(categoryIds).sort(),
  }
}

export function filterCatalogRows(items, { brandId = 'all', categoryId = 'all' } = {}) {
  return (items || []).filter((item) => {
    if (brandId !== 'all' && item?.brand_id !== brandId) return false
    if (categoryId !== 'all' && item?.category_id !== categoryId) return false
    return true
  })
}

export function classifyCatalogError(error, operation = 'read') {
  if (error?.message === 'AUTHENTICATION_REQUIRED') {
    return { state: 'auth-required', message: 'Phiên đăng nhập không hợp lệ hoặc đã hết hạn.' }
  }
  const status = error?.response?.status
  const code = error?.response?.data?.code
  if (status === 401) {
    return { state: 'auth-required', message: 'Phiên đăng nhập không hợp lệ hoặc đã hết hạn.' }
  }
  if (status === 403) {
    if (operation === 'read') {
      return { state: 'forbidden', message: 'Tài khoản hiện tại không có quyền xem danh mục sản phẩm.' }
    }
    return {
      state: 'forbidden',
      message: 'Thao tác bị từ chối: chỉ tài khoản Quản trị danh mục mới có quyền thêm hoặc chỉnh sửa sản phẩm.',
    }
  }
  if (status === 404) {
    return {
      state: 'empty',
      message: 'Không tìm thấy sản phẩm, thương hiệu hoặc danh mục tương ứng trong hệ thống.',
    }
  }
  if (status === 409) {
    if (code === 'REVISION_CONFLICT') {
      return {
        state: 'revision-conflict',
        message: 'Sản phẩm vừa được người khác cập nhật (lệch phiên bản revision). Vui lòng tải lại dữ liệu mới nhất trước khi lưu.',
      }
    }
    if (code === 'DUPLICATE') {
      return {
        state: 'duplicate',
        message: 'Mã SKU này đã tồn tại trong danh mục (không phân biệt chữ hoa/thường). Vui lòng chọn SKU khác.',
      }
    }
    return { state: 'conflict', message: 'Trạng thái dữ liệu vừa thay đổi. Vui lòng tải lại danh sách.' }
  }
  if (status === 400 || status === 422) {
    return {
      state: 'validation',
      message: 'Dữ liệu nhập chưa thỏa mãn ràng buộc danh mục (kiểm tra SKU, tên, giá niêm yết hoặc tháng bảo hành).',
    }
  }
  return {
    state: 'error',
    message: 'Không thể kết nối dịch vụ quản trị danh mục. Vui lòng thử lại sau.',
  }
}

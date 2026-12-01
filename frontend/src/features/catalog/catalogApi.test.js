import assert from 'node:assert/strict'
import test from 'node:test'
import {
  buildEditProductDraft,
  buildSpecificationsObject,
  canManageCatalogRole,
  classifyCatalogError,
  createCatalogProduct,
  deactivateCatalogProduct,
  extractCatalogMetadataOptions,
  filterCatalogRows,
  formatCategoryLabel,
  loadCatalogBrands,
  loadCatalogCategories,
  loadCatalogProducts,
  resolveProductActive,
  specsToEditableRows,
  updateCatalogProduct,
  validateCreateProductInput,
  validateUpdateProductInput,
} from './catalogApi.js'
import { formatSpecificationLabel, formatVnNumber } from '../../shared/utils/specLabels.js'

const STORE_ID = '00000000-0000-4000-8000-000000000010'
const BRAND_ID = '00000000-0000-4000-8000-000000000020'
const CATEGORY_ID = '00000000-0000-4000-8000-000000000021'
const PRODUCT_ID = '00000000-0000-4000-8000-000000000030'

test('canManageCatalogRole grants write UI only to CATALOG_MANAGER per V005', () => {
  assert.equal(canManageCatalogRole('CATALOG_MANAGER'), true)
  assert.equal(canManageCatalogRole('CASHIER'), false)
  assert.equal(canManageCatalogRole('STORE_MANAGER'), false)
  assert.equal(canManageCatalogRole('WAREHOUSE_STAFF'), false)
  assert.equal(canManageCatalogRole(null), false)
})

test('loadCatalogProducts passes store_id only for store-scoped actors and forwards pagination', async () => {
  const calls = []
  const client = {
    async get(path, config) {
      calls.push([path, config])
      return { data: { items: [{ product_id: PRODUCT_ID }], limit: 20, offset: 20, count: 1 } }
    },
  }

  const scoped = await loadCatalogProducts(
    { accessToken: 'jwt', storeId: STORE_ID, query: 'TV', active: true, limit: 20, offset: 20 },
    client,
  )
  assert.equal(scoped.count, 1)
  assert.equal(calls[0][1].params.store_id, STORE_ID)
  assert.equal(calls[0][1].params.query, 'TV')
  assert.equal(calls[0][1].params.active, true)
  assert.equal(calls[0][1].params.offset, 20)

  await loadCatalogProducts({ accessToken: 'jwt', storeId: null, limit: 10, offset: 0 }, client)
  assert.equal('store_id' in calls[1][1].params, false)
})

test('validateCreateProductInput enforces SKU, UUIDs, price and warranty bounds', () => {
  const bad = validateCreateProductInput({
    sku: 'BAD SKU',
    brandId: 'invalid',
    categoryId: CATEGORY_ID,
    name: '  ',
    price: -100,
    warrantyMonths: 150,
    specRows: [{ key: 'ram', value: '8GB' }],
  })
  assert.equal(bad.valid, false)
  assert.ok(bad.errors.sku)
  assert.ok(bad.errors.brandId)
  assert.ok(bad.errors.name)
  assert.ok(bad.errors.price)
  assert.ok(bad.errors.warrantyMonths)

  const ok = validateCreateProductInput({
    sku: 'demo-tv-65',
    brandId: BRAND_ID,
    categoryId: CATEGORY_ID,
    name: 'Tivi 65 inch',
    price: '18500000',
    warrantyMonths: 24,
    specRows: [{ key: 'screen_inches', value: '65' }, { key: 'hdr', value: 'true' }],
  })
  assert.equal(ok.valid, true)
  assert.equal(ok.payload.sku, 'DEMO-TV-65')
  assert.deepEqual(ok.payload.specifications, { screen_inches: 65, hdr: true })
})

test('create, update and deactivate send exact ProductCatalogController contracts', async () => {
  const calls = []
  const client = {
    async post(path, body, config) {
      calls.push(['POST', path, body, config])
      return { data: { product_id: PRODUCT_ID, revision: 0, active: true } }
    },
    async put(path, body, config) {
      calls.push(['PUT', path, body, config])
      return { data: { product_id: PRODUCT_ID, revision: 1, active: true } }
    },
    async delete(path, config) {
      calls.push(['DELETE', path, config])
      return { data: { product_id: PRODUCT_ID, revision: 2, active: false } }
    },
  }

  await createCatalogProduct(
    {
      accessToken: 'jwt',
      input: {
        sku: 'NEW-01',
        brandId: BRAND_ID,
        categoryId: CATEGORY_ID,
        name: 'Loa mới',
        price: 1200000,
        warrantyMonths: 12,
        specRows: [{ key: 'power_w', value: '120' }],
      },
    },
    client,
  )
  assert.equal(calls[0][0], 'POST')
  assert.equal(calls[0][1], '/v1/products')
  assert.equal(calls[0][2].warranty_months, 12)

  await updateCatalogProduct(
    {
      accessToken: 'jwt',
      productId: PRODUCT_ID,
      expectedRevision: 0,
      input: {
        name: 'Loa mới V2',
        price: 1300000,
        warrantyMonths: 24,
        active: true,
        specRows: specsToEditableRows({ power_w: 120 }),
      },
    },
    client,
  )
  assert.equal(calls[1][0], 'PUT')
  assert.equal(calls[1][1], `/v1/products/${PRODUCT_ID}`)
  assert.equal(calls[1][2].expected_revision, 0)

  await deactivateCatalogProduct(
    { accessToken: 'jwt', productId: PRODUCT_ID, expectedRevision: 1 },
    client,
  )
  assert.equal(calls[2][0], 'DELETE')
  assert.equal(calls[2][2].params.expected_revision, 1)
})

test('classifyCatalogError handles 403, DUPLICATE and REVISION_CONFLICT safely', () => {
  assert.equal(classifyCatalogError({ response: { status: 403 } }, 'write').state, 'forbidden')
  assert.equal(
    classifyCatalogError({ response: { status: 409, data: { code: 'DUPLICATE' } } }, 'write').state,
    'duplicate',
  )
  assert.equal(
    classifyCatalogError({ response: { status: 409, data: { code: 'REVISION_CONFLICT' } } }, 'write').state,
    'revision-conflict',
  )
  assert.equal(classifyCatalogError({ response: { status: 422 } }, 'write').state, 'validation')
})

test('extractCatalogMetadataOptions, filterCatalogRows and buildSpecificationsObject work accurately', () => {
  const rows = [
    { product_id: '1', brand_id: BRAND_ID, category_id: CATEGORY_ID },
    { product_id: '2', brand_id: BRAND_ID, category_id: '00000000-0000-4000-8000-000000000022' },
  ]
  const meta = extractCatalogMetadataOptions(rows)
  assert.deepEqual(meta.brandIds, [BRAND_ID])
  assert.equal(meta.categoryIds.length, 2)
  assert.equal(filterCatalogRows(rows, { brandId: BRAND_ID, categoryId: CATEGORY_ID }).length, 1)
  assert.throws(() => buildSpecificationsObject([{ key: 'k', value: '1' }, { key: 'k', value: '2' }]), /trùng tên/)
})

test('loadCatalogBrands, loadCatalogCategories and filtered products obey global/store RBAC scope', async () => {
  const calls = []
  const client = {
    async get(path, config) {
      calls.push([path, config])
      if (path === '/v1/brands') {
        return { data: { items: [{ brand_id: BRAND_ID, name: 'Hãng DEMO' }], count: 1 } }
      }
      if (path === '/v1/categories') {
        return { data: { items: [{ category_id: CATEGORY_ID, parent_id: null, name: 'Tivi DEMO' }], count: 1 } }
      }
      return { data: { items: [], limit: 20, offset: 0, count: 0 } }
    },
  }

  const brands = await loadCatalogBrands({ accessToken: 'jwt', storeId: null }, client)
  assert.equal(brands.items[0].name, 'Hãng DEMO')
  assert.equal('store_id' in calls[0][1].params, false)

  const cats = await loadCatalogCategories({ accessToken: 'jwt', storeId: STORE_ID }, client)
  assert.equal(cats.items[0].name, 'Tivi DEMO')
  assert.equal(calls[1][1].params.store_id, STORE_ID)

  await loadCatalogProducts(
    { accessToken: 'jwt', storeId: STORE_ID, brandId: BRAND_ID, categoryId: CATEGORY_ID },
    client,
  )
  assert.equal(calls[2][1].params.brand_id, BRAND_ID)
  assert.equal(calls[2][1].params.category_id, CATEGORY_ID)

  const parentId = '00000000-0000-4000-8000-000000000020'
  const byId = new Map([[parentId, { category_id: parentId, parent_id: null, name: 'Điện tử' }]])
  assert.equal(
    formatCategoryLabel({ category_id: CATEGORY_ID, parent_id: parentId, name: 'Tivi OLED' }, byId),
    'Điện tử / Tivi OLED',
  )
})

test('BUG-CAT-01: buildEditProductDraft and validateUpdateProductInput preserve exact active state across 6 scenarios', async () => {
  const baseActiveProduct = {
    product_id: PRODUCT_ID,
    sku: 'DEMO-HDMI-3M',
    brand_id: BRAND_ID,
    category_id: CATEGORY_ID,
    name: 'Cáp HDMI 4K 3m DEMO',
    price: 250000,
    warranty_months: 12,
    active: true,
    revision: 0,
    specifications: { length_m: 3, resolution: '4K' },
  }

  // Scenario 1: edit active product name/specs while keeping active=true
  const draft1 = buildEditProductDraft(baseActiveProduct)
  assert.equal(draft1.active, true)
  const check1 = validateUpdateProductInput({ ...draft1, name: 'Cáp HDMI 4K 3m Bản mới' }, 0)
  assert.equal(check1.valid, true)
  assert.equal(check1.payload.active, true)
  assert.deepEqual(check1.payload.specifications, { length_m: 3, resolution: '4K' })

  // Scenario 2: edit ONLY price (250000 -> 270000) keeps active=true and does not flip to false
  const putBodies = []
  const client = {
    async put(_path, body) {
      putBodies.push(body)
      return { data: { product_id: PRODUCT_ID, revision: body.expected_revision + 1, active: body.active } }
    },
  }
  const priceOnlyRes = await updateCatalogProduct(
    {
      accessToken: 'jwt',
      productId: PRODUCT_ID,
      expectedRevision: 0,
      input: { ...draft1, price: '270000' },
    },
    client,
  )
  assert.equal(putBodies[0].price, 270000)
  assert.equal(putBodies[0].active, true)
  assert.equal(priceOnlyRes.active, true)

  // Scenario 3: edit inactive product (even when API uses active=false or is_active=false) preserves active=false
  const inactiveDraft = buildEditProductDraft({ ...baseActiveProduct, active: false, revision: 1 })
  assert.equal(inactiveDraft.active, false)
  assert.equal(resolveProductActive({ is_active: false }), false)
  const check3 = validateUpdateProductInput({ ...inactiveDraft, price: '280000' }, 1)
  assert.equal(check3.valid, true)
  assert.equal(check3.payload.active, false)

  // Scenario 4: deliberately deactivate active=true -> active=false
  const check4 = validateUpdateProductInput({ ...draft1, active: false }, 1)
  assert.equal(check4.valid, true)
  assert.equal(check4.payload.active, false)

  // Scenario 5: deliberately reactivate active=false -> active=true
  const check5 = validateUpdateProductInput({ ...inactiveDraft, active: true }, 1)
  assert.equal(check5.valid, true)
  assert.equal(check5.payload.active, true)

  // Scenario 6: missing non-boolean active is rejected explicitly instead of coercing !== false, and 409 revision conflict classified cleanly
  const check6 = validateUpdateProductInput({ ...draft1, active: undefined }, 1)
  assert.equal(check6.valid, false)
  assert.ok(check6.errors.active)
  assert.equal(
    classifyCatalogError({ response: { status: 409, data: { code: 'REVISION_CONFLICT' } } }, 'write').state,
    'revision-conflict',
  )
})

test('Specification display labels localize Vietnamese UI without altering API payload keys and UI copy hides internal codes', () => {
  assert.equal(formatSpecificationLabel('length_m'), 'Chiều dài (m)')
  assert.equal(formatSpecificationLabel('resolution'), 'Độ phân giải')
  assert.equal(formatVnNumber(100005), '100.005')
  const forbiddenMsg = classifyCatalogError({ response: { status: 403 } }, 'write').message
  assert.equal(/V005|D35|catalog\.read|catalog\.write|CATALOG_MANAGER/.test(forbiddenMsg), false)
})

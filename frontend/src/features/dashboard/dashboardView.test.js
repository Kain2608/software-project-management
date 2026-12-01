import test from 'node:test'
import assert from 'node:assert/strict'
import {
  REFRESH_INTERVAL_MS,
  aiEffectivenessView,
  buildDashboardChartModels,
  dashboardUtcRange,
  dataAgeSeconds,
  shiftVietnamDay,
  todayInVietnam,
} from './dashboardView.js'

test('refresh interval satisfies the one-minute criterion', () => {
  assert.ok(REFRESH_INTERVAL_MS <= 60_000)
})

test('missing or empty AI block renders N/A and zeros, never NaN', () => {
  for (const data of [undefined, {}, { ai_effectiveness: null }]) {
    const view = aiEffectivenessView(data)
    assert.equal(view.shareLabel, 'N/A')
    assert.equal(view.acceptanceLabel, 'N/A')
    assert.equal(view.hasSales, false)
    assert.equal(view.revenue, 0)
  assert.deepEqual(view.sources.map((s) => s.count), [0, 0, 0, 0])
  }
})

test('attributed sales are passed through from the backend without recomputation', () => {
  const view = aiEffectivenessView({
    ai_acceptance_rate: null,
    ai_effectiveness: {
      state: 'ATTRIBUTION_ESTIMATE',
      attributed_order_count: 2,
      attributed_item_count: 3,
      attributed_revenue: 250,
      revenue_share_percent: 12.5,
      source_breakdown: { LLM: 0, CACHE: 1, RULE: 1, MOCK: 1 },
    },
  })
  assert.equal(view.hasSales, true)
  assert.equal(view.shareLabel, '12.5%')
  assert.equal(view.revenue, 250)
  assert.deepEqual(view.sources.map((s) => s.count), [0, 1, 1, 1])
})

test('data age handles bad timestamps', () => {
  assert.equal(dataAgeSeconds('2026-11-20T10:00:00Z', Date.parse('2026-11-20T10:00:42Z')), 42)
  assert.equal(dataAgeSeconds('garbage'), null)
  assert.equal(dataAgeSeconds('2026-11-20T10:00:10Z', Date.parse('2026-11-20T10:00:00Z')), 0)
})

test('default business date uses Vietnam timezone, not UTC', () => {
  assert.equal(todayInVietnam(new Date('2026-11-21T18:30:00Z')), '2026-11-22')
  assert.equal(todayInVietnam(new Date('2026-11-22T16:59:59Z')), '2026-11-22')
  assert.equal(todayInVietnam(new Date('2026-11-22T17:00:00Z')), '2026-11-23')
})

test('inclusive Vietnam days become exact half-open UTC instants', () => {
  assert.deepEqual(dashboardUtcRange('2026-11-01', '2026-11-22'), {
    from: '2026-10-31T17:00:00.000Z',
    to: '2026-11-22T17:00:00.000Z',
  })
  assert.deepEqual(dashboardUtcRange('2026-11-22', '2026-11-22'), {
    from: '2026-11-21T17:00:00.000Z',
    to: '2026-11-22T17:00:00.000Z',
  })
})

test('invalid, impossible, and reversed calendar dates fail closed', () => {
  const invalid = [
    ['', '2026-11-22'],
    ['2026-11-23', '2026-11-22'],
    ['2026-02-30', '2026-03-01'],
    ['2026-13-01', '2026-13-01'],
    ['2026-1-01', '2026-11-22'],
    [null, '2026-11-22'],
  ]
  for (const [from, to] of invalid) {
    assert.equal(dashboardUtcRange(from, to), null, `${from} ... ${to}`)
  }
})

test('shiftVietnamDay shifts calendar dates accurately in Vietnam timezone', () => {
  assert.equal(shiftVietnamDay('2026-11-25', -6), '2026-11-19')
  assert.equal(shiftVietnamDay('2026-03-01', -1), '2026-02-28')
  assert.equal(shiftVietnamDay('2026-02-30', -1), null)
})

test('buildDashboardChartModels computes proportional bars without NaN on zero data', () => {
  const emptyCharts = buildDashboardChartModels({})
  assert.equal(emptyCharts.movementBars.length, 4)
  assert.ok(emptyCharts.movementBars.every((b) => b.percent === 0))
  assert.deepEqual(emptyCharts.topProductBars, [])

  const charts = buildDashboardChartModels({
    received_movement_count: 8,
    sold_movement_count: 2,
    returned_movement_count: 0,
    available_device_count: 6,
    top_products: [
      { product_id: 'p1', sku: 'TV-55', name: 'TV 55', quantity: 4, amount: 48000000 },
      { product_id: 'p2', sku: 'SPK-1', name: 'Loa', quantity: 2, amount: 4000000 },
    ],
  })
  assert.equal(charts.movementBars[0].percent, 100)
  assert.equal(charts.movementBars[1].percent, 25)
  assert.equal(charts.topProductBars[0].percent, 100)
  assert.equal(charts.topProductBars[1].percent, 50)
})

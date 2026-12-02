import test from 'node:test'
import assert from 'node:assert/strict'
import {
  REFRESH_INTERVAL_MS,
  acceptanceNote,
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

test('measured acceptance rate is shown with its SHOWN/ACCEPTED explanation', () => {
  const view = aiEffectivenessView({ ai_acceptance_rate: 37.5, ai_acceptance_state: 'MEASURED' })
  assert.equal(view.acceptanceLabel, '37.5%')
  assert.match(view.acceptanceNote, /ACCEPTED/)
  assert.doesNotMatch(view.acceptanceNote, /N\/A/)
})

test('each N/A acceptance state explains why, including a database without the V010 ledger', () => {
  assert.match(aiEffectivenessView({ ai_acceptance_rate: null, ai_acceptance_state: 'N/A_NO_SHOWN_EVENTS' }).acceptanceNote, /Chưa có gợi ý/)
  assert.match(aiEffectivenessView({ ai_acceptance_rate: null, ai_acceptance_state: 'N/A_NO_ACCEPTANCE_EVENTS' }).acceptanceNote, /Chưa có gợi ý/)
  assert.match(aiEffectivenessView({ ai_acceptance_rate: null, ai_acceptance_state: 'N/A_EVENT_STORE_UNAVAILABLE' }).acceptanceNote, /V010/)
  assert.match(aiEffectivenessView({ ai_acceptance_rate: null, ai_acceptance_state: 'N/A_INCONSISTENT_COUNTS' }).acceptanceNote, /không nhất quán/)
  assert.match(aiEffectivenessView({}).acceptanceNote, /N\/A/)
  assert.match(acceptanceNote('SOMETHING_NEW'), /N\/A/)
})

test('a rate is shown only when the state is MEASURED and the value is within 0-100', () => {
  assert.equal(aiEffectivenessView({ ai_acceptance_rate: 40, ai_acceptance_state: 'MEASURED' }).acceptanceLabel, '40%')
  assert.equal(aiEffectivenessView({ ai_acceptance_rate: 40, ai_acceptance_state: 'N/A_NO_SHOWN_EVENTS' }).acceptanceLabel, 'N/A')
  assert.equal(aiEffectivenessView({ ai_acceptance_rate: 40 }).acceptanceLabel, 'N/A')
  assert.equal(aiEffectivenessView({ ai_acceptance_rate: 150, ai_acceptance_state: 'MEASURED' }).acceptanceLabel, 'N/A')
  assert.equal(aiEffectivenessView({ ai_acceptance_rate: null, ai_acceptance_state: 'MEASURED' }).acceptanceLabel, 'N/A')
})

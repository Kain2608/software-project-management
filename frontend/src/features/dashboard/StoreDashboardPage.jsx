import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { classifyDashboardError, loadStoreDashboard } from './dashboardApi.js'
import {
  REFRESH_INTERVAL_MS,
  aiEffectivenessView,
  buildDashboardChartModels,
  dashboardUtcRange,
  dataAgeSeconds,
  shiftVietnamDay,
  todayInVietnam,
} from './dashboardView.js'
import {
  AlertCircleIcon,
  BoxesIcon,
  CheckCircleIcon,
  DashboardChartIcon,
  InfoIcon,
  ReceiptIcon,
  RefreshIcon,
  SparklesIcon,
} from '../../shared/components/Icons.jsx'
import './dashboard.css'

const money = new Intl.NumberFormat('vi-VN', {
  style: 'currency',
  currency: 'VND',
  maximumFractionDigits: 0,
})

const ERROR_MESSAGES = {
  auth: 'Phiên đăng nhập không hợp lệ hoặc đã hết hạn. Vui lòng đăng nhập lại.',
  forbidden: 'Tài khoản không có quyền xem báo cáo quản lý (reports.read) tại cửa hàng này.',
  disabled: 'Báo cáo quản lý hiện đang tắt trên máy chủ.',
  error: 'Không thể tải dữ liệu Dashboard. Vui lòng kiểm tra kết nối máy chủ.',
}

export default function StoreDashboardPage({ accessToken, storeId }) {
  const today = todayInVietnam()
  const monthStart = `${today.slice(0, 8)}01`
  const [from, setFrom] = useState(monthStart)
  const [to, setTo] = useState(today)
  const [report, setReport] = useState(null)
  const [errorState, setErrorState] = useState(null)
  const [message, setMessage] = useState('')
  const [age, setAge] = useState(null)
  const [loading, setLoading] = useState(false)

  // The last *submitted* range drives refresh; changing inputs alone never changes the report scope.
  const active = useRef(null)
  const request = useRef({ sequence: 0, controller: null })

  const data =
    report?.storeId === storeId && report?.accessToken === accessToken
      ? report.data
      : null

  useEffect(() => {
    request.current.sequence += 1
    request.current.controller?.abort()
    request.current.controller = null
    active.current = null
    setReport(null)
    setErrorState(null)
    setMessage('')
    setLoading(false)
  }, [accessToken, storeId])

  useEffect(
    () => () => {
      request.current.sequence += 1
      request.current.controller?.abort()
    },
    [],
  )

  const fetchData = useCallback(
    async (silent = false, overrideRange = null) => {
      const targetFrom = overrideRange ? overrideRange.fromDay : from
      const targetTo = overrideRange ? overrideRange.toDay : to
      const submitted = silent ? active.current : dashboardUtcRange(targetFrom, targetTo)
      if (!submitted || !accessToken || !storeId) {
        if (!silent) {
          setErrorState('error')
          setMessage('Cần phiên đăng nhập, cửa hàng và khoảng ngày hợp lệ để tải báo cáo.')
        }
        return
      }

      request.current.controller?.abort()
      const controller = new AbortController()
      const sequence = ++request.current.sequence
      request.current.controller = controller

      if (!silent) {
        active.current = null
        setReport(null)
        setLoading(true)
        setErrorState(null)
        setMessage('')
      }

      try {
        const next = await loadStoreDashboard({
          storeId,
          from: submitted.from,
          to: submitted.to,
          accessToken,
          signal: controller.signal,
        })
        if (sequence !== request.current.sequence || controller.signal.aborted) return

        if (!silent) {
          active.current = { ...submitted, selectionFrom: targetFrom, selectionTo: targetTo }
        }
        setReport({ storeId, accessToken, data: next })
        setErrorState(null)
        setMessage('')
      } catch (error) {
        if (sequence !== request.current.sequence || controller.signal.aborted) return
        const category = classifyDashboardError(error)
        if (silent && (category === 'auth' || category === 'forbidden' || category === 'disabled')) {
          active.current = null
          setReport(null)
          setErrorState(category)
          setMessage(ERROR_MESSAGES[category])
        } else {
          setErrorState(silent ? 'stale-warning' : category)
          setMessage(
            silent
              ? 'Làm mới tự động chưa thành công; đang hiển thị số liệu đã tải trước đó.'
              : ERROR_MESSAGES[category],
          )
        }
      } finally {
        if (sequence === request.current.sequence) {
          request.current.controller = null
          if (!silent) setLoading(false)
        }
      }
    },
    [accessToken, from, storeId, to],
  )

  // Auto-load initial monthly summary whenever authenticated store context changes
  useEffect(() => {
    if (accessToken && storeId) {
      void fetchData(false, { fromDay: monthStart, toDay: today })
    }
  }, [accessToken, storeId])

  useEffect(() => {
    if (!data) return undefined
    const timer = setInterval(() => {
      if (active.current && !document.hidden) void fetchData(true)
    }, REFRESH_INTERVAL_MS)
    return () => clearInterval(timer)
  }, [data, fetchData])

  useEffect(() => {
    if (!data) return undefined
    setAge(dataAgeSeconds(data.generated_at))
    const tick = setInterval(() => setAge(dataAgeSeconds(data.generated_at)), 5000)
    return () => clearInterval(tick)
  }, [data])

  function submit(event) {
    event.preventDefault()
    if (!loading) void fetchData(false)
  }

  function applyPreset(presetFrom, presetTo) {
    setFrom(presetFrom)
    setTo(presetTo)
    if (!loading && accessToken && storeId) {
      void fetchData(false, { fromDay: presetFrom, toDay: presetTo })
    }
  }

  const validRange = dashboardUtcRange(from, to) !== null
  const canLoad = Boolean(accessToken && storeId && validRange && !loading)
  const pendingChanges = Boolean(
    data &&
      active.current &&
      (from !== active.current.selectionFrom || to !== active.current.selectionTo),
  )
  const ai = useMemo(() => (data ? aiEffectivenessView(data) : null), [data])
  const refunds = data?.refunds
  const interactions = data?.ai_interactions
  const charts = useMemo(() => (data ? buildDashboardChartModels(data) : null), [data])
  const sevenDaysAgo = shiftVietnamDay(today, -6) || today

  const isMonthPreset = from === monthStart && to === today
  const isSevenDayPreset = from === sevenDaysAgo && to === today
  const isTodayPreset = from === today && to === today

  return (
    <section className="dashboard-page" aria-labelledby="dashboard-page-title">
      <div className="dashboard-header">
        <div>
          <h2 id="dashboard-page-title">Hiệu suất kinh doanh cửa hàng</h2>
          <p>
            Số liệu thực từ giao dịch đã thanh toán và thiết bị tại kho. Tự động cập nhật mỗi 60 giây khi mở màn hình.
          </p>
        </div>

        {data && (
          <div className="dashboard-freshness" role="status">
            <span className="dashboard-freshness__dot" aria-hidden="true" />
            <span>
              Cập nhật lúc{' '}
              <strong>
                {new Date(data.generated_at).toLocaleTimeString('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh' })}
              </strong>
              {age != null && ` (${age} giây trước)`}
            </span>
          </div>
        )}
      </div>

      <div className="dashboard-controls">
        <div className="dashboard-presets" role="group" aria-label="Khoảng thời gian nhanh">
          <button
            type="button"
            className={`pos-filter-pill${isTodayPreset ? ' pos-filter-pill--active' : ''}`}
            onClick={() => applyPreset(today, today)}
            disabled={loading || !accessToken}
          >
            Hôm nay
          </button>
          <button
            type="button"
            className={`pos-filter-pill${isSevenDayPreset ? ' pos-filter-pill--active' : ''}`}
            onClick={() => applyPreset(sevenDaysAgo, today)}
            disabled={loading || !accessToken}
          >
            7 ngày qua
          </button>
          <button
            type="button"
            className={`pos-filter-pill${isMonthPreset ? ' pos-filter-pill--active' : ''}`}
            onClick={() => applyPreset(monthStart, today)}
            disabled={loading || !accessToken}
          >
            Tháng này
          </button>
        </div>

        <form className="dashboard-filter-form" onSubmit={submit}>
          <label>
            <span>Từ ngày</span>
            <input
              type="date"
              value={from}
              max={to || undefined}
              onChange={(e) => setFrom(e.target.value)}
            />
          </label>
          <label>
            <span>Đến ngày</span>
            <input
              type="date"
              value={to}
              min={from || undefined}
              onChange={(e) => setTo(e.target.value)}
            />
          </label>
          <button type="submit" className="dashboard-submit-btn" disabled={!canLoad}>
            <RefreshIcon size={15} />
            <span>{loading ? 'Đang tải…' : 'Tải báo cáo'}</span>
          </button>
        </form>
      </div>

      {(!accessToken || !storeId) && (
        <div className="sasms-banner sasms-banner--warn" role="status">
          <AlertCircleIcon size={17} />
          <span>Chưa có phiên đăng nhập và phạm vi cửa hàng hợp lệ để tải báo cáo thật.</span>
        </div>
      )}

      {!validRange && (
        <div className="sasms-banner sasms-banner--danger" role="alert">
          <AlertCircleIcon size={17} />
          <span>Khoảng ngày không hợp lệ. Ngày kết thúc phải lớn hơn hoặc bằng ngày bắt đầu.</span>
        </div>
      )}

      {pendingChanges && (
        <div className="sasms-banner sasms-banner--info" role="status">
          <InfoIcon size={17} />
          <span>Khoảng thời gian đã thay đổi. Nhấn “Tải báo cáo” để cập nhật số liệu theo kỳ mới.</span>
        </div>
      )}

      {message && (
        <div
          className={`sasms-banner sasms-banner--${errorState === 'stale-warning' ? 'warn' : 'danger'}`}
          role={errorState === 'stale-warning' ? 'status' : 'alert'}
        >
          <AlertCircleIcon size={17} />
          <div style={{ display: 'flex', alignItems: 'center', gap: 12, flexWrap: 'wrap' }}>
            <span>{message}</span>
            {errorState !== 'forbidden' && errorState !== 'auth' && canLoad && (
              <button
                type="button"
                className="dashboard-retry-btn"
                onClick={() => fetchData(false)}
              >
                Thử lại
              </button>
            )}
          </div>
        </div>
      )}

      {loading && !data && (
        <div className="dashboard-skeletons" aria-label="Đang tải số liệu báo cáo">
          <div className="dashboard-cards">
            {[1, 2, 3, 4].map((i) => (
              <div key={i} className="sasms-skeleton" style={{ height: 108 }} />
            ))}
          </div>
          <div className="dashboard-charts-grid">
            <div className="sasms-skeleton" style={{ height: 240 }} />
            <div className="sasms-skeleton" style={{ height: 240 }} />
          </div>
        </div>
      )}

      {data && (
        <>
          <div className="dashboard-cards">
            <article className="kpi-card kpi-card--primary">
              <div className="kpi-card__head">
                <small>Doanh thu đã thanh toán</small>
                <span className="kpi-card__icon">
                  <DashboardChartIcon size={17} />
                </span>
              </div>
              <strong className="tabular-nums">{money.format(data.gross_paid_revenue)}</strong>
              <span className="kpi-card__foot">Tổng doanh thu ghi nhận trong kỳ chọn</span>
            </article>

            <article className="kpi-card">
              <div className="kpi-card__head">
                <small>Số đơn đã thanh toán</small>
                <span className="kpi-card__icon">
                  <CheckCircleIcon size={17} />
                </span>
              </div>
              <strong className="tabular-nums">{data.paid_order_count}</strong>
              <span className="kpi-card__foot">Đơn hoàn tất thanh toán hợp lệ</span>
            </article>

            <article className="kpi-card">
              <div className="kpi-card__head">
                <small>Thiết bị khả dụng</small>
                <span className="kpi-card__icon">
                  <BoxesIcon size={17} />
                </span>
              </div>
              <strong className="tabular-nums">{data.available_device_count}</strong>
              <span className="kpi-card__foot">Sẵn sàng bán tại kho cửa hàng</span>
            </article>

            <article className="kpi-card">
              <div className="kpi-card__head">
                <small>Nhập / Bán / Trả hàng</small>
                <span className="kpi-card__icon">
                  <ReceiptIcon size={17} />
                </span>
              </div>
              <strong className="tabular-nums">
                {data.received_movement_count} / {data.sold_movement_count} / {data.returned_movement_count}
              </strong>
              <span className="kpi-card__foot">Tổng lượt biến động kho trong kỳ</span>
            </article>
          </div>

          <section className="dashboard-panel" aria-labelledby="dashboard-refunds-title">
            <div className="dashboard-panel__head">
              <div><h3 id="dashboard-refunds-title">Hoàn tiền và doanh thu thuần</h3>
                <p>Khoản hoàn xác nhận được tính theo ngày xác nhận trong kỳ đã chọn.</p></div>
            </div>
            {refunds?.state === 'AVAILABLE' ? <div className="dashboard-ai-kpis">
              <article><small>Hoàn tiền đã xác nhận</small><strong>{money.format(refunds.confirmed_amount)}</strong></article>
              <article><small>Doanh thu thuần</small><strong>{money.format(refunds.net_revenue)}</strong></article>
              <article><small>Số khoản hoàn</small><strong>{refunds.refund_count}</strong></article>
              <article><small>Số lượt đổi thiết bị</small><strong>{refunds.exchange_count}</strong></article>
            </div> : <p role="status">Chưa có nguồn dữ liệu hoàn tiền. Doanh thu thuần chưa xác định.</p>}
          </section>

          <div className="dashboard-charts-grid">
            <article className="dashboard-panel" aria-labelledby="chart-movements-title">
              <div className="dashboard-panel__head">
                <div>
                  <h3 id="chart-movements-title">Biến động kho &amp; tồn hiện tại</h3>
                  <p>So sánh số lượng thiết bị nhập kho, bán ra, trả hàng trong kỳ và tồn khả dụng.</p>
                </div>
              </div>

              <div className="dashboard-vchart" role="img" aria-label="Biểu đồ cột biến động kho trong kỳ">
                {charts.movementBars.map((bar) => (
                  <div key={bar.id} className="dashboard-vchart__col">
                    <span className="dashboard-vchart__val tabular-nums">{bar.count}</span>
                    <div className="dashboard-vchart__track">
                      <div
                        className={`dashboard-vchart__fill dashboard-vchart__fill--${bar.tone}`}
                        style={{ height: `${Math.max(bar.count > 0 ? 8 : 0, bar.percent)}%` }}
                      />
                    </div>
                    <span className="dashboard-vchart__label">{bar.label}</span>
                  </div>
                ))}
              </div>
            </article>

            <article className="dashboard-panel" aria-labelledby="chart-top-products-title">
              <div className="dashboard-panel__head">
                <div>
                  <h3 id="chart-top-products-title">Sản phẩm bán nhiều trong kỳ</h3>
                  <p>Xếp hạng theo số lượng thiết bị đã thanh toán tại cửa hàng.</p>
                </div>
              </div>

              {charts.topProductBars.length === 0 ? (
                <div className="dashboard-empty-box">
                  <strong>Chưa có sản phẩm bán ra trong kỳ đã chọn</strong>
                  <span>Thử mở rộng khoảng ngày để xem thống kê sản phẩm bán chạy.</span>
                </div>
              ) : (
                <ul className="dashboard-hbar-list">
                  {charts.topProductBars.map((product) => (
                    <li key={product.productId} className="dashboard-hbar-item">
                      <div className="dashboard-hbar-item__top">
                        <div>
                          <strong>{product.name}</strong>
                          <code>{product.sku}</code>
                        </div>
                        <div className="dashboard-hbar-item__nums tabular-nums">
                          <strong>{product.quantity} chiếc</strong>
                          <span>{money.format(product.amount)}</span>
                        </div>
                      </div>
                      <div className="dashboard-hbar-track">
                        <div
                          className="dashboard-hbar-fill"
                          style={{ width: `${Math.max(product.quantity > 0 ? 6 : 0, product.percent)}%` }}
                        />
                      </div>
                    </li>
                  ))}
                </ul>
              )}
            </article>
          </div>
          <ul className="dashboard-sources">
            {ai.sources.map((s) => <li key={s.key}><span>{s.label}</span><strong>{s.count}</strong></li>)}
          </ul>
          <p className="dashboard-note">
            Doanh thu có gợi ý AI là ước lượng quy gán, không chứng minh khách hàng đã chấp nhận gợi ý.
            {' '}{ai.acceptanceNote}
          </p>

          <section className="dashboard-panel dashboard-ai-section" aria-labelledby="dashboard-ai-title">
            <div className="dashboard-panel__head">
              <div className="dashboard-ai-title">
                <SparklesIcon size={18} />
                <div>
                  <h3 id="dashboard-ai-title">Hiệu quả gợi ý bán kèm</h3>
                  <p>
                    {ai.hasSales
                      ? 'Số liệu quy gán từ các mặt hàng có phát sinh gợi ý trong kỳ.'
                      : 'Chưa có đơn hàng quy gán gợi ý bán kèm trong kỳ.'}
                  </p>
                </div>
              </div>
              <span className="sasms-badge sasms-badge--neutral">
                {ai.state === 'ATTRIBUTION_ESTIMATE' ? 'Ước lượng quy gán' : 'Chưa phát sinh quy gán'}
              </span>
            </div>

            <div className="dashboard-ai-kpis" data-testid="ai-effectiveness">
              <article>
                <small>Doanh thu quy gán (ước lượng)</small>
                <strong className="tabular-nums">{money.format(ai.revenue)}</strong>
              </article>
              <article>
                <small>Tỷ trọng trên tổng doanh thu</small>
                <strong className="tabular-nums">{ai.shareLabel}</strong>
              </article>
              <article>
                <small>Đơn / Dòng hàng có gợi ý</small>
                <strong className="tabular-nums">{ai.orders} / {ai.items}</strong>
              </article>
            </div>

            {interactions?.state === 'AVAILABLE' ? <div className="dashboard-ai-kpis" aria-label="Tương tác đã ghi nhận">
              <article><small>Gợi ý đã hiển thị</small><strong>{interactions.shown}</strong></article>
              <article><small>Gợi ý được chấp nhận</small><strong>{interactions.accepted}</strong></article>
              <article><small>Tỷ lệ chấp nhận</small><strong>{ai.acceptanceLabel}</strong></article>
            </div> : <p role="status">Nguồn tương tác chưa khả dụng · N/A</p>}

            {interactions?.state === 'AVAILABLE' && interactions.shown > 0 && <>
              <h4>Tương tác theo nguồn</h4>
              <div className="dashboard-ai-sources">
                {Object.entries(interactions.source_breakdown).map(([source, count]) => <div key={source} className="dashboard-source-card">
                  <span>{{ AI: 'AI Gateway', CACHE: 'Kết quả lưu đệm', MOCK: 'Mô phỏng', RULE_FALLBACK: 'Quy tắc dự phòng' }[source] ?? source}</span>
                  <strong>{count.accepted}/{count.shown}</strong>
                </div>)}
              </div>
            </>}

            <div className="dashboard-ai-sources">
              {ai.sources.map((s) => (
                <div key={s.key} className="dashboard-source-card">
                  <span>{s.label}</span>
                  <strong className="tabular-nums">{s.count}</strong>
                </div>
              ))}
            </div>

            <p className="dashboard-note">
              <InfoIcon size={15} />
              <span>
                Quy gán doanh thu là ước lượng trên đơn PAID. Các nhóm quy gán lịch sử giữ nhãn nguồn đã ghi.
                Tỷ lệ chấp nhận đo số gợi ý được chọn trên số gợi ý hiển thị hợp lệ trong kỳ, cùng đơn vị đếm recommendation. Không phát sinh hiển thị thì tỷ lệ là N/A.
              </span>
            </p>
          </section>
        </>
      )}
    </section>
  )
}

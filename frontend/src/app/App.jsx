import { useEffect, useState } from 'react'
import PosPage from '../features/pos/PosPage.jsx'
import InventoryOverviewPage from '../features/inventory/InventoryOverviewPage.jsx'
import CatalogManagementPage from '../features/catalog/CatalogManagementPage.jsx'
import GoodsReceivingPage from '../features/inbound/GoodsReceivingPage.jsx'
import QrCameraScanner from '../features/qr/QrCameraScanner.jsx'
import DeviceHistoryPage from '../features/deviceHistory/DeviceHistoryPage.jsx'
import StoreDashboardPage from '../features/dashboard/StoreDashboardPage.jsx'
import OnlineOrderPage from '../features/online/OnlineOrderPage.jsx'
import OrderManagementPage from '../features/orders/OrderManagementPage.jsx'
import LogisticsPage from '../features/logistics/LogisticsPage.jsx'
import ReturnsManagementPage from '../features/returns/ReturnsManagementPage.jsx'
import WarrantyPage from '../features/warranty/WarrantyPage.jsx'
import NotificationsPage from '../features/notifications/NotificationsPage.jsx'
import { resolveAuthSession } from './authContext.js'
import {
  BellIcon,
  BoxesIcon,
  ChevronLeftIcon,
  ChevronRightIcon,
  CloseIcon,
  DashboardChartIcon,
  GlobeCartIcon,
  HistoryClockIcon,
  LogOutIcon,
  MenuIcon,
  PackageInboundIcon,
  PosRegisterIcon,
  QrScanIcon,
  ReceiptIcon,
  SasmsLogoMark,
  ShieldCheckIcon,
  StoreIcon,
  TruckIcon,
  WrenchIcon,
} from '../shared/components/Icons.jsx'

const SCREENS = {
  pos: {
    group: 'Bán hàng',
    breadcrumb: 'Bán hàng tại quầy',
    title: 'Bán hàng tại quầy (POS)',
    subtitle: 'Tra cứu sản phẩm theo kho, lập giỏ hàng, gán Serial/IMEI và hoàn tất thanh toán.',
  },
  inventory: {
    group: 'Kho & Danh mục',
    breadcrumb: 'Danh mục & Tồn kho',
    title: 'Danh mục & Tồn kho cửa hàng',
    subtitle: 'Theo dõi giá niêm yết, tồn khả dụng, đang giữ hàng và thông số kỹ thuật sản phẩm.',
  },
  catalog: {
    group: 'Kho & Danh mục',
    breadcrumb: 'Quản trị danh mục',
    title: 'Quản trị danh mục sản phẩm',
    subtitle: 'Tìm kiếm, phân trang, xem thông số kỹ thuật và quản lý sản phẩm theo phân quyền.',
  },
  inbound: {
    group: 'Kho & Danh mục',
    breadcrumb: 'Nhập kho Serial/IMEI',
    title: 'Nhập kho theo lô Serial / IMEI',
    subtitle: 'Kiểm tra định danh thiết bị, phát hiện trùng lặp và xác nhận nhập kho nguyên tử.',
  },
  qr: {
    group: 'Tra cứu & Hậu mãi',
    breadcrumb: 'Quét QR & Bảo hành',
    title: 'Quét QR & Tra cứu thiết bị',
    subtitle: 'Quét mã QR bằng camera hoặc nhập thủ công để kiểm tra trạng thái và bảo hành thiết bị.',
  },
  history: {
    group: 'Tra cứu & Hậu mãi',
    breadcrumb: 'Lịch sử thiết bị',
    title: 'Lịch sử vòng đời thiết bị',
    subtitle: 'Theo dõi dòng sự kiện nhập kho, bán hàng, giao lắp và bảo hành theo quyền cửa hàng.',
  },
  dashboard: {
    group: 'Quản trị cửa hàng',
    breadcrumb: 'Dashboard quản lý',
    title: 'Báo cáo điều hành cửa hàng',
    subtitle: 'Theo dõi doanh thu, đơn đã thanh toán, tồn kho khả dụng và hiệu quả gợi ý bán kèm.',
  },
  online: {
    group: 'Bán hàng',
    breadcrumb: 'Đặt hàng online',
    title: 'Đặt hàng trực tuyến & Thanh toán mô phỏng',
    subtitle: 'Tra cứu danh mục trực tuyến, hỗ trợ giữ hàng 30 phút và mô phỏng thanh toán thử nghiệm.',
  },
  orders: {
    group: 'Bán hàng',
    breadcrumb: 'Quản lý đơn hàng',
    title: 'Quản lý đơn hàng cửa hàng',
    subtitle: 'Theo dõi đơn tại quầy và trực tuyến, chi tiết thanh toán, giao lắp và hủy hoặc thu hồi quá hạn.',
  },
  logistics: {
    group: 'Giao nhận & Hậu mãi',
    breadcrumb: 'Giao hàng & Lắp đặt',
    title: 'Điều phối Giao hàng & Lắp đặt',
    subtitle: 'Phân công kỹ thuật viên theo cửa hàng, kiểm tra khoảng đệm 30 phút và xác nhận hoàn tất lắp đặt.',
  },
  returns: { breadcrumb: 'Đổi trả', title: 'Quản lý đổi trả', description: 'Tiếp nhận, phê duyệt và đối soát hồ sơ.' },
  warranties: {
    group: 'Giao nhận & Hậu mãi',
    breadcrumb: 'Quản lý bảo hành',
    title: 'Quản lý Bảo hành Điện tử',
    subtitle: 'Kiểm tra điều kiện kích hoạt, hồ sơ bảo hành hiệu lực và theo dõi yêu cầu bảo hành.',
  },
  notifications: {
    group: 'Giao nhận & Hậu mãi',
    breadcrumb: 'Thông báo SMS',
    title: 'Giám sát Thông báo SMS',
    subtitle: 'Theo dõi hàng đợi tin nhắn bảo hành và lịch giao lắp theo phạm vi cửa hàng.',
  },
}

const UNAVAILABLE_MODULES = []

function getRoleLabel(role) {
  if (role === 'STORE_MANAGER') return 'Quản lý cửa hàng'
  if (role === 'CATALOG_MANAGER') return 'Quản trị danh mục'
  if (role === 'WAREHOUSE_STAFF' || role === 'WAREHOUSE') return 'Nhân viên kho'
  if (role === 'DISPATCHER') return 'Điều phối viên'
  if (role === 'TECHNICIAN') return 'Kỹ thuật viên'
  if (role === 'CUSTOMER_SERVICE') return 'Chăm sóc khách hàng'
  if (role === 'CASHIER') return 'Thu ngân'
  return role || 'Nhân viên'
}

function getInitials(name, role) {
  if (typeof name === 'string' && name.trim()) {
    const parts = name.trim().split(/\s+/)
    if (parts.length >= 2) return `${parts[0][0]}${parts[parts.length - 1][0]}`.toUpperCase()
    return parts[0].slice(0, 2).toUpperCase()
  }
  if (role === 'STORE_MANAGER') return 'QL'
  if (role === 'CATALOG_MANAGER') return 'DM'
  if (role === 'WAREHOUSE_STAFF') return 'TK'
  if (role === 'DISPATCHER') return 'ĐP'
  if (role === 'TECHNICIAN') return 'KT'
  if (role === 'CUSTOMER_SERVICE') return 'CS'
  return 'TN'
}

export default function App({
  authSession = null,
  account = null,
  onLogout,
  onChangeScope,
  onVerifyStock,
  diagnosticMessage = '',
  isDemoEnvironment = false,
}) {
  const role = account?.role ?? null
  const isManager = role === 'STORE_MANAGER'
  const isCatalogManager = role === 'CATALOG_MANAGER'
  const isWarehouseStaff = role === 'WAREHOUSE_STAFF' || role === 'WAREHOUSE'
  const isDispatcher = role === 'DISPATCHER'
  const isTechnician = role === 'TECHNICIAN'
  const isCskh = role === 'CUSTOMER_SERVICE'
  const employeePermissions = account?.permissions
  const allowed = (fallback, ...permissions) => employeePermissions
    ? permissions.some((permission) => employeePermissions.includes(permission))
    : fallback
  const canViewDashboard = allowed(!account || isManager, 'reports.read')
  const canViewInventory = allowed(!account || !isCatalogManager, 'inventory.read')
  const canViewPos = allowed(!account || role === 'CASHIER' || isManager, 'sales.checkout')
  const canViewOnline = allowed(!account || role === 'CASHIER' || isManager || isCskh, 'sales.checkout')
  const canViewOrders = allowed(!account || !isCatalogManager, 'sales.read')
  const canViewLogistics = allowed(!account || isDispatcher || isTechnician, 'logistics.manage', 'logistics.execute')
  const canViewWarranty = allowed(!account || isManager || isTechnician || isCskh, 'warranty.manage')
  const canViewNotifications = allowed(!account || isManager || isDispatcher || isTechnician || isCskh, 'logistics.manage', 'warranty.manage')
  const canViewCatalog = allowed(true, 'catalog.write')
  const canViewInbound = allowed(canViewInventory, 'inventory.receive')
  const canViewReturns = import.meta.env.VITE_RETURNS_ENABLED === 'true' && import.meta.env.MODE !== 'local-demo' &&
    Boolean(account?.storeId && employeePermissions?.some((p) =>
      ['returns.intake','returns.inspect','sales.approve','payments.refund'].includes(p)))
  const employeeScreens = new Map([
    ['dashboard', canViewDashboard], ['catalog', canViewCatalog], ['inbound', canViewInbound],
    ['logistics', canViewLogistics], ['pos', canViewPos], ['inventory', canViewInventory],
    ['orders', canViewOrders], ['warranties', canViewWarranty], ['returns', canViewReturns], ['notifications', canViewNotifications],
    ['online', canViewOnline], ['qr', canViewInventory], ['history', canViewInventory],
  ])
  const defaultScreen = employeePermissions
    ? [...employeeScreens].find(([, visible]) => visible)?.[0]
    : isManager
    ? 'dashboard'
    : isCatalogManager
      ? 'catalog'
      : isWarehouseStaff
        ? 'inbound'
        : isDispatcher || isTechnician
          ? 'logistics'
          : isCskh
            ? 'warranties'
            : 'pos'

  const [activeScreen, setActiveScreen] = useState(defaultScreen)
  const [sidebarCollapsed, setSidebarCollapsed] = useState(false)
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false)
  const [historyDeviceId, setHistoryDeviceId] = useState('')

  // Strictly resolve in-memory auth session from configured IdP/OIDC or local-demo auth.
  // URL query strings and browser storage are prohibited from granting access tokens.
  const session = resolveAuthSession(authSession)
  const { accessToken, storeId, warehouseId, hasClientToken } = session
  const hasClientConfig = hasClientToken && Boolean(storeId && warehouseId)

  const resolvedScreen =
    (employeePermissions && !employeeScreens.get(activeScreen)) ||
    (activeScreen === 'dashboard' && !canViewDashboard) ||
    (activeScreen === 'inventory' && !canViewInventory) ||
    (activeScreen === 'pos' && !canViewPos) ||
    (activeScreen === 'online' && !canViewOnline) ||
    (activeScreen === 'orders' && !canViewOrders) ||
    (activeScreen === 'logistics' && !canViewLogistics) ||
    (activeScreen === 'warranties' && !canViewWarranty) ||
    (activeScreen === 'notifications' && !canViewNotifications)
      ? defaultScreen
      : activeScreen
  const screen = SCREENS[resolvedScreen] || SCREENS.pos

  useEffect(() => {
    if (!mobileMenuOpen) return undefined
    const handleKeyDown = (event) => {
      if (event.key === 'Escape') setMobileMenuOpen(false)
    }
    window.addEventListener('keydown', handleKeyDown)
    return () => window.removeEventListener('keydown', handleKeyDown)
  }, [mobileMenuOpen])

  function navigateTo(id) {
    setActiveScreen(id)
    setMobileMenuOpen(false)
  }

  function openDeviceHistory(deviceId) {
    if (typeof deviceId === 'string' && deviceId.trim()) {
      setHistoryDeviceId(deviceId.trim())
    }
    navigateTo('history')
  }

  const navItemsSales = [
    ...(canViewPos ? [{ id: 'pos', label: 'Bán hàng tại quầy', Icon: PosRegisterIcon }] : []),
    ...(canViewOnline ? [{ id: 'online', label: 'Đặt hàng online', Icon: GlobeCartIcon }] : []),
    ...(canViewOrders ? [{ id: 'orders', label: 'Quản lý đơn hàng', Icon: ReceiptIcon }] : []),
    ...(canViewInventory ? [{ id: 'inventory', label: 'Danh mục & Tồn kho', Icon: BoxesIcon }] : []),
    ...(canViewCatalog ? [{ id: 'catalog', label: 'Quản trị danh mục', Icon: BoxesIcon }] : []),
    ...(canViewInbound ? [{ id: 'inbound', label: 'Nhập kho Serial', Icon: PackageInboundIcon }] : []),
  ]

  const navItemsLookup = [
    ...(canViewReturns ? [{ id: 'returns', label: 'Đổi trả', Icon: ReceiptIcon }] : []),
    ...(canViewLogistics ? [{ id: 'logistics', label: 'Giao hàng & Lắp đặt', Icon: TruckIcon }] : []),
    ...(canViewWarranty ? [{ id: 'warranties', label: 'Quản lý bảo hành', Icon: ShieldCheckIcon }] : []),
    ...(canViewNotifications ? [{ id: 'notifications', label: 'Thông báo SMS', Icon: BellIcon }] : []),
    ...(canViewInventory
      ? [
          { id: 'qr', label: 'Quét QR & Bảo hành', Icon: QrScanIcon },
          { id: 'history', label: 'Lịch sử thiết bị', Icon: HistoryClockIcon },
        ]
      : []),
  ]

  const navItemsAdmin = canViewDashboard
    ? [{ id: 'dashboard', label: 'Dashboard quản lý', Icon: DashboardChartIcon }]
    : []

  const renderNavItem = ({ id, label, Icon }) => {
    const active = resolvedScreen === id
    return (
      <button
        key={id}
        type="button"
        className={`sasms-nav__item${active ? ' sasms-nav__item--active' : ''}`}
        aria-current={active ? 'page' : undefined}
        title={sidebarCollapsed ? label : undefined}
        onClick={() => navigateTo(id)}
      >
        <Icon size={18} className="sasms-nav__icon" />
        <span className="sasms-nav__label">{label}</span>
      </button>
    )
  }

  return (
    <div className={`sasms-app${sidebarCollapsed ? ' sasms-app--collapsed' : ''}`}>
      <a className="sasms-skip-link" href="#main-content">
        Chuyển tới nội dung chính
      </a>

      {mobileMenuOpen && (
        <div
          className="sasms-sidebar-backdrop"
          onClick={() => setMobileMenuOpen(false)}
          aria-hidden="true"
        />
      )}

      <aside
        className={`sasms-sidebar${mobileMenuOpen ? ' sasms-sidebar--open' : ''}`}
        aria-label="Điều hướng hệ thống SASMS"
      >
        <div className="sasms-sidebar__head">
          <div className="sasms-brand">
            <SasmsLogoMark size={30} className="sasms-brand__mark" />
            <div className="sasms-brand__text">
              <strong>SASMS</strong>
              <span>SIÊU THỊ ĐIỆN MÁY</span>
            </div>
          </div>
          <button
            type="button"
            className="sasms-sidebar__collapse"
            onClick={() => setSidebarCollapsed((prev) => !prev)}
            aria-label={sidebarCollapsed ? 'Mở rộng thanh điều hướng' : 'Thu gọn thanh điều hướng'}
            title={sidebarCollapsed ? 'Mở rộng menu' : 'Thu gọn menu'}
          >
            {sidebarCollapsed ? <ChevronRightIcon size={16} /> : <ChevronLeftIcon size={16} />}
          </button>
          <button
            type="button"
            className="sasms-sidebar__mobile-close"
            onClick={() => setMobileMenuOpen(false)}
            aria-label="Đóng menu điều hướng"
          >
            <CloseIcon size={18} />
          </button>
        </div>

        <nav className="sasms-nav" aria-label="Điều hướng nghiệp vụ">
          <div className="sasms-nav__section">
            <span className="sasms-nav__group">VẬN HÀNH &amp; KHO HÀNG</span>
            {navItemsSales.map(renderNavItem)}
          </div>

          {navItemsLookup.length > 0 && (
            <div className="sasms-nav__section">
              <span className="sasms-nav__group">TRA CỨU &amp; HẬU MÃI</span>
              {navItemsLookup.map(renderNavItem)}
            </div>
          )}

          {navItemsAdmin.length > 0 && (
            <div className="sasms-nav__section">
              <span className="sasms-nav__group">QUẢN TRỊ CỬA HÀNG</span>
              {navItemsAdmin.map(renderNavItem)}
            </div>
          )}

          {UNAVAILABLE_MODULES.length > 0 && (
            <div className="sasms-nav__section sasms-nav__section--unavailable">
              <span className="sasms-nav__group">CHƯA KÍCH HOẠT</span>
              {UNAVAILABLE_MODULES.map(({ id, label, Icon, reason }) => (
                <div
                  key={id}
                  className="sasms-nav__item sasms-nav__item--unavailable"
                  aria-disabled="true"
                  title={reason}
                >
                  <Icon size={18} className="sasms-nav__icon" />
                  <span className="sasms-nav__label">{label}</span>
                  <span className="sasms-nav__lock-tag">Chờ tích hợp</span>
                </div>
              ))}
            </div>
          )}
        </nav>

        <div className="sasms-sidebar__footer">
          <div className="sasms-store-pill">
            <StoreIcon size={16} />
            <div>
              <strong>{account ? (account.storeCode || (isDemoEnvironment ? 'Cửa hàng Hà Nội' : 'Phạm vi toàn chuỗi')) : 'Chưa kết nối cửa hàng'}</strong>
              <small>{account ? (account.warehouseCode || (isDemoEnvironment ? 'Kho chính · Phạm vi được cấp' : 'Phạm vi được cấp')) : 'Chờ phiên đăng nhập'}</small>
            </div>
          </div>
        </div>
      </aside>

      <div className="sasms-workspace">
        <header className="sasms-topbar">
          <div className="sasms-topbar__left">
            <button
              type="button"
              className="sasms-mobile-menu-btn"
              onClick={() => setMobileMenuOpen(true)}
              aria-label="Mở menu điều hướng"
            >
              <MenuIcon size={20} />
            </button>

            <nav className="sasms-breadcrumb" aria-label="Vị trí hiện tại">
              <span>{screen.group}</span>
              <span className="sasms-breadcrumb__sep" aria-hidden="true">/</span>
              <strong>{screen.breadcrumb}</strong>
            </nav>
          </div>

          <div className="sasms-topbar__right">
            {account ? (
              <>
                <span className="sasms-store-chip" title="Phạm vi cửa hàng của phiên đăng nhập">
                  <StoreIcon size={14} />
                  <span>{account.storeCode || (isDemoEnvironment ? 'Cửa hàng DEMO-HN' : 'Phạm vi toàn chuỗi')}</span>
                </span>

                {isDemoEnvironment && (
                  <span className="sasms-demo-pill">Môi trường demo</span>
                )}

                {typeof onVerifyStock === 'function' && (
                  <details className="sasms-diagnostics">
                    <summary title="Công cụ kiểm tra kết nối kỹ thuật">
                      <WrenchIcon size={14} />
                      <span>Kiểm tra kỹ thuật</span>
                    </summary>
                    <div className="sasms-diagnostics__popover">
                      <p>Kiểm tra nhanh kết nối dịch vụ tồn kho với phiên hiện tại.</p>
                      <button type="button" onClick={onVerifyStock}>
                        Kiểm tra kết nối tồn kho
                      </button>
                      {diagnosticMessage && <p className="sasms-diagnostics__result" role="status">{diagnosticMessage}</p>}
                    </div>
                  </details>
                )}

                <div className="sasms-account">
                  <span className="sasms-avatar" aria-hidden="true">
                    {getInitials(account.name, account.role)}
                  </span>
                  <div className="sasms-account__info">
                    <strong>{account.name}</strong>
                    <small>{getRoleLabel(account.role)}</small>
                  </div>
                </div>

                {onChangeScope && (
                  <button className="sasms-logout" type="button" onClick={onChangeScope}>Đổi phạm vi</button>
                )}
                <button className="sasms-logout" type="button" onClick={onLogout}>
                  <LogOutIcon size={15} />
                  <span>Đăng xuất</span>
                </button>
              </>
            ) : (
              <span
                className={`sasms-topbar__environment${hasClientConfig ? ' sasms-topbar__environment--configured' : ''}`}
              >
                {hasClientConfig ? 'Đã cấu hình phiên' : 'Chưa đăng nhập'}
              </span>
            )}
          </div>
        </header>

        <main className="sasms-main" id="main-content">
          <div className="sasms-page-heading">
            <div>
              <h1>{screen.title}</h1>
              <p>{screen.subtitle}</p>
            </div>
          </div>

          <div className="sasms-view" key={resolvedScreen}>
            {resolvedScreen === 'pos' && (
              <PosPage
                accessToken={accessToken}
                storeId={storeId}
                warehouseId={warehouseId}
                userRole={account?.role ?? null}
              />
            )}
            {resolvedScreen === 'inventory' && (
              <InventoryOverviewPage
                accessToken={accessToken}
                storeId={storeId}
                warehouseId={warehouseId}
                userRole={account?.role ?? null}
                onOpenQrLookup={() => navigateTo('qr')}
              />
            )}
            {resolvedScreen === 'catalog' && (
              <CatalogManagementPage
                accessToken={accessToken}
                storeId={isCatalogManager ? null : storeId}
                userRole={account?.role ?? null}
              />
            )}
            {resolvedScreen === 'inbound' && (
              <GoodsReceivingPage
                accessToken={accessToken}
                storeId={storeId}
                warehouseId={warehouseId}
                userRole={account?.role ?? null}
                onOpenInventoryOverview={() => navigateTo('inventory')}
              />
            )}
            {resolvedScreen === 'qr' && (
              <QrCameraScanner
                accessToken={accessToken}
                storeId={storeId}
                onOpenDeviceHistory={openDeviceHistory}
              />
            )}
            {resolvedScreen === 'history' && (
              <DeviceHistoryPage
                accessToken={accessToken}
                initialDeviceId={historyDeviceId}
                onOpenQrLookup={() => navigateTo('qr')}
              />
            )}
            {resolvedScreen === 'dashboard' && (
              <StoreDashboardPage accessToken={accessToken} storeId={storeId} />
            )}
            {resolvedScreen === 'online' && (
              <OnlineOrderPage
                accessToken={accessToken}
                storeId={storeId}
                warehouseId={warehouseId}
                userRole={account?.role ?? null}
              />
            )}
            {resolvedScreen === 'orders' && (
              <OrderManagementPage
                accessToken={accessToken}
                storeId={storeId}
                userRole={account?.role ?? null}
              />
            )}
            {resolvedScreen === 'logistics' && (
              <LogisticsPage
                accessToken={accessToken}
                storeId={storeId}
                userRole={account?.role ?? null}
              />
            )}
            {resolvedScreen === 'returns' && canViewReturns && (
              <ReturnsManagementPage accessToken={accessToken} storeId={storeId} permissions={employeePermissions} />
            )}
            {resolvedScreen === 'warranties' && (
              <WarrantyPage accessToken={accessToken} storeId={storeId} />
            )}
            {resolvedScreen === 'notifications' && (
              <NotificationsPage accessToken={accessToken} storeId={storeId} />
            )}
          </div>

          <footer className="sasms-product-footer">
            SASMS · Hệ thống quản lý siêu thị điện máy thông minh
          </footer>
        </main>
      </div>
    </div>
  )
}

/* Clean SVG placeholders for electronics retail categories & Login Hero illustration */

function detectProductKind(sku = '', name = '') {
  const haystack = `${sku} ${name}`.toUpperCase()
  if (/(TV|OLED|QLED|BRAVIA|TIVI)/.test(haystack)) return 'tv'
  if (/(PHONE|IPHONE|GALAXY|SMARTPHONE|MOBILE)/.test(haystack)) return 'phone'
  if (/(LAP|MAC|NOTEBOOK|BOOK|PC|LAPTOP)/.test(haystack)) return 'laptop'
  if (/(FRIDGE|TỦ LẠNH|TU LANH|REF)/.test(haystack)) return 'fridge'
  if (/(WASH|GIẶT|GIAT)/.test(haystack)) return 'washer'
  if (/(AC|AIR|ĐIỀU HÒA|DIEU HOA)/.test(haystack)) return 'ac'
  if (/(ACC|CASE|CABLE|CHARGER|ỐP|CÁP|SẠC|TAI NGHE)/.test(haystack)) return 'accessory'
  return 'generic'
}

export function ProductCategoryArtwork({ sku = '', name = '', size = 44 }) {
  const kind = detectProductKind(sku, name)

  return (
    <div className={`sasms-product-art sasms-product-art--${kind}`} aria-hidden="true">
      <svg width={size} height={size} viewBox="0 0 48 48" fill="none">
        {kind === 'tv' && (
          <>
            <rect x="6" y="10" width="36" height="22" rx="3" stroke="currentColor" strokeWidth="2.2" fill="#EFF6FF" />
            <path d="M18 37h12M24 32v5" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" />
            <path d="M12 16l6 4M12 22l10-6" stroke="#93C5FD" strokeWidth="1.8" strokeLinecap="round" />
          </>
        )}
        {kind === 'phone' && (
          <>
            <rect x="14" y="6" width="20" height="36" rx="4" stroke="currentColor" strokeWidth="2.2" fill="#EFF6FF" />
            <path d="M21 10h6" stroke="currentColor" strokeWidth="2" strokeLinecap="round" />
            <circle cx="24" cy="36" r="1.5" fill="currentColor" />
            <rect x="17.5" y="14" width="13" height="17" rx="1.5" fill="#DBEAFE" />
          </>
        )}
        {kind === 'laptop' && (
          <>
            <rect x="10" y="10" width="28" height="19" rx="2.5" stroke="currentColor" strokeWidth="2.2" fill="#EFF6FF" />
            <path d="M6 33h36l-2 4H8l-2-4Z" stroke="currentColor" strokeWidth="2" strokeLinejoin="round" fill="#DBEAFE" />
          </>
        )}
        {kind === 'fridge' && (
          <>
            <rect x="14" y="6" width="20" height="36" rx="3" stroke="currentColor" strokeWidth="2.2" fill="#EFF6FF" />
            <path d="M14 21h20" stroke="currentColor" strokeWidth="2" />
            <path d="M18 12v5M18 25v6" stroke="currentColor" strokeWidth="2" strokeLinecap="round" />
          </>
        )}
        {kind === 'washer' && (
          <>
            <rect x="10" y="7" width="28" height="34" rx="3" stroke="currentColor" strokeWidth="2.2" fill="#EFF6FF" />
            <path d="M10 14h28" stroke="currentColor" strokeWidth="1.8" />
            <circle cx="24" cy="27" r="7.5" stroke="currentColor" strokeWidth="2.2" fill="#DBEAFE" />
            <circle cx="15" cy="10.5" r="1.2" fill="currentColor" />
            <circle cx="19" cy="10.5" r="1.2" fill="currentColor" />
          </>
        )}
        {kind === 'ac' && (
          <>
            <rect x="6" y="12" width="36" height="14" rx="3" stroke="currentColor" strokeWidth="2.2" fill="#EFF6FF" />
            <path d="M10 22h28" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" />
            <path d="M14 31c0 3 2 4 2 6M24 31c0 3 2 4 2 6M34 31c0 3 2 4 2 6" stroke="#60A5FA" strokeWidth="2" strokeLinecap="round" />
          </>
        )}
        {kind === 'accessory' && (
          <>
            <rect x="12" y="13" width="24" height="22" rx="4" stroke="currentColor" strokeWidth="2.2" fill="#EFF6FF" />
            <path d="M19 13v-3a5 5 0 0 1 10 0v3" stroke="currentColor" strokeWidth="2.2" />
            <path d="M24 20v6M21 23h6" stroke="currentColor" strokeWidth="2" strokeLinecap="round" />
          </>
        )}
        {kind === 'generic' && (
          <>
            <path d="M24 7 39 15.5v17L24 41 9 32.5v-17L24 7Z" stroke="currentColor" strokeWidth="2.2" strokeLinejoin="round" fill="#EFF6FF" />
            <path d="M9 15.5 24 24l15-8.5M24 24v17" stroke="currentColor" strokeWidth="2" strokeLinejoin="round" />
          </>
        )}
      </svg>
    </div>
  )
}

export function RetailLoginIllustration() {
  return (
    <svg
      className="login-hero__illustration"
      viewBox="0 0 420 260"
      fill="none"
      xmlns="http://www.w3.org/2000/svg"
      aria-hidden="true"
    >
      {/* Subtle architectural grid backdrop */}
      <rect x="16" y="16" width="388" height="228" rx="18" fill="rgba(255,255,255,0.04)" stroke="rgba(148,184,235,0.2)" />
      <path d="M16 64H404" stroke="rgba(148,184,235,0.12)" />

      {/* Main POS Counter Screen */}
      <rect x="38" y="34" width="218" height="148" rx="12" fill="#0F2647" stroke="#3B82F6" strokeOpacity="0.45" strokeWidth="1.5" />
      <circle cx="56" cy="50" r="3.5" fill="#60A5FA" />
      <circle cx="68" cy="50" r="3.5" fill="#3B82F6" fillOpacity="0.55" />
      <circle cx="80" cy="50" r="3.5" fill="#3B82F6" fillOpacity="0.3" />

      {/* Product cards inside POS illustration */}
      <rect x="52" y="66" width="88" height="44" rx="7" fill="#173561" stroke="rgba(191,219,254,0.22)" />
      <rect x="60" y="75" width="32" height="20" rx="3" fill="#2563EB" fillOpacity="0.45" />
      <rect x="100" y="76" width="32" height="5" rx="2.5" fill="#DBEAFE" />
      <rect x="100" y="86" width="22" height="4" rx="2" fill="#93C5FD" fillOpacity="0.7" />

      <rect x="150" y="66" width="92" height="98" rx="8" fill="#132B4F" stroke="rgba(191,219,254,0.2)" />
      <rect x="162" y="78" width="44" height="5" rx="2.5" fill="#E2E8F0" />
      <rect x="162" y="92" width="68" height="1" fill="rgba(148,184,235,0.22)" />
      <rect x="162" y="102" width="54" height="4" rx="2" fill="#93C5FD" fillOpacity="0.75" />
      <rect x="162" y="114" width="42" height="4" rx="2" fill="#93C5FD" fillOpacity="0.5" />
      <rect x="162" y="132" width="68" height="20" rx="5" fill="#2563EB" />
      <rect x="176" y="140" width="40" height="4" rx="2" fill="#FFFFFF" />

      <rect x="52" y="120" width="88" height="44" rx="7" fill="#173561" stroke="rgba(191,219,254,0.22)" />
      <rect x="60" y="130" width="22" height="24" rx="4" fill="#1D4ED8" fillOpacity="0.55" />
      <rect x="90" y="132" width="40" height="5" rx="2.5" fill="#DBEAFE" />
      <rect x="90" y="143" width="28" height="4" rx="2" fill="#60A5FA" />

      {/* QR + Serial Verification Floating Card */}
      <rect x="272" y="48" width="114" height="118" rx="12" fill="#16325C" stroke="#60A5FA" strokeOpacity="0.45" strokeWidth="1.5" />
      <path d="M298 76V69a2 2 0 0 1 2-2h7M352 67h7a2 2 0 0 1 2 2v7M361 122v7a2 2 0 0 1-2 2h-7M307 131h-7a2 2 0 0 1-2-2v-7" stroke="#93C5FD" strokeWidth="2.2" strokeLinecap="round" />
      <rect x="309" y="78" width="16" height="16" rx="2" stroke="#FFFFFF" strokeWidth="2" />
      <rect x="333" y="78" width="16" height="16" rx="2" stroke="#FFFFFF" strokeWidth="2" />
      <rect x="309" y="102" width="16" height="16" rx="2" stroke="#FFFFFF" strokeWidth="2" />
      <rect x="335" y="104" width="12" height="12" rx="1.5" fill="#60A5FA" />
      <rect x="294" y="144" width="70" height="6" rx="3" fill="#93C5FD" fillOpacity="0.85" />

      {/* Store Telemetry & Warranty Pill */}
      <rect x="38" y="196" width="348" height="32" rx="9" fill="#0D1E38" stroke="rgba(148,184,235,0.22)" />
      <circle cx="58" cy="212" r="4.5" fill="#22C55E" />
      <rect x="72" y="209" width="92" height="6" rx="3" fill="#E2E8F0" fillOpacity="0.88" />
      <rect x="234" y="209" width="60" height="6" rx="3" fill="#60A5FA" fillOpacity="0.7" />
      <rect x="306" y="206" width="64" height="12" rx="6" fill="#1E3A8A" />
    </svg>
  )
}

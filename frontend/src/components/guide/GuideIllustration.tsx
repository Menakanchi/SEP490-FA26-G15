/** Hình minh họa đơn giản cho từng bước của trang Hướng dẫn (SVG vẽ tay, không cần ảnh ngoài). */
export function GuideIllustration({ step }: { step: number }) {
  return (
    <div aria-hidden className="flex h-[150px] items-center justify-center rounded-xl bg-vehicsim-soft">
      <svg viewBox="0 0 200 120" className="h-full w-full max-w-[220px]" fill="none">
        {step === 1 && <Scenario />}
        {step === 2 && <Simulation />}
        {step === 3 && <Results />}
        {step === 4 && <Tuning />}
        {step === 5 && <Verify />}
      </svg>
    </div>
  );
}

const ink = "var(--color-vehicsim-ink)";
const primary = "var(--color-vehicsim-primary)";
const line = "var(--color-vehicsim-line-strong)";
const surface = "var(--color-vehicsim-surface)";

/** Bước 1: một họ kịch bản sinh ra nhiều biến thể (xếp chồng thẻ). */
function Scenario() {
  return (
    <g>
      {[0, 1, 2].map((i) => (
        <rect key={i} x={40 + i * 14} y={22 + i * 12} width="90" height="60" rx="8" fill={surface} stroke={line} strokeWidth="2" />
      ))}
      <line x1="78" y1="70" x2="158" y2="70" stroke={ink} strokeWidth="2" strokeDasharray="5 4" />
      <circle cx="120" cy="58" r="5" fill={primary} />
      <line x1="120" y1="63" x2="120" y2="78" stroke={primary} strokeWidth="3" strokeLinecap="round" />
      <rect x="84" y="80" width="22" height="10" rx="3" fill={ink} />
    </g>
  );
}

/** Bước 2: xe chạy tới vạch qua đường, người băng ngang. */
function Simulation() {
  return (
    <g>
      <rect x="10" y="62" width="180" height="36" rx="4" fill={surface} stroke={line} strokeWidth="2" />
      {[0, 1, 2, 3, 4].map((i) => (
        <rect key={i} x={120} y={65 + i * 6.5} width="22" height="3.5" fill={line} />
      ))}
      <rect x="40" y="70" width="44" height="20" rx="5" fill={primary} />
      <circle cx="50" cy="91" r="4" fill={ink} />
      <circle cx="74" cy="91" r="4" fill={ink} />
      <path d="M88 80 h18" stroke={primary} strokeWidth="2" strokeDasharray="3 3" />
      <circle cx="131" cy="40" r="6" fill={ink} />
      <line x1="131" y1="46" x2="131" y2="60" stroke={ink} strokeWidth="3" strokeLinecap="round" />
      <path d="M150 30 l12 -10 m-12 10 l12 0" stroke={primary} strokeWidth="2" strokeLinecap="round" />
    </g>
  );
}

/** Bước 3: biểu đồ kết quả, cột lỗi được đánh dấu. */
function Results() {
  const bars = [40, 70, 28, 85, 52];
  return (
    <g>
      <line x1="30" y1="100" x2="175" y2="100" stroke={line} strokeWidth="2" />
      {bars.map((h, i) => (
        <rect key={i} x={40 + i * 27} y={100 - h} width="16" height={h} rx="3" fill={i === 3 ? "var(--color-vehicsim-danger)" : primary} opacity={i === 3 ? 1 : 0.75} />
      ))}
      <circle cx="129" cy="9" r="7" fill="var(--color-vehicsim-danger)" />
      <path d="M129 5 v5 m0 2 v0.5" stroke={surface} strokeWidth="2" strokeLinecap="round" />
    </g>
  );
}

/** Bước 4: các thanh trượt thông số AEB. */
function Tuning() {
  const knobs = [60, 120, 90, 140];
  return (
    <g>
      {knobs.map((x, i) => (
        <g key={i}>
          <line x1="35" y1={24 + i * 22} x2="165" y2={24 + i * 22} stroke={line} strokeWidth="4" strokeLinecap="round" />
          <line x1="35" y1={24 + i * 22} x2={x} y2={24 + i * 22} stroke={primary} strokeWidth="4" strokeLinecap="round" />
          <circle cx={x} cy={24 + i * 22} r="7" fill={surface} stroke={primary} strokeWidth="3" />
        </g>
      ))}
    </g>
  );
}

/** Bước 5: danh sách kiểm tra đã đạt và con dấu duyệt. */
function Verify() {
  return (
    <g>
      <rect x="45" y="12" width="90" height="96" rx="8" fill={surface} stroke={line} strokeWidth="2" />
      {[0, 1, 2].map((i) => (
        <g key={i}>
          <rect x="56" y={28 + i * 24} width="12" height="12" rx="3" fill={primary} />
          <path d={`M59 ${34 + i * 24} l3 3 l5 -6`} stroke={surface} strokeWidth="2" strokeLinecap="round" />
          <line x1="76" y1={34 + i * 24} x2="122" y2={34 + i * 24} stroke={line} strokeWidth="4" strokeLinecap="round" />
        </g>
      ))}
      <circle cx="148" cy="88" r="20" fill="var(--color-vehicsim-ok-bg)" stroke="var(--color-vehicsim-ok)" strokeWidth="3" />
      <path d="M139 88 l6 6 l12 -13" stroke="var(--color-vehicsim-ok)" strokeWidth="3.5" strokeLinecap="round" />
    </g>
  );
}

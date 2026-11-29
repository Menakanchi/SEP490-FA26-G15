"use client";

import { useMemo, useState } from "react";
import Link from "next/link";
import { ArrowRight, BookOpen, Search } from "lucide-react";
import { VehicSimPage } from "@/components/VehicSimPage";
import { Card, cx } from "@/components/VehicSimUi";
import { useAuth } from "@/context/AuthContext";
import { GuideIllustration } from "@/components/guide/GuideIllustration";

type Step = {
  n: number;
  title: string;
  why: string;
  todo: string[];
  result: string;
  href: string;
  cta: string;
};

/** 5 bước theo đúng thứ tự trên sidebar; link tới màn làm bước đó. */
const STEPS: Step[] = [
  {
    n: 1,
    title: "Thiết kế kịch bản",
    why: "Mô tả tình huống cần kiểm tra AEB, ví dụ người đi bộ bất ngờ băng ngang trước xe.",
    todo: [
      "Chọn kịch bản mẫu, hoặc gõ mô tả bằng lời để hệ thống gợi ý, hoặc tự nhập tham số.",
      "Đặt khoảng giá trị: tốc độ xe, khoảng cách, tốc độ người đi bộ, thời tiết…",
      "Hệ thống tự sinh ra nhiều biến thể trong khoảng đó, gồm cả ca nguy hiểm và ca an toàn.",
    ],
    result: "Một họ kịch bản gồm nhiều biến thể, sẵn sàng để chạy.",
    href: "/scenarios",
    cta: "Mở danh sách họ kịch bản",
  },
  {
    n: 2,
    title: "Chạy CARLA",
    why: "Chạy mô phỏng mọi biến thể với cấu hình AEB hiện tại để biết AEB đang phanh kịp hay không.",
    todo: [
      "Chọn họ kịch bản rồi bấm khởi chạy.",
      "Mỗi biến thể chạy một lượt AEB bật và một lượt AEB tắt để đối chiếu.",
      "Theo dõi tiến độ; mỗi lượt chạy CARLA mất vài chục giây đến vài phút.",
    ],
    result: "Kết quả của từng biến thể: có va chạm không, quãng phanh, thời điểm AEB kích hoạt… Đây là mốc (baseline) để so sánh về sau.",
    href: "/scenarios/run",
    cta: "Mở màn Chạy CARLA",
  },
  {
    n: 3,
    title: "Xem kết quả",
    why: "Tìm ra những ca AEB làm chưa tốt và hiểu vì sao.",
    todo: [
      "Xem tóm tắt: bao nhiêu ca va chạm, suýt va chạm, phanh oan.",
      "Mở từng lượt chạy để xem số liệu, video cảm biến và phát lại mô phỏng.",
      "Đọc nhận định nguyên nhân (phát hiện muộn, phanh trễ, lực phanh chưa đủ…).",
    ],
    result: "Danh sách ca lỗi và nguyên nhân nghi ngờ, làm đầu vào để cải tiến AEB.",
    href: "/analysis/failures",
    cta: "Mở phân tích chi tiết",
  },
  {
    n: 4,
    title: "Cải tiến AEB",
    why: "Tìm bộ thông số AEB mới tốt hơn bản hiện tại.",
    todo: [
      "Chỉnh tay 4 thông số: ngưỡng TTC, độ trễ kích hoạt phanh, giảm tốc tối đa, tốc độ tăng lực phanh.",
      "Hoặc chạy tối ưu tự động (MOBO): hệ thống tự thử nhiều bộ thông số và đề xuất các phương án tốt nhất.",
      "Chọn một phương án để tạo ứng viên.",
    ],
    result: "Một hoặc vài ứng viên (bản AEB mới) chờ kiểm chứng.",
    href: "/aeb",
    cta: "Mở Cải tiến AEB",
  },
  {
    n: 5,
    title: "Kiểm chứng",
    why: "Chứng minh ứng viên thật sự tốt hơn bản hiện tại trước khi dùng.",
    todo: [
      "Tạo kiểm thử hồi quy: chạy lại đúng các biến thể và seed cũ với ứng viên.",
      "Ứng viên chỉ đạt khi không có va chạm mới và tỉ lệ phanh oan không tăng quá 5 điểm %.",
      "Người duyệt xem bằng chứng rồi Chấp nhận hoặc Từ chối (người tạo kiểm thử không tự duyệt).",
    ],
    result: "Ứng viên được chấp nhận trở thành bản AEB mới; vòng cải tiến tiếp theo bắt đầu từ bản này.",
    href: "/validation/regression",
    cta: "Mở Kiểm thử hồi quy",
  },
];

const ROLES: { role: string; text: string }[] = [
  { role: "Người trải nghiệm", text: "Tự đăng ký, làm việc trong project cá nhân, đi đủ 5 bước. Không có người duyệt nên tự chọn ứng viên đã đạt kiểm chứng làm bản mới." },
  { role: "Kỹ sư", text: "Thành viên workspace: tạo project của workspace, thiết kế kịch bản, chạy mô phỏng, phân tích, cải tiến và tạo kiểm thử." },
  { role: "Người duyệt", text: "Xem kết quả, chạy kiểm thử hồi quy để kiểm tra, và là người duy nhất được Chấp nhận / Từ chối khuyến nghị." },
  { role: "Quản lý workspace", text: "Quản lý thành viên, giao task, duyệt báo cáo, trao đổi trong chat workspace. Không vào các màn kỹ thuật (kịch bản, mô phỏng, AEB)." },
  { role: "Quản trị viên", text: "Quản lý tài khoản, workspace và tài liệu kỹ thuật của hệ thống." },
];

const TERMS: { term: string; meaning: string }[] = [
  { term: "AEB", meaning: "Hệ thống phanh khẩn cấp tự động: tự phanh khi phát hiện sắp va chạm." },
  { term: "Họ kịch bản", meaning: "Một tình huống chung (ví dụ người đi bộ băng ngang) cùng khoảng giá trị các tham số." },
  { term: "Biến thể", meaning: "Một trường hợp cụ thể trong họ kịch bản, với một bộ giá trị cố định (ví dụ xe 40 km/h, người đi 1,5 m/s, mưa)." },
  { term: "Seed", meaning: "Số khởi tạo ngẫu nhiên của một lượt chạy. Cùng biến thể và cùng seed thì chạy lại cho ra cùng kết quả." },
  { term: "Baseline (bản cơ sở)", meaning: "Cấu hình AEB đang dùng; kết quả chạy với bản này là mốc để so sánh ứng viên." },
  { term: "Chạy CARLA", meaning: "Mô phỏng 3D bằng phần mềm CARLA, có cảm biến và vật lý xe, sát thực tế hơn nhưng chậm." },
  { term: "Bộ động học (Kinematic)", meaning: "Mô phỏng tính toán nhanh, không đồ họa; dùng để thử nhanh, ví dụ khi tối ưu." },
  { term: "AEB tắt (lượt đối chứng)", meaning: "Lượt chạy cùng biến thể nhưng không có AEB, để thấy AEB đã giúp được bao nhiêu." },
  { term: "TTC", meaning: "Thời gian còn lại trước va chạm nếu giữ nguyên tốc độ. AEB phanh khi TTC xuống dưới ngưỡng." },
  { term: "Phanh oan", meaning: "AEB phanh trong khi thật ra không có nguy cơ va chạm." },
  { term: "Suýt va chạm", meaning: "Không va chạm nhưng xe dừng rất sát hoặc TTC rất nhỏ." },
  { term: "Vận tốc va chạm tương đối", meaning: "Tốc độ xe so với người đi bộ tại lúc va chạm; càng nhỏ càng ít nguy hiểm." },
  { term: "Quãng phanh", meaning: "Quãng đường từ lúc bắt đầu phanh tới khi xe dừng." },
  { term: "RMS jerk", meaning: "Độ giật khi phanh; càng nhỏ thì phanh càng êm." },
  { term: "Ứng viên", meaning: "Một bộ thông số AEB mới (chỉnh tay hoặc từ MOBO) đang chờ kiểm chứng." },
  { term: "MOBO", meaning: "Tối ưu tự động nhiều mục tiêu: thử nhiều bộ thông số để cân bằng độ êm, tốc độ va chạm và quãng phanh." },
  { term: "Pareto (phương án tối ưu)", meaning: "Các phương án mà không phương án nào khác tốt hơn ở mọi mục tiêu cùng lúc." },
  { term: "Kiểm thử hồi quy", meaning: "Chạy lại đúng các biến thể và seed cũ với ứng viên để so với bản cơ sở." },
  { term: "Khuyến nghị", meaning: "Kết luận của kiểm thử hồi quy, chờ Người duyệt Chấp nhận hoặc Từ chối." },
  { term: "Workspace", meaning: "Nhóm làm việc do Quản lý phụ trách, gồm thành viên, project, task và chat chung." },
];

const FAQ: { q: string; a: string }[] = [
  { q: "Vì sao chạy CARLA lâu?", a: "Mỗi biến thể chạy 2 lượt (AEB bật và tắt), các lượt chạy lần lượt trên một máy CARLA. Nếu tiến độ đứng yên lâu, có thể CARLA trên máy chủ chưa bật; báo quản trị viên." },
  { q: "Vì sao chạy lại thì tiến độ về 0?", a: "Tiến độ chỉ tính lần chạy mới nhất của mỗi biến thể. Kết quả cũ vẫn xem được trong Phân tích cho tới khi lần mới chạy xong." },
  { q: "Kết quả CARLA và bộ động học có so sánh với nhau được không?", a: "Không. Kiểm thử hồi quy luôn so cùng một bộ mô phỏng, cùng xe, cùng biến thể và seed." },
  { q: "Ứng viên nằm trong nhóm tối ưu (Pareto) có phải là đã đạt?", a: "Chưa. Ứng viên vẫn phải qua kiểm thử hồi quy và được Người duyệt chấp nhận." },
];

/** Hướng dẫn sử dụng trong app (sau đăng nhập): 5 bước, vai trò, giải thích từ ngữ, câu hỏi thường gặp. */
export default function GuidePage() {
  const { user } = useAuth();
  const technical = user?.roleCode !== "MANAGER";
  const [q, setQ] = useState("");
  const terms = useMemo(() => {
    const text = q.trim().toLowerCase();
    return text ? TERMS.filter((t) => t.term.toLowerCase().includes(text) || t.meaning.toLowerCase().includes(text)) : TERMS;
  }, [q]);

  return (
    <VehicSimPage showContext={false} hideMissingProjectError crumbs={[{ label: "Hướng dẫn sử dụng" }]}>
      <Card className="flex flex-col gap-4 p-6 md:flex-row md:items-center">
        <span className="grid size-14 shrink-0 place-items-center rounded-2xl bg-vehicsim-primary-bg text-vehicsim-primary">
          <BookOpen aria-hidden className="size-7" />
        </span>
        <div className="flex-1">
          <h1 className="text-[22px] font-black text-vehicsim-ink">Hướng dẫn sử dụng VehicSim</h1>
          <p className="mt-1 text-[14px] leading-relaxed text-vehicsim-muted">
            VehicSim giúp kiểm thử và cải tiến hệ thống phanh khẩn cấp tự động (AEB) bằng mô phỏng. Công việc đi theo 5 bước, mỗi bước dùng kết quả của bước trước.
          </p>
        </div>
        <nav aria-label="Mục lục hướng dẫn" className="flex flex-wrap gap-2 text-[13px] font-semibold">
          {[["#quy-trinh", "5 bước"], ["#vai-tro", "Vai trò"], ["#tu-ngu", "Từ ngữ"], ["#hoi-dap", "Hỏi đáp"]].map(([href, label]) => (
            <a key={href} href={href} className="rounded-full border border-vehicsim-line px-3 py-1.5 text-vehicsim-decision hover:bg-vehicsim-soft">{label}</a>
          ))}
        </nav>
      </Card>

      <section id="quy-trinh" aria-labelledby="quy-trinh-title" className="flex scroll-mt-20 flex-col gap-4">
        <h2 id="quy-trinh-title" className="text-[18px] font-black text-vehicsim-ink">Quy trình 5 bước</h2>
        {!technical && (
          <p className="rounded-lg bg-vehicsim-soft px-4 py-3 text-[13px] text-vehicsim-muted">
            Bạn là Quản lý workspace nên không vào các màn kỹ thuật; phần này giúp hiểu nhóm đang làm gì khi giao task và đọc báo cáo.
          </p>
        )}
        <ol className="flex flex-col gap-4">
          {STEPS.map((s) => (
            <li key={s.n}>
              <Card className="grid gap-5 p-5 md:grid-cols-[220px_1fr]">
                <GuideIllustration step={s.n} />
                <div className="flex flex-col gap-3">
                  <div className="flex items-center gap-3">
                    <span className="grid size-8 shrink-0 place-items-center rounded-full bg-vehicsim-primary text-[14px] font-black text-white">{s.n}</span>
                    <h3 className="text-[17px] font-black text-vehicsim-ink">{s.title}</h3>
                  </div>
                  <p className="text-[14px] text-vehicsim-ink"><strong>Để làm gì:</strong> {s.why}</p>
                  <ul className="flex list-disc flex-col gap-1 pl-5 text-[13.5px] leading-relaxed text-vehicsim-muted">
                    {s.todo.map((t) => <li key={t}>{t}</li>)}
                  </ul>
                  <p className="rounded-lg border-l-4 border-vehicsim-primary bg-vehicsim-primary-bg/60 px-3 py-2 text-[13px] text-vehicsim-ink">
                    <strong>Kết quả:</strong> {s.result}
                  </p>
                  {technical && (
                    <Link href={s.href} className="inline-flex w-fit items-center gap-1.5 rounded-lg bg-vehicsim-primary px-4 py-2 text-[13px] font-semibold text-white hover:bg-vehicsim-primary-hover">
                      {s.cta} <ArrowRight aria-hidden className="size-4" />
                    </Link>
                  )}
                </div>
              </Card>
            </li>
          ))}
        </ol>
      </section>

      <section id="vai-tro" aria-labelledby="vai-tro-title" className="flex scroll-mt-20 flex-col gap-3">
        <h2 id="vai-tro-title" className="text-[18px] font-black text-vehicsim-ink">Mỗi vai trò làm được gì</h2>
        <div className="grid gap-3 md:grid-cols-2 xl:grid-cols-3">
          {ROLES.map((r) => (
            <Card key={r.role} className={cx("flex flex-col gap-1.5 p-4", user && ROLE_CODE[r.role] === user.roleCode && "ring-2 ring-vehicsim-primary")}>
              <span className="text-[14px] font-black text-vehicsim-ink">{r.role}{user && ROLE_CODE[r.role] === user.roleCode && <span className="ml-2 rounded bg-vehicsim-primary-bg px-1.5 py-0.5 text-[11px] text-vehicsim-primary">Bạn</span>}</span>
              <p className="text-[13px] leading-relaxed text-vehicsim-muted">{r.text}</p>
            </Card>
          ))}
        </div>
      </section>

      <section id="tu-ngu" aria-labelledby="tu-ngu-title" className="flex scroll-mt-20 flex-col gap-3">
        <div className="flex flex-wrap items-end justify-between gap-3">
          <h2 id="tu-ngu-title" className="text-[18px] font-black text-vehicsim-ink">Giải thích từ ngữ</h2>
          <label className="relative w-full max-w-[320px]">
            <span className="sr-only">Tìm từ ngữ</span>
            <Search aria-hidden className="absolute left-3 top-1/2 size-4 -translate-y-1/2 text-vehicsim-faint" />
            <input type="search" value={q} onChange={(e) => setQ(e.target.value)} placeholder="Tìm từ, ví dụ TTC, MOBO…"
              className="w-full rounded-lg border border-vehicsim-line-strong bg-vehicsim-surface py-2 pl-9 pr-3 text-[13px]" />
          </label>
        </div>
        <Card className="p-0">
          <dl className="divide-y divide-vehicsim-line">
            {terms.map((t) => (
              <div key={t.term} className="grid gap-1 px-5 py-3 md:grid-cols-[240px_1fr]">
                <dt className="text-[14px] font-bold text-vehicsim-ink">{t.term}</dt>
                <dd className="text-[13.5px] leading-relaxed text-vehicsim-muted">{t.meaning}</dd>
              </div>
            ))}
            {terms.length === 0 && <p className="px-5 py-6 text-center text-[13px] text-vehicsim-faint">Không tìm thấy từ phù hợp.</p>}
          </dl>
        </Card>
      </section>

      <section id="hoi-dap" aria-labelledby="hoi-dap-title" className="flex scroll-mt-20 flex-col gap-3">
        <h2 id="hoi-dap-title" className="text-[18px] font-black text-vehicsim-ink">Câu hỏi thường gặp</h2>
        <div className="flex flex-col gap-2">
          {FAQ.map((f) => (
            <details key={f.q} className="group rounded-xl border border-vehicsim-line bg-vehicsim-surface px-5 py-3">
              <summary className="text-[14px] font-bold text-vehicsim-ink">{f.q}</summary>
              <p className="pt-2 text-[13.5px] leading-relaxed text-vehicsim-muted">{f.a}</p>
            </details>
          ))}
        </div>
      </section>
    </VehicSimPage>
  );
}

const ROLE_CODE: Record<string, string> = {
  "Người trải nghiệm": "EXPERIENCER",
  "Kỹ sư": "ENGINEER",
  "Người duyệt": "REVIEWER",
  "Quản lý workspace": "MANAGER",
  "Quản trị viên": "ADMIN",
};

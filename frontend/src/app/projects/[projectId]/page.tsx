"use client";

import React, { useEffect, useState } from "react";
import Link from "next/link";
import { useParams, useRouter } from "next/navigation";
import { Loader2 } from "lucide-react";
import { VehicSimPage } from "@/components/VehicSimPage";
import { useVehicSimContext } from "@/components/VehicSimContext";
import { Card, CardTitle, ErrorNote, PillButton, Tag, fmt } from "@/components/VehicSimUi";
import { splitDescription, timeAgo } from "@/components/project/journey";
import { JourneyTimeline, NextStepCard } from "@/components/project/ProjectHome";
import { useJourney, useProjectItem, useProjectJourney } from "@/components/project/ProjectJourneyContext";
import { ProjectMenu, useProjectActions } from "@/components/project/ProjectUi";
import { useAuth } from "@/context/AuthContext";
import { vehicsimApi } from "@/services/vehicsim";

function InfoRow({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div className="flex items-start justify-between gap-6 border-b border-solid border-vehicsim-line py-3 text-[14px] last:border-b-0">
      <span className="font-bold text-vehicsim-ink">{label}</span>
      <span className="text-right font-medium text-vehicsim-ink">{children}</span>
    </div>
  );
}

/** Trang chủ project (M3): bước tiếp theo, hành trình 5 bước và thông tin project. Là nơi quay về từ mọi màn. */
export default function ViewProjectDetailPage() {
  const { user } = useAuth();
  return user?.roleCode === "ENGINEER" ? <EngineerProjectRoute /> : <PersonalProjectDetail />;
}

/** Workspace projects use the team context, not the personal-project endpoint. */
function EngineerProjectRoute() {
  const { projectId } = useParams<{ projectId: string }>();
  const id = Number(projectId);
  const { ctx, openProject } = useVehicSimContext();
  const router = useRouter();
  const [personalId, setPersonalId] = useState<number | null>(null);
  const [error, setError] = useState<{ id: number; message: string } | null>(null);
  useEffect(() => {
    let active = true;
    vehicsimApi.reviewerProjects().then(projects => {
      if (!active) return;
      if (projects.some(project => project.id === id)) {
        if (ctx?.project.id === id) router.replace("/");
        else openProject(id, "/");
      } else setPersonalId(id);
    }).catch(err => { if (active) setError({ id, message: err instanceof Error ? err.message : "Không tải được danh sách project trong workspace." }); });
    return () => { active = false; };
  }, [id, ctx?.project.id, openProject, router]);
  if (personalId === id) return <PersonalProjectDetail />;
  return <VehicSimPage crumbs={[{ label: "Project của tôi", href: "/projects" }, { label: "Đang mở project" }]}>
    {error?.id === id ? <ErrorNote message={error.message} /> : <Loader2 aria-label="Đang mở project" className="size-6 animate-spin" />}
  </VehicSimPage>;
}

function PersonalProjectDetail() {
  const { projectId } = useParams<{ projectId: string }>();
  const id = Number(projectId);
  const router = useRouter();
  const { openProject } = useVehicSimContext();
  const { project, opened, error, reload } = useProjectItem(id);
  const shared = useJourney();
  const own = useProjectJourney(opened ? null : id);
  const journey = opened ? shared.journey : own.journey;
  const journeyError = opened ? shared.error : own.error;
  const actions = useProjectActions(reload, { leaveAfterDelete: "/projects" });

  const active = project?.status === "ACTIVE";
  // ADR-075: project cá nhân (không thuộc workspace) chỉ trả về cho chính chủ, kể cả khi chủ đã được nâng thành Kỹ sư / Người duyệt;
  // chủ project vẫn làm việc như EXPERIENCER. Project của workspace mở theo quyền workspace ở luồng khác.
  const owner = project != null && project.workspace_id == null;
  const workable = active && owner;
  const brief = splitDescription(project?.description);
  const go = (href: string) => (opened ? router.push(href) : openProject(id, href));

  return (
    <VehicSimPage
      crumbs={[{ label: "Project của tôi", href: "/projects" }, { label: project?.name ?? "…" }]}
      title={project?.name ?? "Dự án"}
      badges={
        project && (
          <>
            {!active && <Tag>Lưu trữ</Tag>}
            {opened && <Tag tone="info">Đang mở</Tag>}
          </>
        )
      }
      subtitle={project ? (brief.goal ? `Mục tiêu: ${brief.goal}` : "Chưa ghi mục tiêu thử nghiệm — thêm trong Cài đặt project.") : undefined}
      actions={
        project && (
          <>
            {workable && !opened && (
              <PillButton variant="dark" onClick={() => openProject(project.id, `/projects/${project.id}`)}>
                Mở project
              </PillButton>
            )}
            {owner && <ProjectMenu project={project} onAction={(kind) => actions.start(kind, project)} />}
          </>
        )
      }
    >
      <ErrorNote message={error ?? journeyError} />
      {actions.view}

      {project && owner && !active && (
        <Card className="flex items-center justify-between gap-4 p-5">
          <p className="text-[14px] leading-[1.55] text-vehicsim-muted">
            Project đang lưu trữ nên không mở để làm việc được. Bỏ lưu trữ để tiếp tục hành trình.
          </p>
          <PillButton variant="dark" onClick={() => actions.start("unarchive", project)}>
            Bỏ lưu trữ
          </PillButton>
        </Card>
      )}

      {project && journey ? (
        <div className="grid items-start gap-5 xl:grid-cols-[minmax(0,1.4fr)_minmax(0,1fr)]">
          <div className="flex min-w-0 flex-col gap-4">
            <Card className="flex flex-col gap-4 p-5">
              <CardTitle aside={owner ? <Link href={`/projects/${id}/results`} className="text-right text-[13px] font-semibold text-vehicsim-primary hover:underline">Xem kết quả</Link> : undefined}>
                Kết quả bản cơ sở
              </CardTitle>
              {journey.counts.baseline_completed > 0 ? (
                <dl className="grid grid-cols-2 gap-4 border-t border-vehicsim-line pt-4 sm:grid-cols-4">
                  {[
                    { label: "An toàn", value: journey.counts.safe },
                    { label: "Suýt va chạm", value: journey.counts.near_misses },
                    { label: "Va chạm", value: journey.counts.collisions },
                    { label: "Phanh oan", value: journey.counts.false_activations },
                  ].map(({ label, value }) => (
                    <div key={label} className="flex flex-col gap-1">
                      <dt className="text-[13px] font-bold text-vehicsim-ink">{label}</dt>
                      <dd className="text-2xl font-bold tabular-nums">{value}</dd>
                    </div>
                  ))}
                </dl>
              ) : <p className="text-sm text-vehicsim-muted">Chưa có lượt chạy bản cơ sở hoàn thành.</p>}
            </Card>
            <Card className="flex w-full flex-col gap-2 p-5">
              <CardTitle>Thông tin dự án</CardTitle>
              <div className="flex flex-col">
                <InfoRow label="Phương tiện">{project.vehicle_name ?? "—"}</InfoRow>
                <InfoRow label="Cấu hình AEB gốc">{journey.baseline_label ?? project.baseline_label ?? "—"}</InfoRow>
                <InfoRow label="Hoạt động gần nhất">{timeAgo(journey.last_activity_at)}</InfoRow>
                <InfoRow label="Ngày tạo">{fmt.date(project.created_date)}</InfoRow>
              </div>
              {brief.note && (
                <div className="flex flex-col gap-1 pt-2">
                  <span className="text-sm text-vehicsim-muted">Ghi chú</span>
                  <p className="whitespace-pre-line text-sm leading-relaxed text-vehicsim-ink">{brief.note}</p>
                </div>
              )}
            </Card>
          </div>
          <div className="flex min-w-0 flex-col gap-4">
            <JourneyTimeline
              journey={journey}
              opened={opened}
              onGo={go}
              showNextAction={workable}
              disabled={!owner ? "Chỉ xem: project của workspace" : active ? undefined : "Bỏ lưu trữ để mở các bước"}
            />
            {workable && <NextStepCard journey={journey} opened={opened} onGo={go} />}
          </div>
        </div>
      ) : (
        !error && (
          <div className="flex justify-center py-16">
            <Loader2 aria-label="Đang tải hành trình" className="size-6 animate-spin text-vehicsim-muted" />
          </div>
        )
      )}
    </VehicSimPage>
  );
}

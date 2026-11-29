"use client";

import { eventColor, eventName, mappedEventName, PLAYBACK_SPEEDS, type PlaybackAebMode, type PlaybackEvent, type PlaybackSpeed, type ReportFrameMapping } from "./playbackPresentation";
import { formatMetric } from "./analysisMetricFormat";
import styles from "./AnalysisPlayback.module.css";

type Props = {
  duration: number; time: number; frameTime?: number; playing: boolean; speed: PlaybackSpeed; enabled: boolean; canPlay: boolean; start: number; backgroundPaused: boolean;
  hasPreviousFrame: boolean; hasNextFrame: boolean; onSeek: (time: number) => void; onPlayPause: () => void;
  onSpeed: (speed: PlaybackSpeed) => void; onFrame: (direction: 1 | -1) => void;
};
export function PlaybackTimeline({ duration, time, frameTime, playing, speed, enabled, canPlay, start, backgroundPaused, hasPreviousFrame, hasNextFrame, onSeek, onPlayPause, onSpeed, onFrame }: Props) {
  const stateLabel = !enabled ? "Chưa có dữ liệu hợp lệ để phát."
    : !canPlay ? "Chỉ có một khung hình."
    : playing ? "Đang phát"
    : backgroundPaused ? "Đã tạm dừng khi chuyển tab."
    : time >= duration ? "Đã hết lượt chạy."
    : "Đã tạm dừng";
  return <section className={`analysis-panel ${styles.stack}`} aria-label="Điều khiển playback">
    <div className={styles.controls}>
      <button type="button" className={styles.play} aria-label={playing ? "Tạm dừng" : "Phát"} disabled={!enabled || !canPlay || duration <= start} onClick={onPlayPause}>{playing ? "❚❚" : "▶"}</button>
      <button type="button" className="analysis-button" disabled={!enabled || time === start} onClick={() => onSeek(start)}>Về đầu</button>
    </div>
    <p className={`analysis-caption ${styles.clockState}`} role="status" data-playback-state>{stateLabel}</p>
    <div className={styles.time}><label htmlFor="playback-time">Thời gian phát lại</label><output aria-label="Thời gian phát đang xem">{formatMetric(time, 3)} / {formatMetric(duration, 3)} s</output></div>
    <div className={styles.scrubber}>
      <input id="playback-time" aria-label="Thời gian playback" type="range" min={0} max={duration} step="any" value={time} disabled={!enabled || duration <= 0}
        aria-valuetext={`${formatMetric(time, 3)} giây trên ${formatMetric(duration, 3)} giây`} onChange={event => onSeek(Number(event.target.value))} />
      <div className={styles.ticks} aria-hidden="true">{[0, 1, 2, 3, 4].map(index => <span key={index}>{formatMetric(duration * index / 4, 3)} s</span>)}</div>
    </div>
    {frameTime !== undefined && time > frameTime && <p className="analysis-caption">Khung gần nhất: {formatMetric(frameTime, 3)} s (cách {formatMetric(time - frameTime, 3)} s).</p>}
    <details><summary>Tùy chọn phát lại</summary><div className={styles.controls}>
      <button type="button" className="analysis-button" disabled={!enabled || !hasPreviousFrame} onClick={() => onFrame(-1)}>‹ Khung trước</button>
      <button type="button" className="analysis-button" disabled={!enabled || !hasNextFrame} onClick={() => onFrame(1)}>Khung sau ›</button>
      <div className={styles.rates} aria-label="Tốc độ phát">{PLAYBACK_SPEEDS.map(rate => <button key={rate} type="button" aria-label={`Tốc độ phát ${rate} lần`} aria-pressed={speed === rate} disabled={!enabled} onClick={() => onSpeed(rate)}>{rate}×</button>)}</div>
    </div></details>
  </section>;
}

export function PlaybackEvents({ entries, ignored, mode, mappings, enabled, onMappedSeek }: {
  entries: PlaybackEvent[]; ignored: number; mode?: PlaybackAebMode; mappings: ReportFrameMapping[]; enabled: boolean; onMappedSeek: (item: ReportFrameMapping) => void;
}) {
  return <section className={`analysis-panel ${styles.stack}`} aria-label="Diễn biến đã ghi">
    <div className={styles.eventsHeading}><h2>Diễn biến</h2></div>
    {mappings.length > 0 && <div className={styles.eventList}>{mappings.map(item => <button key={item.report_pointer} type="button" className={styles.event} disabled={!enabled} onClick={() => onMappedSeek(item)}>
      <i style={{ background: "var(--color-vehicsim-decision)" }} /><time>{formatMetric(item.time_s, 3)} s</time><span>{mappedEventName(item.event)} · Xem thời điểm này</span>
    </button>)}</div>}
    {!entries.length && <p className="analysis-caption">Không có sự kiện hợp lệ trong dữ liệu phát lại.</p>}
    {ignored > 0 && <p className="analysis-caption">Không hiển thị {ignored} sự kiện có thời gian không hợp lệ.</p>}
    {entries.length > 0 && <p className="analysis-caption">Các sự kiện dưới đây chưa thể chọn để chuyển tới khung hình.</p>}
    <div className={styles.eventList}>{[...entries].sort((a, b) => a.id - b.id).map(entry => <div key={entry.id} className={styles.event} data-event-id={entry.id}>
      <i style={{ background: eventColor(entry.record) }} /><time>{formatMetric(entry.record.t, 3)} s</time><span>{eventName(entry.record, mode)}</span>
    </div>)}</div>
  </section>;
}

/**
 * 输入栏附件 / 语音图标（回形针 + 圆形麦克风）。
 */

/** 斜向轮廓回形针（附件）。 */
export function AttachIcon() {
  return (
    <svg className="icon-attach" viewBox="0 0 24 24" aria-hidden="true">
      <path
        d="m21.44 11.05-9.19 9.19a6 6 0 0 1-8.49-8.49l8.57-8.57A4 4 0 1 1 18 8.84l-8.59 8.57a2 2 0 0 1-2.83-2.83l8.49-8.48"
        fill="none"
        stroke="currentColor"
        strokeWidth="1.85"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </svg>
  );
}

/** 浅底圆内麦克风剪影（语音）。 */
export function MicIcon() {
  return (
    <svg className="icon-mic" viewBox="0 0 24 24" aria-hidden="true">
      <circle className="icon-mic-bg" cx="12" cy="12" r="11" />
      <g className="icon-mic-glyph" fill="currentColor">
        <rect x="9.5" y="5.5" width="5" height="8.5" rx="2.5" />
        <path d="M7.25 12.25a4.75 4.75 0 0 0 9.5 0" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" />
        <path d="M12 17v2.2" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" />
      </g>
    </svg>
  );
}

/** 录音中停止图标。 */
export function StopIcon() {
  return (
    <svg className="icon-mic" viewBox="0 0 24 24" aria-hidden="true">
      <circle className="icon-mic-bg" cx="12" cy="12" r="11" />
      <rect className="icon-mic-glyph" x="8" y="8" width="8" height="8" rx="1.5" fill="currentColor" />
    </svg>
  );
}

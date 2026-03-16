const features = [
  {
    title: '手语语序优化',
    description:
      'AI 将手语式 SOV 语序转换为标准中文表达，消除「语法错误」困扰，让书面表达更自然。',
    icon: (
      <svg
        xmlns="http://www.w3.org/2000/svg"
        width="48"
        height="48"
        viewBox="0 0 24 24"
        fill="none"
        stroke="currentColor"
        strokeWidth="1.5"
        strokeLinecap="round"
        strokeLinejoin="round"
        aria-hidden
      >
        <path d="M12 3v18M9 6l3-3 3 3M9 18l3 3 3-3" />
        <path d="M3 9h18M3 15h18" />
      </svg>
    ),
  },
  {
    title: '模糊发音识别',
    description:
      '本地 Vosk + 云端讯飞 ASR，适配语训后发音不清晰用户，将模糊发音转化为准确文字。',
    icon: (
      <svg
        xmlns="http://www.w3.org/2000/svg"
        width="48"
        height="48"
        viewBox="0 0 24 24"
        fill="none"
        stroke="currentColor"
        strokeWidth="1.5"
        strokeLinecap="round"
        strokeLinejoin="round"
        aria-hidden
      >
        <path d="M12 2a3 3 0 0 1 3 3v6a3 3 0 0 1-6 0V5a3 3 0 0 1 3-3Z" />
        <path d="M19 10v2a7 7 0 0 1-14 0v-2" />
        <line x1="12" y1="19" x2="12" y2="22" />
        <line x1="8" y1="22" x2="16" y2="22" />
      </svg>
    ),
  },
  {
    title: '预览栏确认',
    description:
      '先编辑、再提交。支持多版本优化结果切换，确认无误后再发送到目标应用。',
    icon: (
      <svg
        xmlns="http://www.w3.org/2000/svg"
        width="48"
        height="48"
        viewBox="0 0 24 24"
        fill="none"
        stroke="currentColor"
        strokeWidth="1.5"
        strokeLinecap="round"
        strokeLinejoin="round"
        aria-hidden
      >
        <path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z" />
        <path d="M14 2v6h6M16 13H8M16 17H8M10 9H8" />
      </svg>
    ),
  },
]

export function FeatureSection() {
  return (
    <section className="feature-section" aria-labelledby="feature-title">
      <h2 id="feature-title">核心功能</h2>
      <div className="feature-grid">
        {features.map((f, i) => (
          <article
            key={i}
            className="feature-card"
            style={{ animationDelay: `${i * 0.1}s` }}
          >
            <div className="feature-icon" aria-hidden>
              {f.icon}
            </div>
            <h3>{f.title}</h3>
            <p>{f.description}</p>
          </article>
        ))}
      </div>
    </section>
  )
}

const steps = [
  {
    step: 1,
    title: '启用输入法',
    desc: '在系统设置中启用 Fcitx 5，并将其设为默认输入法。',
  },
  {
    step: 2,
    title: '输入或语音',
    desc: '在 Sign Mode 下打字输入，或长按空格键进行语音识别。',
  },
  {
    step: 3,
    title: '优化（可选）',
    desc: '点击优化按钮，AI 将手语语序转换为更自然的书面表达。',
  },
  {
    step: 4,
    title: '确认提交',
    desc: '预览满意后点击确认，内容将提交到当前输入的应用。',
  },
]

export function HowItWorksSection() {
  return (
    <section className="how-section" aria-labelledby="how-title">
      <h2 id="how-title">使用流程</h2>
      <ol className="how-steps">
        {steps.map((s) => (
          <li key={s.step} className="how-step">
            <span className="how-step-num" aria-hidden>
              {s.step}
            </span>
            <div className="how-step-content">
              <h3>{s.title}</h3>
              <p>{s.desc}</p>
            </div>
          </li>
        ))}
      </ol>
    </section>
  )
}

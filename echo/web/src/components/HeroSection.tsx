export function HeroSection() {
  const scrollToDownload = () => {
    document.getElementById('download')?.scrollIntoView({ behavior: 'smooth' })
  }

  return (
    <section className="hero-section" aria-labelledby="hero-title">
      <div className="hero-content">
        <h1 id="hero-title">Echo 听障智能输入法</h1>
        <p className="hero-subtitle">让表达更流畅、更有尊严</p>
        <p className="hero-desc">
          专为听障及言语障碍人士设计，手语语序优化与模糊发音识别，
          助你在文字沟通中更准确、顺畅地表达。
        </p>
        <button
          type="button"
          className="hero-cta"
          onClick={scrollToDownload}
          aria-label="跳转到下载区域"
        >
          立即下载
        </button>
      </div>
    </section>
  )
}

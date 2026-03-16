import { siteConfig } from '../config/site'

export function DownloadSection() {
  const links = siteConfig.apkLinks?.length
    ? siteConfig.apkLinks
    : [{ label: '下载 APK', url: siteConfig.apkDownloadUrl }]

  return (
    <section
      id="download"
      className="download-section"
      aria-labelledby="download-title"
    >
      <h2 id="download-title">下载安装</h2>
      <p className="download-desc">
        支持 Android 设备，基于 Fcitx 5 输入法框架。
        {siteConfig.apkVersion && (
          <span className="download-version"> 当前版本：{siteConfig.apkVersion}</span>
        )}
      </p>
      <div className="download-buttons">
        {links.map((link, i) => (
          <a
            key={i}
            href={link.url}
            className={`download-btn ${i === 0 ? 'primary' : 'secondary'}`}
            download
            target="_blank"
            rel="noopener noreferrer"
            aria-label={`${link.label}：下载 APK`}
          >
            {link.label}
          </a>
        ))}
      </div>
    </section>
  )
}

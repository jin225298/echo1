import { siteConfig } from '../config/site'

export function Footer() {
  return (
    <footer className="footer">
      <p>
        © {siteConfig.copyrightYear} {siteConfig.siteName}
      </p>
      {/* 可扩展：文档链接、GitHub、联系方式等 */}
    </footer>
  )
}

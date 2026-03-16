/**
 * 站点配置 - 修改此处即可更新 APK 链接、版本号等
 */
export interface ApkLink {
  label: string
  url: string
}

export interface SiteConfig {
  /** 主 APK 下载地址（向后兼容） */
  apkDownloadUrl: string
  /** 当前版本号（可选） */
  apkVersion?: string
  /** 多链接支持：主下载、备用等 */
  apkLinks?: ApkLink[]
  /** 站点名称 */
  siteName: string
  /** 版权年份 */
  copyrightYear: number
}

export const siteConfig: SiteConfig = {
  apkDownloadUrl: 'https://your-cdn.com/echo-app.apk',
  apkVersion: '1.0.0',
  apkLinks: [
    { label: '主下载', url: 'https://your-cdn.com/echo-app.apk' },
    { label: '备用', url: 'https://your-cdn.com/echo-app-backup.apk' },
  ],
  siteName: 'Echo 听障智能输入法',
  copyrightYear: new Date().getFullYear(),
}

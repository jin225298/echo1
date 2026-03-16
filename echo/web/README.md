# Echo 输入法介绍页

基于 React + Vite 的产品介绍落地页，可扩展、多组件设计。

## 开发

```bash
npm install
npm run dev
```

## 构建

```bash
npm run build
```

产物在 `dist/`，可部署至 GitHub Pages、Vercel、Netlify 等静态托管。

## 配置 APK 下载链接

修改 `src/config/site.ts`：

```ts
export const siteConfig: SiteConfig = {
  apkDownloadUrl: 'https://你的CDN或托管地址/echo-app.apk',
  apkVersion: '1.0.0',
  apkLinks: [
    { label: '主下载', url: 'https://...' },
    { label: '备用', url: 'https://...' },  // 可选
  ],
  // ...
}
```

仅修改此处即可更新下载按钮，无需改动组件代码。

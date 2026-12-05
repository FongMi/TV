# 影視TV 使用與開發指南

靜態文件站包含首頁、爬蟲介接、配置字典、本地 API、App 功能、播放指令、自訂翻譯服務與彈幕搜尋接口。Next.js 在建置時產生 HTML、CSS、JavaScript；正式網站不需要 Node.js、Worker、資料庫或 ChatGPT 登入。搜尋、篩選、三語言 Demo 切換與複製均在瀏覽器執行。

## 本機使用

需要 Node.js 22.18+（22.x）或 Node.js 24+。

```sh
cd website
npm ci
npm run dev
```

驗證與預覽真正的靜態輸出：

```sh
npm run lint
npm run build
npm start
```

`npm run build` 會建置靜態網站並執行 TypeScript 型別檢查。`npm start` 依 `.next/routes-manifest.json` 的建置路徑提供 `out/` 內的檔案，預設網址為 `http://localhost:3000/`；它不是正式部署所需的伺服器。請透過 HTTP 預覽，不要直接雙擊 HTML。

同一區域網路內預覽時，可在執行 `npm start` 前把 `TV_WEBSITE_PREVIEW_HOST` 設為這台電腦的區域網路 IP。

不需要完整建置時，可選擇執行 `npm run typecheck` 快速檢查型別；此指令執行 `next typegen` 與 `tsc --noEmit`，不產生靜態網站輸出。

## GitHub Pages

網站原始碼位於 `FongMi/TV` 的 `website/`，正式網址為 [影視TV 使用與開發指南](https://fongmi.github.io/TV/)。不需要另外建立網站儲存庫。

1. 在 **Settings → Pages → Build and deployment → Source** 選擇 **GitHub Actions**。
2. 將 `website/` 或 `.github/workflows/pages.yml` 的更新推送至 `fongmi`，或在 Actions 手動執行 **Publish website to GitHub Pages**。
3. 流程在 `website/` 安裝依賴、執行 Lint、型別檢查與靜態建置，再發布 `website/out/`。

網站輸出不含 Android 專案、`node_modules` 或本機環境檔；只修改 App 程式碼不會觸發網站發布。

流程從 `actions/configure-pages` 取得正式網址，透過 `SITE_URL` 統一設定頁面路徑、Logo 與分享預覽圖，支援帳號首頁、專案子目錄及已在 Pages 設定的自訂網域。自訂網域仍須先完成 GitHub Pages 網域設定。

本機建置不會自動推送或發布；推送文件更新前，請先確認差異只包含預期公開的內容。

### 指定部署網址

PowerShell 子目錄測試：

```powershell
$env:SITE_URL = 'https://fongmi.github.io/TV/'
npm run build
npm start
```

預覽網址此時為 `http://localhost:3000/TV/`。`SITE_URL` 是建置時設定，`npm start` 會自動使用建置結果的路徑，不需要再次設定。更換網域或路徑需重新建置並重新啟動預覽。完成後以 `Remove-Item Env:SITE_URL` 清除設定。

## 維護位置

- `app/`：頁面、共用元件、文件欄位及搜尋索引。
- `app/globals.css`：樣式與響應式規則。
- `public/`：SVG Logo、品牌預覽圖及 `.nojekyll`。
- `../.github/workflows/pages.yml`：儲存庫根目錄的 GitHub Pages 建置與發布。
- `app/local/page.tsx`、`app/local-api.ts`：由舊 `docs/LOCAL.md` 整合、核對原始碼後的本地 HTTP API 文件與範例。
- `app/commands/page.tsx`、`app/playback-commands.ts`：Exo 與 mpv 的播放指令、按鈕設定與範例。Exo 的語法、數值範圍與限制依 `ExoCommand` 核對，mpv 依原生規則。
- `app/translation/page.tsx`：自訂字幕與音軌翻譯的配置、App 設定、HTTP／WebSocket 接法及 Qwen 範例。
- `app/danmaku/page.tsx`：點播彈幕搜尋接口的配置、GET／POST 請求、JSON 回應與彈幕檔範例。

參考：[Next.js 靜態輸出](https://nextjs.org/docs/app/guides/static-exports)、[GitHub Pages 自訂流程](https://docs.github.com/en/pages/getting-started-with-github-pages/using-custom-workflows-with-github-pages)。

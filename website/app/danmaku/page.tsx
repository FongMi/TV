import type { Metadata } from "next";
import { DocsNav } from "../DocsNav";
import { CodeBlock, DocsLayout } from "../ui";

export const metadata: Metadata = {
  title: "彈幕搜尋接口",
  description: "點播彈幕的網址設定、GET 與 POST 參數、JSON 回應及彈幕檔範例。",
};

const sections = [
  ["setup", "設定搜尋接口"],
  ["request", "搜尋請求"],
  ["response", "搜尋回應"],
  ["file", "彈幕檔格式"],
] as const;

export default function DanmakuPage() {
  return (
    <DocsLayout
      title="彈幕搜尋接口"
      lead="用片名與集數搜尋點播彈幕，再由 App 載入選中的來源。"
    >
      <div className="docs-layout wrap">
        <DocsNav items={sections} />
        <div className="docs-content">
          <section id="setup">
            <h2>設定搜尋接口</h2>
            <ol>
              <li>把 <code>danmaku</code> 放在點播配置頂層，填入 App 能連到的服務網址。</li>
              <li>重新載入配置後，到「設定 → 播放設定 → 彈幕設定」開啟「彈幕載入」。要在播放時查找，請再開啟「自動搜尋」。</li>
            </ol>
            <CodeBlock label="JSON / 配置" path="VodConfig 頂層欄位片段">{`{
  "danmaku": "https://example.com/danmaku/search?name={name}&episode={episode}"
}`}</CodeBlock>
            <p>也可在「彈幕設定」直接填寫「搜尋接口」。App 優先使用此網址，清空後改用點播配置的網址。</p>
            <p>播放時可用「搜尋彈幕」手動查找。在站點物件把 <code>danmaku</code> 設為 <code>0</code> 可停用該站點的自動搜尋。</p>
          </section>

          <section id="request">
            <h2>搜尋請求</h2>
            <ul>
              <li><code>name</code> 為片名。手動搜尋時使用輸入的關鍵字。</li>
              <li><code>episode</code> 為集數名稱，例如 <code>第 1 集</code>。手動搜尋時可留空。</li>
            </ul>
            <p>預設語系的地區為台灣（TW）時，App 會先把這兩個值由繁體轉成簡體，再編碼送出。</p>
            <h3>GET 網址範本</h3>
            <p>
              網址包含 <code>{"{name}"}</code> 或 <code>{"{episode}"}</code> 時，App 使用 GET，
              把網址中的佔位符換成經 URL 編碼的值。查詢欄位名稱由網址範本決定。
            </p>
            <CodeBlock label="HTTP" path="GET 搜尋範例">{`curl -G "https://example.com/danmaku/search" --data-urlencode "name=示意影片" --data-urlencode "episode=第 1 集"`}</CodeBlock>
            <h3>POST 表單</h3>
            <p>
              網址省略兩個佔位符時，例如 <code>https://example.com/danmaku/search</code>，
              App 使用 POST，將 <code>name</code> 和 <code>episode</code> 以 <code>application/x-www-form-urlencoded</code> 表單送出。
            </p>
            <CodeBlock label="HTTP" path="POST 搜尋範例">{`curl "https://example.com/danmaku/search" --data-urlencode "name=示意影片" --data-urlencode "episode=第 1 集"`}</CodeBlock>
          </section>

          <section id="response">
            <h2>搜尋回應</h2>
            <p>兩種請求都回傳 UTF-8 JSON 陣列（<code>application/json</code>）。每筆結果提供彈幕來源的完整 HTTP(S) 網址 <code>url</code>，顯示名稱 <code>name</code> 可省略，App 會顯示網址。</p>
            <CodeBlock label="JSON / 回應" path="GET 或 POST 搜尋">{`[
  { "name": "示意影片 第 1 集", "url": "https://example.com/danmaku/episode-1.xml" }
]`}</CodeBlock>
            <p>自動搜尋採用第一筆，請把最符合的結果放在前面。手動搜尋會顯示清單供選擇。</p>
            <p>查無結果時回 HTTP 200 與 <code>[]</code>。非 2xx、空回應或無法解析的 JSON 會使搜尋失敗。</p>
          </section>

          <section id="file">
            <h2>彈幕檔格式</h2>
            <p>App 取得來源網址後另行下載彈幕檔，依內容辨識格式。</p>
            <ul>
              <li>Bilibili XML，每個 <code>&lt;d&gt;</code> 為一條彈幕。</li>
              <li>逐行 TXT，每行以方括號包住樣式參數再接文字，例如 <code>[1.5,1,25,16777215]第一條彈幕</code>。</li>
              <li>騰訊視頻、優酷、芒果 TV、人人美劇的 JSON，以及愛奇藝 Protobuf。</li>
            </ul>
            <CodeBlock label="XML / 彈幕檔" path="episode-1.xml">{`<?xml version="1.0" encoding="UTF-8"?>
<i>
  <d p="1.5,1,25,16777215,0,0,0,1">第一條彈幕</d>
  <d p="4,5,25,16777215,0,0,0,2">固定在上方</d>
</i>`}</CodeBlock>
            <p>XML 的 <code>p</code> 和 TXT 行首的方括號都使用相同參數。前四欄依序為影片開始後的秒數、顯示模式、字級與十進位 RGB 顏色。模式 <code>1</code> 為滾動、<code>4</code> 為底部、<code>5</code> 為頂部。</p>
          </section>
        </div>
      </div>
    </DocsLayout>
  );
}

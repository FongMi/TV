import type { Metadata } from "next";
import Link from "next/link";
import { DocsNav } from "../DocsNav";
import { CodeBlock, DocsLayout } from "../ui";

export const metadata: Metadata = {
  title: "自訂翻譯服務",
  description: "自訂字幕與音軌翻譯的配置、API 與 Qwen 介接範例。",
};

const sections = [
  ["setup", "設定自訂服務"],
  ["translate", "文字翻譯"],
  ["transcribe", "音訊片段辨識"],
  ["realtime", "播放時翻譯音軌"],
  ["errors", "授權與錯誤"],
  ["qwen", "搭配電腦上的 Qwen"],
] as const;

export default function TranslationPage() {
  return (
    <DocsLayout
      title="自訂翻譯服務"
      lead="用自己的服務翻譯字幕、點播音軌或直播音軌。"
    >
      <div className="docs-layout wrap">
        <DocsNav items={sections} />
        <div className="docs-content">
          <section id="setup">
            <h2>設定自訂服務</h2>
            <ol>
              <li>範例的 <code>service</code> 放在點播配置頂層。已有 <code>service</code> 時，合併其中的 <code>translation</code>。字幕用 <code>subtitle</code>，音軌用 <code>audio</code>。</li>
              <li>在 <code>custom.endpoint</code> 填 App 能連到的服務網址，保留路徑前綴。App 會接上 <code>/v1/...</code>。</li>
              <li>重新載入配置後，到「設定 → 播放設定 → 翻譯服務」，在「字幕」或「音訊」分頁點選「自訂服務」，按「檢測」後儲存。</li>
            </ol>
            <CodeBlock label="JSON / 配置" path="點播配置頂層欄位片段">{`{
  "service": {
    "translation": {
      "subtitle": {
        "targetLanguage": "zh-TW",
        "custom": { "endpoint": "https://translate.example.net/tv" }
      },
      "audio": {
        "targetLanguage": "zh-TW",
        "custom": { "endpoint": "https://translate.example.net/tv" }
      }
    }
  }
}`}</CodeBlock>
            <p>
              兩組可用同一網址。<a className="inline-link" href="#errors">Token 選填</a>，排序與語言請見<Link className="inline-link" href="/config#translation-service">配置欄位</Link>。
            </p>
            <p>
              自訂服務預設啟用。App 可改網址、Token 和開關，並按配置與群組存於本機。刪除配置中的 <code>custom</code> 後重新載入，即可移除項目。
            </p>
            <ul>
              <li>字幕用<a className="inline-link" href="#translate">文字翻譯</a>。</li>
              <li>可預讀音訊的點播，先做<a className="inline-link" href="#transcribe">音訊辨識</a>，再用同一服務翻譯。HTTP 失敗時，若播放器支援，可改用同一服務的 WebSocket。</li>
              <li>直播或邊播邊讀取音訊時，用 <a className="inline-link" href="#realtime">WebSocket</a>。</li>
            </ul>
          </section>

          <section id="translate">
            <h2>文字翻譯</h2>
            <p><code>POST /v1/translate</code> 使用 UTF-8 JSON（<code>application/json</code>）。語言代碼採 BCP 47。必填 <code>target_language</code>，省略 <code>source_language</code> 時由服務辨識。</p>
            <CodeBlock label="JSON / 請求" path="POST /v1/translate">{`{
  "target_language": "zh-TW",
  "context": ["See you tomorrow."],
  "segments": [
    { "id": "1", "text": "Good night." },
    { "id": "2", "text": "Close the door, please." }
  ]
}`}</CodeBlock>
            <CodeBlock label="JSON / 回應" path="POST /v1/translate">{`{
  "segments": [
    { "id": "1", "text": "晚安。" },
    { "id": "2", "text": "請把門關上。" }
  ]
}`}</CodeBlock>
            <p>每批最多 16 段，<code>context</code> 可帶最近三句原文。每個字串 <code>id</code> 回一筆非空譯文，順序不限。保留換行，時間軸與樣式由 App 處理。</p>
          </section>

          <section id="transcribe">
            <h2>音訊片段辨識</h2>
            <p><code>POST /v1/transcribe</code> 接收 <code>multipart/form-data</code>。<code>file</code> 為 WAV（<code>audio/wav</code>）或裝有 AAC 的 MP4（<code>audio/mp4</code>），<code>source_language</code> 選填。</p>
            <CodeBlock label="命令列 / 上傳音訊" path="POST /v1/transcribe">{`curl -F "file=@sample.wav;type=audio/wav" -F "source_language=en" "https://translate.example.net/tv/v1/transcribe"`}</CodeBlock>
            <CodeBlock label="JSON / 回應" path="POST /v1/transcribe">{`{
  "segments": [
    { "start_ms": 420, "end_ms": 1720, "text": "Good night." }
  ]
}`}</CodeBlock>
            <p>從片段起點計算整數毫秒，符合 <code>0 ≤ start_ms &lt; end_ms ≤ 片段長度</code>。按開始時間排序，無人聲時回 <code>{'{"segments":[]}'}</code>。</p>
          </section>

          <section id="realtime">
            <h2>播放時翻譯音軌</h2>
            <p><code>/v1/audio/translate/realtime</code> 接收 WebSocket。HTTPS 對應 WSS，HTTP 對應 WS。控制訊息用 JSON 文字，PCM 用二進位。</p>
            <ol>
              <li>App 送 <code>start</code>，必填 <code>target_language</code>，選填 <code>source_language</code>。服務回 <code>{'{"type":"ready"}'}</code>。</li>
              <li>App 送 16 kHz、單聲道、16-bit 有號小端序 PCM。每包 20 ms（640 bytes），尾包可較短。</li>
              <li>服務回 <code>caption</code>。從首個音訊樣本算起，以整數毫秒表示 <code>0 ≤ start_ms &lt; end_ms ≤ 已收到的音訊長度</code>。</li>
              <li>App 播完送 <code>finish</code>，服務送完定稿後回 <code>finished</code>。</li>
            </ol>
            <CodeBlock label="JSON / App → 服務" path="start">{`{"type":"start","source_language":"en","target_language":"zh-TW"}`}</CodeBlock>
            <CodeBlock label="JSON / 服務 → App" path="caption">{`{"type":"caption","id":"1","start_ms":420,"end_ms":1720,"text":"晚安。","final":true}`}</CodeBlock>
            <p><code>final: false</code> 每次回完整的暫定譯文，ID 與開始時間固定，結束時間可延長。定稿後再依開始時間送下一段。</p>
            <p>音訊「檢測」先測 HTTP，遇 <code>404</code> 改測 WebSocket。兩種端點都提供時，可播放直播驗證 WebSocket。</p>
          </section>

          <section id="errors">
            <h2>授權與錯誤</h2>
            <p>區網免驗證服務可用 HTTP 並留空 Token。需要驗證時用 HTTPS，在 App 或私有配置的 <code>custom.key</code> 填 Token。App 在 HTTP 請求與 WebSocket 握手送出 <code>Authorization: Bearer &lt;token&gt;</code>。換網址後需重新填 Token。</p>
            <ul>
              <li><code>401</code>／<code>403</code> 授權失敗。</li>
              <li><code>404</code> 端點不可用。</li>
              <li><code>422</code> 不支援指定語言。</li>
              <li><code>429</code> 流量限制，可附 <code>Retry-After</code>。</li>
            </ul>
            <p>WebSocket 串流出錯時先回 <code>{'{"type":"error","code":"unsupported_language"}'}</code> 格式的訊息，再關閉連線。也支援 <code>unauthorized</code>、<code>forbidden</code>、<code>rate_limited</code>。限流可附整數 <code>retry_after_seconds</code>。</p>
          </section>

          <section id="qwen">
            <h2>搭配電腦上的 Qwen</h2>
            <p>電腦上的 Qwen 服務若提供 OpenAI 相容的 <code>/v1/chat/completions</code>，即可用於字幕翻譯。把區網網址與模型 ID 填進 <code>service.translation.subtitle.openai</code>，再到 App 啟用並檢測「OpenAI」。</p>
            <CodeBlock label="JSON / Qwen" path="點播配置頂層欄位片段">{`{
  "service": {
    "translation": {
      "subtitle": {
        "openai": {
          "endpoint": "http://192.0.2.10:11434/v1",
          "model": "qwen2.5:7b"
        }
      }
    }
  }
}`}</CodeBlock>
            <p>換成實際的 IP、埠號與模型 ID。免驗證端點請清空 App 已存的 OpenAI 金鑰。字幕群組同時有 <code>custom</code> 和 <code>priority</code> 時，把 <code>openai</code> 列入清單。</p>
            <p>音軌由 <code>audio.custom</code> 的服務先辨識語音，再交給 Qwen 翻譯，按本頁 API 回傳。</p>
          </section>
        </div>
      </div>
    </DocsLayout>
  );
}

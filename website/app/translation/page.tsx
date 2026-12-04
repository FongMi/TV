import type { Metadata } from "next";
import Link from "next/link";
import { DocsNav } from "../DocsNav";
import { CodeBlock, DocsLayout } from "../ui";

export const metadata: Metadata = {
  title: "自訂翻譯服務",
  description: "在影視TV 接上自己的字幕或音軌翻譯服務，或用電腦上的 Qwen 翻譯字幕。",
};

const sections = [
  ["setup", "設定自訂服務"],
  ["qwen", "搭配電腦上的 Qwen"],
  ["api", "服務端 API"],
] as const;

export default function TranslationPage() {
  return (
    <DocsLayout
      title="自訂翻譯服務"
      lead="字幕翻譯會翻譯現有字幕。音軌翻譯會先辨識影片或直播裡的對白，再顯示翻譯字幕。"
    >
      <div className="docs-layout wrap">
        <DocsNav items={sections} />
        <div className="docs-content">
          <section id="setup">
            <h2>設定自訂服務</h2>
            <p>使用「自訂服務」前，你需要一個已架好的翻譯伺服器。可以自己架在電腦上，也可以用別人提供的服務網址。</p>
            <ol>
              <li>把範例的 <code>service</code> 放在點播配置最外層，若已有 <code>service</code> 就合併其中的 <code>translation</code>。字幕用 <code>subtitle</code>，音軌用 <code>audio</code>。</li>
              <li>把 <code>custom.endpoint</code> 換成 App 連得到的服務網址。保留服務原有的路徑前綴（如 <code>/tv</code>），App 會自動接上 <code>/v1/...</code>。</li>
              <li>重新載入配置。到「設定 → 播放設定 → 翻譯服務」的「字幕」或「音訊」分頁，點「自訂服務」並按「檢測」，成功後儲存。</li>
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
              同一個服務若支援字幕和音軌，兩組可填同一網址。Token 請看<a className="inline-link" href="#errors">授權與錯誤</a>。語言與排序請看<Link className="inline-link" href="/config#translation-service">配置欄位</Link>。
            </p>
            <p>
              自訂服務預設啟用。App 會依配置和群組儲存網址、Token 與開關。移除配置中的 <code>custom</code> 並重新載入，就會移除該選項。
            </p>
          </section>

          <section id="qwen">
            <h2>搭配電腦上的 Qwen</h2>
            <ul>
              <li><strong>翻譯現有字幕</strong>。Qwen 服務若支援 OpenAI 相容的 <code>/v1/chat/completions</code>，就能用 <code>service.translation.subtitle.openai</code> 接上。這裡的「OpenAI」是請求格式，實際翻譯的是你電腦上的 Qwen。</li>
              <li><strong>翻譯音軌對白</strong>。在「音訊」分頁使用「自訂服務」，配置填 <code>service.translation.audio.custom</code>。例如由自訂服務用 Whisper 辨識語音，再交給 Qwen 翻譯並回傳字幕。</li>
            </ul>
            <p>以下用 Ollama 上的 <code>qwen2.5:7b</code> 示範字幕翻譯。先<a className="inline-link" href="https://docs.ollama.com/faq#how-can-i-expose-ollama-on-my-network">開啟 Ollama 的區網連線</a>，再換成實際的 IP、埠號與模型 ID。</p>
            <CodeBlock label="JSON / Qwen 字幕翻譯" path="點播配置">{`{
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
            <p>重新載入配置後，在「字幕」分頁啟用並檢測「OpenAI」。用免驗證的本機 Ollama 無需 OpenAI 帳號，App 裡的 OpenAI 金鑰留空即可。</p>
            <p>若字幕群組已有 <code>custom</code> 和 <code>priority</code>，把 <code>openai</code> 加入 <code>priority</code>。</p>
          </section>

          <section id="api">
            <h2>服務端 API</h2>
            <p>自行開發翻譯伺服器時，依使用情境提供以下 API。</p>
            <ul>
              <li>翻譯現有字幕只需要<a className="inline-link" href="#translate">文字翻譯</a>。</li>
              <li>可預讀音訊的點播先做<a className="inline-link" href="#transcribe">音訊辨識</a>，再用同一服務翻譯文字。HTTP 失敗時，若播放器支援，可改用同一服務的 WebSocket。</li>
              <li>直播或邊播邊讀取音訊時，用<a className="inline-link" href="#realtime">WebSocket</a>持續送回字幕。</li>
            </ul>

            <h3 id="translate">文字翻譯</h3>
            <p><code>POST /v1/translate</code> 收送 UTF-8 JSON（<code>application/json</code>）。語言代碼採 BCP 47，例如 <code>zh-TW</code>。<code>target_language</code> 必填，省略 <code>source_language</code> 時由服務辨識。</p>
            <CodeBlock label="JSON / 請求" path="POST /v1/translate">{`{
  "target_language": "zh-TW",
  "segments": [
    { "id": "1", "text": "Good night." },
    { "id": "2", "text": "Close the door, please." }
  ]
}`}</CodeBlock>
            <CodeBlock label="JSON / 回應" path="POST /v1/translate">{`{
  "segments": [
    { "id": "1", "text": "晚安。" },
    { "id": "2", "text": "請關門。" }
  ]
}`}</CodeBlock>
            <p>每批最多 16 段，可在 <code>context</code> 附上最近三句原文。每個字串 <code>id</code> 回一筆非空譯文，順序不限。譯文請保留換行，時間軸與樣式由 App 處理。</p>

            <h3 id="transcribe">音訊片段辨識</h3>
            <p><code>POST /v1/transcribe</code> 接收 <code>multipart/form-data</code>。<code>file</code> 為 WAV（<code>audio/wav</code>）或裝有 AAC 的 MP4（<code>audio/mp4</code>），<code>source_language</code> 選填。</p>
            <CodeBlock label="命令列 / 上傳音訊" path="POST /v1/transcribe">{`curl -F "file=@sample.wav;type=audio/wav" -F "source_language=en" "https://translate.example.net/tv/v1/transcribe"`}</CodeBlock>
            <CodeBlock label="JSON / 回應" path="POST /v1/transcribe">{`{
  "segments": [
    { "start_ms": 420, "end_ms": 1720, "text": "Good night." }
  ]
}`}</CodeBlock>
            <p>回傳語音原文，時間從音訊片段起點算起，使用整數毫秒。結果按開始時間排序，且須符合 <code>0 ≤ start_ms &lt; end_ms ≤ 片段長度</code>。無人聲時回 <code>{'{"segments":[]}'}</code>。</p>

            <h3 id="realtime">播放時翻譯音軌</h3>
            <p>WebSocket 路徑是 <code>/v1/audio/translate/realtime</code>。HTTPS 用 WSS，HTTP 用 WS。控制與字幕訊息用 JSON 文字，音訊用二進位 PCM。</p>
            <ol>
              <li>App 送 <code>start</code>，必填 <code>target_language</code>，選填 <code>source_language</code>。服務回 <code>{'{"type":"ready"}'}</code>。</li>
              <li>App 送 16 kHz、單聲道、16-bit 有號小端序 PCM。每包 20 ms（640 bytes），尾包可較短。</li>
              <li>服務回 <code>caption</code>。從首個音訊樣本算起，以整數毫秒表示 <code>0 ≤ start_ms &lt; end_ms ≤ 已收到的音訊長度</code>。</li>
              <li>App 播完送 <code>finish</code>，服務送完定稿後回 <code>finished</code>。</li>
            </ol>
            <CodeBlock label="JSON / App → 服務" path="start">{`{"type":"start","source_language":"en","target_language":"zh-TW"}`}</CodeBlock>
            <CodeBlock label="JSON / 服務 → App" path="caption">{`{"type":"caption","id":"1","start_ms":420,"end_ms":1720,"text":"晚安。","final":true}`}</CodeBlock>
            <p><code>final: false</code> 每次回完整的暫定譯文，ID 與開始時間固定，結束時間可延長。定稿後再依開始時間送下一段。</p>
            <p>「音訊」分頁的「檢測」先測 HTTP，收到 <code>404</code> 才改測 WebSocket。若兩種端點都有，播放直播可驗證 WebSocket。</p>

            <h3 id="errors">授權與錯誤</h3>
            <p>區網免驗證服務可用 HTTP，Token 留空。需要驗證時用 HTTPS，將 Token 填在 App 或私有配置的 <code>custom.key</code>。App 會在 HTTP 請求與 WebSocket 握手時送出 <code>Authorization: Bearer &lt;token&gt;</code>。換網址後需重填 Token。</p>
            <ul>
              <li><code>401</code>／<code>403</code> 授權失敗。</li>
              <li><code>404</code> 端點不可用。</li>
              <li><code>422</code> 不支援指定語言。</li>
              <li><code>429</code> 流量限制，可附 <code>Retry-After</code>。</li>
            </ul>
            <p>WebSocket 串流出錯時先回 <code>{'{"type":"error","code":"unsupported_language"}'}</code> 格式的訊息，再關閉連線。也支援 <code>unauthorized</code>、<code>forbidden</code>、<code>rate_limited</code>。限流可附整數 <code>retry_after_seconds</code>。</p>
          </section>
        </div>
      </div>
    </DocsLayout>
  );
}

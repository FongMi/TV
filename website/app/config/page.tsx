import type { Metadata } from "next";
import Link from "next/link";
import { FieldTable } from "../FieldTable";
import { DocsNav } from "../DocsNav";
import {
  vodTop,
  subtitleServiceFields,
  translationServiceFields,
  danmakuFields,
  siteFields,
  parseFields,
  liveFields,
  channelFields,
  commonFields,
  coreFields,
} from "../config-fields";
import { CodeBlock, DocsLayout } from "../ui";

export const metadata: Metadata = {
  title: "配置字典",
  description: "VodConfig、LiveConfig 與相關物件的完整欄位說明。",
};

const examples = {
  vod: `{
  "spider": "./spider.jar",
  "sites": [
    {
      "key": "java_demo",
      "name": "Java Demo",
      "type": 3,
      "api": "csp_Demo"
    },
    {
      "key": "py_demo",
      "name": "Python Demo",
      "type": 3,
      "api": "./demo.py"
    },
    {
      "key": "js_demo",
      "name": "QuickJS Demo",
      "type": 3,
      "api": "./demo.js",
      "ext": { "region": "tw" }
    }
  ],
  "parses": [
    {
      "name": "JSON 解析範例",
      "type": 1,
      "url": "https://example.com/parse?url=",
      "ext": {
        "flag": ["demo"],
        "header": { "User-Agent": "ExampleClient/1.0" }
      }
    }
  ]
}`,
  depot: `{
  "urls": [
    { "name": "同目錄配置", "url": "./vod.json" },
    { "name": "遠端配置", "url": "https://example.com/vod.json" }
  ]
}`,
  externalArrays: `{
  "doh": "./doh.json",
  "headers": [
    "./headers.json",
    {
      "host": "media.example.com",
      "header": { "Referer": "https://example.com/" }
    }
  ],
  "proxy": "./proxy.json",
  "rules": [
    "./rules.json",
    {
      "name": "媒體請求範例",
      "hosts": ["player.example.com"],
      "regex": [".*m3u8.*"],
      "exclude": [".*preview.*"]
    }
  ]
}`,
  subtitleService: `{
  "service": {
    "subtitle": {
      "assrt": "ASSRT_TOKEN"
    }
  }
}`,
  translationService: `{
  "service": {
    "translation": {
      "subtitle": {
        "targetLanguage": "zh-TW",
        "priority": ["openai", "mymemory"],
        "openai": {
          "key": "OPENAI_API_KEY"
        }
      },
      "audio": {
        "targetLanguage": "zh-TW",
        "priority": ["cloudflare"],
        "cloudflare": {
          "key": "CLOUDFLARE_API_TOKEN",
          "accountId": "00000000000000000000000000000000"
        }
      }
    }
  }
}`,
  site: `{
  "key": "js_demo",
  "name": "QuickJS Demo",
  "type": 3,
  "api": "./demo.js",
  "ext": { "region": "tw" },
  "searchable": 1,
  "changeable": 1,
  "categories": ["電影", "戲劇"],
  "header": { "User-Agent": "ExampleClient/1.0" },
  "style": { "type": "rect", "ratio": 1.33 }
}`,
  parse: `[
  {
    "name": "WebView 解析範例",
    "type": 0,
    "url": "https://example.com/web?url="
  },
  {
    "name": "JSON API 解析範例",
    "type": 1,
    "url": "https://example.com/api?url=",
    "ext": {
      "flag": ["demo"],
      "header": { "Referer": "https://example.com/" }
    }
  }
]`,
  liveExternal: `{
  "lives": [
    {
      "name": "M3U 範例",
      "url": "./live.m3u",
      "epg": "https://example.com/epg.xml",
      "logo": "https://example.com/logo/{id}.png",
      "ua": "ExampleClient/1.0",
      "timeZone": "Asia/Taipei",
      "boot": false
    }
  ]
}`,
  liveInline: `{
  "lives": [
    {
      "name": "內嵌 JSON 範例",
      "groups": [
        {
          "name": "新聞",
          "channel": [
            {
              "name": "範例一台",
              "number": "1",
              "tvgId": "demo-1",
              "urls": [
                "https://example.com/live/main.m3u8$主線",
                "https://example.com/live/backup.m3u8$備線"
              ],
              "header": { "Referer": "https://example.com/" }
            }
          ]
        }
      ]
    }
  ]
}`,
  jsonLive: `[
  {
    "name": "新聞",
    "channel": [
      {
        "name": "範例一台",
        "number": "1",
        "tvgId": "demo-1",
        "urls": [
          "https://example.com/live/main.m3u8$主線",
          "https://example.com/live/backup.m3u8$備線"
        ]
      }
    ]
  }
]`,
  m3u: `#EXTM3U url-tvg="https://example.com/epg.xml"
#EXTINF:-1 tvg-id="demo-1" tvg-name="範例一台" tvg-chno="1" tvg-logo="https://example.com/logo/demo-1.png" group-title="新聞",範例一台
#EXTVLCOPT:http-user-agent=ExampleClient/1.0
#EXTVLCOPT:http-referrer=https://example.com/
https://example.com/live/demo.m3u8`,
  txt: `新聞,#genre#
ua=ExampleClient/1.0
referer=https://example.com/
format=hls
範例一台,https://example.com/live/main.m3u8$主線#https://example.com/live/backup.m3u8$備線`,
  core: `{
  "name": "特殊核心示意",
  "url": "./live.m3u",
  "core": {
    "auth": "https://example.com/core/auth",
    "name": "demo",
    "pass": "demo-pass",
    "broker": "https://example.com/core/broker",
    "domain": "example.com",
    "so": "https://example.com/core/libcore.so",
    "option": []
  }
}`,
  shared: `{
  "doh": [
    {
      "name": "Example DoH",
      "url": "https://dns.example.com/dns-query",
      "ips": ["203.0.113.53"]
    }
  ],
  "proxy": [
    {
      "name": "本機代理範例",
      "hosts": ["media.example.com"],
      "urls": ["http://127.0.0.1:8080", "socks5://127.0.0.1:1080"]
    }
  ],
  "hosts": ["media.example.com=203.0.113.10"],
  "ads": ["ads.example.com"]
}`,
  catchup: `{
  "name": "節目回看示意",
  "url": "./live.m3u",
  "catchup": {
    "type": "append",
    "days": "7",
    "regex": "example.com/live/",
    "source": "?playseek=\${(b)yyyyMMddHHmmss}-\${(e)yyyyMMddHHmmss}",
    "replace": "live/,archive/"
  }
}`,
};

export default function ConfigPage() {
  return (
    <DocsLayout
      title="配置字典"
      lead="從範例設定點播與直播，再查閱欄位用途、預設值與格式。"
    >
      <div className="docs-layout wrap">
        <DocsNav items={[
          ["examples", "複製配置範例"],
          ["vod", "VodConfig 頂層欄位"],
          ["service", "字幕服務"],
          ["translation-service", "翻譯服務"],
          ["danmaku", "彈幕配置"],
          ["site", "Site 點播站點"],
          ["parse", "Parse URL 處理規則"],
          ["live", "LiveConfig 與直播來源"],
          ["channel", "分組與頻道欄位"],
          ["formats", "直播列表格式"],
          ["core", "特殊播放核心欄位"],
          ["common", "共用物件"],
        ]} />
        <div className="docs-content">
          <section id="examples">
            <h2>複製配置範例</h2>
            <p>
              選擇點播或直播範例，換成自己的名稱與網址。標示為「物件片段」的範例，需放入對應欄位。
            </p>
            <div className="callout">
              <b>範例路徑</b>
              <span>
                主配置的 <code>./</code> 與 <code>../</code> 以配置檔位置為基準；
                外部陣列與直播列表內請用完整網址。<code>example.com</code> 與測試 IP 僅供示意。
              </span>
            </div>
            <div className="schema-grid">
              <article>
                <h3>點播配置：Java、Python、QuickJS</h3>
                <CodeBlock label="JSON / VodConfig" path="vod.json">
                  {examples.vod}
                </CodeBlock>
                <p>
                  Java 使用 <code>csp_</code> 類別名稱；Python 與 QuickJS 檔案使用{" "}
                  <code>./</code> 相對路徑。
                </p>
              </article>
              <article>
                <h3>直播配置：外部 M3U</h3>
                <CodeBlock label="JSON / LiveConfig" path="live-config.json">
                  {examples.liveExternal}
                </CodeBlock>
                <p>
                  <code>url</code> 也可改成 <code>./live.txt</code> 或{" "}
                  <code>./live.json</code>；內容格式會由 LiveParser 判斷。
                </p>
              </article>
            </div>
          </section>
          <section id="vod">
            <h2>VodConfig 頂層欄位</h2>
            <p>
              <code>headers</code>、<code>proxy</code>、<code>rules</code> 與 <code>doh</code>
              支援物件陣列、外部 JSON 陣列網址，或兩者混用。
            </p>
            <p><code>danmaku</code> 的網址和站點開關請見 <a className="inline-link" href="#danmaku">彈幕配置</a>。</p>
            <FieldTable fields={vodTop} label="VodConfig" />
            <div className="schema-grid">
              <article>
                <h3>配置倉庫 Depot</h3>
                <CodeBlock label="JSON / Depot" path="depot.json">
                  {examples.depot}
                </CodeBlock>
                <p>
                  頂層出現 <code>urls</code> 時，App
                  登記清單後會載入第一項配置，清單不可為空；每一項包含{" "}
                  <code>name</code> 與 <code>url</code>。
                </p>
              </article>
              <article>
                <h3>可引用外部陣列的欄位</h3>
                <CodeBlock label="JSON / arrays" path="VodConfig 頂層欄位片段">
                  {examples.externalArrays}
                </CodeBlock>
                <p>
                  整個欄位可以是一個位置，也可以在陣列中混用外部 JSON
                  位置與內嵌物件。外部檔案本身必須回傳 JSON 陣列。
                </p>
              </article>
            </div>
          </section>
          <section id="service">
            <h2>字幕服務</h2>
            <p>
              在實際載入的點播配置中，透過 <code>service.subtitle</code> 填寫各字幕來源的 API 金鑰或 Token。App 已儲存的金鑰或 Token 優先。
            </p>
            <FieldTable fields={subtitleServiceFields} label="字幕服務" />
            <h3>字幕服務範例</h3>
            <CodeBlock label="JSON / Subtitle" path="VodConfig 頂層欄位片段">
              {examples.subtitleService}
            </CodeBlock>
            <p>將 <code>ASSRT_TOKEN</code> 換成偽射手網的 Token。</p>
          </section>
          <section id="translation-service">
            <h2>翻譯服務</h2>
            <p>
              <code>service.translation</code> 設定字幕與音軌翻譯，與字幕來源的 <code>service.subtitle</code> 並列。
              接法與範例請見 <Link className="inline-link" href="/translation">自訂翻譯服務</Link>。
            </p>
            <FieldTable fields={translationServiceFields} label="翻譯服務" />
            <h3>翻譯服務識別碼</h3>
            <p>
              字幕翻譯支援 <code>deepl</code>、<code>gemini</code>、<code>openai</code>、<code>claude</code>、<code>deepseek</code>、<code>doubao</code> 與 <code>cloudflare</code>。
              <code>index_translate</code>（Bilibili）、<code>mymemory</code>、<code>google_gtx</code> 與 <code>chatgpt</code>
              也可列入排序，請在 App 啟用或登入。
            </p>
            <p>
              音軌翻譯會將目前音軌的對白翻成字幕，支援 <code>openai</code>、<code>doubao</code> 與 <code>cloudflare</code>。
              OpenAI 官方金鑰及 Cloudflare 帳戶與權杖可和字幕翻譯共用。Cloudflare 的音軌翻譯模型可另行指定，預設沿用字幕翻譯的模型。
            </p>
            <h3>翻譯服務範例</h3>
            <CodeBlock label="JSON / Translation" path="VodConfig 頂層欄位片段">
              {examples.translationService}
            </CodeBlock>
            <p>
              App 優先採用已儲存的憑證、開關與目標語言。配置填入金鑰時，服務預設啟用。音軌若沿用字幕憑證，請在 App 啟用該音軌服務。
            </p>
          </section>
          <section id="danmaku">
            <h2>彈幕配置</h2>
            <p>
              在點播配置頂層填入搜尋網址。App 已儲存的「搜尋接口」優先，清空後沿用配置。
              請求參數和回應範例見 <Link className="inline-link" href="/danmaku">彈幕搜尋接口</Link>。
            </p>
            <FieldTable fields={danmakuFields} label="彈幕配置" />
            <h3>彈幕範例</h3>
            <CodeBlock label="JSON / 配置" path="VodConfig 頂層欄位片段">{`{
  "danmaku": "https://example.com/danmaku/search?name={name}&episode={episode}"
}`}</CodeBlock>
            <p>重新載入配置後，在「彈幕設定」開啟「彈幕載入」。要播放時自動查找，再開啟「自動搜尋」。</p>
          </section>
          <section id="site">
            <h2>Site 點播站點</h2>
            <div className="type-strip">
              <span>
                <b>0</b>XML HTTP
              </span>
              <span>
                <b>1</b>JSON HTTP
              </span>
              <span>
                <b>3</b>JAR / PY / JS
              </span>
              <span>
                <b>4</b>HTTP 擴充
              </span>
            </div>
            <FieldTable fields={siteFields} label="Site" />
            <h3>Type 3 站點範例</h3>
            <CodeBlock label="JSON / Site" path="sites[] 物件片段">
              {examples.site}
            </CodeBlock>
            <p>
              改用 Python 時只需把 <code>api</code> 換成 <code>./demo.py</code>
              ；Java 類別則填 <code>csp_Demo</code>。相對路徑也適用於{" "}
              <code>ext</code> 與 <code>jar</code>。
            </p>
            <p>
              Python 與 QuickJS 需先完成{" "}
              <Link className="inline-link" href="/spider#modules">模組安裝</Link>
              ，再用{" "}
              <Link className="inline-link" href="/spider#testing">爬蟲測試頁</Link>
              檢查回傳結果。Node.js 使用獨立配置，請見{" "}
              <Link className="inline-link" href="/spider#node">Node.js 載入</Link>。
            </p>
          </section>
          <section id="parse">
            <h2>Parse URL 處理規則</h2>
            <FieldTable fields={parseFields} label="Parse" />
            <h3>WebView 與 JSON API 範例</h3>
            <CodeBlock label="JSON / Parse" path="parses 欄位值">
              {examples.parse}
            </CodeBlock>
            <p>
              <code>parses</code> 的值是陣列；<code>ext.flag</code> 是 type 4
              並行解析的優先比對條件，不是全域白名單。<code>ext.header</code>{" "}
              也可能作為解析結果的預設播放標頭，詳見上表。
            </p>
          </section>
          <section id="live">
            <h2>LiveConfig 與直播來源</h2>
            <p>
              獨立 LiveConfig 的 JSON 頂層使用 <code>lives</code>，並支援{" "}
              <code>spider</code>、<code>headers</code>、<code>proxy</code>、
              <code>rules</code>、<code>hosts</code>、<code>ads</code>、
              <code>urls</code> 與 <code>msg</code>；不讀取獨立的{" "}
              <code>doh</code>。下表說明 <code>lives[]</code> 中的 Live
              來源物件。
            </p>
            <p>
              <code>url</code> 與 <code>groups</code> 通常擇一；
              <code>groups</code> 為空且提供 <code>api</code> 時，會先呼叫
              Spider 的 <code>liveContent(url)</code> 取得文字，再交由
              LiveParser 判斷格式。
            </p>
            <p>
              同名配置已保存的 <code>boot</code>、<code>pass</code> 與{" "}
              <code>keep</code> 可能覆蓋配置值；請同時檢查 App 內的已保存設定。
            </p>
            <FieldTable fields={liveFields} label="Live" />
            <div className="schema-grid">
              <article>
                <h3>載入外部列表</h3>
                <CodeBlock label="JSON / LiveConfig" path="live-config.json">
                  {examples.liveExternal}
                </CodeBlock>
                <p>
                  這是含 <code>lives</code> 陣列的完整 LiveConfig；
                  <code>url</code> 指向可獨立維護的 M3U、TXT 或 JSON 檔案。
                </p>
              </article>
              <article>
                <h3>直接內嵌 Group / Channel</h3>
                <CodeBlock label="JSON / LiveConfig" path="live-config.json">
                  {examples.liveInline}
                </CodeBlock>
                <p>
                  <code>$主線</code>、<code>$備線</code>{" "}
                  是線路標籤；同一頻道可以提供多個位置。直接內嵌 groups
                  不經外部列表的自動編號與預設值繼承，請在 Channel
                  明確設定需要的欄位。
                </p>
              </article>
            </div>
          </section>
          <section id="channel">
            <h2>分組與頻道欄位</h2>
            <FieldTable fields={channelFields} label="Group / Channel" />
            <p>
              若 JSON 是由 <code>Live.url</code> 載入，檔案最外層直接放 Group
              陣列，如下一節的 JSON 範例；若寫在主配置內，則放進{" "}
              <code>lives[].groups</code>。
            </p>
          </section>
          <section id="formats">
            <h2>直播列表格式</h2>
            <div className="schema-grid">
              <article>
                <h3>JSON</h3>
                <CodeBlock label="JSON / Group[]" path="live.json">
                  {examples.jsonLive}
                </CodeBlock>
                <p>最外層是 Group 陣列，適合完整保存頻道欄位與多線路。</p>
              </article>
              <article>
                <h3>M3U</h3>
                <CodeBlock label="M3U" path="live.m3u">
                  {examples.m3u}
                </CodeBlock>
                <p>
                  支援節目表、分組、頻道 ID、號碼、Logo、User-Agent 與 Referer。
                </p>
              </article>
              <article>
                <h3>TXT</h3>
                <CodeBlock label="TXT" path="live.txt">
                  {examples.txt}
                </CodeBlock>
                <p>
                  <code>#genre#</code> 建立分組；同一頻道的多個位置使用{" "}
                  <code>#</code> 分隔。
                </p>
              </article>
            </div>
            <div className="callout">
              <b>TXT / M3U 設定行</b>
              <code>
                ua= · parse= · click= · header= · format= · origin= · referer= ·
                forceKey=
              </code>
            </div>
          </section>
          <section id="core">
            <h2>特殊播放核心欄位</h2>
            <p>
              <code>Live.core</code>{" "}
              只在對應播放核心初始化時使用；一般直播配置不需要填寫。以下示範它在
              Live 物件中的位置；<code>option</code>{" "}
              的名稱與值由該核心實作定義，不是通用配置參數。
            </p>
            <FieldTable fields={coreFields} label="Core" />
            <CodeBlock label="JSON / Live.core" path="lives[] 物件片段">
              {examples.core}
            </CodeBlock>
          </section>
          <section id="common">
            <h2>共用物件</h2>
            <FieldTable fields={commonFields} label="共用物件" />
            <div className="schema-grid">
              <article>
                <h3>DoH、Proxy、Hosts 與 Ads</h3>
                <CodeBlock label="JSON / shared" path="VodConfig 頂層欄位片段">
                  {examples.shared}
                </CodeBlock>
                <p>
                  代理位置必須包含 scheme、host 與 port；<code>hosts</code> 使用{" "}
                  <code>原主機=目標主機或 IP</code>。
                </p>
              </article>
              <article id="catchup">
                <h3>節目回看 Catchup</h3>
                <CodeBlock label="JSON / Live.catchup" path="lives[] 物件片段">
                  {examples.catchup}
                </CodeBlock>
                <p>
                  <code>{"${(b)yyyyMMddHHmmss}"}</code> 與{" "}
                  <code>{"${(e)yyyyMMddHHmmss}"}</code>{" "}
                  會分別替換為節目開始與結束時間，格式化使用裝置系統時區，不使用{" "}
                  <code>Live.timeZone</code>。
                </p>
                <p>
                  <code>catchup</code> 用於從節目表選取回看，時間軸以該節目為範圍。
                  來源若支援依時間取源，可在頻道提供 <Link className="inline-link" href="/spider#timeshift"><code>timeshift</code></Link>，
                  使用可拖曳的直播時間軸。
                </p>
              </article>
            </div>
          </section>
        </div>
      </div>
    </DocsLayout>
  );
}

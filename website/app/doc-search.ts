import { configFieldGroups } from "./config-fields.ts";
import { methods, networkMethods, objectGroups, resultFields, liveDanmakuFields } from "./spider-fields.ts";
import { features } from "./feature-content.ts";
import { playbackProperties, playbackCommandGroups } from "./playback-commands.ts";
import {
  localActions,
  localRemoteControls,
  localRemoteFields,
  localMediaFields,
  localDeviceFields,
  localTransferEndpoints,
} from "./local-api.ts";

type Entry = {
  title: string;
  description: string;
  href: string;
  keywords?: string;
  names?: string[];
};

function networkNames(...methods: string[]) {
  return methods.flatMap((method) => [method, `net.${method}`, `self.net.${method}`]);
}

const quickLinks: Entry[] = [
  {
    title: "複製配置範例",
    description: "點播與直播的配置起點",
    href: "/config#examples",
    names: ["完整配置範例"],
  },
  {
    title: "播放指令",
    description: "Exo 與 mpv 的播放按鈕、指令和使用限制",
    href: "/commands",
    names: ["Exo", "mpv"],
    keywords: "播放指令 按鈕 Lua 腳本 mp.commandv 新增",
  },
  {
    title: "自訂翻譯服務",
    description: "設定字幕與音軌的自訂服務網址，並在 App 驗證連線",
    href: "/translation",
    names: ["自訂服務", "自訂翻譯", "service.translation.subtitle.custom", "service.translation.audio.custom"],
    keywords: "字幕翻譯 音軌翻譯 播放配置 custom.endpoint custom.key targetLanguage priority",
  },
  {
    title: "彈幕搜尋接口",
    description: "網址設定、GET 查詢參數、POST 表單、JSON 回應與彈幕檔範例",
    href: "/danmaku",
    names: ["danmaku", "彈幕接口", "搜尋接口", "彈幕搜尋 API"],
    keywords: "點播 彈幕載入 自動搜尋 {name} {episode} name episode application/x-www-form-urlencoded Bilibili XML",
  },
];

const entries: Entry[] = [
  ...quickLinks,
  {
    title: "載入爬蟲",
    description: "Java JAR、Python、QuickJS 的 api 寫法",
    href: "/spider#start",
    names: ["爬蟲載入方式", "catvod-api.jar", ":apiJar", "compileOnly", "catvod", "Spider"],
    keywords: "SDK 執行接口 import export default class extends Spider JavaScript 遷移",
  },
  {
    title: "三語言 Demo",
    description: "Java、Python、QuickJS 範例",
    href: "/spider#demo",
    names: ["Class", "Vod", "self.page", "page", "Response", "Response.page", "com.github.catvod.bean", "detailContent", "playerContent"],
    keywords: "CatVodSpider examples/python/spider.py examples/javascript/spider.js Demo.java 分頁",
  },
  {
    title: "共用網路",
    description: "Java、Python、QuickJS 的 HTTP、串流、Cookie、快取與下載",
    href: "/spider#network",
    names: ["爬蟲共用網路", ...networkNames("req", "json", "getUserAgent", "getCookie", "setCookie", "session", "batch", "map", "download", "sleep"), "net.get", "net.post"],
    keywords: networkMethods.flat().join(" ") + " self.net stale persist 二進位 POST Content-Type 原始正文 位元組陣列",
  },
  {
    title: "執行 JavaScript",
    description: "三語言使用隔離環境執行短段腳本",
    href: "/spider#scripts",
    names: ["js.eval", "self.js.eval"],
    keywords: "Java Python QuickJS JavaScript 腳本 隔離 globals timeout md5X 逾時 取消 JSON",
  },
  {
    title: "串流讀取與代理",
    description: "分塊讀取、原樣轉送與產生器內容的回傳、關閉及取消規則",
    href: "/spider#streams",
    names: [...networkNames("openStream", "stream"), "requestStreamAsync", "net.requestStreamAsync", "Net.StreamResult", "InputStream"],
    keywords: "Java Python QuickJS generator asyncGenerator proxy_body 分塊 串流 EOF 取消 timeout callTimeout",
  },
  {
    title: "WebSocket",
    description: "一次交換、持續收訊、心跳與斷線恢復",
    href: "/spider#websocket",
    names: ["爬蟲 WebSocket", ...networkNames("ws", "connect"), "socket.send", "socket.close", "socket.cancel"],
    keywords: "Java Python QuickJS reconnect idle ping callback open message retry error close",
  },
  {
    title: "爬蟲 TTL 快取",
    description: "按站點快取 JSON、背景更新與清除",
    href: "/spider#cache",
    names: networkNames("cached", "cachedText", "peek", "refresh", "clearCache"),
    keywords: "Java Python QuickJS ttl stale persist loader cachedText TTL 快取",
  },
  {
    title: "即時彈幕",
    description: "即時來源、彈幕顏色、字級、位置與漸層",
    href: "/spider#live-danmaku",
    names: ["爬蟲即時彈幕", "danmakuUrl", "danmaku(id, emit)", "emit.accept", ...liveDanmakuFields.map((field) => field.name)],
    keywords: "Java Python QuickJS WebSocket net.connect 停止函式 AutoCloseable state msg connecting ready retrying error 訂閱狀態 " + liveDanmakuFields.map((field) => field.description).join(" "),
  },
  {
    title: "Node.js 載入",
    description: "index.js.md5、bundle 與 HTTP 站點路由",
    href: "/spider#node",
  },
  {
    title: "安裝執行模組",
    description: "Python、QuickJS-NG、Node.js 獨立 runtime APK 的安裝、更新與檢測",
    href: "/spider#modules",
    names: ["安裝爬蟲執行模組", "runtime APK", "QuickJS-NG", "模組安裝"],
    keywords: "模組 缺少 不相容 ABI 重新啟動 Thunder mpv BD-J",
  },
  {
    title: "測試爬蟲",
    description: "載入 Java JAR、Python 或 QuickJS，儲存、格式化、重測與版本還原",
    href: "/spider#testing",
    names: ["爬蟲編輯與測試", "/spider.html", "爬蟲測試", "格式化", "重測"],
    keywords: "ext JSON 參數 方法 homeContent categoryContent detailContent playerContent searchContent params 網路紀錄 上傳 來源 版本 播放結果 Java 編譯",
  },
  {
    title: "Android UI",
    description: "三語言 Dialog、QR Code、表單與 Android 接口",
    href: "/spider#runtime",
    names: ["com.github.catvod.Runtime", "Runtime.context", "Runtime.activity", "Runtime.toast", "getActivity", "self.getActivity", "dialog", "this.dialog", "self.dialog", "Dialog.Callback", "callback", "button", "image", "helperText", "cancelable", "enabled", "multiselect"],
    keywords: "Application Context Activity Toast Dialog Java Python QuickJS JSONObject dict 同步 回呼 工作執行緒 Promise await 方向鍵 焦點 遙控器 image data URI base64 圖片 helperText 欄位說明 連續對話框 多步驟 qrcode copyable QR Code 二維碼 掃碼 更新 重新取得 文字 複製 textarea select multiselect options label 多行 單選 多選 勾選 下拉 cancelable enabled 停用 inputs buttons values 欄位更新 帶入 重設 清空 close validate required minLength maxLength minItems maxItems label errors 通用表單 非同步 欄位驗證 手機 登入 驗證碼 主執行緒 jclass com.github.catvod.spider.Init",
  },
  {
    title: "爬蟲 Local 設定",
    description: "按站點隔離的 JSON 設定讀寫與刪除",
    href: "/spider#cache",
    names: ["self.local", "local.get", "local.set", "local.delete"],
    keywords: "Java Python QuickJS get set delete JSON 本地儲存",
  },
  {
    title: "演員與分類超連結",
    description: "用共用 link 格式連到分類與篩選",
    href: "/spider#objects",
    names: ["self.link", "link", "Json.link"],
    keywords: "vod_actor 演員 id name type_flag filter",
  },
  {
    title: "文字翻譯 API",
    description: "批次文字翻譯的請求、段落 ID 與回應範例",
    href: "/translation#translate",
    names: ["/v1/translate", "POST /v1/translate"],
    keywords: "字幕翻譯 文字翻譯 segments context target_language source_language",
  },
  {
    title: "音訊片段辨識 API",
    description: "上傳點播音軌片段、回傳原文與毫秒時間軸",
    href: "/translation#transcribe",
    names: ["/v1/transcribe", "POST /v1/transcribe"],
    keywords: "音軌翻譯 語音辨識 WAV AAC multipart start_ms end_ms",
  },
  {
    title: "播放時翻譯音軌 API",
    description: "直播與點播的 WebSocket 訊息、PCM 和字幕定稿",
    href: "/translation#realtime",
    names: ["/v1/audio/translate/realtime"],
    keywords: "音軌翻譯 點播 直播 WebSocket WSS PCM caption ready finish",
  },
  {
    title: "翻譯服務授權與錯誤",
    description: "Token 與 HTTP、WebSocket 的錯誤代碼",
    href: "/translation#errors",
    names: ["Retry-After", "retry_after_seconds", "unsupported_language"],
    keywords: "自訂翻譯 Authorization Bearer rate_limited 401 403 404 422 429",
  },
  {
    title: "搭配電腦上的 Qwen",
    description: "用 Ollama 翻譯字幕，以及用自訂服務辨識並翻譯音軌",
    href: "/translation#qwen",
    names: ["Qwen", "Qwen 2.5", "qwen2.5", "/v1/chat/completions", "service.translation.subtitle.openai"],
    keywords: "本機模型 區網 字幕翻譯 音軌翻譯 Ollama Whisper OpenAI 相容 API",
  },
  {
    title: "方法與呼叫時機",
    description: "初始化、首頁、分類、搜尋、詳情、播放與代理",
    href: "/spider#lifecycle",
    names: methods.flatMap(([name]) => name.split(" / ")),
    keywords: methods.flat().join(" "),
  },
  {
    title: "直播回看",
    description: "timeshift 回看範圍、依時間取源與回到直播",
    href: "/spider#timeshift",
    names: ["timeshift", "Channel.timeshift"],
    keywords: "url start window time Unix 毫秒 直播 時間軸 拖曳 回看 直播點",
  },
  {
    title: "節目回看 Catchup",
    description: "從節目表選取回看，依節目起訖時間取得來源",
    href: "/config#catchup",
    names: ["catchup", "Live.catchup", "Channel.catchup"],
    keywords: "直播 EPG 節目表 回看 追看 時移 source replace days",
  },
  {
    title: "片段跳過",
    description: "playerContent 的片頭、片中、片尾 skips 區間與毫秒規則",
    href: "/spider#skips",
    names: ["skips", "SkipSegment"],
    keywords: "opening middle ending start end 片頭片尾 片中跳過 自動 手動 關閉",
  },
  {
    title: "開網頁與登入",
    description: "action 回應的 web JSON、獨立視窗與多組 Cookie",
    href: "/spider#web",
    names: ["web", "action"],
    keywords: "Java Python QuickJS JAR Node.js JSON url mode view browser keys cookie 登入 全螢幕 返回",
  },
  {
    title: "Result 回傳格式",
    description: "探索與播放資料、標頭、字幕、起點及解析參數",
    href: "/spider#result",
    names: ["Result 回傳欄位", ...resultFields.map((field) => field.name)],
    keywords: resultFields
      .map((field) => `${field.name} ${field.type} ${field.description}`)
      .join(" "),
  },
  {
    title: "指定播放",
    description: "vod_play_id 的 ID、集名與集數匹配",
    href: "/spider#episode-selection",
    names: ["vod_play_id", "playId"],
    keywords: "官方歷史 官方觀看歷史 觀看紀錄 看到第4集 第4集 第04集 EP04 續播 進度 folder",
  },
  ...objectGroups.map((group) => ({
    title: `${group.name} 資料物件`,
    description: group.fields
      .slice(0, 3)
      .map(([name]) => name)
      .join("、"),
    href: "/spider#objects",
    names: group.fields.flatMap(([name]) => name.split(" / ")),
    keywords: group.fields.flat().join(" "),
  })),
  ...configFieldGroups.map((group) => ({
    title: group.label,
    description:
      group.fields
        .slice(0, 4)
        .map((field) => field.name)
        .join("、") + " 等欄位",
    href: group.href,
    names: group.fields.map((field) => field.name),
    keywords: "配置欄位 " + group.fields
      .map(
        (field) =>
          `${field.name} ${field.type} ${field.description} ${field.default ?? ""}`,
      )
      .join(" "),
  })),
  {
    title: "直播列表格式",
    description: "JSON、M3U、TXT、EXTINF、genre 與節目表",
    href: "/config#formats",
  },
  {
    title: "播放分組與集數",
    description: "vod_play_from、vod_play_url 與分隔符號",
    href: "/spider#episodes",
  },
  {
    title: "Proxy 回傳",
    description: "proxyUrl 參數、proxy 回傳與站點路由",
    names: ["proxyUrl", "proxy"],
    href: "/spider#proxy",
    keywords: "字串鍵值 null None 空參數 local 本機 區域網路 do siteKey 狀態碼 Content-Type 內容 標頭",
  },
  {
    title: "本地 API",
    description: "9978–9998、區域網路連線、表單與回應格式",
    href: "/local",
    names: ["LOCAL.md", "本地 HTTP API"],
    keywords: "LOCAL.md localhost NanoHTTPD",
  },
  {
    title: "播放詳情更新",
    description: "播放詳情、episode 合併與預載套用時機",
    href: "/spider#playback-details",
    names: ["playerContent", "play", "list[0]", "播放詳情更新與預載"],
    keywords: "playerContent play vod_name vod_pic vod_content vod_actor vod_director vod_play_url list episode 完整 增量 預載 預加載 詳情更新",
  },
  {
    title: "動作指令",
    description: "播放控制、推送、搜尋、配置、字幕與彈幕",
    href: "/local#action",
    names: ["/action"],
    keywords:
      localActions.flat().join(" ") +
      " " +
      localActions.map(([name]) => `do=${name}`).join(" "),
  },
  {
    title: "裝置同步",
    description: "history、keep、Config 物件、targets、mode 與 force",
    href: "/local#sync",
    names: ["do=sync", "targets", "configs"],
  },
  {
    title: "網頁播放遙控 /remote",
    description: "影片封面、拖曳跳轉、倍速、切換項目與循環播放",
    href: "/local#remote",
    names: ["/remote", "/remote/artwork", "artwork", "repeat_on", "repeat_off", "repeatOne", "單集循環", "seek", "canSeek", "canSetSpeed", "speed", "?tab=play"],
    keywords: localRemoteControls.flat().join(" ") + " " + localRemoteFields
      .map(({ name, description }) => `${name} ${description}`)
      .join(" "),
  },
  {
    title: "網頁分頁網址",
    description: "搜尋、推送、播放、字幕、彈幕、設定及檔案的語意網址",
    href: "/local#navigation",
    names: ["?tab=search", "?tab=push", "?tab=subtitles", "?tab=danmaku", "?tab=settings", "?tab=files"],
    keywords: "QR Code 數字分頁 path 目錄 返回",
  },
  {
    title: "獨立遙控器與按鍵 API",
    description: "方向、確認、返回、選單、數字鍵與長按",
    href: "/local#remote-keys",
    names: ["/remote.html", "/remote/key", "數字鍵", "長按", "holding"],
    keywords: "up down left right ok back menu 前景 焦點 遙控器 action press repeat cancel id",
  },
  {
    title: "本地彈幕 API",
    description: "發送單條純文字或帶樣式彈幕，套用彈幕檔或網址",
    href: "/local#danmaku",
    names: ["do=danmaku", "/remote/danmaku", "發送彈幕", "彈幕格式"],
    keywords: "即時彈幕 text GET POST path mediaKey RGB 發送即時彈幕 套用彈幕來源 Bilibili XML TXT",
  },
  {
    title: "字幕上傳與彈幕套用",
    description: "用目前 mediaKey 套用裝置字幕檔、彈幕檔或彈幕網址",
    href: "/local#remote-media",
    names: ["/remote/subtitle", "mediaKey"],
    keywords: "SRT SSA ASS XML 字幕上傳 409 換片 key path",
  },
  {
    title: "網頁裝置資訊",
    description: "點連線狀態查看版本、裝置、Android、SDK 與 ABI",
    href: "/local#remote-info",
    names: ["/remote/info", "連線狀態"],
    keywords: "variant buildType versionCode 離線 裝置資訊",
  },
  {
    title: "日誌下載與分享",
    description: "下載或分享日誌，含裝置資訊、播放摘要與完整播放網址",
    href: "/local#logs",
    names: ["/logs.html", "/log/info", "playback.url", "collection", "playbackLog", "lastPlaybackError", "下載日誌", "分享日誌", "日誌資訊 API", "取得日誌資訊", "重新讀取資訊"],
    keywords: "應用日誌 logcat 日誌資訊 日誌文字檔 純文字 UTF-8 診斷資料 原始日誌 512 KiB query 參數 匯出時間 狀態取樣時間 日誌筆數 缺漏 裝置命名 別名 循環播放",
  },
  {
    title: "圖片辨識（OCR）",
    description: "查詢 OCR 模組狀態，從本機圖片擷取文字",
    href: "/local#ocr",
    names: ["OCR", "/ocr", "/ocr/status", "/ocr.html", "圖片辨識"],
    keywords: "OCR API 圖片文字辨識 GET /ocr/status POST /ocr latin chinese japanese auto",
  },
  {
    title: "播放狀態 /media",
    description: "播放狀態碼、位置、速率、媒體資訊與 JSON 回應",
    href: "/local#media",
    names: ["/media"],
    keywords: localMediaFields
      .map(({ name, description }) => `${name} ${description}`)
      .join(" "),
  },
  {
    title: "裝置資訊 /device",
    description: "電視與手機類型、服務位址、uuid 與 App 啟動時間",
    href: "/local#device",
    names: ["/device", "uuid"],
    keywords: localDeviceFields
      .map(({ name, description }) => `${name} ${description}`)
      .join(" "),
  },
  {
    title: "本地檔案與上傳",
    description: "瀏覽、上傳、新建、重新命名、搬移與刪除；Range 與 ETag",
    href: "/local#files",
    names: ["/file", "/upload", "/newFolder", "/rename", "/move", "/delFile", "/delFolder"],
    keywords: "重新命名 搬移 批次操作",
  },
  {
    title: "分塊續傳與裝置下載",
    description: "SHA-256 分塊上傳，與 App 裝置端下載的暫停、繼續及任務狀態",
    href: "/local#transfers",
    names: [...localTransferEndpoints.map(([path]) => path), "續傳", "裝置下載", "sha256", "revision"],
    keywords: localTransferEndpoints.flat().join(" ") + " chunkSize chunks threads offset completed failed speed",
  },
  {
    title: "本地快取 /cache",
    description: "do=get、do=set、do=del、rule 與 key 名稱空間",
    href: "/local#cache",
    names: ["/cache"],
  },
  {
    title: "本地代理與內部端點",
    description: "/proxy /parse /image /tvbus 與 App 內建控制頁",
    href: "/local#internal",
    names: ["/proxy", "/parse", "/image", "/tvbus"],
  },
  {
    title: "cycle-values 輪流切換",
    description: "倍速、音量、延遲、循環播放、縮放與影片比例的順序及反向切換",
    href: "/commands#cycle-values",
    names: ["cycle-values", "!reverse"],
    keywords: "set add cycle pause 輪切 回繞 下一個 數值",
  },
  {
    title: "seek 跳轉位置",
    description: "相對、絕對、百分比與影片結束前的位置",
    href: "/commands#seek",
    names: ["seek", "absolute", "relative", "absolute-percent", "relative-percent"],
    keywords: "快轉 倒退 跳轉 秒 百分比 片長",
  },
  {
    title: "音軌切換",
    description: "Exo、mpv 的音軌循環、指定、關閉與自動選軌指令",
    href: "/commands#track-selection",
    names: ["aid", "audio", "cycle aid", "cycle audio", "set aid", "set audio", "cycle-values aid", "cycle-values audio"],
    keywords: "音軌 上一軌 下一軌 關閉音訊 自動選軌 no auto up down 反向 ID",
  },
  ...playbackCommandGroups.map((group) => ({
    title: `${group.title}指令`,
    description: `${group.support}：${group.description}`,
    href: `/commands#${group.id}`,
    names: [group.title, ...group.commands.map(([, command]) => command)],
    keywords: group.commands.map(([title]) => title).join(" "),
  })),
  ...playbackProperties.map((property) => ({
    title: `${property.name} 播放指令`,
    description: property.description,
    href: `/commands#${property.name}`,
    names: [property.name, ...property.modes.map((mode) => `${mode} ${property.name}`)],
    keywords: property.values,
  })),
  ...features.map(([title, meta, copy, id]) => ({
    title,
    description: copy,
    href: `/features#${id}`,
    keywords: meta,
  })),
];

const index = entries.map((entry) => ({
  entry,
  title: entry.title.toLowerCase(),
  text: [entry.title, entry.description, entry.keywords ?? "", ...(entry.names ?? [])]
    .join(" ")
    .toLowerCase(),
  names: entry.names?.map((name) => name.toLowerCase()) ?? [],
}));

export function searchDocumentation(query: string) {
  const value = query.trim().toLowerCase();
  if (!value) return [...quickLinks];
  const terms = value.split(/\s+/);
  return index
    .filter(({ text }) => terms.every((term) => text.includes(term)))
    .map(({ entry, title, names }) => ({
      entry,
      exactTitle: title === value,
      exactName: names.includes(value),
      titleMatches: terms.filter((term) => title.includes(term)).length,
    }))
    .sort(
      (a, b) =>
        Number(b.exactTitle) - Number(a.exactTitle) ||
        Number(b.exactName) - Number(a.exactName) ||
        b.titleMatches - a.titleMatches,
    )
    .slice(0, 6)
    .map(({ entry }) => entry);
}

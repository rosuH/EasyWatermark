/**
 * Marketing copy and strip rhythm shared by App Store (goldie.config.ts)
 * and Play (goldie-play/). Device, bezel, capture, and output size stay
 * in the platform config — this file is store-agnostic.
 */
import { existsSync, readFileSync } from "node:fs";
import { dirname } from "node:path";
import { fileURLToPath } from "node:url";

/** The checkout this file lives in (a worktree renders its own captures); EWM_ROOT overrides. */
export const APP_ROOT =
  process.env.EWM_ROOT ?? dirname(dirname(fileURLToPath(import.meta.url)));

/**
 * rosuH/goldie checkout: Play studio extras + pad/remux/frame scripts. It sits
 * next to the main checkout; a git worktree finds it through its `.git` file
 * (same rule as resolve-engine.sh).
 */
function engineHome(): string {
  const beside = `${APP_ROOT}/../goldie`;
  if (existsSync(`${beside}/scripts`)) return beside;
  try {
    const gitdir = readFileSync(`${APP_ROOT}/.git`, "utf8").match(/^gitdir:\s*(.+)\/\.git\/worktrees\//m);
    if (gitdir) return `${gitdir[1]}/../goldie`;
  } catch {
    // .git is a directory: not a worktree
  }
  return beside;
}

export const GOLDIE_HOME = process.env.GOLDIE_HOME ?? engineHome();

export const locales = ["en-US", "zh-CN", "zh-TW", "ja"] as const;

// Hiragino Sans backs up PingFang SC for Japanese-only kanji (読).
// The engine never wraps a CJK line: a long ja subhead carries its own \n.
export const theme = {
  background: "linear-gradient(180deg, #1c1c0f 0%, #131309 46%, #0d0d07 100%)",
  headlineColor: "#FFF9EF",
  subheadColor: "#C4BFA8",
  fontFamily:
    '"PingFang SC", "Hiragino Sans", "SF Pro Display", -apple-system, system-ui, sans-serif',
  copyHeightRatio: 0.2,
  deviceWidthRatio: 0.78,
  template: "magazine" as const,
  layout: "classic" as const,
  screenOnly: false,
};

export const store = {
  name: "Easy Watermark",
  subtitle: {
    "en-US": "Stamp photos. Stay offline.",
    "zh-CN": "盖上用途，离线更安全",
    "zh-TW": "蓋上用途，離線更安全",
    "ja": "用途を刻印、完全オフラインで安全",
  },
  developer: "rosuH",
  category: "Photo & Video",
  rating: 4.8,
  ratingCount: "1.2K Ratings",
  ageRating: "4+",
  price: "Free",
  description: {
    "en-US":
      "EasyWatermark stamps a purpose on your photos so they can't be reused against you.\n\n" +
      "When you need it: sending an ID for a visa, bank or rental; publishing original work; " +
      "sharing contracts; listing items — a tiled mark that survives crops and reposts.\n\n" +
      "100% offline. No analytics, crash SDKs, or ads. Fill and stroke, presets plus a picker, " +
      "opacity, angle, spacing. Templates and batch JPEG/PNG. Export strips EXIF.",
    "zh-CN":
      "EasyWatermark 给照片盖上「用途」，让别人没法拿去二次使用。\n\n" +
      "办证、开户、租房要传证件——盖上「仅供申办之用」。发原创、合同、二手商品图——" +
      "半透明署名平铺全图，转发裁剪都去不掉。\n\n" +
      "100% 离线，无统计、无崩溃上报、无广告。填充描边、七色预设、模板、批量 JPEG/PNG。导出抹除 EXIF。",
    "zh-TW":
      "EasyWatermark 給照片蓋上「用途」，讓別人沒法拿去二次使用。\n\n" +
      "辦證、開戶、租屋要傳證件——蓋上「僅供申辦之用」。發原創、合約、網拍商品圖——" +
      "半透明署名平鋪全圖，轉發裁剪都去不掉。\n\n" +
      "100% 離線，無統計、無崩潰上報、無廣告。填充描邊、七色預設、模板、批次 JPEG/PNG。匯出抹除 EXIF。",
    "ja":
      "EasyWatermark は写真に「用途」の透かしをタイル状に刻み、悪用や無断転載を防ぎます。\n\n" +
      "身分証や契約書の提出には「〇〇専用」を。オリジナル作品や出品画像には画面全体の署名透かしを配置し、" +
      "トリミングされても消えません。\n\n" +
      "100% オフライン、解析・クラッシュ送信・広告ゼロ。塗り・縁取り、7色プリセット、テンプレート、一括 JPEG/PNG 出力、EXIF 完全削除に対応。",
  },
};

export type SharedScreenshotScene = {
  id: string;
  /** Argent flow name (iOS goldie). Play capture uses `seed` instead. */
  flow: string;
  /** Android / iOS `-storeSeedScene` value. Award has none (poster). */
  seed?: string;
  layout?: "minimal" | "poster";
  headline: Record<string, string>;
  subhead: Record<string, string>;
};

export const screenshotScenes: SharedScreenshotScene[] = [
  {
    id: "work",
    flow: "store-01-editor-tiled",
    seed: "photo",
    headline: {
      "en-US": "Ship the work, [[keep the credit]]",
      "zh-CN": "作品发出去，[[署名跟着走]]",
      "zh-TW": "作品發出去，[[署名跟著走]]",
      "ja": "大切な作品に[[消えない署名を]]",
    },
    subhead: {
      "en-US": "Tiled across the image. Credit remains after every repost.",
      "zh-CN": "平铺覆盖全图，转载后署名仍在",
      "zh-TW": "平鋪覆蓋全圖，轉載後署名仍在",
      "ja": "画面全体にタイル配置、切り抜きや無断転載を防止",
    },
  },
  {
    id: "award",
    flow: "store-06-award",
    layout: "poster",
    headline: {
      "en-US": "Offline-grade [[reliability]]",
      "zh-CN": "断网级别的[[安全可靠]]",
      "zh-TW": "斷網級別的[[安全可靠]]",
      "ja": "完全オフラインの[[圧倒的安心感]]",
    },
    subhead: {
      "en-US": "Offline. Open source. No ads.",
      "zh-CN": "离线。开源。无广告。",
      "zh-TW": "離線。開源。無廣告。",
      "ja": "通信ゼロ。オープンソース。広告なし。",
    },
  },
  {
    id: "style",
    flow: "store-02-style-color",
    seed: "style",
    headline: {
      "en-US": "Fill, stroke, [[your style]]",
      "zh-CN": "笔画级的[[样式控制]]",
      "zh-TW": "筆畫級的[[樣式控制]]",
      "ja": "塗りも縁取りも[[自在に調整]]",
    },
    subhead: {
      "en-US": "Weight, italics, outline — make the mark yours",
      "zh-CN": "填充、描边、粗体斜体——你的水印，你的风格",
      "zh-TW": "填充、描邊、粗體斜體——你的浮水印，你的風格",
      "ja": "太字・斜体・アウトラインで\n読みやすさと美しさを両立",
    },
  },
  {
    id: "idcard",
    flow: "store-07-idcard",
    seed: "idcard",
    headline: {
      "en-US": "Uploading an ID? [[Say why]]",
      "zh-CN": "办证上传？[[写明用途]]",
      "zh-TW": "辦證上傳？[[寫明用途]]",
      "ja": "身分証の提出に[[用途を明記]]",
    },
    subhead: {
      "en-US": "“For this application only” — useless anywhere else",
      "zh-CN": "「仅供申办之用」——被挪用也无处可用",
      "zh-TW": "「僅供申辦之用」——被挪用也無處可用",
      "ja": "「〇〇提出専用」で他用途への悪用をブロック",
    },
  },
  {
    id: "color",
    flow: "store-02-style-color",
    seed: "color",
    headline: {
      "en-US": "Any color, [[exactly yours]]",
      "zh-CN": "七色预设，[[随手取色]]",
      "zh-TW": "七色預設，[[隨手取色]]",
      "ja": "7色プリセットと[[精密カラー]]",
    },
    subhead: {
      "en-US": "Presets for speed, a full picker for precision",
      "zh-CN": "白黑亮黄一键换，取色盘精确到一个色值",
      "zh-TW": "白黑亮黃一鍵換，取色盤精確到每一個色值",
      "ja": "ワンタップ配色から自由なカラーピッカーまで対応",
    },
  },
  {
    id: "layout",
    flow: "store-03-layout",
    seed: "layout",
    headline: {
      "en-US": "Density and angle, [[easy to adjust]]",
      "zh-CN": "密度角度，[[随手可调]]",
      "zh-TW": "密度角度，[[隨手可調]]",
      "ja": "間隔も角度も[[リアルタイム調整]]",
    },
    subhead: {
      "en-US": "Spacing and angle sliders, live on your photo",
      "zh-CN": "水平垂直间距实时预览，铺满每一个角落",
      "zh-TW": "水平垂直間距即時預覽，鋪滿每一個角落",
      "ja": "縦横の余白や回転角を\nスライダーで直感的にプレビュー",
    },
  },
  {
    id: "template",
    flow: "store-04-templates",
    seed: "templates",
    headline: {
      "en-US": "Save it once, [[reuse forever]]",
      "zh-CN": "常用水印，[[存成模板]]",
      "zh-TW": "常用浮水印，[[存成模板]]",
      "ja": "よく使う透かしは[[テンプレ保存]]",
    },
    subhead: {
      "en-US": "Templates for signatures, IDs and internal docs",
      "zh-CN": "签名、证件用途——一键套用，不再重打",
      "zh-TW": "簽名、證件用途——一鍵套用，不再重打",
      "ja": "署名や提出用スタンプをワンタップでいつでも再利用",
    },
  },
  {
    id: "export",
    flow: "store-05-export",
    seed: "export",
    headline: {
      "en-US": "Export on [[your terms]]",
      "zh-CN": "格式质量，[[由你决定]]",
      "zh-TW": "格式品質，[[由你決定]]",
      "ja": "一括書き出しと[[EXIF完全削除]]",
    },
    subhead: {
      "en-US": "JPEG or PNG, a quality dial, your folder, in batch",
      "zh-CN": "JPEG / PNG、质量滑杆、自选文件夹，批量导出",
      "zh-TW": "JPEG / PNG、品質滑桿、自選資料夾，批次匯出",
      "ja": "JPEG / PNG・画質調整・\n複数枚まとめて安全に出力",
    },
  },
];

/** Magazine slot, then per-scene overrides (award full-bleed; color not title-less). */
export const sceneLayouts: Record<string, string> = {
  award: "poster",
  color: "offset",
};

export const MAGAZINE_SEQUENCE = [
  "offset",
  "copy-below",
  "tilt-right",
  "hero",
  "minimal",
] as const;

export function layoutForScene(id: string, index: number): string {
  return sceneLayouts[id] ?? MAGAZINE_SEQUENCE[index % MAGAZINE_SEQUENCE.length];
}

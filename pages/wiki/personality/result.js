const { resolveImageUrl, personalityApi } = require('../../../utils/api.js');
const shortcode = require('../../../utils/personality-shortcode.js');

// 8 型人格 typeCode -> 官方静态卡图（CDN）。
// 不打进小程序包：主包从 1.985 MB 降到 ~0.9 MB，图片资源从 1.24 MB 降到 128 KB，
// 微信开发者工具「代码质量」的 1.5M / 200K 两项建议值同时达标。
// 固定生产域名，避免 apiBaseOverride 切到 UAT 时图片 404；straycat.fun 已在 downloadFile 合法域名中。
const TYPE_COVERS = {
  EO: 'https://straycat.fun/uploads/personality-EO.jpg',
  EA: 'https://straycat.fun/uploads/personality-EA.jpg',
  EC: 'https://straycat.fun/uploads/personality-EC.jpg',
  EN: 'https://straycat.fun/uploads/personality-EN.jpg',
  OC: 'https://straycat.fun/uploads/personality-OC.jpg',
  OA: 'https://straycat.fun/uploads/personality-OA.jpg',
  CA: 'https://straycat.fun/uploads/personality-CA.jpg',
  NA: 'https://straycat.fun/uploads/personality-NA.jpg'
};

// 网络图加载失败时的包内兜底（19 KB），避免 3D 卡白底
const COVER_FALLBACK = '/images/default-cat.png';

// 旧版 t/s/m 链接的人格型白名单（与后台 8 型 seed 及 utils/personality-shortcode.js 严格一致）
const TYPE_CODES = ['EO', 'EA', 'EC', 'EN', 'OC', 'OA', 'CA', 'NA'];

// 旧版 t/s/m 链接五维分的固定顺序，生成与解析必须严格一致：E,O,C,A,N
// 短码模块内部另有同序 DIM_KEYS，两处任一改动都必须同步，否则短码与旧链接结果会错位
const SHARE_DIM_KEYS = ['E', 'O', 'C', 'A', 'N'];

// 后台学术字段 -> 对用户展示的网感维度名
const DIMENSIONS = [
  { key: 'E', name: '社交电量' },
  { key: 'O', name: '脑洞指数' },
  { key: 'C', name: '秩序感' },
  { key: 'A', name: '共情力' },
  { key: 'N', name: '细腻度' }
];

function toArray(v) {
  if (Array.isArray(v)) return v;
  if (typeof v === 'string' && v) {
    try {
      const parsed = JSON.parse(v);
      if (Array.isArray(parsed)) return parsed;
    } catch (e) {}
    return [];
  }
  return [];
}

function parseScores(v) {
  if (v && typeof v === 'object') return v;
  if (typeof v === 'string' && v) {
    try {
      const parsed = JSON.parse(v);
      return parsed && typeof parsed === 'object' ? parsed : {};
    } catch (e) {}
  }
  return {};
}

function formatViews(n) {
  if (n == null) return '0';
  if (n >= 10000) return `${(n / 10000).toFixed(1)}w`;
  if (n >= 1000) return `${(n / 1000).toFixed(1)}k`;
  return String(n);
}

function pad2(n) { return n < 10 ? `0${n}` : String(n); }

// 身份核验卡编号 / 签发日期（趣味展示，前端按当天生成）
function buildVerifyInfo(typeCode, shared) {
  const d = new Date();
  const ymd = `${d.getFullYear()}${pad2(d.getMonth() + 1)}${pad2(d.getDate())}`;
  const date = `${d.getFullYear()}.${pad2(d.getMonth() + 1)}.${pad2(d.getDate())}`;
  return {
    verifyNo: `${shared ? 'TA' : 'MY'}-${String(typeCode || 'CAT').toUpperCase()}-${ymd}`,
    verifyDate: date
  };
}

// ---------------- 分享快照参数（纯函数，UAT 直接断言） ----------------

function clampNum(v, min, max, fallback) {
  const n = Number(v);
  if (!isFinite(n)) return fallback;
  return Math.max(min, Math.min(max, Math.round(n)));
}

// 兼容两种来源：微信 onLoad 通常已 decode，生成的 path 也可能带 %2C
function decodeShareValue(v) {
  if (v == null) return '';
  const s = String(v);
  try { return decodeURIComponent(s); } catch (e) { return s; }
}

/**
 * 解析好友分享链接参数：优先 12 位短码 c，非法时回落旧版 t/s/m。
 * 返回 null = 不是合法好友链接，回落本人态（读本地缓存），不影响老版本行为。
 * 两种链接都只带 typeCode / 五维分 / 匹配度 / 可选归因 sid，不含 userId / openid / 昵称 / 答卷。
 */
function parseShareOptions(options) {
  const opts = options || {};
  // 新版短码优先：命中合法 c 直接进入好友态（12 位，自携带结果快照）
  const c = decodeShareValue(opts.c);
  if (c) {
    const d = shortcode.decodeShortCode(c);
    if (d) {
      return {
        t: d.t,
        scores: d.scores,
        m: d.m,
        sid: decodeShareValue(opts.sid || ''),
        code: shortcode.normalize(c)
      };
    }
  }
  // 旧版 t/s/m 回落：已经发出去的分享链接必须继续能打开，不能因换短码失效
  const t = decodeShareValue(opts.t).toUpperCase();
  if (TYPE_CODES.indexOf(t) === -1) return null;
  const raw = decodeShareValue(opts.s);
  const parts = raw ? raw.split(',') : [];
  const scores = {};
  SHARE_DIM_KEYS.forEach((k, i) => {
    scores[k] = clampNum(parts[i], 0, 100, 0);
  });
  const m = clampNum(decodeShareValue(opts.m), 60, 98, 87);
  const sid = decodeShareValue(opts.sid || '');
  return { t, scores, m, sid };
}

/** 本人态：由结果 VO 生成 12 位短码分享 query（纯字母数字，无逗号/编码歧义）。 */
function buildShareQuery(typeCode, scores, matchPercent, sid) {
  const code = shortcode.encodeShortCode(typeCode, scores, matchPercent);
  if (!code) return '';
  let q = `c=${code}`;
  if (sid) q += `&sid=${encodeURIComponent(String(sid))}`;
  return q;
}

/** 好友二次转发：原样复用原始 query，保证后续人看到的仍是原分享者的结果。 */
function forwardShareQuery(options) {
  const o = options || {};
  const rawCode = decodeShareValue(o.c);
  const validCode = rawCode && shortcode.decodeShortCode(rawCode) ? shortcode.normalize(rawCode) : '';
  let q = '';
  if (validCode) {
    // 新链接：复用同一串短码，后续人看到的仍是原分享者结果
    q = `c=${validCode}`;
  } else {
    // 旧链接（t/s/m）：保持原样透传，已发出的分享不失效
    const t = String(o.t || '').toUpperCase();
    if (TYPE_CODES.indexOf(t) === -1) return '';
    q = `t=${t}`;
    const s = decodeShareValue(o.s);
    const m = decodeShareValue(o.m);
    if (s) q += `&s=${s}`;
    if (m) q += `&m=${m}`;
  }
  const sid = decodeShareValue(o.sid || '');
  if (sid) q += `&sid=${encodeURIComponent(String(sid))}`;
  return q;
}

Page({
  data: {
    result: null,
    loading: true,
    shared: false,       // 好友分享态
    sharedError: false,   // 好友态拉取失败 / 参数异常的友好空态
    name: '',
    enName: '',
    breed: '',
    breedDesc: '',
    matchPercent: 0,
    tags: [],
    oneLiner: '',
    readings: [],
    survivalTip: '',
    bars: [],
    recommended: [],
    cover: '',
    accent: '#7B5EA7',
    cardVisible: false,
    cardFlipped: false,
    // 真机 WebView 的 backface-visibility 不生效：任一时刻只渲染一个面，
    // 用两段动画在中点换面，避免正面镜像叠到背面。
    cardFace: 'front',
    flipPhase: '',
    flipping: false,
    verifyNo: '',
    verifyDate: ''
  },

  onLoad(options) {
    this.options = options || {};

    // 好友分享链接优先：命中合法 c 或旧版 t 即进入好友态，不读/不写本地结果
    const sharedOpts = parseShareOptions(this.options);
    if (sharedOpts) {
      this.setData({ shared: true });
      this.loadShared(sharedOpts);
      return;
    }

    // 本人态：保持原有逻辑，只读本地缓存
    let result = null;
    try {
      result = wx.getStorageSync('personalityResult');
    } catch (e) {}
    if (!result) {
      try {
        const app = getApp();
        result = app && app.globalData && app.globalData.personalityResult;
      } catch (e) {}
    }
    if (!result || (!result.typeCode && !result.name)) {
      this.setData({ loading: false });
      return;
    }
    this.build(result);
  },

  /**
   * 好友态：复用已上线的匿名 GET /wiki/personality/types 取该型文案，
   * 分数 / 匹配度来自链接快照，拼成与 submit 返回 VO 同构的对象交给 build()。
   * 不写 personalityResult 到本地 storage，避免覆盖朋友自己的结果。
   */
  loadShared(sharedOpts) {
    personalityApi.types().then((list) => {
      const arr = Array.isArray(list) ? list : [];
      const matched = arr.filter((x) => x && String(x.code || '').toUpperCase() === sharedOpts.t);
      if (matched.length === 0) {
        this.setData({ loading: false, sharedError: true });
        return;
      }
      const meta = matched[0];
      const result = {
        typeCode: sharedOpts.t,
        name: meta.name,
        enName: meta.enName,
        breed: meta.breed,
        breedDesc: meta.breedDesc,
        tags: meta.tags,
        oneLiner: meta.oneLiner,
        readings: meta.readings,
        survivalTip: meta.survivalTip,
        color: meta.color,
        coverUrl: meta.coverUrl,
        scores: sharedOpts.scores,
        matchPercent: sharedOpts.m,
        // 好友态隐藏「为你推荐」：推荐文章按本人画像生成，文案对好友错位
        recommended: [],
        recommendArticles: []
      };
      this.build(result);
    }).catch(() => {
      // 断网 / 接口异常：不白屏，给出口
      this.setData({ loading: false, sharedError: true });
    });
  },

  build(result) {
    const scores = parseScores(result.scores);
    const bars = DIMENSIONS.map((d) => {
      const value = Math.max(0, Math.min(100, Number(scores[d.key]) || 0));
      return { ...d, value, barStyle: `width: ${value}%` };
    });
    const matchPercent = Math.max(0, Math.min(100, Number(result.matchPercent) || 0));
    // 本地按 typeCode 映射猫咪背景图（JPG），后台若配了 coverUrl 则优先
    const cover = TYPE_COVERS[result.typeCode]
      || resolveImageUrl(result.coverUrl || result.cover || '');
    const recommended = toArray(result.recommendArticles).map((a) => {
      const article = typeof a === 'string' ? { title: a } : (a || {});
      return {
        ...article,
        cover: resolveImageUrl(article.coverUrl || article.cover || ''),
        viewsText: formatViews(article.viewCount),
        readText: article.readMinutes ? `约 ${article.readMinutes} 分钟` : ''
      };
    });
    this.setData({
      result,
      name: result.name || '神秘养猫人',
      enName: result.enName || '',
      breed: result.breed || '',
      breedDesc: result.breedDesc || '',
      matchPercent,
      tags: toArray(result.tags),
      oneLiner: result.oneLiner || '',
      readings: toArray(result.readings),
      survivalTip: result.survivalTip || '',
      bars,
      recommended,
      cover,
      accent: result.color || '#7B5EA7',
      ...buildVerifyInfo(result.typeCode, this.data.shared),
      loading: false
    });
  },

  clearFlipTimers() {
    if (this._flipOutTimer) { clearTimeout(this._flipOutTimer); this._flipOutTimer = null; }
    if (this._flipInTimer) { clearTimeout(this._flipInTimer); this._flipInTimer = null; }
  },

  resetCardState() {
    this.clearFlipTimers();
    return {
      cardFlipped: false,
      cardFace: 'front',
      flipPhase: '',
      flipping: false
    };
  },

  openCard() {
    this.setData({ cardVisible: true, ...this.resetCardState() });
  },

  closeCard() {
    this.setData({ cardVisible: false, ...this.resetCardState() });
  },

  // 不用 rotateY(180deg)+backface 隐藏：真机上正面会被镜像绘制并叠在背面。
  // 改为当前面转出 88° → 中点只渲染目标面 → 目标面转入 0°，文字始终正向。
  flipCard() {
    if (this.data.flipping) return;
    const toVerify = !this.data.cardFlipped;
    this.clearFlipTimers();
    this.setData({ flipping: true, cardFlipped: toVerify, flipPhase: 'out' });
    this._flipOutTimer = setTimeout(() => {
      this.setData({ cardFace: toVerify ? 'verify' : 'front', flipPhase: 'in' });
      this._flipInTimer = setTimeout(() => {
        this.setData({ flipping: false, flipPhase: '' });
      }, 380);
    }, 340);
  },

  // CDN 图加载失败（弱网 / 域名校验异常）：回落包内本地猫图，避免 3D 卡白底
  onCoverError() {
    if (this.data.cover !== COVER_FALLBACK) {
      this.setData({ cover: COVER_FALLBACK });
    }
  },

  noop() {},

  goArticle(e) {
    wx.navigateTo({ url: `/pages/wiki/article?id=${e.currentTarget.dataset.id}` });
  },

  goCommunity() {
    // 好友态冷启动时页面栈只有 1 页；互助页是普通页，redirectTo 更稳妥
    const url = '/pages/community/index';
    if (this.data.shared) {
      wx.redirectTo({ url });
    } else {
      wx.navigateTo({ url });
    }
  },

  goAgain() {
    const url = '/pages/wiki/personality/index';
    if (this.data.shared) {
      // 聊天冷启动时页面栈只有 1 页，替换当前页进入引导页
      wx.redirectTo({ url });
    } else {
      wx.navigateTo({ url });
    }
  },

  goHome() {
    if (getCurrentPages().length > 1) {
      wx.navigateBack({ delta: 1 });
    } else {
      wx.reLaunch({ url: '/pages/home/index' });
    }
  },

  onShareAppMessage() {
    const opts = this.options || {};
    // 分享封面固定用包内本地图：网络图作为 imageUrl 在部分机型 / 弱网下可能加载失败
    const cover = '/images/share-cover.png';
    const name = this.data.name || '神秘养猫人';

    if (this.data.shared) {
      // 好友二次转发：原样复用原始快照参数，后续人看到的仍是原分享者结果
      const q = forwardShareQuery(opts);
      return {
        title: `TA 的养猫人格是「${name}」· 猫遇猫舍`.slice(0, 40),
        path: q ? `/pages/wiki/personality/result?${q}` : '/pages/wiki/personality/index',
        imageUrl: cover
      };
    }

    const r = this.data.result || {};
    const q = buildShareQuery(r.typeCode, r.scores, r.matchPercent, opts.sid || '');
    return {
      title: `我的养猫人格是「${name}」· 猫遇猫舍`.slice(0, 40),
      path: q ? `/pages/wiki/personality/result?${q}` : '/pages/wiki/personality/index',
      imageUrl: cover
    };
  }
});

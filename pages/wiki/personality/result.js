const { resolveImageUrl } = require('../../../utils/api.js');

// 8 型人格 typeCode -> 本地猫咪背景图（JPG，按 typeCode 命名；不用 WebP 以兼容真机）
const TYPE_COVERS = {
  EO: '/images/personality/EO.jpg',
  EA: '/images/personality/EA.jpg',
  EC: '/images/personality/EC.jpg',
  EN: '/images/personality/EN.jpg',
  OC: '/images/personality/OC.jpg',
  OA: '/images/personality/OA.jpg',
  CA: '/images/personality/CA.jpg',
  NA: '/images/personality/NA.jpg'
};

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
function buildVerifyInfo(typeCode) {
  const d = new Date();
  const ymd = `${d.getFullYear()}${pad2(d.getMonth() + 1)}${pad2(d.getDate())}`;
  const date = `${d.getFullYear()}.${pad2(d.getMonth() + 1)}.${pad2(d.getDate())}`;
  return {
    verifyNo: `MY-${String(typeCode || 'CAT').toUpperCase()}-${ymd}`,
    verifyDate: date
  };
}

Page({
  data: {
    result: null,
    loading: true,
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

  onLoad() {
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
      ...buildVerifyInfo(result.typeCode),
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

  noop() {},

  goArticle(e) {
    wx.navigateTo({ url: `/pages/wiki/article?id=${e.currentTarget.dataset.id}` });
  },

  goAgain() {
    wx.navigateTo({ url: '/pages/wiki/personality/index' });
  },

  goHome() {
    wx.navigateBack({ delta: 1 });
  },

  onShareAppMessage() {
    return {
      title: `我的养猫人格是「${this.data.name}」· 猫遇猫舍`,
      path: '/pages/wiki/personality/index',
      imageUrl: this.data.cover || '/images/share-cover.png'
    };
  }
});

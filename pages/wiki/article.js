const { wikiApi, resolveImageUrl } = require('../../utils/api.js');
const share = require('../../utils/share.js');
const singlePage = require('../../utils/single-page.js');
const attribution = require('../../utils/attribution.js');

const CATEGORY_NAME = {
  feeding: '喂养',
  health: '健康观察',
  behavior: '行为沟通',
  hygiene: '清洁护理',
  firstaid: '应急处理'
};

function normTags(tags) {
  if (Array.isArray(tags)) return tags.filter(Boolean);
  return String(tags || '').split(/[,，]/).map((s) => s.trim()).filter(Boolean);
}

function decorateArticle(a) {
  return {
    ...a,
    categoryName: a.categoryName || CATEGORY_NAME[a.category] || '百科',
    cover: resolveImageUrl(a.coverUrl || a.cover || ''),
    tags: normTags(a.tags)
  };
}

Page({
  data: {
    id: null,
    article: null,
    related: [],
    loading: true,
    error: false,
    favorited: false,
    // 朋友圈单页模式（scene=1154）：隐藏导航/收藏/分享/相关阅读，只留正文
    singlePage: false,
    // 分享归因短码，预生成失败时为空串，不影响分享
    shareSid: ''
  },

  onLoad(options) {
    const opts = options || {};
    this.setData({ id: opts.id, singlePage: singlePage.isSinglePage() });
    this.loadArticle();
    this.prepareShareSid();
  },

  async loadArticle() {
    if (!this.data.id) {
      this.setData({ loading: false, error: true });
      return;
    }
    this.setData({ loading: true, error: false });
    try {
      const res = await wikiApi.article(this.data.id);
      const article = decorateArticle(res || {});
      this.setData({ article, loading: false, error: false });
      this.loadRelated(article.category);
    } catch (err) {
      this.setData({ loading: false, error: true });
    }
  },

  async loadRelated(category) {
    try {
      const params = { pageNum: 1, pageSize: 8 };
      if (category) params.category = category;
      const res = await wikiApi.articles(params);
      const rows = Array.isArray(res) ? res : ((res && res.records) || []);
      const related = rows
        .filter((a) => String(a.id) !== String(this.data.id))
        .slice(0, 3)
        .map(decorateArticle);
      this.setData({ related });
    } catch (err) {
      // 相关阅读独立降级，不阻塞正文
    }
  },

  // 预生成分享短码：onShareAppMessage / onShareTimeline 都必须同步返回，
  // 因此由 onLoad 先取好放进 data；单页模式无需再分享，跳过网络请求。
  async prepareShareSid() {
    if (this.data.singlePage || !this.data.id) {
      return;
    }
    try {
      const link = await attribution.createLink({
        channel: 'share_card',
        bizType: 'wiki_article',
        bizId: this.data.id,
        landingPage: 'pages/wiki/article'
      });
      if (link && link.sid) {
        this.setData({ shareSid: link.sid });
      }
    } catch (e) {
      // 生成失败就退回不带 sid 的分享，不影响正文阅读
    }
  },

  onRetry() {
    this.loadArticle();
  },

  onFavorite() {
    this.setData({ favorited: !this.data.favorited });
    wx.showToast({ title: this.data.favorited ? '已收藏' : '已取消收藏', icon: 'none' });
  },

  goArticle(e) {
    wx.navigateTo({ url: `/pages/wiki/article?id=${e.currentTarget.dataset.id}` });
  },

  onShareAppMessage() {
    const a = this.data.article || {};
    return {
      title: a.title || '猫咪百科',
      path: `/pages/wiki/article?id=${this.data.id}`,
      imageUrl: '/images/share-cover.png'
    };
  },

  // 朋友圈：只能分享当前页，只返回 title / query / imageUrl（1:1 方图）
  onShareTimeline: share.timeline({
    title() {
      const a = this.data.article || {};
      return a.title || '猫咪百科 · 养猫干货';
    },
    query: share.idQuery
  })
});

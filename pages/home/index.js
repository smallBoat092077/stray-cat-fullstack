const { homeApi, messageApi, resolveImageUrl } = require('../../utils/api.js');
const { navigateByLink, navigateToPage } = require('../../utils/navigate.js');

const BOARD_TYPES = [
  { key: 'feeding', label: '喂养次数榜' },
  { key: 'food', label: '猫粮份数榜' },
  { key: 'active', label: '用户活跃榜' }
];

const PERIODS = [
  { key: 'week', label: '周榜' },
  { key: 'month', label: '月榜' },
  { key: 'all', label: '总榜' }
];

// 榜单统一保留真实数值 + 单位（不再展示折算小时数），最多取 5 条
function decorateRanks(list) {
  return (list || []).slice(0, 5).map((item, i) => ({
    ...item,
    rank: item.rank || (i + 1),
    value: item.value != null ? item.value : 0,
    unit: item.unit || ''
  }));
}

Page({
  data: {
    loading: true, // 首屏骨架
    // 顶部导航：铃铛定位与红点
    statusBarHeight: 20,
    navBarHeight: 44,
    unreadCount: 0,
    // 模块开关由 bootstrap 下发，失败时按默认全开渲染骨架，接口回来后再隐藏
    modules: {
      hotspot: true, notice: true, leaderboard: true, lostCat: true, weather: true,
      catTransfer: true, catWiki: true, catToolbox: true, homeFeeding: true
    },
    // ① 热点
    hotspots: [],
    currentSwiperIndex: 0,
    // ① 通告
    notice: null,
    // ③ 志愿者三榜
    boardTypes: BOARD_TYPES,
    periods: PERIODS,
    boardType: 'feeding',
    boardPeriod: 'month',
    ranks: [],
    boardLoading: false,
    boardError: false,
    myRank: null,
    isLoggedIn: false
  },

  onLoad() {
    this._initNavMetrics();
    this.loadBootstrap();
  },

  onShow() {
    this.loadUnread();
    // 登录后从登录页 navigateBack 回首页只会触发 onShow，不会重新 onLoad。
    // 这里必须刷新我的名次，否则首屏缓存的「未登录 null」会一直显示成「登录后查看你的名次」。
    this.refreshMyRank();
  },

  onPullDownRefresh() {
    this.loadBootstrap().then(() => wx.stopPullDownRefresh());
  },

  onShareAppMessage() {
    return {
      title: '猫遇猫舍 · 流浪猫档案、猫咪投喂与上门喂养',
      path: '/pages/home/index',
      imageUrl: '/images/share-cover.png'
    };
  },

  // 与 brand-nav 保持同一套测量口径，铃铛才能落在导航条里且避开右上角胶囊
  _initNavMetrics() {
    let statusBarHeight = 20;
    let navBarHeight = 44;
    try {
      const win = wx.getWindowInfo ? wx.getWindowInfo() : wx.getSystemInfoSync();
      statusBarHeight = win.statusBarHeight || 20;
      const menu = wx.getMenuButtonBoundingClientRect ? wx.getMenuButtonBoundingClientRect() : null;
      if (menu && menu.height) {
        navBarHeight = (menu.top - statusBarHeight) * 2 + menu.height;
      }
    } catch (e) {
      // 量不到就用默认值，不影响首屏
    }
    this.setData({ statusBarHeight, navBarHeight });
  },

  async loadUnread() {
    try {
      const res = await messageApi.unreadCount();
      this.setData({ unreadCount: (res && res.count) || 0 });
    } catch (e) {
      // 红点独立降级，不阻塞首页
    }
  },

  /**
   * 首屏：只加载公共内容 + 三榜默认月榜。
   * 我的名次由 onShow 的 refreshMyRank 单独负责（登录态可能在首屏之后才就绪）。
   */
  async loadBootstrap() {
    this.setData({ loading: true, boardError: false });
    try {
      const bs = await homeApi.bootstrap();
      const data = bs || {};
      const modules = Object.assign(
        {
          hotspot: true, notice: true, leaderboard: true, lostCat: true, weather: true,
          catTransfer: true, catWiki: true, catToolbox: true, homeFeeding: true
        },
        data.modules || {}
      );
      const hotspots = (data.hotspots || []).slice(0, 3).map((h) => ({
        ...h,
        coverUrl: resolveImageUrl(h.coverUrl)
      }));
      const boards = data.boards || {};
      this.setData({
        loading: false,
        modules,
        hotspots,
        notice: data.notice || null,
        ranks: decorateRanks(boards[this.data.boardType]),
        boardError: false
      });
    } catch (err) {
      console.error('[home] bootstrap 失败:', err);
      // 整块失败独立降级：热点/通告自动隐藏，榜单显示「点击重试」，不白屏
      this.setData({
        loading: false,
        hotspots: [],
        notice: null,
        ranks: [],
        boardError: true
      });
    }
  },

  /**
   * 刷新我的名次与登录态。每次 onShow 调用：
   * - 未登录：myRank 置空，wxml 显示「登录后查看你的名次」引导；
   * - 已登录：拉真实名次；有数据展示名次，无数据（后端返回 null）不再显示登录引导。
   */
  async refreshMyRank() {
    const token = getApp().globalData.token;
    if (!token) {
      // 已退出登录时，清掉旧名次，避免展示上一次会话的残留数据
      this.setData({ isLoggedIn: false, myRank: null });
      return;
    }
    try {
      const mine = await homeApi.myRank({ type: this.data.boardType, period: this.data.boardPeriod });
      this.setData({ isLoggedIn: true, myRank: mine || null });
    } catch (e) {
      // 登录态但请求失败：仍标记为已登录，只是没有名次可显示
      this.setData({ isLoggedIn: true, myRank: null });
    }
  },

  /** 切换榜单类型 / 榜期：单独请求三榜 Top5，并同步刷新我的名次 */
  async fetchBoard(type, period) {
    this.setData({ boardType: type, boardPeriod: period, boardLoading: true, boardError: false });
    try {
      const [list, mine] = await Promise.all([
        homeApi.leaderboard({ type, period, limit: 5 }),
        homeApi.myRank({ type, period }).catch(() => null)
      ]);
      this.setData({
        ranks: decorateRanks(list),
        myRank: mine || null,
        isLoggedIn: !!getApp().globalData.token,
        boardLoading: false
      });
    } catch (err) {
      this.setData({ ranks: [], boardLoading: false, boardError: true });
    }
  },

  onBoardTypeChange(e) {
    const type = e.currentTarget.dataset.type;
    if (type === this.data.boardType) {
      return;
    }
    this.fetchBoard(type, this.data.boardPeriod);
  },

  onPeriodChange(e) {
    const period = e.currentTarget.dataset.period;
    if (period === this.data.boardPeriod) {
      return;
    }
    this.fetchBoard(this.data.boardType, period);
  },

  onBoardRetry() {
    this.fetchBoard(this.data.boardType, this.data.boardPeriod);
  },

  goFullBoard() {
    wx.navigateTo({
      url: `/pages/volunteer/leaderboard?type=${this.data.boardType}&period=${this.data.boardPeriod}`
    });
  },

  // ---- ① 热点 / 通告 ----
  onSwiperChange(e) {
    this.setData({ currentSwiperIndex: e.detail.current });
  },

  onHotspotTap(e) {
    const h = this.data.hotspots[e.currentTarget.dataset.index];
    if (!h || h.linkType === 'none') {
      return;
    }
    // 点击记数失败不阻塞跳转
    if (h.id != null) {
      homeApi.contentClick(h.id).catch(() => {});
    }
    navigateByLink(h.linkUrl);
  },

  goNoticeList() {
    navigateToPage('/pages/home/notice-list');
  },

  // ---- ② 功能区 ----
  onPublishCat() {
    wx.navigateTo({ url: '/pages/cat/report' });
  },

  onRecognize() {
    // 一期开放：游客可直接进入，拍照比对已登记猫咪的花纹
    wx.navigateTo({ url: '/pages/recognize/index' });
  },

  onBreed() {
    // C 路线（1.4.4）：外观品种推测，独立页、游客可用、高置信诚实拒识
    wx.navigateTo({ url: '/pages/breed/index' });
  },

  onFindCat() {
    wx.navigateTo({ url: '/pages/lost-cat/list' });
  },

  onCatTransfer() {
    wx.navigateTo({ url: '/pages/transfer/list' });
  },

  onCatWiki() {
    wx.navigateTo({ url: '/pages/wiki/index' });
  },

  onCatToolbox() {
    wx.navigateTo({ url: '/pages/toolbox/index' });
  },

  goCommunity() {
    wx.navigateTo({ url: '/pages/community/index' });
  },

  onHomeFeeding() {
    // 上门喂养涉及订单与联系方式，必须登录后进入
    if (!getApp().ensureLogin()) {
      return;
    }
    wx.navigateTo({ url: '/pages/home-feeding/list' });
  },

  // ---- 顶部消息铃铛 ----
  goMessage() {
    wx.navigateTo({ url: '/pages/message/index' });
  },

  onMyRankTap() {
    if (this.data.myRank && this.data.myRank.rank) {
      this.goFullBoard();
    } else if (!getApp().globalData.token) {
      wx.navigateTo({ url: '/pages/login/index' });
    } else {
      wx.switchTab({ url: '/pages/feeding/list' });
    }
  }
});

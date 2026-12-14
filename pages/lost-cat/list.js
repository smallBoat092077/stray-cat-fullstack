const { lostCatApi, resolveImageUrl } = require('../../utils/api.js');
const singlePage = require('../../utils/single-page');

const STATUS_MAP = {
  0: { text: '寻找中', cls: 'warning' },
  1: { text: '已找到', cls: 'success' },
  2: { text: '已关闭', cls: 'info' }
};

function formatTime(v) {
  if (!v) return '';
  return String(v).replace('T', ' ').slice(0, 16);
}

// images 后端是逗号分隔字符串，VO 也可能直接给数组，两种都兼容
function normImages(images) {
  const arr = Array.isArray(images)
    ? images
    : String(images || '').split(',').filter(Boolean);
  return arr.map((p) => resolveImageUrl(p)).filter(Boolean);
}

function decorate(post) {
  const imagesList = normImages(post.images);
  const st = STATUS_MAP[post.status] || STATUS_MAP[0];
  return {
    ...post,
    imagesList,
    cover: imagesList[0] || '',
    statusText: st.text,
    statusClass: st.cls,
    // 毛色为空时不渲染该行，避免列表出现 null 文案
    coatDesc: post.coatDesc || '',
    lostAtText: formatTime(post.lostAt)
  };
}

const share = require('../../utils/share');

Page({
  onShareTimeline: share.timeline({
      title: '寻猫广场 · 帮忙让毛孩子回家',
      cover: '/images/share-cover-square.png'
    }),
  onShareAppMessage: share.appMessage({
    title: '寻猫广场 · 一起帮毛孩子回家',
    path: '/pages/lost-cat/list'
  }),

  data: {
    singlePage: false,
    filters: [
      { key: '', label: '全部' },
      { key: '0', label: '寻找中' },
      { key: '1', label: '已找到' }
    ],
    status: '',
    list: [],
    loading: false,
    pageNum: 1,
    pageSize: 10,
    totalPages: 1,
    total: 0,
    // 区域过滤（区域划分需求 R4），空对象 = 全部口径
    regionFilter: {},
    regionHasFilter: false,
    regionLabel: ''
  },

  onLoad() {
    this.setData({ singlePage: singlePage.isSinglePage() });
    this.loadList(1);
  },

  onPullDownRefresh() {
    this.loadList(1).then(() => wx.stopPullDownRefresh());
  },

  // 页码翻页：每次固定请求 pageSize 条，不累积
  onPagerChange(e) {
    const page = (e.detail && e.detail.page) || 1;
    if (page === this.data.pageNum || this.data.loading) return;
    this.loadList(page);
    wx.pageScrollTo({ scrollTop: 0, duration: 200 });
  },

  async loadList(page) {
    const targetPage = page || 1;
    if (this.data.loading) {
      return;
    }
    this.setData({ loading: true });
    try {
      const params = { pageNum: targetPage, pageSize: this.data.pageSize };
      if (this.data.status !== '') {
        params.status = this.data.status;
      }
      // 区域过滤（区域划分需求 R4）：后端口径为区 > 市 > 省，不带 = 全部
      const rf = this.data.regionFilter || {};
      if (rf.districtCode) params.districtCode = rf.districtCode;
      else if (rf.cityCode) params.cityCode = rf.cityCode;
      else if (rf.provinceCode) params.provinceCode = rf.provinceCode;
      const res = await lostCatApi.list(params);
      const rows = Array.isArray(res) ? res : ((res && res.records) || []);
      const items = rows.map(decorate);
      // 后端返回 MyBatis-Plus 分页对象；兜底：返回数组时按条数估算总页数
      let totalPages = 1;
      let total = 0;
      if (res && typeof res.pages === 'number') {
        totalPages = res.pages || 1;
        total = res.total || 0;
      } else {
        totalPages = rows.length >= this.data.pageSize ? targetPage + 1 : targetPage;
      }
      this.setData({
        list: items,
        pageNum: targetPage,
        totalPages,
        total,
        loading: false
      });
    } catch (err) {
      this.setData({ loading: false });
      wx.showToast({ title: '网络异常，请重试', icon: 'none' });
    }
  },

  onStatusFilter(e) {
    const index = e.currentTarget.dataset.index;
    const status = this.data.filters[index].key;
    if (status === this.data.status) {
      return;
    }
    this.setData({ status, pageNum: 1, totalPages: 1, list: [] });
    this.loadList(1);
  },

  // 区域筛选变化（区域划分需求 R4）：重置分页重查
  onRegionChange(e) {
    const d = e.detail || {};
    const hasFilter = !!(d.provinceCode || d.cityCode || d.districtCode);
    this.setData({
      regionFilter: d,
      regionHasFilter: hasFilter,
      regionLabel: hasFilter ? (d.label || '') : '',
      pageNum: 1,
      totalPages: 1,
      list: []
    });
    this.loadList(1);
  },

  // 空态「看看全市的猫」：调用组件提升到市级重查（不覆盖手选记忆）
  onViewCity() {
    const picker = this.selectComponent('#regionPicker');
    if (picker) {
      picker.switchToCity();
    }
  },

  goDetail(e) {
    const id = e.currentTarget.dataset.id;
    wx.navigateTo({ url: `/pages/lost-cat/detail?id=${id}` });
  },

  goCreate() {
    // 浏览免登，发布需登录/注册
    const app = getApp();
    if (!app.globalData.token || !app.globalData.userInfo) {
      wx.showToast({ title: '发布需先登录或注册', icon: 'none' });
      setTimeout(() => app.goLogin(), 600);
      return;
    }
    wx.navigateTo({ url: '/pages/lost-cat/create' });
  },

  goMine() {
    const app = getApp();
    if (!app.globalData.token || !app.globalData.userInfo) {
      wx.showToast({ title: '请先登录', icon: 'none' });
      setTimeout(() => app.goLogin(), 600);
      return;
    }
    wx.navigateTo({ url: '/pages/lost-cat/mine' });
  }
});

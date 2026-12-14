const { transferApi, resolveImageUrl } = require('../../utils/api.js');
const singlePage = require('../../utils/single-page');

const BREEDS = ['', '橘猫', '英短', '布偶', '狸花', '中华田园', '渐层', '暹罗'];

function formatAge(months) {
  if (months == null || months === '') return '年龄未知';
  const m = Number(months);
  if (isNaN(m)) return '年龄未知';
  if (m < 12) return `${m}个月`;
  const y = Math.floor(m / 12);
  const rest = m % 12;
  return rest ? `${y}岁${rest}个月` : `${y}岁`;
}

function genderText(g) {
  if (g === 0 || g === '0') return '母';
  if (g === 1 || g === '1') return '公';
  return '未知';
}

function normPhotos(photos) {
  const arr = Array.isArray(photos)
    ? photos
    : String(photos || '').split(',').filter(Boolean);
  return arr.map((p) => resolveImageUrl(p)).filter(Boolean);
}

function decorate(post) {
  const photos = normPhotos(post.photos);
  const traits = [];
  if (post.neutered === 1 || post.neutered === true) traits.push('已绝育');
  if (post.vaccinated === 1 || post.vaccinated === true) traits.push('疫苗齐全');
  if (post.personality) traits.push(post.personality);
  return {
    ...post,
    photos,
    cover: photos[0] || '',
    ageText: formatAge(post.ageMonths),
    genderText: genderText(post.gender),
    traitText: traits.join(' · '),
    // 元信息：过滤「未知」，避免出现「XX · 未知 · 未知」的脏文案
    metaText: [post.breed, formatAge(post.ageMonths), genderText(post.gender)]
      .filter(v => v && v !== '未知' && v !== '年龄未知')
      .join(' · ') || '信息待补充',
    regionText: [post.provinceName, post.cityName, post.districtName].filter(Boolean).join(' ')
      || post.addressHint
      || '地点待补充'
  };
}

const share = require('../../utils/share');

Page({
  onShareTimeline: share.timeline({
      title: '爱猫搬家 · 给猫找个家',
      cover: '/images/share-cover-square.png'
    }),
  onShareAppMessage: share.appMessage({
    title: '爱猫搬家 · 遇见想带回家的猫',
    path: '/pages/transfer/list'
  }),

  data: {
    singlePage: false,
    breeds: BREEDS,
    breedIndex: 0,
    breed: '',
    keyword: '',
    regionFilter: {},
    list: [],
    loading: false,
    error: false,
    pageNum: 1,
    pageSize: 10,
    totalPages: 1,
    total: 0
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
    if (this.data.loading) return;
    this.setData({ loading: true, error: false });
    try {
      const params = { pageNum: targetPage, pageSize: this.data.pageSize };
      if (this.data.breed) params.breed = this.data.breed;
      if (this.data.keyword) params.keyword = this.data.keyword;
      const rf = this.data.regionFilter || {};
      if (rf.districtCode) params.districtCode = rf.districtCode;
      else if (rf.cityCode) params.cityCode = rf.cityCode;
      else if (rf.provinceCode) params.provinceCode = rf.provinceCode;

      const res = await transferApi.list(params);
      const rows = Array.isArray(res) ? res : ((res && res.records) || []);
      const items = rows.map(decorate);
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
        loading: false,
        error: false
      });
    } catch (err) {
      this.setData({ loading: false, error: true });
    }
  },

  onRetry() {
    this.loadList(1);
  },

  onRegionChange(e) {
    this.setData({
      regionFilter: e.detail || {},
      pageNum: 1,
      totalPages: 1,
      list: []
    });
    this.loadList(1);
  },

  onBreedTap(e) {
    const index = Number(e.currentTarget.dataset.index);
    if (index === this.data.breedIndex) return;
    this.setData({
      breedIndex: index,
      breed: this.data.breeds[index],
      pageNum: 1,
      totalPages: 1,
      list: []
    });
    this.loadList(1);
  },

  onKeywordInput(e) {
    this.setData({ keyword: e.detail.value });
  },

  onSearch() {
    this.setData({ pageNum: 1, totalPages: 1, list: [] });
    this.loadList(1);
  },

  goDetail(e) {
    wx.navigateTo({ url: `/pages/transfer/detail?id=${e.currentTarget.dataset.id}` });
  },

  goPublish() {
    // 浏览免登，发布需登录/注册：入口处就拦住，避免填完表单才被打断
    const app = getApp();
    if (!app.globalData.token || !app.globalData.userInfo) {
      wx.showToast({ title: '发布需先登录或注册', icon: 'none' });
      setTimeout(() => app.goLogin(), 600);
      return;
    }
    wx.navigateTo({ url: '/pages/transfer/publish' });
  }
});

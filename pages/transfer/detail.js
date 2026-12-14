const { transferApi, resolveImageUrl } = require('../../utils/api.js');
const singlePage = require('../../utils/single-page');
const distance = require('../../utils/distance');
const locationUtils = require('../../utils/location');

function formatAge(months) {
  if (months == null || months === '') return '年龄未知';
  const m = Number(months);
  if (isNaN(m)) return '年龄未知';
  if (m < 12) return `${m} 个月`;
  const y = Math.floor(m / 12);
  const rest = m % 12;
  return rest ? `${y} 岁 ${rest} 个月` : `${y} 岁`;
}

function yesNo(v) {
  return v === 1 || v === true ? '是' : '否';
}

function decorate(post) {
  const photos = Array.isArray(post.photos)
    ? post.photos
    : String(post.photos || '').split(',').filter(Boolean);
  const images = photos.map((p) => resolveImageUrl(p)).filter(Boolean);
  return {
    ...post,
    images,
    ageText: formatAge(post.ageMonths),
    genderText: post.gender === 0 ? '母' : (post.gender === 1 ? '公' : '未知'),
    neuteredText: yesNo(post.neutered),
    vaccinatedText: yesNo(post.vaccinated),
    regionText: [post.provinceName, post.cityName, post.districtName].filter(Boolean).join(' ')
      || post.addressHint
      || '地点待补充',
    locationText: [post.locationName, post.addressHint].filter(Boolean).join(' · ')
      || [post.provinceName, post.cityName, post.districtName].filter(Boolean).join(' ')
      || '地点待补充',
    current: 1
  };
}

const share = require('../../utils/share');

Page({
  onShareTimeline: share.timeline({
      title: '猫咪转让信息',
      query: share.idQuery,
      cover: '/images/share-cover-square.png'
    }),
  onShareAppMessage: share.appMessage({
    title: '爱猫搬家 · 来看看这只猫',
    path: '/pages/transfer/detail',
    query: share.idQuery
  }),

  data: {
    singlePage: false,
    id: null,
    post: null,
    loading: true,
    error: false,
    closed: false,
    distanceText: '',
    distanceBusy: false
  },

  onLoad(options) {
    this.setData({ singlePage: singlePage.isSinglePage() });
    this.setData({ id: options.id });
    this.loadDetail();
  },

  onPullDownRefresh() {
    this.loadDetail().then(() => wx.stopPullDownRefresh());
  },

  async loadDetail() {
    if (!this.data.id) {
      this.setData({ loading: false, error: true });
      return;
    }
    this.setData({ loading: true, error: false });
    try {
      const res = await transferApi.detail(this.data.id);
      const post = decorate(res || {});
      this.setData({
        post,
        closed: post.status === 2 || post.status === 3,
        distanceText: '',
        loading: false,
        error: false
      });
    } catch (err) {
      this.setData({ loading: false, error: true });
    }
  },

  onRetry() {
    this.loadDetail();
  },

  // 位置卡片：点击后用当前坐标算直线距离
  async onShowDistance() {
    const post = this.data.post;
    if (!post || !post.latitude || !post.longitude) {
      wx.showToast({ title: '该信息未填写坐标', icon: 'none' });
      return;
    }
    if (this.data.distanceBusy) return;
    this.setData({ distanceBusy: true });
    try {
      const result = await distance.measureTo(post.latitude, post.longitude);
      this.setData({ distanceText: `距你直线${result.text}` });
    } catch (err) {
      locationUtils.notifyError(err);
      this.setData({ distanceText: '暂时无法获取距离，请检查定位授权' });
    } finally {
      this.setData({ distanceBusy: false });
    }
  },

  onSwiperChange(e) {
    this.setData({ 'post.current': e.detail.current + 1 });
  },

  previewImage(e) {
    wx.previewImage({ current: e.currentTarget.dataset.src, urls: this.data.post.images });
  },

  onApply() {
    const app = getApp();
    if (!app.globalData.token || !app.globalData.userInfo) {
      wx.showToast({ title: '请先登录', icon: 'none' });
      setTimeout(() => wx.navigateTo({ url: '/pages/login/index' }), 600);
      return;
    }
    wx.navigateTo({ url: `/pages/transfer/apply?id=${this.data.id}` });
  },

  onReport() {
    const reasons = ['疑似买卖交易', '虚假信息', '其他'];
    wx.showActionSheet({
      itemList: reasons,
      success: async (res) => {
        const reason = reasons[res.tapIndex];
        try {
          await transferApi.report(this.data.id, reason);
          wx.showToast({ title: '已收到举报，感谢反馈', icon: 'none' });
        } catch (e) {
          wx.showToast({ title: '举报失败，请重试', icon: 'none' });
        }
      },
      fail: () => {}
    });
  }
});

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

function normImages(images) {
  const arr = Array.isArray(images)
    ? images
    : String(images || '').split(',').filter(Boolean);
  return arr.map((p) => resolveImageUrl(p)).filter(Boolean);
}

const share = require('../../utils/share');

Page({
  onShareTimeline: share.timeline({
      title: '寻猫启事 · 帮忙转发',
      query: share.idQuery,
      cover: '/images/share-cover-square.png'
    }),
  onShareAppMessage: share.appMessage({
    title: '寻猫启事 · 帮忙转发，让毛孩子早点回家',
    path: '/pages/lost-cat/detail',
    query: share.idQuery
  }),

  data: {
    singlePage: false,
    post: null,
    loading: true,
    notFound: false
  },

  onLoad(options) {
    this.setData({ singlePage: singlePage.isSinglePage() });
    this._id = (options && options.id) || '';
    if (!this._id) {
      this.setData({ loading: false, notFound: true });
      return;
    }
    this.loadDetail();
  },

  onPullDownRefresh() {
    this.loadDetail().then(() => wx.stopPullDownRefresh());
  },

  async loadDetail() {
    this.setData({ loading: true });
    try {
      const d = await lostCatApi.detail(this._id);
      if (!d) {
        this.setData({ loading: false, notFound: true, post: null });
        return;
      }
      const st = STATUS_MAP[d.status] || STATUS_MAP[0];
      // 省市区 + 详细地址拼装；后端码缺失时会用逆地理编码兜底下发名称
      const regionText = [d.provinceName, d.cityName, d.districtName]
        .filter(Boolean).join(' · ');
      this.setData({
        loading: false,
        notFound: false,
        post: {
          ...d,
          imagesList: normImages(d.images),
          statusText: st.text,
          statusClass: st.cls,
          lostAtText: formatTime(d.lostAt),
          regionText,
          // 地图/导航需要数值型坐标
          latitudeNum: d.latitude != null ? Number(d.latitude) : null,
          longitudeNum: d.longitude != null ? Number(d.longitude) : null,
          hasLocation: d.latitude != null && d.longitude != null,
          hasRegion: regionText !== '' || !!d.addressDesc
        }
      });
    } catch (err) {
      this.setData({ loading: false, notFound: true });
      wx.showToast({ title: '加载失败', icon: 'none' });
    }
  },

  // 完整地址文本（复制用）
  fullAddressText() {
    const p = this.data.post || {};
    return [p.regionText, p.addressDesc].filter(Boolean).join(' ');
  },

  // 拉起微信内置地图，可直接发起路线导航
  onNavigate() {
    const p = this.data.post;
    if (!p || !p.hasLocation) {
      wx.showToast({ title: '该启事没有坐标，无法导航', icon: 'none' });
      return;
    }
    wx.openLocation({
      latitude: p.latitudeNum,
      longitude: p.longitudeNum,
      scale: 18,
      name: p.catName ? `${p.catName} 走失地点` : '走失地点',
      address: this.fullAddressText(),
      fail: () => wx.showToast({ title: '打开地图失败', icon: 'none' })
    });
  },

  onCopyAddress() {
    const text = this.fullAddressText();
    if (!text) {
      wx.showToast({ title: '暂无地址信息', icon: 'none' });
      return;
    }
    wx.setClipboardData({
      data: text,
      success: () => wx.showToast({ title: '地址已复制', icon: 'success' })
    });
  },

  previewImage(e) {
    wx.previewImage({
      current: e.currentTarget.dataset.src,
      urls: this.data.post.imagesList
    });
  },

  onProvideClue() {
    wx.navigateTo({ url: '/pages/lost-cat/clue-create?postId=' + this._id });
  },

  goPlaza() {
    wx.navigateTo({ url: '/pages/lost-cat/list' });
  }
});

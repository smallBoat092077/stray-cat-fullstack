const { homeFeedingApi, resolveImageUrl } = require('../../utils/api');

function starText(rating) {
  const n = Math.max(0, Math.min(5, Number(rating) || 0));
  return new Array(n + 1).join('★') + new Array(6 - n).join('☆');
}

function formatDate(value) {
  if (!value) {
    return '';
  }
  const d = new Date(String(value).replace(/-/g, '/').replace('T', ' '));
  if (!d || isNaN(d.getTime())) {
    return '';
  }
  return `${d.getFullYear()}年${d.getMonth() + 1}月${d.getDate()}日`;
}

Page({
  data: {
    volunteerId: null,
    profile: null,
    reviews: [],
    ratingText: '暂无',
    pageNum: 1,
    pageSize: 10,
    hasMore: true,
    loadingMore: false,
    loaded: false
  },

  onLoad(options) {
    const id = options && options.id;
    if (!id) {
      wx.showToast({ title: '缺少志愿者信息', icon: 'none' });
      return;
    }
    this.setData({ volunteerId: id });
    this.loadPage(1);
  },

  onReachBottom() {
    if (!this.data.hasMore || this.data.loadingMore) {
      return;
    }
    this.loadPage(this.data.pageNum + 1);
  },

  async loadPage(pageNum) {
    if (this.data.loadingMore) {
      return;
    }
    this.setData({ loadingMore: true });
    try {
      const profile = await homeFeedingApi.volunteerProfile(this.data.volunteerId, {
        pageNum,
        pageSize: this.data.pageSize
      });
      const page = (profile && profile.reviews) || {};
      const records = (page.records || []).map((item) =>
        Object.assign({}, item, {
          starText: starText(item.rating),
          timeText: formatDate(item.createdAt)
        })
      );
      const reviews = pageNum === 1 ? records : this.data.reviews.concat(records);
      const total = Number(page.total) || 0;
      this.setData({
        profile: Object.assign({}, profile, { avatar: resolveImageUrl(profile.avatar) }),
        ratingText: profile.ratingAvg ? Number(profile.ratingAvg).toFixed(1) : '暂无',
        reviews,
        pageNum,
        hasMore: reviews.length < total,
        loaded: true
      });
    } catch (e) {
      // 错误提示由 request 统一处理
    } finally {
      this.setData({ loadingMore: false });
    }
  }
});

const { homeFeedingApi } = require('../../utils/api');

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
  return `${d.getMonth() + 1}月${d.getDate()}日 ${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`;
}

Page({
  data: {
    list: [],
    loaded: false,
    loading: false
  },

  onLoad() {
    this.load();
  },

  onPullDownRefresh() {
    this.load().then(() => wx.stopPullDownRefresh());
  },

  async load() {
    this.setData({ loading: true });
    try {
      const page = await homeFeedingApi.adminReviews({ pageNum: 1, pageSize: 20 });
      const list = ((page && page.records) || []).map((item) =>
        Object.assign({}, item, {
          starText: starText(item.rating),
          timeText: formatDate(item.createdAt)
        })
      );
      this.setData({ list, loaded: true });
    } catch (e) {
      // 统一错误提示
    } finally {
      this.setData({ loading: false });
    }
  },

  onPass(e) {
    this.audit(e.currentTarget.dataset.id, true);
  },

  onHide(e) {
    const id = e.currentTarget.dataset.id;
    wx.showModal({
      title: '隐藏评价',
      content: '隐藏后该评价不再计入志愿者评分，也不会公开展示。',
      confirmColor: '#A8453B',
      success: (r) => {
        if (r.confirm) {
          this.audit(id, false);
        }
      }
    });
  },

  async audit(id, approve) {
    try {
      await homeFeedingApi.auditReview(id, {
        approve,
        comment: approve ? '审核通过' : '内容不适合公开展示'
      });
      wx.showToast({ title: approve ? '已通过' : '已隐藏', icon: 'success' });
      this.setData({
        list: this.data.list.filter((item) => String(item.id) !== String(id))
      });
    } catch (e) {
      // 统一错误提示
    }
  }
});

const { homeFeedingApi, resolveImageUrl } = require('../../utils/api');

Page({
  data: {
    list: [],
    pageNum: 1,
    pageSize: 10,
    hasMore: true,
    loading: false,
    loaded: false
  },

  onShow() {
    this.reload();
  },

  onOpenReviewAudit() {
    wx.navigateTo({ url: '/pages/home-feeding/admin-review' });
  },

  onOpenPermissionReview() {
    wx.navigateTo({ url: '/pages/home-feeding/permission-review' });
  },

  onPullDownRefresh() {
    this.reload().then(() => wx.stopPullDownRefresh());
  },

  onReachBottom() {
    if (this.data.hasMore && !this.data.loading) {
      this.loadMore();
    }
  },

  reload() {
    this.setData({ list: [], pageNum: 1, hasMore: true, loaded: false });
    return this.loadMore();
  },

  async loadMore() {
    if (this.data.loading) {
      return;
    }
    this.setData({ loading: true });
    try {
      const res = await homeFeedingApi.adminApplications({
        pageNum: this.data.pageNum,
        pageSize: this.data.pageSize
      });
      const records = (res && res.records) || [];
      records.forEach((r) => {
        r.volunteerAvatar = resolveImageUrl(r.volunteerAvatar);
        r.ratingText = r.volunteerRatingAvg
          ? Number(r.volunteerRatingAvg).toFixed(1) + ' 分'
          : '暂无评价';
      });
      const total = (res && res.total) || 0;
      const list = this.data.pageNum === 1 ? records : this.data.list.concat(records);
      this.setData({
        list,
        pageNum: this.data.pageNum + 1,
        hasMore: list.length < total,
        loaded: true
      });
    } catch (e) {
      this.setData({ loaded: true });
    } finally {
      this.setData({ loading: false });
    }
  },

  onApprove(e) {
    const id = e.currentTarget.dataset.id;
    wx.showModal({
      title: '审核通过',
      content: '通过后接单志愿者将看到猫主联系方式。',
      success: async (r) => {
        if (!r.confirm) {
          return;
        }
        try {
          await homeFeedingApi.adminReview(id, { approve: true, comment: '审核通过' });
          wx.showToast({ title: '已通过', icon: 'success' });
          this.reload();
        } catch (err) {}
      }
    });
  },

  onReject(e) {
    const id = e.currentTarget.dataset.id;
    wx.showModal({
      title: '驳回申请',
      content: '驳回后订单回到待处理，猫主可重新选择。',
      confirmColor: '#A8453B',
      success: async (r) => {
        if (!r.confirm) {
          return;
        }
        try {
          await homeFeedingApi.adminReview(id, { approve: false, comment: '平台驳回' });
          wx.showToast({ title: '已驳回', icon: 'success' });
          this.reload();
        } catch (err) {}
      }
    });
  }
});

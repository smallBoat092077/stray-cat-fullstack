const { homeFeedingApi } = require('../../utils/api');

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
      const page = await homeFeedingApi.adminPermissionApplies({ status: 0, pageNum: 1, pageSize: 20 });
      const list = ((page && page.records) || []).map((item) =>
        Object.assign({}, item, {
          timeText: formatDate(item.createdAt),
          ratingText: item.ratingAvg
            ? Number(item.ratingAvg).toFixed(1) + ' 分（' + (item.reviewCount || 0) + ' 条）'
            : '暂无评价'
        })
      );
      this.setData({ list, loaded: true });
    } catch (e) {
      // 统一错误提示
    } finally {
      this.setData({ loading: false });
    }
  },

  onApprove(e) {
    const id = e.currentTarget.dataset.id;
    wx.showModal({
      title: '通过申请',
      content: '通过后该志愿者立即获得接单权限，可以申请上门喂养订单。',
      success: (r) => {
        if (r.confirm) {
          this.review(id, true, '审核通过');
        }
      }
    });
  },

  onReject(e) {
    const id = e.currentTarget.dataset.id;
    wx.showModal({
      title: '拒绝申请',
      editable: true,
      placeholderText: '请填写原因，至少 5 个字（会展示给申请人）',
      confirmColor: '#A8453B',
      success: (r) => {
        if (!r.confirm) {
          return;
        }
        const reason = (r.content || '').trim();
        if (reason.length < 5) {
          wx.showToast({ title: '原因至少 5 个字', icon: 'none' });
          return;
        }
        this.review(id, false, reason);
      }
    });
  },

  async review(id, approve, comment) {
    try {
      await homeFeedingApi.adminReviewPermissionApply(id, { approve, comment });
      wx.showToast({ title: approve ? '已通过' : '已拒绝', icon: 'success' });
      this.setData({
        list: this.data.list.filter((item) => String(item.id) !== String(id))
      });
    } catch (e) {
      // 统一错误提示
    }
  }
});

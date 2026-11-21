const { volunteerApi } = require('../../utils/api');
const { prettyTime } = require('../../utils/format');

const STATUS_VIEW = {
  0: {
    text: '审核中',
    className: 'pending',
    desc: '申请已提交，管理员审核后会在这里显示审核意见。'
  },
  1: {
    text: '已通过',
    className: 'approved',
    desc: '恭喜成为志愿者，更多专属任务已解锁。'
  },
  2: {
    text: '未通过',
    className: 'rejected',
    desc: '可查看审核意见，修改信息后重新提交申请。'
  }
};

Page({
  data: {
    id: null,
    apply: null,
    meta: null,
    submittedAt: '',
    reviewedAt: '',
    loading: true,
    failed: false
  },

  onLoad(options) {
    const id = Number(options && options.id);
    if (!id || Number.isNaN(id)) {
      this.setData({ loading: false, failed: true });
      wx.showToast({ title: '缺少申请编号', icon: 'none' });
      return;
    }
    this.setData({ id });
    this.loadDetail();
  },

  onPullDownRefresh() {
    this.loadDetail().then(() => wx.stopPullDownRefresh());
  },

  async loadDetail() {
    this.setData({ loading: true, failed: false });
    try {
      const apply = await volunteerApi.detail(this.data.id);
      if (!apply) {
        throw new Error('empty apply');
      }
      this.setData({
        apply,
        meta: STATUS_VIEW[apply.status] || {
          text: '状态未知',
          className: 'pending',
          desc: '申请状态暂不可用，请稍后重试。'
        },
        submittedAt: prettyTime(apply.createdAt),
        reviewedAt: prettyTime(apply.reviewedAt),
        loading: false
      });
    } catch (err) {
      this.setData({ loading: false, failed: true });
    }
  },

  onReapply() {
    // 用 redirectTo 替掉详情页，提交成功返回时不会看到旧状态
    wx.redirectTo({ url: '/pages/volunteer/apply' });
  },

  onBack() {
    const pages = getCurrentPages();
    if (pages.length > 1) {
      wx.navigateBack();
      return;
    }
    wx.switchTab({ url: '/pages/profile/index' });
  }
});

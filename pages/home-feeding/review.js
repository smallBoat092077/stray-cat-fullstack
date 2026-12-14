const { homeFeedingApi, resolveImageUrl, genIdempotencyKey } = require('../../utils/api');

// 与后端 ReviewRules.TAGS 保持一致：只做正向/中性，负向引导写进文字
const TAGS = ['准时上门', '照顾细致', '沟通顺畅', '反馈及时', '环境整洁', '猫咪很亲人'];
const RATING_TEXT = ['', '很不满意', '不太满意', '一般', '满意', '非常满意'];

function formatDeadline(value) {
  if (!value) {
    return '';
  }
  // iOS 对 yyyy-MM-ddTHH:mm:ss 解析不稳，统一换成斜杠形式
  const d = new Date(String(value).replace(/-/g, '/').replace('T', ' '));
  if (!d || isNaN(d.getTime())) {
    return '';
  }
  return `${d.getMonth() + 1}月${d.getDate()}日`;
}

Page({
  data: {
    orderId: null,
    order: null,
    volunteerAvatar: '/images/default-avatar.png',
    loading: true,
    rating: 0,
    ratingText: '',
    tags: [],
    content: '',
    contentLength: 0,
    submitting: false,
    canSubmit: false,
    deadlineText: '',
    idemKey: ''
  },

  onLoad(options) {
    const orderId = options && options.id;
    this.setData({
      orderId,
      tags: TAGS.map((name) => ({ name, on: false }))
    });
    this.load();
  },

  async load() {
    try {
      const order = await homeFeedingApi.detail(this.data.orderId);
      if (!order) {
        return;
      }
      // 已评价或已过期就不让进提交态，避免用户白填一遍
      if (order.myReview) {
        wx.showModal({
          title: '已评价',
          content: '该订单已提交过评价，评价提交后不可修改。',
          showCancel: false,
          success: () => wx.navigateBack()
        });
      } else if (order.canReview === false) {
        wx.showModal({
          title: '暂不可评价',
          content: '服务尚未完成，或已超过 7 天评价时限。',
          showCancel: false,
          success: () => wx.navigateBack()
        });
      }
      this.setData({
        order,
        loading: false,
        deadlineText: formatDeadline(order.reviewDeadline)
      });
    } catch (e) {
      this.setData({ loading: false });
    }
  },

  onStar(e) {
    const rating = Number(e.currentTarget.dataset.v) || 0;
    this.setData(
      { rating, ratingText: RATING_TEXT[rating] || '' },
      () => this.refreshSubmit()
    );
  },

  onTag(e) {
    const idx = Number(e.currentTarget.dataset.idx);
    const tags = this.data.tags.slice();
    if (!tags[idx]) {
      return;
    }
    if (!tags[idx].on) {
      const count = tags.filter((t) => t.on).length;
      if (count >= 5) {
        wx.showToast({ title: '最多选 5 个', icon: 'none' });
        return;
      }
    }
    tags[idx] = { name: tags[idx].name, on: !tags[idx].on };
    this.setData({ tags });
  },

  onContentInput(e) {
    const content = e.detail.value || '';
    this.setData({ content, contentLength: content.length });
  },

  refreshSubmit() {
    this.setData({
      canSubmit: this.data.rating > 0 && !this.data.submitting
    });
  },

  async onSubmit() {
    if (this.data.submitting) {
      return;
    }
    if (!this.data.rating) {
      wx.showToast({ title: '请先打分', icon: 'none' });
      return;
    }
    // 幂等键：同一次评价意图复用同一个键，超时重试不会重复评价
    const idemKey = this.data.idemKey || genIdempotencyKey('rev');
    this.setData({ submitting: true, canSubmit: false, idemKey });
    try {
      await homeFeedingApi.review(this.data.orderId, {
        rating: this.data.rating,
        tags: this.data.tags.filter((t) => t.on).map((t) => t.name),
        content: this.data.content.trim(),
        idempotencyKey: idemKey
      });
      wx.showToast({ title: '已提交，等待审核', icon: 'success' });
      setTimeout(() => wx.navigateBack(), 900);
    } catch (e) {
      // 失败提示由 request 统一处理，这里恢复按钮避免卡死
      this.setData({ submitting: false });
      this.refreshSubmit();
    }
  }
});

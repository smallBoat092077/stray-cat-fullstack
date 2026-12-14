const { homeFeedingApi, resolveImageUrl } = require('../../utils/api');
const location = require('../../utils/location');
const { distanceMeters, formatDistance } = require('../../utils/distance');

const REVIEW_STATUS_TEXT = { 0: '审核中', 1: '已展示', 2: '已隐藏' };

function formatDeadline(value) {
  if (!value) {
    return '';
  }
  const d = new Date(String(value).replace(/-/g, '/').replace('T', ' '));
  if (!d || isNaN(d.getTime())) {
    return '';
  }
  return `${d.getMonth() + 1}月${d.getDate()}日`;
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
    orderId: null,
    order: null,
    contact: null,
    isOwner: false,
    isAdmin: false,
    myUserId: null,
    myApplication: null,
    reviewDeadlineText: '',
    // 距离与导航：只有订单带坐标才显示，缺坐标的老订单自动隐藏
    canNavigate: false,
    distanceText: '',
    measuring: false
  },

  onLoad(options) {
    const id = options && options.id;
    const user = getApp().globalData.userInfo || {};
    this.setData({
      orderId: id,
      myUserId: user.id || null,
      isAdmin: (user.role || 0) >= 3
    });
    this.load();
  },

  onShow() {
    // 从评价页/审核页返回时刷新
    if (this.data.order) {
      this.load();
    }
  },

  async load() {
    try {
      const order = await homeFeedingApi.detail(this.data.orderId);
      if (order && Array.isArray(order.catPhotos)) {
        order.catPhotos = order.catPhotos.map((p) => resolveImageUrl(p));
      }
      const apps = (order && order.applications) || [];
      apps.forEach((a) => {
        a.volunteerAvatar = resolveImageUrl(a.volunteerAvatar);
        a.ratingText = a.volunteerRatingAvg
          ? Number(a.volunteerRatingAvg).toFixed(1) + ' 分'
          : '暂无评价';
      });
      // 我的评价：预生成星级与时间文案，WXML 里不做函数调用
      const myReview = order && order.myReview;
      if (myReview) {
        myReview.starText = new Array(myReview.rating + 1).join('★') + new Array(6 - myReview.rating).join('☆');
        myReview.statusText = REVIEW_STATUS_TEXT[myReview.status] || '';
        myReview.timeText = formatDate(myReview.createdAt);
      }
      const myUserId = this.data.myUserId;
      const myApplication = apps.find((a) => String(a.volunteerId) === String(myUserId)) || null;
      const canNavigate = !!(order && order.latitude && order.longitude);
      this.setData({
        order,
        isOwner: !!(order && order.isOwner),
        myApplication,
        canNavigate,
        reviewDeadlineText: order ? formatDeadline(order.reviewDeadline) : ''
      });
      // 志愿者首次打开：静默算一次距离（不弹隐私窗，失败就留「查看距我多远」按钮）
      if (canNavigate && !this.data.distanceText && !(order && order.isOwner) && !this.data.measuring) {
        this.measure(false);
      }
    } catch (e) {
      wx.showToast({ title: '加载失败', icon: 'none' });
    }
  },

  /**
   * 计算与订单地点的直线距离。
   * silent=true 时绝不弹隐私窗（onLoad 自动调用）；用户手动点击走完整授权链路。
   */
  async measure(silent) {
    const order = this.data.order;
    if (!order || !this.data.canNavigate || this.data.measuring) {
      return;
    }
    this.setData({ measuring: true });
    try {
      const here = await location.getCurrentLocation({ autoPrompt: !silent });
      const meters = distanceMeters(here.latitude, here.longitude,
        Number(order.latitude), Number(order.longitude));
      this.setData({ distanceText: '距你' + formatDistance(meters) });
    } catch (err) {
      if (!silent) {
        location.notifyError(err);
      }
    } finally {
      this.setData({ measuring: false });
    }
  },

  onMeasure() {
    this.measure(false);
  },

  /** 打开微信内置地图，直接可拉到第三方导航 */
  onNavigate() {
    const order = this.data.order;
    if (!order || !this.data.canNavigate) {
      return;
    }
    wx.openLocation({
      latitude: Number(order.latitude),
      longitude: Number(order.longitude),
      name: order.catName ? `${order.catName} 的上门喂养地点` : '上门喂养地点',
      address: order.addressHint || '',
      scale: 16,
      fail: () => wx.showToast({ title: '打开地图失败', icon: 'none' })
    });
  },

  onWriteReview() {
    wx.navigateTo({ url: `/pages/home-feeding/review?id=${this.data.orderId}` });
  },

  onOpenVolunteer(e) {
    const id = e.currentTarget.dataset.id;
    if (!id) {
      return;
    }
    wx.navigateTo({ url: `/pages/home-feeding/volunteer?id=${id}` });
  },

  previewPhoto(e) {
    const src = e.currentTarget.dataset.src;
    wx.previewImage({ current: src, urls: this.data.order.catPhotos });
  },

  async onViewContact() {
    try {
      const contact = await homeFeedingApi.contact(this.data.orderId);
      this.setData({ contact });
    } catch (e) {
      // 统一错误提示
    }
  },

  onCall() {
    if (!this.data.contact || !this.data.contact.value) {
      return;
    }
    wx.makePhoneCall({ phoneNumber: this.data.contact.value });
  },

  onCopyWechat() {
    if (!this.data.contact || !this.data.contact.value) {
      return;
    }
    wx.setClipboardData({
      data: this.data.contact.value,
      success: () => wx.showToast({ title: '微信号已复制', icon: 'success' })
    });
  },

  onAgree(e) {
    const id = e.currentTarget.dataset.id;
    wx.showModal({
      title: '同意接单',
      content: '同意后进入平台审核，审核通过志愿者才能看到你的联系方式。',
      success: async (r) => {
        if (!r.confirm) {
          return;
        }
        try {
          await homeFeedingApi.decide(id, { approve: true });
          wx.showToast({ title: '已同意', icon: 'success' });
          this.load();
        } catch (err) {}
      }
    });
  },

  onReject(e) {
    const id = e.currentTarget.dataset.id;
    wx.showModal({
      title: '拒绝申请',
      content: '拒绝后该志愿者将无法再申请你的任何上门喂养订单，确定拒绝吗？',
      confirmColor: '#A8453B',
      success: async (r) => {
        if (!r.confirm) {
          return;
        }
        try {
          await homeFeedingApi.decide(id, { approve: false, reason: '猫主拒绝' });
          wx.showToast({ title: '已拒绝', icon: 'success' });
          this.load();
        } catch (err) {}
      }
    });
  },

  onAdminApprove() {
    const pending = (this.data.order.applications || []).find((a) => a.status === 1);
    if (!pending) {
      return wx.showToast({ title: '未找到待审核申请', icon: 'none' });
    }
    wx.showModal({
      title: '审核通过',
      content: '通过后接单志愿者将看到猫主联系方式，确认通过吗？',
      success: async (r) => {
        if (!r.confirm) {
          return;
        }
        try {
          await homeFeedingApi.adminReview(pending.id, { approve: true, comment: '审核通过' });
          wx.showToast({ title: '已通过', icon: 'success' });
          this.load();
        } catch (err) {}
      }
    });
  },

  onAdminReject() {
    const pending = (this.data.order.applications || []).find((a) => a.status === 1);
    if (!pending) {
      return wx.showToast({ title: '未找到待审核申请', icon: 'none' });
    }
    wx.showModal({
      title: '驳回申请',
      content: '驳回后订单回到待处理，猫主可重新选择。',
      confirmColor: '#A8453B',
      success: async (r) => {
        if (!r.confirm) {
          return;
        }
        try {
          await homeFeedingApi.adminReview(pending.id, { approve: false, comment: '平台驳回' });
          wx.showToast({ title: '已驳回', icon: 'success' });
          this.load();
        } catch (err) {}
      }
    });
  },

  onApply() {
    wx.showModal({
      title: '申请接单',
      content: '申请后猫主会查看你的接单次数、信用与评价，审核通过后方可对接。确定申请吗？',
      success: async (r) => {
        if (!r.confirm) {
          return;
        }
        try {
          await homeFeedingApi.apply(this.data.orderId, { message: '' });
          wx.showToast({ title: '已申请', icon: 'success' });
          this.load();
        } catch (err) {}
      }
    });
  },

  onComplete() {
    wx.showModal({
      title: '完成上门',
      content: '确认已完成本次上门喂养服务？',
      success: async (r) => {
        if (!r.confirm) {
          return;
        }
        try {
          await homeFeedingApi.complete(this.data.orderId);
          wx.showToast({ title: '已完成', icon: 'success' });
          this.load();
        } catch (err) {}
      }
    });
  },

  onFinish() {
    wx.showModal({
      title: '确认完成',
      content: '确认本次上门喂养已完成？完成后猫粮将作为平台服务费。',
      success: async (r) => {
        if (!r.confirm) {
          return;
        }
        try {
          await homeFeedingApi.finish(this.data.orderId);
          wx.showToast({ title: '已确认', icon: 'success' });
          this.load();
        } catch (err) {}
      }
    });
  },

  onCancel() {
    wx.showModal({
      title: '取消订单',
      content: '取消后已冻结的猫粮将全额返还，确定取消吗？',
      confirmColor: '#A8453B',
      success: async (r) => {
        if (!r.confirm) {
          return;
        }
        try {
          await homeFeedingApi.cancel(this.data.orderId);
          wx.showToast({ title: '已取消', icon: 'success' });
          this.load();
        } catch (err) {}
      }
    });
  }
});

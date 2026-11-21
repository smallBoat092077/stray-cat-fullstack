const { volunteerApi } = require('../../utils/api');

const SERVICE_TIME_OPTIONS = ['工作日', '周末', '都可以'];

Page({
  data: {
    realName: '',
    contact: '',
    region: '',
    serviceTimeIndex: 0,
    serviceTimeOptions: SERVICE_TIME_OPTIONS,
    reason: '',
    submitting: false,
    // 已有申请（待审/被拒）时展示状态，避免重复提交
    existing: null,
    statusText: ''
  },

  onLoad() {
    this.loadMyApply();
  },

  async loadMyApply() {
    try {
      const apply = await volunteerApi.myApply();
      if (apply && apply.status === 1) {
        // 已通过：直接提示并回退，不让再提交
        wx.showModal({
          title: '你已是志愿者',
          content: '你的志愿者申请已通过，无需重复提交。',
          showCancel: false,
          success: () => wx.navigateBack()
        });
        return;
      }
      if (apply) {
        this.setData({
          existing: apply,
          statusText: apply.status === 0 ? '审核中' : '未通过',
          // 被拒时用旧信息预填，方便修改后重新申请
          realName: apply.realName || '',
          contact: apply.contact || '',
          region: apply.region || '',
          reason: apply.reason || ''
        });
      }
    } catch (e) {
      // 查不到不影响填写
    }
  },

  onRealNameInput(e) { this.setData({ realName: e.detail.value }); },
  onContactInput(e) { this.setData({ contact: e.detail.value }); },
  onRegionInput(e) { this.setData({ region: e.detail.value }); },
  onReasonInput(e) { this.setData({ reason: e.detail.value }); },
  onServiceTimeChange(e) { this.setData({ serviceTimeIndex: Number(e.detail.value) }); },

  async onSubmit() {
    if (this.data.submitting) return;
    const { realName, contact, region, serviceTimeIndex, serviceTimeOptions, reason, existing } = this.data;

    if (!realName.trim() || !contact.trim() || !reason.trim()) {
      wx.showToast({ title: '请填写姓名、联系方式和申请理由', icon: 'none' });
      return;
    }
    if (existing && existing.status === 0) {
      wx.showToast({ title: '已有申请正在审核中', icon: 'none' });
      return;
    }

    this.setData({ submitting: true });
    wx.showLoading({ title: '提交中...' });
    try {
      await volunteerApi.apply({
        realName: realName.trim(),
        contact: contact.trim(),
        region: region.trim(),
        serviceTime: serviceTimeOptions[serviceTimeIndex],
        reason: reason.trim()
      });
      wx.hideLoading();
      wx.showToast({ title: '申请已提交', icon: 'success' });
      setTimeout(() => wx.navigateBack(), 1500);
    } catch (err) {
      wx.hideLoading();
      wx.showToast({ title: (err && err.message) || '提交失败', icon: 'none' });
    } finally {
      this.setData({ submitting: false });
    }
  }
});

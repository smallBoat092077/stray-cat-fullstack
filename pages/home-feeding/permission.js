const { homeFeedingApi } = require('../../utils/api');

const TRANSPORTS = ['步行', '电动车', '自驾', '公共交通'];

const EMPTY_FORM = {
  serviceRegions: '',
  serviceTime: '',
  catExperience: '',
  visitExperience: '',
  transport: '',
  emergencyPlan: '',
  promise: false
};

function formatTime(iso) {
  if (!iso) {
    return '';
  }
  return String(iso).replace('T', ' ').slice(0, 16);
}

Page({
  data: {
    loaded: false,
    /** notVolunteer / granted / pending / rejected / lowCredit / form */
    state: 'form',
    my: {},
    submitText: '',
    cooldownText: '',
    rejectHint: '',
    transports: TRANSPORTS,
    form: { ...EMPTY_FORM },
    catLen: 0,
    visitLen: 0,
    emergencyLen: 0,
    canSubmit: false,
    submitting: false
  },

  onLoad() {
    this.load();
  },

  onShow() {
    if (this.data.loaded) {
      this.load();
    }
  },

  async load() {
    try {
      const my = (await homeFeedingApi.myPermission()) || {};
      const reason = my.reason || 'OK';
      let state = 'form';
      if (reason === 'NOT_VOLUNTEER') {
        state = 'notVolunteer';
      } else if (reason === 'GRANTED') {
        state = 'granted';
      } else if (reason === 'PENDING') {
        state = 'pending';
      } else if (reason === 'COOLDOWN') {
        state = 'rejected';
      } else if (reason === 'LOW_CREDIT') {
        state = 'lowCredit';
      }

      const latest = my.latestApply || null;
      const cooldownUntil = my.cooldownUntil ? String(my.cooldownUntil).slice(0, 10) : '';
      this.setData({
        loaded: true,
        state,
        my,
        submitText: latest ? formatTime(latest.createdAt) : '',
        cooldownText: cooldownUntil ? `冷却中，${cooldownUntil} 后可申请` : '冷却中',
        // 冷却已过、可重新申请时，仍把上次被拒原因展示在表单顶部
        rejectHint: state === 'form' && latest && latest.status === 2 && latest.reviewComment
          ? latest.reviewComment
          : ''
      });
    } catch (e) {
      this.setData({ loaded: true });
    }
  },

  onInput(e) {
    const key = e.currentTarget.dataset.k;
    const value = e.detail.value;
    const patch = { [`form.${key}`]: value };
    if (key === 'catExperience') {
      patch.catLen = value.length;
    } else if (key === 'visitExperience') {
      patch.visitLen = value.length;
    } else if (key === 'emergencyPlan') {
      patch.emergencyLen = value.length;
    }
    this.setData(patch, () => this.check());
  },

  onTransport(e) {
    this.setData({ 'form.transport': e.currentTarget.dataset.v }, () => this.check());
  },

  togglePromise() {
    this.setData({ 'form.promise': !this.data.form.promise }, () => this.check());
  },

  check() {
    const f = this.data.form;
    const ok = !!(f.serviceRegions.trim()
      && f.serviceTime.trim()
      && f.catExperience.trim()
      && f.emergencyPlan.trim()
      && f.transport
      && f.promise);
    this.setData({ canSubmit: ok });
  },

  async onSubmit() {
    if (this.data.submitting || !this.data.canSubmit) {
      return;
    }
    const f = this.data.form;
    this.setData({ submitting: true });
    try {
      await homeFeedingApi.applyPermission({
        serviceRegions: f.serviceRegions.trim(),
        serviceTime: f.serviceTime.trim(),
        catExperience: f.catExperience.trim(),
        visitExperience: f.visitExperience.trim(),
        transport: f.transport,
        emergencyPlan: f.emergencyPlan.trim(),
        promiseAccepted: true
      });
      wx.showToast({ title: '已提交', icon: 'success' });
      this.setData({ form: { ...EMPTY_FORM }, catLen: 0, visitLen: 0, emergencyLen: 0, canSubmit: false });
      this.load();
    } catch (e) {
      // 错误提示由 request 统一处理；冷却/重复提交后端会返回具体文案
    } finally {
      this.setData({ submitting: false });
    }
  },

  onWithdraw() {
    wx.showModal({
      title: '撤回申请',
      content: '撤回后可以重新提交，确定撤回吗？',
      success: async (r) => {
        if (!r.confirm) {
          return;
        }
        try {
          await homeFeedingApi.withdrawPermission();
          wx.showToast({ title: '已撤回', icon: 'success' });
          this.load();
        } catch (e) {
          // 统一提示
        }
      }
    });
  },

  goVolunteer() {
    wx.navigateTo({ url: '/pages/volunteer/apply' });
  },

  goList() {
    wx.redirectTo({ url: '/pages/home-feeding/list' });
  }
});

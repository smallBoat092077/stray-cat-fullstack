const { aboutApi } = require('../../utils/api.js');
const { navigateToPage } = require('../../utils/navigate.js');

// 后端配置异常时的兜底：与「关于我们」页保持同一联系方式口径
const FALLBACK = {
  phone: '17671710525',
  email: '1343076057@qq.com'
};

Page({
  data: {
    phone: FALLBACK.phone,
    email: FALLBACK.email,
    contactTip: '如需交流互助或获取资料，欢迎在工作时间（9:00–21:00）与我们联系。'
  },

  onLoad() {
    this.loadContact();
  },

  loadContact() {
    aboutApi.getAbout().then((res) => {
      if (!res) return;
      this.setData({
        phone: res.phone || FALLBACK.phone,
        email: res.email || FALLBACK.email
      });
    }).catch(() => {
      // 拉取失败保持兜底联系方式，页面不白屏、不打扰用户
    });
  },

  goAdoption() {
    navigateToPage('/pages/adoption/list');
  },

  goFeeding() {
    navigateToPage('/pages/feeding/list');
  },

  goWiki() {
    navigateToPage('/pages/wiki/index');
  },

  callAdmin() {
    const phone = this.data.phone;
    if (!phone) return;
    wx.makePhoneCall({ phoneNumber: phone });
  },

  copyEmail() {
    const email = this.data.email;
    if (!email) return;
    wx.setClipboardData({
      data: email,
      success: () => wx.showToast({ title: '邮箱已复制', icon: 'success' })
    });
  }
});

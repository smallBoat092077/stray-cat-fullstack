const { aboutApi } = require('../../utils/api');
const singlePage = require('../../utils/single-page');

// 客服微信号：固定值，前端展示（不进 app_about 表，避免改数据库/后端）。
// 如需更换，改这里并重传体验版即可。
const CONTACT_WECHAT = 'ice_plmm';

// 数据集署名（CC BY-SA 4.0 合规，A 路线：署名 + 相同方式共享）。
// 外观品种推测所用数据集来自 Kaggle 开源社区，按许可要求在此署名。
const DATASET_CREDIT = '外观品种推测功能所用的猫品种图片数据集 CatBreedsRefined v2 来自 Kaggle 开源社区（作者 doctrinek），依据 CC BY-SA 4.0 许可使用；基于该数据集训练的识别模型同样遵循此许可。感谢开源社区的共享。';

// 后端配置异常时的兜底展示，保证页面永远有内容
const FALLBACK = {
  appName: '猫遇猫舍',
  version: 'v1.1.0',
  slogan: '遇一只猫 · 安一个家',
  mottoMain: '让领养代替购买\n爱不流浪',
  mottoSub: '遇一只猫，安一个家',
  phone: '17671710525',
  email: '1343076057@qq.com',
  contactTip: '如有领养咨询、流浪猫求助或合作意向，欢迎在工作时间（9:00–21:00）与我们联系。',
  copyright: '猫遇猫舍 · 用心善待每一只小猫\n© 2026 CatMeet Cattery'
};

const share = require('../../utils/share');

Page({
  onShareTimeline: share.timeline({
      title: '猫遇猫舍 · 关于我们',
      cover: '/images/share-cover-square.png'
    }),
  onShareAppMessage: share.appMessage({
    title: '猫遇猫舍 · 关于我们',
    path: '/pages/about/index'
  }),

  data: {
    singlePage: false,
    wechat: CONTACT_WECHAT,
    datasetCredit: DATASET_CREDIT,
    about: FALLBACK,
    mottoLines: FALLBACK.mottoMain.split('\n'),
    copyrightLines: FALLBACK.copyright.split('\n')
  },

  onLoad() {
    this.setData({ singlePage: singlePage.isSinglePage() });
    this.loadAbout();
  },

  loadAbout() {
    aboutApi.getAbout().then((res) => {
      const about = res && res.appName ? res : FALLBACK;
      this.setData({
        about,
        mottoLines: String(about.mottoMain || '').split('\n').filter(Boolean),
        copyrightLines: String(about.copyright || '').split('\n').filter(Boolean)
      });
    }).catch(() => {
      // 拉取失败保持兜底内容，不打扰用户
    });
  },

  callAdmin() {
    const phone = this.data.about.phone;
    if (!phone) {
      return;
    }
    wx.makePhoneCall({ phoneNumber: phone });
  },

  copyEmail() {
    const email = this.data.about.email;
    if (!email) {
      return;
    }
    wx.setClipboardData({
      data: email,
      success: () => {
        wx.showToast({ title: '邮箱已复制', icon: 'success' });
      }
    });
  },

  copyWechat() {
    const wechat = this.data.wechat;
    if (!wechat) {
      return;
    }
    wx.setClipboardData({
      data: wechat,
      success: () => {
        wx.showToast({ title: '微信号已复制', icon: 'success' });
      }
    });
  }
});

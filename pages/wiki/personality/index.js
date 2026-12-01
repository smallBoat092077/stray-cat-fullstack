const share = require('../../../utils/share');

Page({
  onShareAppMessage: share.appMessage({
    title: '测测你是哪种养猫人格 · 猫遇猫舍',
    path: '/pages/wiki/personality/index'
  }),

  data: {
    // 保持神秘：只显示 8 张待解锁问号卡，不请求 /types、不剧透人格名称与品种
    mysteryTypes: [1, 2, 3, 4, 5, 6, 7, 8]
  },

  startQuiz() {
    wx.navigateTo({ url: '/pages/wiki/personality/quiz' });
  }
});

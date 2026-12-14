const share = require('../../../utils/share');
const singlePage = require('../../../utils/single-page');

Page({
  onShareAppMessage: share.appMessage({
    title: '测测你是哪种养猫人格 · 猫遇猫舍',
    path: '/pages/wiki/personality/index'
  }),

  onShareTimeline: share.timeline({
    title: '测测你是哪种养猫人格',
    cover: '/images/share-cover-square.png'
  }),

  data: {
    singlePage: false,
    // 保持神秘：只显示 8 张待解锁问号卡，不请求 /types、不剧透人格名称与品种
    mysteryTypes: [1, 2, 3, 4, 5, 6, 7, 8]
  },

  onLoad() {
    this.setData({ singlePage: singlePage.isSinglePage() });
  },

  startQuiz() {
    wx.navigateTo({ url: '/pages/wiki/personality/quiz' });
  }
});

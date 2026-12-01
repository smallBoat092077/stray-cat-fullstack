const { wikiApi, personalityApi } = require('../../utils/api.js');

function decorate(item) {
  return {
    ...item,
    createdText: String(item.createdAt || '').replace('T', ' ').slice(0, 16),
    score: item.score != null ? item.score : 0
  };
}

function parseMaybeJson(v) {
  if (v && typeof v === 'object') return v;
  if (typeof v === 'string' && v) {
    try {
      return JSON.parse(v);
    } catch (e) {
      return null;
    }
  }
  return null;
}

function decoratePersonality(item) {
  return {
    ...item,
    createdText: String(item.createdAt || '').replace('T', ' ').slice(0, 16),
    matchPercent: Number(item.matchPercent) || 0,
    name: item.name || '神秘养猫人',
    breed: item.breed || ''
  };
}

Page({
  data: {
    activeTab: 'knowledge',
    list: [],
    personalityList: [],
    loading: true,
    error: false,
    needLogin: false
  },

  onShow() {
    const app = getApp();
    if (!app.globalData.token || !app.globalData.userInfo) {
      this.setData({ needLogin: true, loading: false });
      return;
    }
    this.setData({ needLogin: false });
    this.loadList();
  },

  onPullDownRefresh() {
    this.loadList().then(() => wx.stopPullDownRefresh());
  },

  onTabChange(e) {
    const tab = e.currentTarget.dataset.tab;
    if (!tab || tab === this.data.activeTab) return;
    this.setData({ activeTab: tab, loading: true, error: false });
    if (!this.data.needLogin) this.loadList();
  },

  loadList() {
    return this.data.activeTab === 'personality' ? this.loadPersonalityList() : this.loadKnowledgeList();
  },

  async loadKnowledgeList() {
    this.setData({ loading: true, error: false });
    try {
      const res = await wikiApi.myQuiz();
      const rows = Array.isArray(res) ? res : ((res && res.records) || []);
      this.setData({ list: rows.map(decorate), loading: false, error: false });
    } catch (err) {
      this.setData({ loading: false, error: true });
    }
  },

  async loadPersonalityList() {
    this.setData({ loading: true, error: false });
    try {
      const res = await personalityApi.my();
      const rows = Array.isArray(res) ? res : ((res && res.records) || []);
      this.setData({ personalityList: rows.map(decoratePersonality), loading: false, error: false });
    } catch (err) {
      this.setData({ loading: false, error: true });
    }
  },

  onRetry() {
    this.loadList();
  },

  onItemTap(e) {
    const index = Number(e.currentTarget.dataset.index);
    if (this.data.activeTab === 'personality') {
      const item = this.data.personalityList[index];
      if (!item) return;
      // 后端 /my 已返回完整人格卡字段；这里仍做兜底，兼容旧数据缺字段的情况
      const result = {
        typeCode: item.typeCode,
        name: item.name || '神秘养猫人',
        enName: item.enName || '',
        breed: item.breed || '',
        breedDesc: item.breedDesc || '',
        matchPercent: item.matchPercent,
        scores: item.scores || parseMaybeJson(item.scoresJson) || {},
        tags: item.tags || [],
        readings: item.readings || [],
        recommendArticles: item.recommendArticles || [],
        oneLiner: item.oneLiner || '',
        survivalTip: item.survivalTip || '',
        color: item.color || '#7B5EA7',
        coverUrl: item.coverUrl || ''
      };
      try {
        wx.setStorageSync('personalityResult', result);
      } catch (err) {}
      try {
        const app = getApp();
        if (app && app.globalData) app.globalData.personalityResult = result;
      } catch (err) {}
      wx.navigateTo({ url: '/pages/wiki/personality/result' });
      return;
    }
    const item = this.data.list[index];
    if (!item) return;
    // 知识测评结果页从本地缓存读取，点历史记录时先写入缓存再跳转
    try {
      wx.setStorageSync('wikiQuizResult', item);
    } catch (err) {}
    wx.navigateTo({ url: '/pages/wiki/result' });
  },

  goLogin() {
    wx.navigateTo({ url: '/pages/login/index' });
  },

  goQuiz() {
    wx.navigateTo({ url: '/pages/wiki/quiz' });
  },

  goPersonality() {
    wx.navigateTo({ url: '/pages/wiki/personality/index' });
  }
});

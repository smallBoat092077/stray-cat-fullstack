const { personalityApi } = require('../../../utils/api.js');

const DRAFT_KEY = 'personalityDraft';
const RECENT_KEY = 'personalityRecentQuestions';
const MAX_RECENT_IDS = 36; // 最近 3 次 × 12 题
const LETTERS = ['A', 'B', 'C', 'D', 'E', 'F'];

function readStorage(key) {
  try {
    return wx.getStorageSync(key);
  } catch (e) {
    return null;
  }
}

function writeStorage(key, value) {
  try {
    wx.setStorageSync(key, value);
  } catch (e) {}
}

function removeStorage(key) {
  try {
    wx.removeStorageSync(key);
  } catch (e) {}
}

Page({
  data: {
    questions: [],
    current: 0,
    answers: {}, // questionId -> optionIndex
    currentSceneTag: '',
    progressWidth: '0%',
    loading: true,
    error: false,
    submitting: false
  },

  onLoad() {
    this.startTime = Date.now();
    this.durations = {}; // questionId -> 累计查看时长 ms（防敷衍）
    this.activeId = null;
    this.activeFrom = 0;
    this.loadQuestions();
  },

  async loadQuestions() {
    this.setData({ loading: true, error: false });
    try {
      // 最近 3 次题目 ID 逗号拼接，服务端据此排除，做到「次次不重样」
      const recent = readStorage(RECENT_KEY);
      const excludeIds = Array.isArray(recent) ? recent.slice(-MAX_RECENT_IDS) : [];
      const res = await personalityApi.questions(12, excludeIds.join(','));
      let questions = Array.isArray(res) ? res : ((res && res.questions) || []);
      questions = questions.map((q) => ({
        ...q,
        options: (q.options || []).map((opt, oi) => {
          const text = typeof opt === 'string' ? opt : (opt && (opt.label || opt.text)) || '';
          return { letter: LETTERS[oi] || String(oi + 1), text };
        })
      }));
      if (questions.length === 0) {
        this.setData({ questions: [], loading: false, error: false });
        return;
      }
      // 本地草稿按 questionId 还原，题目顺序变化也不影响
      const draft = readStorage(DRAFT_KEY) || {};
      this.durations = {};
      this.activeId = null;
      this.setData({
        questions,
        answers: typeof draft === 'object' && draft ? draft : {},
        loading: false,
        error: false
      }, () => this.syncCurrent());
    } catch (e) {
      this.setData({ loading: false, error: true });
    }
  },

  onRetry() {
    this.loadQuestions();
  },

  // 切换题目时把上一题的查看时长结算掉
  closeActive() {
    if (this.activeId != null) {
      const now = Date.now();
      this.durations[this.activeId] = (this.durations[this.activeId] || 0) + Math.max(0, now - this.activeFrom);
      this.activeId = null;
    }
  },

  syncCurrent() {
    this.closeActive();
    const q = this.data.questions[this.data.current];
    const total = this.data.questions.length || 1;
    this.setData({
      currentSceneTag: (q && q.sceneTag) || '养猫日常',
      progressWidth: `${Math.round(((this.data.current + 1) / total) * 100)}%`
    }, () => {
      this.activeId = q ? q.id : null;
      this.activeFrom = Date.now();
    });
  },

  onSelect(e) {
    const index = Number(e.currentTarget.dataset.index);
    const q = this.data.questions[this.data.current];
    if (!q) return;
    const answers = Object.assign({}, this.data.answers);
    answers[q.id] = index;
    this.setData({ answers });
    writeStorage(DRAFT_KEY, answers);
  },

  onPrev() {
    if (this.data.current > 0) {
      this.setData({ current: this.data.current - 1 }, () => this.syncCurrent());
    }
  },

  onNext() {
    if (this.data.current < this.data.questions.length - 1) {
      this.setData({ current: this.data.current + 1 }, () => this.syncCurrent());
    } else {
      this.submit();
    }
  },

  // 弹窗提示后回到第一题重新浏览，让每题重新累计作答时长
  resetForReanswer() {
    this.durations = {};
    this.activeId = null;
    this.setData({ current: 0 }, () => this.syncCurrent());
  },

  async submit() {
    if (this.data.submitting) return;
    const questions = this.data.questions;
    const answersMap = this.data.answers;
    const missingIndex = questions.findIndex((q) => answersMap[q.id] === undefined);
    if (missingIndex >= 0) {
      wx.showToast({ title: '还有题目未作答', icon: 'none' });
      this.setData({ current: missingIndex }, () => this.syncCurrent());
      return;
    }

    this.closeActive();
    const minMs = questions.reduce((min, q) => Math.min(min, this.durations[q.id] || 0), Infinity);
    if (minMs < 300) {
      wx.showModal({
        title: '作答过快',
        content: '有题目作答时间不足 0.3 秒，请认真思考后再提交。',
        confirmText: '继续作答',
        showCancel: false,
        success: () => this.resetForReanswer()
      });
      return;
    }
    const totalMs = Date.now() - this.startTime;
    if (totalMs < 30000) {
      wx.showModal({
        title: '作答时间太短',
        content: '本次测试用时不足 30 秒，请认真作答后再提交。',
        confirmText: '继续作答',
        showCancel: false,
        success: () => {
          this.startTime = Date.now();
          this.resetForReanswer();
        }
      });
      return;
    }

    this.setData({ submitting: true });
    try {
      const answers = questions.map((q) => ({ questionId: q.id, optionIndex: answersMap[q.id] }));
      const result = await personalityApi.submit(answers, Date.now() - this.startTime);
      // 缓存结果供结果页读取；storage 失败时保留内存兜底
      writeStorage('personalityResult', result);
      try {
        const app = getApp();
        if (app && app.globalData) app.globalData.personalityResult = result;
      } catch (e) {}
      // 提交成功后把本轮题目 ID 追加进近期列表，只保留最近 3 次
      try {
        const recent = readStorage(RECENT_KEY);
        const ids = Array.isArray(recent) ? recent : [];
        writeStorage(RECENT_KEY, ids.concat(questions.map((q) => q.id)).slice(-MAX_RECENT_IDS));
      } catch (e) {}
      removeStorage(DRAFT_KEY);
      wx.redirectTo({ url: '/pages/wiki/personality/result' });
    } catch (e) {
      wx.showToast({ title: (e && e.message) || '提交失败，请重试', icon: 'none' });
    } finally {
      this.setData({ submitting: false });
    }
  }
});

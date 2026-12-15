const { feedingApi } = require('../../utils/api');
const { TASK_TYPE_MAP, TASK_STATUS_MAP } = require('../../utils/constants');
const { volunteerLine, prettyTime } = require('../../utils/format');

const share = require('../../utils/share');

Page({
  onShareAppMessage: share.appMessage({
    title: '猫遇猫舍 · 猫咪投喂任务，一起喂流浪猫',
    path: '/pages/feeding/list'
  }),

  data: {
    taskList: [],
    currentStatus: '',
    onlyMine: false,
    searchKeyword: '',
    pageNum: 1,
    pageSize: 10,
    totalPages: 1,
    total: 0,
    loading: false,
    // 区域过滤（区域划分需求 R4/D7：按猫的归属区域），空对象 = 全部口径
    regionFilter: {},
    regionHasFilter: false,
    regionLabel: '',
    // 接单角色门槛：role>=1 志愿者。每次进入页面从服务端刷新，避免本地缓存的角色滞后
    isLoggedIn: false,
    canAccept: false,
    currentUserId: null
  },

  onLoad() {
    this.loadTasks();
  },

  // 角色可能被管理员调整（志愿者审核通过/撤销），以服务端 /user/current 为准
  async onShow() {
    const app = getApp();
    const isLoggedIn = !!(app.globalData.token && app.globalData.userInfo);
    let role = 0;
    let currentUserId = null;
    if (isLoggedIn) {
      try {
        const user = await app.refreshUserInfo();
        role = Number(user && user.role) || 0;
        currentUserId = user && user.id;
      } catch (err) {
        // 拉取失败沿用本地缓存，不阻塞列表展示（接口层 @RequireRole(1) 仍会兜底拦截）
        role = Number(app.globalData.userInfo && app.globalData.userInfo.role) || 0;
        currentUserId = app.globalData.userInfo && app.globalData.userInfo.id;
      }
    }
    this.setData({
      isLoggedIn,
      canAccept: role >= 1,
      currentUserId,
      taskList: this.decorateTasks(this.data.taskList)
    });
  },

  // 统一计算列表项的展示字段，包括接单按钮是否可见
  decorateTasks(tasks) {
    const canAccept = this.data.canAccept;
    const me = this.data.currentUserId;
    return (tasks || []).map(task => {
      const isMine = !!(me && task.sponsorId === me);
      return {
        ...task,
        taskTypeText: TASK_TYPE_MAP[task.taskType] || '投喂',
        statusText: TASK_STATUS_MAP[task.status]?.text || '未知',
        statusClass: TASK_STATUS_MAP[task.status]?.class || 'info',
        createdText: prettyTime(task.createdAt),
        volunteerText: volunteerLine(task),
        // 待接单项的按钮状态，统一在 JS 算好，避免模板里 null===null 误判
        isMine: task.status === 0 && isMine,
        canAcceptThis: task.status === 0 && canAccept && !isMine,
        needApply: task.status === 0 && !canAccept && !isMine
      };
    });
  },

  onPullDownRefresh() {
    this.setData({ pageNum: 1, totalPages: 1, taskList: [], searchKeyword: '' });
    this.loadTasks().then(() => wx.stopPullDownRefresh());
  },

  // 页码翻页：每次固定请求 pageSize 条，不累积
  onPagerChange(e) {
    const page = (e.detail && e.detail.page) || 1;
    if (page === this.data.pageNum || this.data.loading) return;
    this.loadTasks(page);
    wx.pageScrollTo({ scrollTop: 0, duration: 200 });
  },

  async loadTasks(page) {
    const targetPage = page || this.data.pageNum || 1;
    this.setData({ loading: true });
    try {
      const params = { pageNum: targetPage, pageSize: this.data.pageSize };
      if (this.data.currentStatus !== '') {
        params.status = this.data.currentStatus;
      }
      if (this.data.onlyMine) {
        params.mine = true;
      }
      if (this.data.searchKeyword) {
        params.keyword = this.data.searchKeyword;
      }
      // 区域过滤（区域划分需求 R4/D7）：后端口径为区 > 市 > 省，不带 = 全部
      const rf = this.data.regionFilter || {};
      if (rf.districtCode) params.districtCode = rf.districtCode;
      else if (rf.cityCode) params.cityCode = rf.cityCode;
      else if (rf.provinceCode) params.provinceCode = rf.provinceCode;
      const result = await feedingApi.getTaskList(params);
      const tasks = this.decorateTasks(result.records);
      this.setData({
        taskList: tasks,
        pageNum: targetPage,
        totalPages: result.pages || 1,
        total: result.total || 0
      });
    } catch (err) {
      console.error('加载任务失败:', err);
    } finally {
      this.setData({ loading: false });
    }
  },

  onFilter(e) {
    const status = e.currentTarget.dataset.status;
    this.setData({ currentStatus: status, pageNum: 1, totalPages: 1, taskList: [] });
    this.loadTasks();
  },

  // 区域筛选变化（区域划分需求 R4）：重置分页重查
  onRegionChange(e) {
    const d = e.detail || {};
    const hasFilter = !!(d.provinceCode || d.cityCode || d.districtCode);
    this.setData({
      regionFilter: d,
      regionHasFilter: hasFilter,
      regionLabel: hasFilter ? (d.label || '') : '',
      pageNum: 1,
      totalPages: 1,
      taskList: []
    });
    this.loadTasks();
  },

  // 空态「看看全市的猫」：调用组件提升到市级重查（不覆盖手选记忆）
  onViewCity() {
    const picker = this.selectComponent('#regionPicker');
    if (picker) {
      picker.switchToCity();
    }
  },

  onToggleMine() {
    const app = getApp();
    if (!app.globalData.userInfo) {
      wx.showToast({ title: '请先登录', icon: 'none' });
      return;
    }
    this.setData({ onlyMine: !this.data.onlyMine, pageNum: 1, totalPages: 1, taskList: [] });
    this.loadTasks();
  },

  onSearchInput(e) {
    const keyword = e.detail.value.trim();
    clearTimeout(this._searchTimer);
    this._searchTimer = setTimeout(() => this.performSearch(keyword), 350);
  },

  onSearchConfirm(e) {
    this.performSearch(e.detail.value.trim());
  },

  onSearchClear() {
    this.setData({ searchKeyword: '' });
    this.performSearch('');
  },

  performSearch(keyword) {
    this.setData({ searchKeyword: keyword, pageNum: 1, totalPages: 1, taskList: [] });
    this.loadTasks();
  },

  async onAccept(e) {
    const taskId = e.currentTarget.dataset.id;
    const app = getApp();
    if (!app.globalData.userInfo) {
      wx.showToast({ title: '请先登录', icon: 'none' });
      return;
    }
    // 前端即时校验，最终以服务端 @RequireRole(1) 为准
    if (!this.data.canAccept) {
      wx.showModal({
        title: '需要志愿者身份',
        content: '接单需要先成为志愿者，申请通过后即可参与投喂。',
        confirmText: '去申请',
        cancelText: '取消',
        success: (res) => {
          if (res.confirm) wx.navigateTo({ url: '/pages/volunteer/apply' });
        }
      });
      return;
    }
    const task = (this.data.taskList || []).find(t => t.id === taskId);
    if (task && this.data.currentUserId && task.sponsorId === this.data.currentUserId) {
      wx.showToast({ title: '不能接自己发起的任务', icon: 'none' });
      return;
    }
    try {
      await feedingApi.acceptTask(taskId);
      wx.showToast({ title: '接单成功', icon: 'success' });
      this.setData({ pageNum: 1, totalPages: 1, taskList: [] });
      this.loadTasks();
    } catch (err) {
      wx.showToast({ title: err.message || '接单失败', icon: 'none' });
    }
  },

  goToDetail(e) {
    const id = e.currentTarget.dataset.id;
    wx.navigateTo({ url: `/pages/feeding/detail?id=${id}` });
  }
});

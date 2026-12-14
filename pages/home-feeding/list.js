const { homeFeedingApi } = require('../../utils/api');
const location = require('../../utils/location');
const { distanceMeters, formatDistance } = require('../../utils/distance');
const share = require('../../utils/share');

const EMPTY_TEXT = {
  mine: '还没有发布过上门喂养订单',
  available: '暂时没有可接的订单',
  applied: '还没有申请记录'
};

Page({
  data: {
    tab: 'mine',
    list: [],
    pageNum: 1,
    pageSize: 10,
    hasMore: true,
    loading: false,
    loaded: false,
    emptyText: EMPTY_TEXT.mine,
    // 接单权限状态：只在「可接单」tab 用，用于顶部横幅与申请拦截
    permission: null,
    permTitle: '',
    permDesc: '',
    // 区域筛选（仅可接单用）：区域组件会回传省/市/区编码与展示文案
    regionFilter: null
  },

  onShareAppMessage: share.appMessage({
    title: '猫遇猫舍 · 上门喂养与猫咪投喂互助',
    path: '/pages/home-feeding/list'
  }),

  async onShow() {
    await this.loadPermission();
    this.reload();
  },

  onPullDownRefresh() {
    Promise.resolve()
      .then(() => this.loadPermission())
      .then(() => this.reload())
      .then(() => wx.stopPullDownRefresh());
  },

  async loadPermission() {
    try {
      const permission = await homeFeedingApi.myPermission();
      this.setData({ permission, ...this.permText(permission) });
    } catch (e) {
      // 未登录等情况下静默，由列表请求统一提示
    }
  },

  permText(p) {
    if (!p || p.canHomeFeeding) {
      return { permTitle: '', permDesc: '' };
    }
    const reason = p.reason;
    if (reason === 'NOT_VOLUNTEER') {
      return { permTitle: '先成为志愿者才能申请接单权限', permDesc: '点此完成志愿者申请' };
    }
    if (reason === 'PENDING') {
      return { permTitle: '接单权限申请审核中', permDesc: '预计 1–3 个工作日出结果，点此查看' };
    }
    if (reason === 'COOLDOWN') {
      return { permTitle: '上次申请未通过', permDesc: p.reasonText || '点此查看' };
    }
    if (reason === 'LOW_CREDIT') {
      return { permTitle: '信用分不足，暂不能申请', permDesc: p.reasonText || '点此查看' };
    }
    return { permTitle: '你还没有接单权限', permDesc: '点此申请，通过后即可申请猫主订单' };
  },

  onReachBottom() {
    if (this.data.hasMore && !this.data.loading) {
      this.loadMore();
    }
  },

  async switchTab(e) {
    const tab = e.currentTarget.dataset.tab;
    if (tab === this.data.tab) {
      return;
    }
    this.setData({ tab, emptyText: EMPTY_TEXT[tab] });
    if (tab === 'available') {
      await this.loadPermission();
    }
    this.reload();
  },

  reload() {
    this.setData({ list: [], pageNum: 1, hasMore: true, loaded: false });
    return this.loadMore();
  },

  async loadMore() {
    if (this.data.loading) {
      return;
    }
    const { tab, pageNum, pageSize, permission } = this.data;
    // 无接单权限时不打接口，直接展示顶部引导横幅，避免 403 弹窗
    if (tab === 'available' && permission && !permission.canHomeFeeding) {
      this.setData({ list: [], loaded: true, hasMore: false });
      return;
    }
    this.setData({ loading: true });
    try {
      let res;
      if (tab === 'mine') {
        res = await homeFeedingApi.myOrders({ pageNum, pageSize });
      } else if (tab === 'available') {
        res = await homeFeedingApi.available(Object.assign({ pageNum, pageSize }, this.regionParams()));
      } else {
        res = await homeFeedingApi.applied({ pageNum, pageSize });
      }
      const records = (res && res.records) || [];
      const total = (res && res.total) || 0;
      const list = pageNum === 1 ? records : this.data.list.concat(records);
      const emptyText = (tab === 'available' && this.regionParams().districtCode)
        ? '这个区暂时没有可接订单，点上方切换区域看看'
        : EMPTY_TEXT[tab];
      this.setData({
        list,
        emptyText,
        pageNum: pageNum + 1,
        hasMore: list.length < total,
        loaded: true
      });
      if (tab === 'available' && list.length) {
        this.fillDistance();
      }
    } catch (e) {
      this.setData({ loaded: true });
      // 可接单页未开通权限时给出明确提示，其余错误由 request 统一处理
      const msg = (e && (e.message || e.errMsg)) || '';
      if (tab === 'available' && /权限/.test(msg)) {
        wx.showModal({
          title: '暂未开通',
          content: '上门接单需平台授予权限，请联系管理员开通后再试。',
          showCancel: false
        });
      }
    } finally {
      this.setData({ loading: false });
    }
  },

  goDetail(e) {
    const id = e.currentTarget.dataset.id;
    wx.navigateTo({ url: `/pages/home-feeding/detail?id=${id}` });
  },

  /** 只把非空编码带上，全空即不过滤 */
  regionParams() {
    const f = this.data.regionFilter || {};
    const params = {};
    if (f.provinceCode) {
      params.provinceCode = f.provinceCode;
    }
    if (f.cityCode) {
      params.cityCode = f.cityCode;
    }
    if (f.districtCode) {
      params.districtCode = f.districtCode;
    }
    return params;
  },

  onRegionChange(e) {
    const d = (e && e.detail) || {};
    const prev = this.data.regionFilter || {};
    const same = (d.provinceCode || '') === (prev.provinceCode || '')
      && (d.cityCode || '') === (prev.cityCode || '')
      && (d.districtCode || '') === (prev.districtCode || '');
    this.setData({ regionFilter: d });
    // 组件挂载时会回传一次（记忆/静默定位），此时首屏请求还没发，交给 loadMore 用；
    // 只有用户真正改了区域才重查，避免重复请求
    if (!same && this.data.tab === 'available' && this.data.loaded) {
      this.reload();
    }
  },

  /**
   * 给可接单列表补「距你多远」。
   * 静默定位，失败不弹窗也不阻断列表；成功后缓存坐标，翻页复用不再重复定位。
   */
  async fillDistance() {
    const here = await this.ensureHere();
    if (!here) {
      return;
    }
    const list = this.data.list.map((item) => {
      if (!item.latitude || !item.longitude) {
        return item;
      }
      const meters = distanceMeters(here.latitude, here.longitude,
        Number(item.latitude), Number(item.longitude));
      return Object.assign({}, item, { distanceText: formatDistance(meters) });
    });
    this.setData({ list });
  },

  async ensureHere() {
    if (this.here) {
      return this.here;
    }
    if (this.hereFailed) {
      return null;
    }
    try {
      this.here = await location.getCurrentLocation({ autoPrompt: false });
      return this.here;
    } catch (e) {
      // 用户没同意隐私授权/没开定位：列表照常展示，不打扰
      this.hereFailed = true;
      return null;
    }
  },

  goPublish() {
    wx.navigateTo({ url: '/pages/home-feeding/publish' });
  },

  goPermission() {
    wx.navigateTo({ url: '/pages/home-feeding/permission' });
  },

  async onApply(e) {
    const p = this.data.permission;
    if (p && !p.canHomeFeeding) {
      wx.showModal({
        title: '需要接单权限',
        content: p.reason === 'NOT_VOLUNTEER'
          ? '上门接单只对已通过审核的志愿者开放，先去申请志愿者吧。'
          : '申请上门接单需要平台审核通过，现在去申请吗？',
        confirmText: '去申请',
        success: (r) => {
          if (r.confirm) {
            this.goPermission();
          }
        }
      });
      return;
    }
    const id = e.currentTarget.dataset.id;
    const item = this.data.list.find((x) => String(x.id) === String(id));
    if (item && item.appliedByMe) {
      return wx.showToast({ title: '已申请，等待猫主处理', icon: 'none' });
    }
    wx.showModal({
      title: '申请接单',
      content: '申请后猫主会查看你的接单次数、信用与评价，审核通过后方可对接。确定申请吗？',
      success: async (r) => {
        if (!r.confirm) {
          return;
        }
        try {
          await homeFeedingApi.apply(id, { message: '' });
          wx.showToast({ title: '已申请', icon: 'success' });
          this.reload();
        } catch (err) {
          // 统一错误提示
        }
      }
    });
  }
});

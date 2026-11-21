/**
 * 开机页（仅首次进入出现）。
 *
 * 目标：第一次进小程序就把「隐私指引同意 + 定位授权」引导做完，
 * 之后再冷启动不再出现本页，也不重复弹授权。
 *
 * 三个出口，都会落 storage 标记 locationOnboarded = true：
 * 1. 同意并开启定位：官方 agreePrivacyAuthorization 按钮同意隐私指引后取坐标，
 *    写入 lastLocation 缓存（与地图页同一个 key，首页地图可直接用旧坐标直出）；
 * 2. 暂不允许，先逛逛：不打扰，地图页保留现有补授权卡片兜底；
 * 3. 已引导过：onLoad 直接静默跳转，本页不渲染，体感无开机页。
 *
 * 分享卡片 / 小程序码直达内页时，app.js onLaunch 会先进本页（redirect 参数
 * 带原目标），引导完成后回到原目标页，不丢失落地上下文。
 */
const { getCurrentLocation, requestPrivacyConsent, describeError } = require('../../utils/location.js');

const ONBOARD_KEY = 'locationOnboarded';
// 与 pages/index/index.js 地图页共用的坐标缓存 key
const LOCATION_CACHE_KEY = 'lastLocation';

Page({
  data: {
    // true 时页面只渲染空壳（已引导过的回访，即将跳走），避免一闪而过看到内容
    passthrough: false,
    locating: false
  },

  onLoad(options) {
    this._redirect = '';
    try {
      const raw = (options && options.redirect) || '';
      // 只放行站内路径，防外链注入
      if (raw && decodeURIComponent(raw).indexOf('/pages/') === 0) {
        this._redirect = decodeURIComponent(raw);
      }
    } catch (e) {
      this._redirect = '';
    }
    if (wx.getStorageSync(ONBOARD_KEY)) {
      // 已引导过：本轮生命周期内只跳一次
      this.setData({ passthrough: true });
      setTimeout(() => this.finish(), 0);
    }
  },

  // 引导完成，回原目标页（分享/码进入）或首页
  finish() {
    if (this._finished) {
      return;
    }
    this._finished = true;
    const target = this._redirect || '/pages/home/index';
    wx.reLaunch({
      url: target,
      fail: () => wx.reLaunch({ url: '/pages/home/index' })
    });
  },

  markOnboarded() {
    try {
      wx.setStorageSync(ONBOARD_KEY, Date.now());
    } catch (e) { /* 存不进去也只是下次再引导一次 */ }
  },

  // ---- 主按钮：同意并开启定位 ----
  // button open-type="agreePrivacyAuthorization" 的 agree 事件（新基础库）
  onPrivacyAgree() {
    if (this._agreedAt && Date.now() - this._agreedAt < 2000) {
      return; // bindtap 兜底路径已处理，防重复
    }
    this._agreedAt = Date.now();
    this.startLocate();
  },

  // button 同时挂 bindtap：老基础库不支持 open-type 时 agree 事件不来，700ms 后走主动弹隐私窗
  onAgreeTap() {
    setTimeout(() => {
      if (this._agreedAt && Date.now() - this._agreedAt < 2000) {
        return;
      }
      this._agreedAt = Date.now();
      requestPrivacyConsent()
        .then(() => this.startLocate())
        .catch((e) => {
          const em = (e && e.errMsg) || '';
          if (/timeout/i.test(em)) {
            wx.showModal({
              title: '隐私弹窗未显示',
              content: '可以稍后退出重进再试，或先逛逛小程序。',
              confirmText: '先逛逛',
              cancelText: '重试',
              success: (r) => {
                if (r.confirm) {
                  this.markOnboarded();
                  this.finish();
                }
              }
            });
            return;
          }
          wx.showToast({ title: '未同意隐私指引', icon: 'none', duration: 2500 });
        });
    }, 700);
  },

  startLocate() {
    if (this.data.locating) {
      return;
    }
    // 标记在点击时就落库：无论定位成败，本次安装不再重复引导
    this.markOnboarded();
    this.setData({ locating: true });
    // 刚在官方按钮里完成同意，跳过隐私检查直接定位（与地图页同口径）
    getCurrentLocation({ skipPrivacyCheck: true, autoPrompt: false })
      .then((res) => {
        try {
          wx.setStorageSync(LOCATION_CACHE_KEY, {
            latitude: res.latitude,
            longitude: res.longitude,
            ts: Date.now()
          });
        } catch (e) { /* 缓存失败不阻断 */ }
        this.setData({ locating: false });
        wx.showToast({ title: '已开启定位', icon: 'success', duration: 800 });
        setTimeout(() => this.finish(), 500);
      })
      .catch((err) => {
        this.setData({ locating: false });
        this.handleLocateFail(err);
      });
  },

  handleLocateFail(err) {
    const tip = describeError(err);
    if (!tip.modal) {
      // 超时等瞬时问题：提示后照常进入，地图页还有重试与选点兜底
      wx.showToast({ title: tip.title, icon: 'none', duration: 2500 });
      setTimeout(() => this.finish(), 1200);
      return;
    }
    wx.showModal({
      title: tip.title,
      content: tip.content || '可以先逛逛，之后在地图页重新开启定位',
      confirmText: tip.confirmText || '去设置',
      cancelText: '先逛逛',
      success: (r) => {
        if (r.confirm) {
          // openSetting 管小程序授权；openAppAuthorizeSetting 管手机系统层开关
          if (tip.openAppSetting && wx.openAppAuthorizeSetting) {
            wx.openAppAuthorizeSetting();
            this.finish();
          } else if (tip.openSetting) {
            wx.openSetting({
              complete: () => this.finish()
            });
          } else {
            this.finish();
          }
        } else {
          this.finish();
        }
      }
    });
  },

  // ---- 次按钮：暂不允许 ----
  onSkip() {
    this.markOnboarded();
    this.finish();
  },

  goPrivacy() {
    wx.navigateTo({ url: '/pages/privacy/index' });
  }
});

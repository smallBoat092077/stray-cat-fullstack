// 登录/注册时把暂存的归因上下文一起交给后端；没有上下文就是空串，接口行为不变
function attributionQuery(prefix) {
  try {
    const qs = require('./utils/attribution').queryString();
    return qs ? `${prefix}${qs}` : '';
  } catch (e) {
    return '';
  }
}

function clearAttribution() {
  try {
    require('./utils/attribution').clear();
  } catch (e) {
    // ignore
  }
}

App({
  globalData: {
    userInfo: null,
    token: null,
    focusCatId: null,
    // 默认生产。UAT 联调时先用 wx.setStorageSync('apiBaseOverride', 'http://47.97.253.32:8082/api') 写入覆盖值
    baseUrl: wx.getStorageSync('apiBaseOverride') || 'https://straycat.fun/api'
  },

  onLaunch() {
    this.initPrivacy();
    // 冷启动兜底：小程序码 / 图文卡片的首帧参数先存下来，页面 onLoad 会再归一一次
    try {
      const opts = wx.getLaunchOptionsSync ? wx.getLaunchOptionsSync() : {};
      require('./utils/attribution').capture(Object.assign({}, opts, opts.query || {}));
    } catch (e) {
      // 归因失败不影响启动
    }
    // 首次进入引导：分享卡片 / 小程序码直达内页时，先进开机页完成定位授权
    // 引导再回原目标页；冷启动默认落地页本身就是开机页（pages 数组第一位），无需处理
    this.interceptFirstEntry();
    // 检查登录状态
    this.checkLogin();
  },

  // 未完成首次定位引导且入口不是开机页时，转发到开机页并带上原目标地址。
  // reLaunch 放在 setTimeout 里，避开 onLaunch 与初始路由装载的竞态。
  interceptFirstEntry() {
    try {
      if (wx.getStorageSync('locationOnboarded')) {
        return;
      }
      const opts = wx.getLaunchOptionsSync ? wx.getLaunchOptionsSync() : {};
      const path = String(opts.path || 'pages/home/index').split('?')[0];
      if (path === 'pages/splash/index') {
        return;
      }
      const query = opts.query || {};
      const qs = Object.keys(query)
        .map((k) => k + '=' + encodeURIComponent(query[k]))
        .join('&');
      const target = '/' + path + (qs ? '?' + qs : '');
      setTimeout(() => {
        wx.reLaunch({
          url: '/pages/splash/index?redirect=' + encodeURIComponent(target),
          fail: () => { /* 转发失败就留在原页面，地图页有补授权兜底 */ }
        });
      }, 0);
    } catch (e) {
      // 任何异常都不阻断启动
    }
  },

  // 暖启动（公众号卡片再次唤起 / 从后台切回）不触发 onLaunch，
  // 用本次进入参数再兜一次，就不必给每个落地页都挂归因代码
  onShow() {
    try {
      const opts = wx.getEnterOptionsSync
        ? wx.getEnterOptionsSync()
        : (wx.getLaunchOptionsSync ? wx.getLaunchOptionsSync() : {});
      require('./utils/attribution').capture(Object.assign({}, opts, opts.query || {}));
    } catch (e) {
      // 归因失败不影响页面
    }
  },

  // 微信要求隐私接口调用前取得用户授权；未注册该监听时 getLocation/chooseLocation 在正式版会直接失败
  initPrivacy() {
    if (!wx.onNeedPrivacyAuthorization) {
      return;
    }
    wx.onNeedPrivacyAuthorization((resolve) => {
      wx.showModal({
        title: '用户隐私保护指引',
        content: '位置信息用于展示附近的流浪猫与投喂点打卡，相册权限用于上传猫咪照片。详情请查看《隐私政策》。',
        confirmText: '同意',
        cancelText: '查看政策',
        success: (res) => {
          if (res.confirm) {
            resolve({ event: 'agreePrivacyAuthorization' });
          } else {
            resolve({ event: 'disagree' });
            wx.navigateTo({ url: '/pages/privacy/index' });
          }
        },
        fail: () => resolve({ event: 'disagree' })
      });
    });
  },

  checkLogin() {
    const token = wx.getStorageSync('token');
    if (token) {
      this.globalData.token = token;
      this.getUserInfo();
    }
  },

  // 微信登录（首触来源随这一次请求写入，之后不再归因）
  login() {
    return new Promise((resolve, reject) => {
      wx.login({
        success: (res) => {
          if (res.code) {
            wx.request({
              url: `${this.globalData.baseUrl}/user/login?code=${res.code}${attributionQuery('&')}`,
              method: 'POST',
              header: {
                'ngrok-skip-browser-warning': 'true'
              },
              success: (loginRes) => {
                if (loginRes.data.code === 200) {
                  const { token, user } = loginRes.data.data;
                  this.globalData.token = token;
                  this.globalData.userInfo = user;
                  wx.setStorageSync('token', token);
                  wx.setStorageSync('userInfo', user);
                  clearAttribution();
                  resolve(user);
                } else {
                  reject(new Error(loginRes.data.message));
                }
              },
              fail: reject
            });
          }
        },
        fail: reject
      });
    });
  },

  // 获取用户信息
  getUserInfo() {
    const userInfo = wx.getStorageSync('userInfo');
    if (userInfo) {
      this.globalData.userInfo = userInfo;
    }
  },

  // 角色可能已被管理员调整，本地缓存要能被服务端覆盖
  refreshUserInfo() {
    return this.request({ url: '/user/current' }).then((user) => {
      this.globalData.userInfo = user;
      wx.setStorageSync('userInfo', user);
      return user;
    });
  },

  // 保存登录态
  saveSession(token, user) {
    this.globalData.token = token;
    this.globalData.userInfo = user;
    wx.setStorageSync('token', token);
    wx.setStorageSync('userInfo', user);
  },

  clearSession() {
    this.globalData.token = null;
    this.globalData.userInfo = null;
    wx.removeStorageSync('token');
    wx.removeStorageSync('userInfo');
  },

  // 需要登录的动作统一入口：未登录时引导去登录页并返回 false
  ensureLogin() {
    if (this.globalData.token && this.globalData.userInfo) {
      return true;
    }
    this.goLogin();
    return false;
  },

  // 并发请求同时失效时只推一次登录页，避免栈里叠出好几个
  goLogin() {
    if (this.redirectingToLogin) {
      return;
    }
    const pages = getCurrentPages();
    const current = pages.length ? pages[pages.length - 1].route : '';
    if (current === 'pages/login/index') {
      return;
    }
    this.redirectingToLogin = true;
    wx.navigateTo({
      url: '/pages/login/index',
      complete: () => setTimeout(() => { this.redirectingToLogin = false; }, 800)
    });
  },

  // 账号密码登录
  passwordLogin(username, password) {
    return new Promise((resolve, reject) => {
      wx.request({
        url: `${this.globalData.baseUrl}/user/login/password`,
        method: 'POST',
        header: {
          'Content-Type': 'application/json',
          'ngrok-skip-browser-warning': 'true'
        },
        data: { username, password },
        success: (res) => {
          if (res.data.code === 200) {
            const { token, user } = res.data.data;
            this.saveSession(token, user);
            resolve(user);
          } else {
            // 保留 Error 类型以兼容原有 catch，同时带上 code 供登录页区分 1008/1009/1003
            const err = new Error(res.data.message || '登录失败');
            err.code = res.data.code;
            reject(err);
          }
        },
        fail: () => reject(new Error('网络错误'))
      });
    });
  },

  // 账号密码注册（成功即登录；同样是新建用户，必须带首触来源）
  register(username, password) {
    return new Promise((resolve, reject) => {
      wx.request({
        url: `${this.globalData.baseUrl}/user/register${attributionQuery('?')}`,
        method: 'POST',
        header: {
          'Content-Type': 'application/json',
          'ngrok-skip-browser-warning': 'true'
        },
        data: { username, password },
        success: (res) => {
          if (res.data.code === 200) {
            const { token, user } = res.data.data;
            this.saveSession(token, user);
            clearAttribution();
            resolve(user);
          } else {
            reject(new Error(res.data.message || '注册失败'));
          }
        },
        fail: () => reject(new Error('网络错误'))
      });
    });
  },

  // 账号密码用户绑定微信：绑定后才能充值猫粮，下次微信登录也会直接进这个账号
  bindWechat() {
    return new Promise((resolve, reject) => {
      wx.login({
        success: (res) => {
          if (!res.code) {
            reject(new Error('获取微信凭证失败'));
            return;
          }
          // code 走查询串，后端是 @RequestParam，发 JSON body 会绑不上
          this.request({
            url: `/user/bindWechat?code=${res.code}${attributionQuery('&')}`,
            method: 'POST'
          }).then((user) => {
            this.saveSession(this.globalData.token, user);
            // 老账号绑定微信不覆盖首触来源，服务端只补一条访问记录
            clearAttribution();
            resolve(user);
          }).catch(reject);
        },
        fail: () => reject(new Error('获取微信凭证失败'))
      });
    });
  },

  // 封装请求
  request(options) {
    return new Promise((resolve, reject) => {
      wx.request({
        url: `${this.globalData.baseUrl}${options.url}`,
        method: options.method || 'GET',
        data: options.data || {},
        header: {
          'Content-Type': 'application/json',
          'Authorization': this.globalData.token ? `Bearer ${this.globalData.token}` : '',
          'ngrok-skip-browser-warning': 'true'
        },
        success: (res) => {
          if (res.data.code === 200) {
            resolve(res.data.data);
          } else if (res.data.code === 1004 || res.data.code === 1005 || res.data.code === 1006) {
            // 辅助类请求（如首页红点）可标记 silentAuth：只失败降级，不弹登录页、不清会话，
            // 避免游客进首页 onShow 反复触发登录拦截、点返回又被弹回来的死循环。
            if (options.silentAuth) {
              reject(res.data);
              return;
            }
            // 公开浏览类接口（爱猫搬家 / 寻找爱猫的列表与详情等）标记 allowGuest：
            // token 失效时清掉失效会话并按游客重试一次，保证「查看」永远不被登录拦截；
            // 发布 / 申请 / 我的等需要身份的操作不标记，仍走下方登录引导。
            if (options.allowGuest) {
              this.clearSession();
              if (!options.guestRetried) {
                this.request(Object.assign({}, options, { guestRetried: true }))
                  .then(resolve).catch(reject);
                return;
              }
              reject(res.data);
              return;
            }
            // 不能在这里自动改走微信登录：账号密码注册的用户没有 openid，静默重登会把 TA 登成另一个账号
            this.clearSession();
            wx.showToast({ title: '登录已过期，请重新登录', icon: 'none' });
            this.goLogin();
            reject(res.data);
          } else if (res.data.code === 1008 || res.data.code === 1009) {
            // 锁定类错误由登录页 / 改密页自行 showModal 展示完整文案，这里不再 toast，避免重复弹窗
            reject(res.data);
          } else {
            wx.showToast({ title: res.data.message || '请求失败', icon: 'none' });
            reject(res.data);
          }
        },
        fail: (err) => {
          // 网络层失败兜底：GET（天然幂等）自动重试一次；
          // 写操作仅当带 idempotencyKey 时重试（服务端按 key 去重，不会重复扣粮/评价），
          // 未带幂等键的写操作绝不重试，避免重复发布订单、重复评价等副作用。
          const method = (options.method || 'GET').toUpperCase();
          const hasIdemKey = !!(options.data && options.data.idempotencyKey);
          const retryable = method === 'GET' || hasIdemKey;
          if (retryable && !options.netRetried) {
            setTimeout(() => {
              this.request(Object.assign({}, options, { netRetried: true }))
                .then(resolve).catch(reject);
            }, 400);
            return;
          }
          wx.showToast({ title: '网络错误', icon: 'none' });
          reject(err);
        }
      });
    });
  }
});

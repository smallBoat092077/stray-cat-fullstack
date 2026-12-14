const app = getApp();

// API 基础地址
const BASE_URL = app.globalData.baseUrl;

/**
 * 封装请求
 */
function request(options) {
  return app.request(options);
}

// 后端返回的 /uploads/xxx 是相对路径，小程序 <image> 需要完整地址
function resolveImageUrl(path) {
  if (!path) return '';
  if (path.indexOf('http') === 0 || path.indexOf('/images/') === 0) {
    return path;
  }
  return `${app.globalData.baseUrl}${path}`;
}

// 用户相关（微信登录统一走 app.login()，这里删掉把 code 塞 JSON body 的失效封装）
const userApi = {
  getCurrent: () => request({ url: '/user/current' }),
  getInfo: (userId) => request({ url: '/user/info', data: { userId } }),
  updateInfo: (data) => request({ url: '/user/info', method: 'PUT', data }),
  deactivate: () => request({ url: '/user/deactivate', method: 'POST' })
};

// 猫咪相关
const catApi = {
  getList: (params) => request({ url: '/cat/list', data: params }),
  getStats: () => request({ url: '/cat/stats' }),
  getDetail: (id) => request({ url: `/cat/${id}` }),
  getMine: () => request({ url: '/cat/mine' }),
  report: (data) => request({ url: '/cat/report', method: 'POST', data }),
  getNearby: (latitude, longitude, radius = 5) =>
    request({ url: '/cat/nearby', data: { latitude, longitude, radius } }),
  getPopular: (limit = 3) => request({ url: '/cat/popular', data: { limit } }),
  toggleLike: (id) => request({ url: `/cat/${id}/like`, method: 'POST' }),
  getComments: (id, params) => request({ url: `/cat/${id}/comments`, data: params }),
  getCommentReplies: (commentId, params) =>
    request({ url: `/cat/comments/${commentId}/replies`, data: params }),
  createComment: (id, data) => request({ url: `/cat/${id}/comments`, method: 'POST', data }),
  deleteComment: (commentId) => request({ url: `/cat/comments/${commentId}`, method: 'DELETE' }),
  update: (id, data) => request({ url: `/cat/${id}`, method: 'PUT', data })
};

// 海报相关
const posterApi = {
  getList: () => request({ url: '/poster/list' })
};

// 路线规划（服务端代理腾讯位置服务，key 不落在小程序包里）
const geoApi = {
  getRoute: (catId, fromLatitude, fromLongitude) =>
    request({ url: '/geo/route', data: { catId, fromLatitude, fromLongitude } }),
  // 坐标 -> 行政区（区域划分需求 R3/D2/D5）；未登录或后端未配 key 时返回降级结构。
  // 区域选择器初始化会静默调用：游客 1006 只静默降级为"不过滤"，绝不踢登录（silentAuth）
  reverse: (latitude, longitude) =>
    request({ url: '/geo/reverse', data: { latitude, longitude }, silentAuth: true })
};

// 行政区域字典（区域划分需求 R1，region 为只读字典，免登 GET）
const regionApi = {
  children: (parentCode) =>
    request({ url: '/region/children', data: parentCode ? { parentCode } : {} })
};

// 首页天气卡片（天气功能，免登 GET；后端按 adcode 缓存 30min）
const weatherApi = {
  get: (adcode) => request({ url: '/weather', data: adcode ? { adcode } : {} })
};

// 投喂相关
const feedingApi = {
  createTask: (data) => request({ url: '/feeding/task', method: 'POST', data }),
  acceptTask: (taskId) =>
    request({ url: `/feeding/task/${taskId}/accept`, method: 'POST' }),
  checkIn: (taskId, latitude, longitude, images) =>
    request({
      // 后端这几个参数是 @RequestParam，必须走查询串；发 JSON body 会绑不上
      url: `/feeding/task/${taskId}/checkin?latitude=${latitude}&longitude=${longitude}`
        + `&images=${encodeURIComponent(images || '')}`,
      method: 'POST'
    }),
  // 识别灰度配置（匿名 GET）：打卡页据 enabled 决定是否进入识别模式
  recognizeConfig: () => request({ url: '/feeding/recognize/config' }),
  // 拍照识别猫咪
  recognizeCat: (photoPath, catId, topK) => {
    return new Promise((resolve, reject) => {
      const url = `${app.globalData.baseUrl}/feeding/recognize`
        + (catId ? `?catId=${catId}` : '')
        + (topK ? `${catId ? '&' : '?'}topK=${topK}` : '');
      wx.uploadFile({
        url,
        filePath: photoPath,
        name: 'photo',
        header: {
          'Authorization': app.globalData.token ? `Bearer ${app.globalData.token}` : '',
          'ngrok-skip-browser-warning': 'true'
        },
        success: (res) => {
          const data = JSON.parse(res.data);
          if (data.code === 200) {
            resolve(data.data);
          } else {
            reject(new Error(data.message || '识别失败'));
          }
        },
        fail: reject
      });
    });
  },
  // 带识别的打卡
  checkinWithRecognize: (taskId, photoPath, catId, latitude, longitude, address, portions, remark) => {
    return new Promise((resolve, reject) => {
      const url = `${app.globalData.baseUrl}/feeding/checkin-with-recognize`
        + `?taskId=${taskId}&catId=${catId}&latitude=${latitude}&longitude=${longitude}`
        + (address ? `&address=${encodeURIComponent(address)}` : '')
        + (portions ? `&portions=${portions}` : '')
        + (remark ? `&remark=${encodeURIComponent(remark)}` : '');
      wx.uploadFile({
        url,
        filePath: photoPath,
        name: 'photo',
        header: {
          'Authorization': app.globalData.token ? `Bearer ${app.globalData.token}` : '',
          'ngrok-skip-browser-warning': 'true'
        },
        success: (res) => {
          const data = JSON.parse(res.data);
          if (data.code === 200) {
            resolve(data.data);
          } else {
            reject(new Error(data.message || '打卡失败'));
          }
        },
        fail: reject
      });
    });
  },
  getTaskList: (params) => request({ url: '/feeding/task/list', data: params }),
  getTaskDetail: (id) => request({ url: `/feeding/task/${id}` }),
  listRecordsByCat: (catId) => request({ url: `/feeding/record/cat/${catId}` }),
  listMyRecords: (params) => request({ url: '/feeding/record/mine', data: params }),
  listRecords: (status, limit = 20) =>
    request({
      url: '/feeding/record/list',
      data: status === null || status === undefined ? { limit } : { status, limit }
    }),
  reviewRecord: (id, status, comment) =>
    request({ url: '/feeding/record/review', method: 'POST', data: { id, status, comment } }),
  // 志愿者等级
  volunteerStats: () => request({ url: '/feeding/volunteer/stats' }),
  volunteerLeaderboard: (limit = 10) =>
    request({ url: '/feeding/volunteer/leaderboard', data: { limit } })
};

// 志愿者申请
const volunteerApi = {
  apply: (data) => request({ url: '/volunteer/apply', method: 'POST', data }),
  myApply: () => request({ url: '/volunteer/my-apply' }),
  detail: (id) => request({ url: `/volunteer/application/${id}` })
};

// 领养相关
const adoptionApi = {
  apply: (data) => request({ url: '/adoption/apply', method: 'POST', data }),
  getApplication: (id) => request({ url: `/adoption/application/${id}` }),
  getApplicationList: (params) => request({ url: '/adoption/application/list', data: params }),
  getFollowUpList: (params) => request({ url: '/adoption/followup/list', data: params }),
  submitFollowUp: (data) => request({ url: '/adoption/followup/submit', method: 'POST', data }),
  review: (id, status, comment) =>
    request({ url: '/adoption/review', method: 'POST', data: { id, status, comment } }),
  // 共同领养：后端这几个参数是 @RequestParam，必须走查询串
  inviteCoAdopter: (applicationId, keyword) =>
    request({
      url: `/adoption/application/${applicationId}/co-adopter?keyword=${encodeURIComponent(keyword)}`,
      method: 'POST'
    }),
  getCoAdopters: (applicationId) => request({ url: `/adoption/application/${applicationId}/co-adopters` }),
  cancelCoAdopter: (id) => request({ url: `/adoption/co-adopter/${id}`, method: 'DELETE' }),
  myCoAdoptions: () => request({ url: '/adoption/co-adoption/mine' }),
  respondCoAdoption: (id, accept) =>
    request({ url: `/adoption/co-adoption/${id}/respond?accept=${accept}`, method: 'POST' })
};

// 猫粮（站内虚拟积分，无现金价值）
const coinApi = {
  getSummary: () => request({ url: '/coin/summary' }),
  getTransactions: (params) => request({ url: '/coin/transactions', data: params }),
  signIn: () => request({ url: '/coin/signin', method: 'POST' })
};

// 送猫粮
const tipApi = {
  create: (catId, coinAmount, message) =>
    request({ url: '/tip', method: 'POST', data: { catId, coinAmount, message } }),
  listByCat: (catId, params) => request({ url: `/tip/cat/${catId}`, data: params }),
  listMine: (params) => request({ url: '/tip/my', data: params })
};

// 猫粮充值（微信虚拟支付 - 道具直购）
const rechargeApi = {
  getPacks: () => request({ url: '/recharge/packs' }),
  createOrder: (packCode) => request({ url: '/recharge/order', method: 'POST', data: { packCode } }),
  confirm: (outTradeNo) => request({ url: '/recharge/confirm', method: 'POST', data: { outTradeNo } }),
  getStatus: (outTradeNo) => request({ url: '/recharge/status', data: { outTradeNo } }),
  getOrders: (pageNum = 1, pageSize = 20) => request({ url: '/recharge/orders', data: { pageNum, pageSize } })
};

// 消息中心（审核结果、接单、回访提醒都先落这里，订阅消息只是补充）
const messageApi = {
  list: (pageNum = 1, pageSize = 20) => request({ url: '/message/list', data: { pageNum, pageSize } }),
  // 首页 onShow 每次都拉红点；未登录时静默降级，不触发全局登录拦截
  unreadCount: () => request({ url: '/message/unread-count', silentAuth: true }),
  readAll: () => request({ url: '/message/read', method: 'POST' }),
  templates: () => request({ url: '/message/templates' })
};

// 意见反馈（必须登录，后端 24 小时内限 3 条）
const feedbackApi = {
  submit: (data) => request({ url: '/feedback/submit', method: 'POST', data }),
  mine: (pageNum = 1, pageSize = 20) => request({ url: '/feedback/my', data: { pageNum, pageSize } })
};

// 密码找回申请（免登提交，后端白名单放行；账号+昵称+手机号+说明，管理员线下核实重置）
const forgotPasswordApi = {
  apply: (data) => request({ url: '/user/forgot-password/apply', method: 'POST', data })
};

// 账号安全：自主改密 / 安全状态 / 邮箱绑定管理（均需登录）
const accountApi = {
  changePassword: (data) => request({ url: '/user/change-password', method: 'POST', data }),
  securityStatus: () => request({ url: '/user/security-status' }),
  sendEmailCode: (data) => request({ url: '/user/email/send-code', method: 'POST', data }),
  bindEmail: (data) => request({ url: '/user/email/bind', method: 'POST', data }),
  unbindEmail: (data) => request({ url: '/user/email/unbind', method: 'POST', data }),
  resetPasswordByCode: (data) => request({ url: '/user/reset-password-by-code', method: 'POST', data })
};

// 「关于我们」页面配置（公开接口，无需登录）
const aboutApi = {
  getAbout: () => request({ url: '/about' })
};

// 反馈处理（管理员专用，后端 @RequireRole(3)，消息中心「收到新的用户反馈」直达这里）
const feedbackAdminApi = {
  page: (params) => request({ url: '/admin/feedback', data: params }),
  handle: (id, status, reply) =>
    request({ url: '/admin/feedback/handle', method: 'POST', data: { id, status, reply } })
};

// 渠道短码。页面预生成分享码请用 attribution.createLink（失败静默、不弹 toast）
const shareApi = {
  link: (data) => request({ url: '/share/link', method: 'POST', data }),
  resolve: (sid) => request({ url: '/share/resolve', data: { sid } })
};

// 营销活动（免登），活动页落地用
const campaignApi = {
  detail: (params) => request({ url: '/campaign/detail', data: params })
};

// 首页聚合（GET 免登）：首屏一次拿热点 / 通告 / 三榜 / 模块开关。
// 路径严格对齐方案 5.1，写操作（点击记数）的 token 由 app.request 统一注入。
const homeApi = {
  bootstrap: () => request({ url: '/home/bootstrap' }),
  leaderboard: (params) => request({ url: '/home/leaderboard', data: params }),
  myRank: (params) => request({ url: '/home/leaderboard/mine', data: params }),
  noticeList: (params) => request({ url: '/home/notice/list', data: params }),
  noticeDetail: (id) => request({ url: `/home/notice/${id}` }),
  contentClick: (id) => request({ url: `/home/content/${id}/click`, method: 'POST' })
};

// 寻猫启事：列表 / 详情免登，发布 / 我的 / 标记已找到需登录。
// 寻找爱猫：列表 / 详情免登浏览（allowGuest：token 失效时按游客静默重试，不弹登录）
const lostCatApi = {
  list: (params) => request({ url: '/lost-cat/list', data: params, allowGuest: true }),
  detail: (id) => request({ url: `/lost-cat/detail/${id}`, allowGuest: true }),
  create: (data) => request({ url: '/lost-cat/create', method: 'POST', data }),
  mine: () => request({ url: '/lost-cat/mine' }),
  found: (id) => request({ url: `/lost-cat/${id}/found`, method: 'POST' }),
  // 线索上报：提交需登录；详情 / 我的可见性由服务端校验
  createClue: (data) => request({ url: '/lost-cat/clue/create', method: 'POST', data }),
  clueDetail: (id) => request({ url: `/lost-cat/clue/detail/${id}` }),
  clueMine: () => request({ url: '/lost-cat/clue/mine' })
};

// 爱猫搬家：列表 / 详情免登，发布 / 我的 / 申请 / 管理需登录。
// 手机号只出现在受控接口；公开列表与详情由服务端过滤，不在前端处理。
const transferApi = {
  // 列表（在架）：省 / 市 / 区 + 品种 + 关键词（免登浏览）
  list: (params) => request({ url: '/transfer/posts', data: params, allowGuest: true }),
  // 详情：浏览量 +1，不含手机号（免登浏览）
  detail: (id) => request({ url: `/transfer/post/${id}`, allowGuest: true }),
  // 发布转让
  create: (data) => request({ url: '/transfer/post', method: 'POST', data }),
  // 我发布的（全部状态）
  mine: () => request({ url: '/transfer/mine' }),
  // 下架 / 标记已转让
  offline: (id) => request({ url: `/transfer/post/${id}/offline`, method: 'POST' }),
  complete: (id) => request({ url: `/transfer/post/${id}/complete`, method: 'POST' }),
  // 提交接猫申请
  apply: (data) => request({ url: '/transfer/apply', method: 'POST', data }),
  // 我的申请
  myApplies: () => request({ url: '/transfer/my-applies' }),
  // 某条发布的接猫申请（仅发布人，含手机号）
  applies: (postId) => request({ url: `/transfer/applies/${postId}` }),
  // 更新申请处理状态：后端 @RequestParam，必须走查询串
  applyStatus: (id, status) =>
    request({ url: `/transfer/apply/${id}/status?status=${status}`, method: 'POST' }),
  // 举报：后端 @RequestParam，必须走查询串
  report: (postId, reason) =>
    request({
      url: `/transfer/report?postId=${postId}&reason=${encodeURIComponent(reason || '')}`,
      method: 'POST'
    })
};

// 猫咪百科：分类 / 题目 / 文章 / 提交测评免登；我的测评需登录。
// 题目选项由服务端打乱，不返回正确答案，前端只提交 {questionId, optionIndex}。
const wikiApi = {
  categories: () => request({ url: '/wiki/categories' }),
  questions: (limit = 10) => request({ url: '/wiki/questions', data: { limit } }),
  submitQuiz: (answers) => request({ url: '/wiki/quiz/submit', method: 'POST', data: { answers } }),
  articles: (params) => request({ url: '/wiki/articles', data: params }),
  article: (id) => request({ url: `/wiki/article/${id}` }),
  myQuiz: () => request({ url: '/wiki/my-quiz' })
};

// 养猫人格测试：抽题 / 提交计分 / 8 型预览免登；我的历史需登录（走默认登录拦截）。
// 前端只提交 {questionId, optionIndex}，不下发权重；近期题目排除由前端本地存储提供。
const personalityApi = {
  questions: (limit = 12, excludeIds) => {
    const data = { limit };
    const ids = Array.isArray(excludeIds) ? excludeIds.join(',') : excludeIds;
    if (ids) data.excludeIds = ids;
    return request({ url: '/wiki/personality/questions', data });
  },
  submit: (answers, durationMs) =>
    request({ url: '/wiki/personality/submit', method: 'POST', data: { answers, durationMs } }),
  // 公开只读：好友从分享卡片进来时本地可能残留失效 token，
  // allowGuest 让 app.request 按游客静默重试，不弹登录页（后端 GET 本就匿名放行）
  types: () => request({ url: '/wiki/personality/types', allowGuest: true }),
  my: () => request({ url: '/wiki/personality/my' })
};

// 前端兜底超时：后端品种识别等待上限默认 30s（breed.read-timeout-ms），
// 前端取 35s 略长于后端，保证后端先返回；若网络或服务端卡死无响应，
// 到点由前端主动 abort 并按「认不出」结束，页面不会一直转圈。
const BREED_TIMEOUT_MS = 35000;
const BREED_TIMEOUT_RESULT = {
  success: true,
  degraded: false,
  rejected: false,
  matched: false,
  timedOut: true,
  message: '识别超时，已按认不出处理',
  unmatchedTitle: '这张没认出来',
  unmatchedDesc: '这次识别等得有点久，已先按认不出处理，照片不会保存；换一张更清晰、光线更充足的照片再试试',
  disclaimer: '根据外观推测，仅供参考，不能作为血统或领养决策依据'
};

// C 路线「外观品种推测」公开接口：游客可用、两态（命中/认不出）、照片只内存转发不落盘不写库
const breedApi = {
  recognize: (filePath) => {
    return new Promise((resolve, reject) => {
      const url = `${app.globalData.baseUrl}/breed/public/recognize`;
      let settled = false;
      let task = null;
      let timer = null;
      const finish = (fn, value) => {
        if (settled) {
          return;
        }
        settled = true;
        if (timer) {
          clearTimeout(timer);
          timer = null;
        }
        fn(value);
      };
      timer = setTimeout(() => {
        // 必须先 finish 再 abort：部分基础库 abort 会同步触发 fail，
        // 先 settle 可保证超时统一走「认不出」，不会被 fail 改写成网络错误
        finish(resolve, Object.assign({}, BREED_TIMEOUT_RESULT));
        try {
          if (task && task.abort) {
            task.abort();
          }
        } catch (e) {
          // abort 失败不影响按超时返回
        }
      }, BREED_TIMEOUT_MS);
      try {
        task = wx.uploadFile({
          url,
          filePath,
          name: 'photo',
          timeout: BREED_TIMEOUT_MS,
          // 游客接口：刻意不带 Authorization，与登录态完全解耦
          header: {
            'ngrok-skip-browser-warning': 'true'
          },
          success: (res) => {
            let data;
            try {
              data = JSON.parse(res.data);
            } catch (e) {
              finish(reject, new Error('识别服务返回异常'));
              return;
            }
            if (res.statusCode === 200 && data.code === 200) {
              finish(resolve, data.data);
            } else {
              finish(reject, new Error(data.message || '识别失败'));
            }
          },
          fail: () => finish(reject, new Error('网络异常，请重试'))
        });
      } catch (e) {
        finish(reject, new Error('网络异常，请重试'));
      }
    });
  }
};

// 首页「识别流浪猫」公开接口：游客可用，图片只在内存转发，不落盘不写库
const recognizeApi = {
  match: (filePath, topK) => {
    return new Promise((resolve, reject) => {
      const url = `${app.globalData.baseUrl}/recognize/public/match`
        + (topK ? `?topK=${topK}` : '');
      wx.uploadFile({
        url,
        filePath,
        name: 'photo',
        // 游客接口：刻意不带 Authorization，与登录态完全解耦
        header: {
          'ngrok-skip-browser-warning': 'true'
        },
        success: (res) => {
          let data;
          try {
            data = JSON.parse(res.data);
          } catch (e) {
            reject(new Error('识别服务返回异常'));
            return;
          }
          if (res.statusCode === 200 && data.code === 200) {
            resolve(data.data);
          } else {
            reject(new Error(data.message || '识别失败'));
          }
        },
        fail: () => reject(new Error('网络异常，请重试'))
      });
    });
  }
};

// 上门喂养（P0）
// 隐私：列表和详情只返回掩码，完整联系方式必须单独调 contact()，由后端鉴权并写审计。
const homeFeedingApi = {
  publish: (data) => request({ url: '/home-feeding/order', method: 'POST', data }),
  myOrders: (params) => request({ url: '/home-feeding/orders/mine', data: params }),
  detail: (id) => request({ url: `/home-feeding/order/${id}` }),
  applications: (id) => request({ url: `/home-feeding/order/${id}/applications` }),
  decide: (applicationId, data) =>
    request({ url: `/home-feeding/application/${applicationId}/decide`, method: 'POST', data }),
  finish: (id) => request({ url: `/home-feeding/order/${id}/finish`, method: 'POST' }),
  cancel: (id) => request({ url: `/home-feeding/order/${id}/cancel`, method: 'POST' }),
  available: (params) => request({ url: '/home-feeding/orders/available', data: params }),
  applied: (params) => request({ url: '/home-feeding/orders/applied', data: params }),
  apply: (id, data) => request({ url: `/home-feeding/order/${id}/apply`, method: 'POST', data }),
  complete: (id) => request({ url: `/home-feeding/order/${id}/complete`, method: 'POST' }),
  contact: (id) => request({ url: `/home-feeding/order/${id}/contact` }),
  adminApplications: (params) => request({ url: '/home-feeding/admin/applications', data: params }),
  adminReview: (applicationId, data) =>
    request({ url: `/home-feeding/admin/application/${applicationId}/review`, method: 'POST', data }),
  adminOrders: (params) => request({ url: '/home-feeding/admin/orders', data: params }),
  adminPermission: (data) => request({ url: '/home-feeding/admin/permission', method: 'POST', data }),

  // 接单权限申请
  myPermission: () => request({ url: '/home-feeding/permission/my' }),
  applyPermission: (data) => request({ url: '/home-feeding/permission/apply', method: 'POST', data }),
  withdrawPermission: () => request({ url: '/home-feeding/permission/withdraw', method: 'POST' }),
  adminPermissionApplies: (params) => request({ url: '/home-feeding/admin/permission-applies', data: params }),
  adminReviewPermissionApply: (id, data) =>
    request({ url: `/home-feeding/admin/permission-apply/${id}/review`, method: 'POST', data }),
  adminPermissionCounts: () => request({ url: '/home-feeding/admin/permission-applies/counts' }),

  // P1 服务评价
  review: (id, data) => request({ url: `/home-feeding/order/${id}/review`, method: 'POST', data }),
  myReview: (id) => request({ url: `/home-feeding/order/${id}/my-review` }),
  volunteerProfile: (id, params) => request({ url: `/home-feeding/volunteer/${id}/profile`, data: params }),
  adminReviews: (params) => request({ url: '/home-feeding/admin/reviews', data: params }),
  auditReview: (id, data) => request({ url: `/home-feeding/admin/review/${id}/audit`, method: 'POST', data })
};

// 写操作幂等键：时间戳 + 随机数，保证同一次提交重试复用同一个值。
// 服务端 home_feeding_idempotency 表按此键去重，防止超时重试重复扣粮/评价。
function genIdempotencyKey(prefix) {
  const t = Date.now().toString(36);
  const r = Math.random().toString(36).slice(2, 10);
  return `${prefix || 'op'}-${t}-${r}`;
}

module.exports = {
  resolveImageUrl,
  genIdempotencyKey,
  homeFeedingApi,
  transferApi,
  wikiApi,
  personalityApi,
  aboutApi,
  userApi,
  shareApi,
  campaignApi,
  homeApi,
  lostCatApi,
  catApi,
  geoApi,
  regionApi,
  weatherApi,
  feedingApi,
  recognizeApi,
  breedApi,
  volunteerApi,
  adoptionApi,
  coinApi,
  tipApi,
  rechargeApi,
  messageApi,
  feedbackApi,
  feedbackAdminApi,
  forgotPasswordApi,
  accountApi,
  posterApi,
  uploadFile: (filePath) => {
    return new Promise((resolve, reject) => {
      wx.uploadFile({
        url: `${app.globalData.baseUrl}/common/upload`,
        filePath,
        name: 'file',
        header: {
          'Authorization': app.globalData.token ? `Bearer ${app.globalData.token}` : '',
          'ngrok-skip-browser-warning': 'true'
        },
        success: (res) => {
          const data = JSON.parse(res.data);
          if (data.code === 200) {
            resolve(data.data);
          } else {
            reject(new Error(data.message || '上传失败'));
          }
        },
        fail: reject
      });
    });
  }
};

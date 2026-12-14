/**
 * 页面转发能力统一封装
 *
 * 微信小程序只有在 Page 配置里定义了 onShareAppMessage，右上角菜单的「转发」
 * 才可用；未定义的页面系统会把转发按钮置灰。此前全站仅 7 个页面可转发，
 * 这里用工厂方法为其余内容型页面补齐，保证标题 / 封面 / 归因口径一致。
 *
 * 注意：不要用它替换已有的 7 个页面实现（cat/detail、campaign/index、
 * volunteer/leaderboard 等带自定义文案与 sid 归因逻辑，保持原样）。
 */
const DEFAULT_COVER = '/images/share-cover.png';
const TIMELINE_COVER = '/images/share-cover-square.png';
const DEFAULT_TITLE = '猫遇猫舍 · 遇一只猫，安一个家';

function pick(value, page) {
  if (typeof value === 'function') return value.call(page);
  return value == null ? '' : String(value);
}

/**
 * 详情页通用 query：把当前内容 id 带回分享卡片，朋友点开直达同一条内容。
 * 多来源兜底，避免不同页面把 id 存在不同字段时漏带。
 */
function idQuery() {
  const page = this;
  const data = page.data || {};
  const id = page._id || data.id || data.taskId || data.postId ||
    (page.options && page.options.id) || '';
  return id ? 'id=' + encodeURIComponent(id) : '';
}

function buildQuery(page, cfg) {
  let q = '';
  if (cfg.query !== undefined) {
    q = pick(cfg.query, page);
  } else {
    // 未显式指定时，透传页面 onLoad 的参数（筛选项、活动 code 等）
    const opts = page.options || {};
    q = Object.keys(opts)
      .filter((k) => k !== 'sid' && opts[k] != null && opts[k] !== '')
      .map((k) => k + '=' + encodeURIComponent(opts[k]))
      .join('&');
  }
  q = String(q || '').replace(/^[?&]+/, '');

  // 分享归因短码：页面若已预生成 shareSid 则自动带上，与既有页面口径一致
  const sid = page.data && page.data.shareSid;
  if (cfg.sid !== false && sid && !/(^|&)sid=/.test(q)) {
    q += (q ? '&' : '') + 'sid=' + encodeURIComponent(sid);
  }
  return q ? '?' + q : '';
}

/**
 * 生成 onShareAppMessage 方法。
 * @param {Object} cfg
 *   title {String|Function} 分享标题，函数内 this 为页面实例
 *   path  {String|Function} 目标页面路径（不含 query）
 *   query {String|Function} 附加查询串，详情页可用 share.idQuery
 *   cover {String|Function} 封面图，默认 /images/share-cover.png
 *   sid   {Boolean}        是否自动附加 shareSid，默认 true
 */
function appMessage(cfg) {
  const c = cfg || {};
  return function onShareAppMessage() {
    const page = this;
    const title = pick(c.title, page) || DEFAULT_TITLE;
    const path = pick(c.path, page) || '/' + (page.route || 'pages/home/index');
    const cover = pick(c.cover, page) || (page.data && page.data.cover) || DEFAULT_COVER;
    return {
      title: String(title).slice(0, 40),
      path: path + buildQuery(page, c),
      imageUrl: cover
    };
  };
}

/**
 * 生成 onShareTimeline 方法（微信朋友圈）。
 *
 * 与 onShareAppMessage 不同：朋友圈只能分享「当前页面」，不支持 path；
 * 返回对象只允许 title / query / imageUrl，且封面必须是 1:1 方图。
 * 同步返回，不使用 promise 字段（低版本基础库不兼容）。
 *
 * @param {Object} cfg
 *   title {String|Function} 朋友圈列表标题，过长会截断到 24 字
 *   query {String|Function} 附加查询串，默认透传当前页面 options
 *   cover {String|Function} 1:1 封面图，默认 /images/share-cover-square.png
 *   sid   {Boolean}        是否自动附加 shareSid，默认 true
 */
function timeline(cfg) {
  const c = cfg || {};
  return function onShareTimeline() {
    const page = this;
    const title = pick(c.title, page) || DEFAULT_TITLE;
    const query = String(buildQuery(page, c) || '').replace(/^[?&]+/, '');
    const cover = pick(c.cover, page) || TIMELINE_COVER;
    return {
      title: String(title).slice(0, 24),
      query,
      imageUrl: cover
    };
  };
}

module.exports = {
  appMessage,
  timeline,
  idQuery,
  DEFAULT_COVER,
  TIMELINE_COVER,
  DEFAULT_TITLE
};

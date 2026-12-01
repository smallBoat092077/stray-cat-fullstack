/**
 * 页面转发能力 UAT（Node 级）
 *
 * 用 vm 沙箱加载小程序页面 JS，抓取传给 Page() 的配置对象，
 * 真实调用 onShareAppMessage，验证分享卡片内容是否合法：
 *   - 内容型页面必须定义 onShareAppMessage
 *   - 标题非空、path 指向自身、封面有效
 *   - 详情页必须带回内容 id（朋友点开直达同一条）
 *   - 页面若预生成 shareSid，自动附加归因短码
 *   - 被排除的页面不应被误开启
 *
 * 运行：node uat-test-20261109/share-pages-uat.js
 */
const fs = require('fs');
const vm = require('vm');
const path = require('path');

const MINI = path.resolve(__dirname, '../stray-cat-miniapp');
const shareUtil = require(path.join(MINI, 'utils/share.js'));
const appJson = JSON.parse(fs.readFileSync(path.join(MINI, 'app.json'), 'utf8'));

// 新增开启转发的 14 个内容型页面
const ADDED = {
  'pages/home/notice-list': {},
  'pages/index/index': {},
  'pages/cat/list': {},
  'pages/lost-cat/list': {},
  'pages/lost-cat/detail': { _id: 'L8801', expectId: 'id=L8801' },
  'pages/feeding/list': {},
  'pages/feeding/detail': { data: { id: 'F77' }, expectId: 'id=F77' },
  'pages/adoption/list': {},
  'pages/transfer/list': {},
  'pages/transfer/detail': { data: { id: 'T66' }, expectId: 'id=T66' },
  'pages/wiki/index': {},
  'pages/wiki/personality/index': {},
  'pages/toolbox/index': {},
  'pages/about/index': {}
};

// 按设计明确不可转发的页面（抽查关键类别）
const EXCLUDED = [
  'pages/login/index', 'pages/cat/report', 'pages/lost-cat/create',
  'pages/recharge/index', 'pages/admin/review', 'pages/transfer/mine',
  'pages/wiki/my-quiz', 'pages/wiki/personality/quiz',
  'pages/toolbox/game/memory', 'pages/toolbox/records'
];

const wxMock = new Proxy({}, {
  get(_t, k) {
    if (k === 'getStorageSync' || k === 'getSystemInfoSync' || k === 'getWindowInfo') {
      return () => ({});
    }
    if (k === 'getMenuButtonBoundingClientRect') return () => null;
    return () => {};
  }
});

function loadConfig(rel) {
  const file = path.join(MINI, rel + '.js');
  const src = fs.readFileSync(file, 'utf8');
  let cfg = null;
  const noopModule = new Proxy({}, { get: () => function () {} });
  const sandbox = {
    Page: (c) => { cfg = c; },
    Component: () => {},
    App: () => {},
    getApp: () => ({ globalData: {} }),
    getCurrentPages: () => [],
    wx: wxMock,
    console,
    setTimeout, clearTimeout, setInterval, clearInterval,
    require: (id) => (/utils\/share/.test(id) ? shareUtil : noopModule),
    module: { exports: {} },
    exports: {}
  };
  sandbox.global = sandbox;
  try {
    vm.runInNewContext(src, sandbox, { filename: file, timeout: 3000 });
  } catch (e) {
    // 顶层副作用（如登录态检查）报错不影响取 Page 配置，只要已注册即可
  }
  return cfg;
}

let pass = 0;
let fail = 0;
function ck(name, ok, detail) {
  if (ok) { pass++; console.log('  PASS  ' + name + (detail ? '  ' + detail : '')); }
  else { fail++; console.log('  FAIL  ' + name + (detail ? '  ' + detail : '')); }
}

console.log('=== A. 新增 14 个页面转发能力 ===');
Object.keys(ADDED).forEach((p) => {
  const spec = ADDED[p] || {};
  const cfg = loadConfig(p);
  const fn = cfg && cfg.onShareAppMessage;
  ck(p + ' 已定义 onShareAppMessage', typeof fn === 'function');
  if (typeof fn !== 'function') return;

  const page = {
    route: p,
    data: Object.assign({}, spec.data || {}),
    options: {},
    _id: spec._id
  };
  let res;
  try { res = fn.call(page); } catch (e) { ck(p + ' 调用不抛错', false, e.message); return; }
  ck(p + ' 标题非空', !!(res && res.title), res && res.title);
  ck(p + ' path 指向自身', !!(res && res.path && res.path.indexOf('/' + p) === 0), res && res.path);
  ck(p + ' 封面有效', !!(res && res.imageUrl), res && res.imageUrl);
  if (spec.expectId) {
    ck(p + ' 带回内容 id', !!(res && res.path.indexOf(spec.expectId) >= 0), res && res.path);
  }
});

console.log('=== B. 详情页 id 兜底来源（_id / data.id / options.id） ===');
[['_id', { _id: 'A1' }], ['data.id', { data: { id: 'B2' } }], ['options.id', { options: { id: 'C3' } }]].forEach(([label, extra]) => {
  const page = Object.assign({ route: 'pages/lost-cat/detail', data: {}, options: {} }, extra);
  const q = shareUtil.idQuery.call(page);
  ck('idQuery 识别 ' + label, /^id=/.test(q), q);
});

console.log('=== C. 分享归因 sid 自动附加 / 不重复 ===');
{
  const fn = shareUtil.appMessage({ title: 't', path: '/pages/cat/list' });
  const page = { route: 'pages/cat/list', data: { shareSid: 'S9' }, options: {} };
  const r = fn.call(page);
  ck('自动附加 sid', r.path.indexOf('sid=S9') >= 0, r.path);
  const r2 = shareUtil.appMessage({ title: 't', path: '/pages/cat/list', query: 'id=1&sid=OLD' }).call(page);
  ck('已有 sid 不重复', (r2.path.match(/sid=/g) || []).length === 1, r2.path);
  const r3 = shareUtil.appMessage({ title: 't', path: '/pages/cat/list', sid: false }).call(page);
  ck('sid:false 可关闭', r3.path.indexOf('sid=') < 0, r3.path);
}

console.log('=== D. 排除页面未被误开启 ===');
EXCLUDED.forEach((p) => {
  const src = fs.readFileSync(path.join(MINI, p + '.js'), 'utf8');
  ck(p + ' 保持不可转发', src.indexOf('onShareAppMessage') < 0);
});

console.log('=== E. 已有转发页面未被改动（静态） ===');
const KEEP = ['pages/home/index', 'pages/cat/detail', 'pages/volunteer/leaderboard',
  'pages/campaign/index', 'pages/wiki/result', 'pages/wiki/article', 'pages/wiki/personality/result'];
KEEP.forEach((p) => {
  const src = fs.readFileSync(path.join(MINI, p + '.js'), 'utf8');
  ck(p + ' 仍有 onShareAppMessage', src.indexOf('onShareAppMessage') >= 0);
  ck(p + ' 未引入 utils/share', src.indexOf('utils/share') < 0);
});

console.log('=== F. 全站统计 ===');
const total = appJson.pages.length;
const shareable = appJson.pages.filter((p) =>
  fs.readFileSync(path.join(MINI, p + '.js'), 'utf8').indexOf('onShareAppMessage') >= 0);
console.log('  页面总数 ' + total + '，可转发 ' + shareable.length + '，不可转发 ' + (total - shareable.length));
ck('可转发页面数为 21', shareable.length === 21, String(shareable.length));

console.log('\nRESULT: ' + pass + ' PASS / ' + fail + ' FAIL');
process.exit(fail ? 1 : 0);

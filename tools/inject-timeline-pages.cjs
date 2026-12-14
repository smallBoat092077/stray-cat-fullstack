/**
 * 一次性注入脚本：为 11 个内容型页面加朋友圈分享 + 单页模式基础适配。
 * 只改指定文件，幂等（重复执行会跳过已注入项）。改完请用 node --check 校验。
 */
const fs = require('fs');
const path = require('path');

const ROOT = path.resolve(__dirname, '..');

// rel: 页面相对根目录路径；title: 朋友圈标题；query: 传给 share.timeline 的 query 表达式（可选）
// depth: utils 相对层级（2 = ../../utils, 3 = ../../../utils）
const PAGES = [
  { rel: 'pages/about/index',          title: '猫遇猫舍 · 关于我们',        depth: 2 },
  { rel: 'pages/home/notice-list',     title: '系统通告 · 猫遇猫舍',        depth: 2 },
  { rel: 'pages/wiki/index',           title: '猫咪百科 · 懂一点猫少走弯路', depth: 2 },
  { rel: 'pages/volunteer/leaderboard',title: '城市喂猫人荣誉榜',            depth: 2, query: 'function(){ const t=this.data.type||"feeding", p=this.data.period||"month"; return "type="+t+"&period="+p; }' },
  { rel: 'pages/lost-cat/list',        title: '寻猫广场 · 帮忙让毛孩子回家', depth: 2 },
  { rel: 'pages/lost-cat/detail',      title: '寻猫启事 · 帮忙转发',         depth: 2, query: 'share.idQuery' },
  { rel: 'pages/transfer/list',        title: '爱猫搬家 · 给猫找个家',       depth: 2 },
  { rel: 'pages/transfer/detail',      title: '猫咪转让信息',               depth: 2, query: 'share.idQuery' },
  { rel: 'pages/cat/detail',           title: '猫咪档案 · 猫遇猫舍',         depth: 2, query: 'share.idQuery' },
  { rel: 'pages/campaign/index',       title: '活动 · 猫遇猫舍',             depth: 2 },
  { rel: 'pages/wiki/personality/index',title:'测测你是哪种养猫人格',        depth: 3 }
];

function read(p) { return fs.readFileSync(p, 'utf8'); }
function write(p, s) { fs.writeFileSync(p, s, 'utf8'); }

// 判断 JS 里是否已有 share require
function hasShareRequire(src) {
  return /require\(['"][^'"]*utils\/share['"]\)/.test(src);
}

function patchJs(rel, cfg) {
  const p = path.join(ROOT, rel + '.js');
  let src = read(p);
  const utils = '../'.repeat(cfg.depth) + 'utils/';

  // 1) require share（若没有）+ require single-page
  if (!hasShareRequire(src)) {
    src = src.replace(/^(const [^\n]*require\([^\n]*\n)/m, `$1const share = require('${utils}share');\n`);
    if (!hasShareRequire(src)) src = `const share = require('${utils}share');\n` + src;
  }
  if (!/require\(['"][^'"]*utils\/single-page['"]\)/.test(src)) {
    src = src.replace(/^(const [^\n]*require\([^\n]*\n)/m, `$1const singlePage = require('${utils}single-page');\n`);
    if (!/require\(['"][^'"]*utils\/single-page['"]\)/.test(src)) src = `const singlePage = require('${utils}single-page');\n` + src;
  }

  // 2) onShareTimeline 注入到 Page({ 之后（幂等）
  if (!/onShareTimeline\s*:/.test(src)) {
    const queryPart = cfg.query ? `\n      query: ${cfg.query},` : '';
    const block = `  onShareTimeline: share.timeline({\n      title: '${cfg.title}',${queryPart}\n      cover: '/images/share-cover-square.png'\n    }),\n`;
    src = src.replace(/(Page\(\{\s*\n)/, `$1${block}`);
  }

  // 3) data 里加 singlePage 字段
  if (!/\bsinglePage\s*:/.test(src)) {
    src = src.replace(/(data:\s*\{\s*\n)/, `$1    singlePage: false,\n`);
  }

  // 4) onLoad/onShow 里设置 singlePage 标记。兼容 onLoad() 与 async onLoad(options)
  if (!/singlePage\.isSinglePage\(\)/.test(src)) {
    const marker = "    this.setData({ singlePage: singlePage.isSinglePage() });\n";
    if (/(^|\n)(\s*)(async\s+)?onLoad\(([^)]*)\)\s*\{\s*\n/.test(src)) {
      src = src.replace(/((^|\n)(\s*)(async\s+)?onLoad\(([^)]*)\)\s*\{\s*\n)/, `$1${marker}`);
    } else if (/(^|\n)(\s*)onShow\(\)\s*\{\s*\n/.test(src)) {
      src = src.replace(/((^|\n)(\s*)onShow\(\)\s*\{\s*\n)/, `$1${marker}`);
    } else {
      // 纯静态页（如人格引导页）没有生命周期：在 data 之后插入 onLoad
      src = src.replace(/(  data:\s*\{[\s\S]*?\n  \},\n)/,
        `$1  onLoad() {\n    this.setData({ singlePage: singlePage.isSinglePage() });\n  },\n`);
      if (!/singlePage\.isSinglePage\(\)/.test(src)) {
        throw new Error(`无法定位 onLoad/onShow: ${rel}`);
      }
    }
  }

  write(p, src);
  return rel + '.js';
}

function patchJson(rel) {
  const p = path.join(ROOT, rel + '.json');
  const obj = JSON.parse(read(p));
  if (!obj.singlePage) obj.singlePage = { navigationBarFit: 'squeezed' };
  write(p, JSON.stringify(obj, null, 2) + '\n');
  return rel + '.json';
}

function patchWxml(rel) {
  const p = path.join(ROOT, rel + '.wxml');
  let src = read(p);
  // brand-nav 隐藏（兼容 back="{{true}}" / back 等写法，幂等）
  if (!/brand-nav[^>]*singlePage/.test(src)) {
    src = src.replace(/<brand-nav([^>]*)\/>/, '<brand-nav$1 wx:if="{{!singlePage}}" />');
  }
  // 根容器加 sp-page 类（幂等）
  if (!/sp-page/.test(src)) {
    src = src.replace(/<view class="container"/, '<view class="container {{singlePage ? \'sp-page\' : \'\'}}"');
    src = src.replace(/<view class="container ([^"]*)"/, '<view class="container {{singlePage ? \'sp-page\' : \'\'}} $1"');
    src = src.replace(/<view class="detail-page"/, '<view class="detail-page {{singlePage ? \'sp-page\' : \'\'}}"');
  }
  write(p, src);
  return rel + '.wxml';
}

function patchWxss(rel) {
  const p = path.join(ROOT, rel + '.wxss');
  let src = read(p);
  if (!/\.sp-page/.test(src)) {
    src += '\n/* 朋友圈单页模式：底部留白避开微信固定操作栏 */\n.sp-page { padding-bottom: 180rpx; }\n';
  }
  write(p, src);
  return rel + '.wxss';
}

const changed = [];
for (const cfg of PAGES) {
  changed.push(patchJs(cfg.rel, cfg));
  changed.push(patchJson(cfg.rel));
  changed.push(patchWxml(cfg.rel));
  changed.push(patchWxss(cfg.rel));
}
console.log('CHANGED', changed.length);
changed.forEach((f) => console.log(' ', f));

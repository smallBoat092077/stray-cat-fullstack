const fs = require('fs');
const path = require('path');
const ROOT = path.resolve(__dirname, '..');
const pages = [
  ['about/index', '猫遇猫舍 · 关于我们'],
  ['home/notice-list', '系统通告 · 猫遇猫舍'],
  ['wiki/index', '猫咪百科 · 懂一点猫少走弯路'],
  ['volunteer/leaderboard', '城市喂猫人荣誉榜'],
  ['lost-cat/list', '寻猫广场 · 帮忙让毛孩子回家'],
  ['lost-cat/detail', '寻猫启事 · 帮忙转发'],
  ['transfer/list', '爱猫搬家 · 给猫找个家'],
  ['transfer/detail', '猫咪转让信息'],
  ['cat/detail', '猫咪档案 · 猫遇猫舍'],
  ['campaign/index', '活动 · 猫遇猫舍'],
  ['wiki/personality/index', '测测你是哪种养猫人格']
];
let pass = 0, fail = 0;
function check(name, ok, detail) {
  if (ok) { pass++; } else { fail++; console.log('FAIL', name, detail || ''); }
}
for (const [rel, expectedTitle] of pages) {
  const js = fs.readFileSync(path.join(ROOT, 'pages', rel + '.js'), 'utf8');
  const wxml = fs.readFileSync(path.join(ROOT, 'pages', rel + '.wxml'), 'utf8');
  const json = JSON.parse(fs.readFileSync(path.join(ROOT, 'pages', rel + '.json'), 'utf8'));
  const wxss = fs.readFileSync(path.join(ROOT, 'pages', rel + '.wxss'), 'utf8');

  check(rel + ' timeline', /onShareTimeline\s*:\s*share\.timeline\(/.test(js));
  check(rel + ' title', js.includes("title: '" + expectedTitle + "'"));
  check(rel + ' title<=24', expectedTitle.length <= 24, expectedTitle.length);
  check(rel + ' cover square', js.includes('share-cover-square.png'));
  // 精确截取 onShareTimeline 到下一个 },)，避免误吃紧随其后的 onShareAppMessage.path
  const tlMatch = js.match(/onShareTimeline\s*:\s*share\.timeline\(\{/);
  let tlBody = '';
  if (tlMatch) {
    const start = tlMatch.index;
    const open = js.indexOf('{', start);
    let depth = 0, end = open;
    for (; end < js.length; end++) {
      if (js[end] === '{') depth++;
      else if (js[end] === '}') { depth--; if (depth === 0) { end++; break; } }
    }
    tlBody = js.slice(open, end);
  }
  check(rel + ' no path/promise in timeline', !/\bpath\s*:|promise\s*:/.test(tlBody), tlBody.slice(0, 80));
  check(rel + ' singlePage flag', /singlePage:\s*false/.test(js) && /singlePage\.isSinglePage\(\)/.test(js));
  check(rel + ' json squeezed', json.singlePage && json.singlePage.navigationBarFit === 'squeezed');
  check(rel + ' brand-nav hidden', /<brand-nav[^>]*wx:if="\{\{!singlePage\}\}"/.test(wxml));
  check(rel + ' sp-page wxss', /\.sp-page\s*\{/.test(wxss));
  check(rel + ' share appMessage kept', /onShareAppMessage/.test(js));
}
const resultJs = fs.readFileSync(path.join(ROOT, 'pages/wiki/personality/result.js'), 'utf8');
check('personality/result NO timeline', !/onShareTimeline/.test(resultJs));
const articleJs = fs.readFileSync(path.join(ROOT, 'pages/wiki/article.js'), 'utf8');
check('article baseline intact', /onShareTimeline/.test(articleJs));
console.log('PASS', pass, 'FAIL', fail);
process.exit(fail ? 1 : 0);

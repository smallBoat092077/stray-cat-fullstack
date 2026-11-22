// 新增功能回归测试（11/9 基线之后上线的模块）
// 覆盖：百科新题(题库50题/抽题/判分)、猫咪数据来源、链接采集管理、志愿者申请详情
// 只读/安全为主，不造数、不删数据。管理员接口用 Redis 临时 token。
import { spawnSync } from 'node:child_process';

const BASE = 'http://47.97.253.32:8082/api';
const TOKEN = 'uat_regress_new_20261122';
const results = [];

async function api(method, path, { token, body, query } = {}, retries = 2) {
  let url = BASE + path;
  if (query) url += '?' + new URLSearchParams(query).toString();
  const headers = { 'Content-Type': 'application/json' };
  if (token) headers['Authorization'] = 'Bearer ' + token;
  for (let attempt = 0; attempt <= retries; attempt++) {
    try {
      const ctl = new AbortController();
      const timer = setTimeout(() => ctl.abort(), 40000);
      const res = await fetch(url, { method, headers, body: body === undefined ? undefined : JSON.stringify(body), signal: ctl.signal });
      clearTimeout(timer);
      const text = await res.text();
      let json = null; try { json = JSON.parse(text); } catch {}
      return { httpStatus: res.status, json, text };
    } catch (e) {
      if (attempt >= retries) return { networkError: String(e?.message || e) };
      await new Promise(r => setTimeout(r, 1500));
    }
  }
}

function sql(q) {
  const r = spawnSync('ssh', ['-o','BatchMode=yes','-o','ConnectTimeout=15','root@47.97.253.32',
    'docker','exec','-i','straycat-sit-mysql','sh','-c',
    `'mysql -ustraycat -p"$MYSQL_PASSWORD" stray_cat -N -B'`], { input: q, encoding: 'utf8', timeout: 30000 });
  if (r.status !== 0) return 'SQL_ERR:' + (r.stderr || '').slice(0,120);
  return (r.stdout || '').trim();
}

function ck(id, module, title, ok, detail) {
  results.push({ id, module, title, verdict: ok ? 'PASS' : 'FAIL', detail: String(detail).slice(0, 200) });
  const tag = ok ? '✅ PASS' : '❌ FAIL';
  console.log(`${tag} [${id}] ${module} - ${title} :: ${String(detail).slice(0,120)}`);
}

// 注入管理员临时 token
function injectToken() {
  const r = spawnSync('ssh', ['-o','BatchMode=yes','root@47.97.253.32',
    `REDIS_PASS=$(grep REDIS_PASSWORD /opt/stray-cat-sit/stray-cat-deploy/.env | cut -d= -f2); docker exec straycat-sit-redis redis-cli -a "$REDIS_PASS" --no-auth-warning SET token:${TOKEN} 9 EX 1200`],
    { encoding: 'utf8', timeout: 20000 });
  return r.status === 0;
}
function clearToken() {
  spawnSync('ssh', ['-o','BatchMode=yes','root@47.97.253.32',
    `REDIS_PASS=$(grep REDIS_PASSWORD /opt/stray-cat-sit/stray-cat-deploy/.env | cut -d= -f2); docker exec straycat-sit-redis redis-cli -a "$REDIS_PASS" --no-auth-warning DEL token:${TOKEN} >/dev/null 2>&1`],
    { encoding: 'utf8', timeout: 20000 });
}

const H = { token: TOKEN };

console.log('===== 新增功能回归测试开始 =====\n');
injectToken();

// ---------- 1. 百科新题 ----------
console.log('--- 模块1: 猫咪百科（题库扩充至50题 + 抽题修复）---');
const dbTotal = sql('SELECT COUNT(*) FROM wiki_question;');
ck('NF-01', '百科', '题库总数=50（原10+新增40）', dbTotal === '50', 'DB total=' + dbTotal);

const dbCats = sql('SELECT category,COUNT(*) FROM wiki_question WHERE status=1 GROUP BY category ORDER BY category;');
const catsOk = ['behavior:10','feeding:10','firstaid:10','health:10','hygiene:10'].every(s => dbCats.includes(s.replace(':','\t')) || dbCats.includes(s));
ck('NF-02', '百科', '五维各10题', catsOk, dbCats.replace(/\n/g,' | '));

const quiz = await api('GET', '/wiki/questions', { query: { limit: 10 } });
const qs = quiz.json?.data || [];
const newCount = qs.filter(q => q.id > 10).length;
const fiveCats = new Set(qs.map(q => q.category)).size;
const leak = qs.some(q => Object.keys(q).some(k => /answer/i.test(k)));
ck('NF-03', '百科', '抽题10道且覆盖五维', qs.length === 10 && fiveCats === 5, `抽到${qs.length}题/覆盖${fiveCats}维`);
ck('NF-04', '百科', '新题可被抽到（含id>10）', newCount > 0, `新题${newCount}道`);
ck('NF-05', '百科', '抽题不下发答案', !leak, leak ? '泄露答案字段!' : '无答案字段');
// 判分：取一道新题，遍历下标提交，确认有且只有一个正确
if (newCount > 0) {
  const t = qs.find(q => q.id > 10);
  let correctHits = 0;
  for (let i = 0; i < (t.options?.length || 3); i++) {
    const sub = await api('POST', '/wiki/quiz/submit', { body: { answers: [{ questionId: t.id, optionIndex: i }] } });
    if (sub.json?.data?.correctCount === 1) correctHits++;
  }
  ck('NF-06', '百科', '新题判分正确（唯一正确项）', correctHits === 1, `id=${t.id} 命中正确项${correctHits}次`);
}

const myQuiz = await api('GET', '/wiki/my-quiz', H);
ck('NF-07', '百科', '我的测评历史接口可用', myQuiz.json?.code === 200, 'code=' + myQuiz.json?.code);

// ---------- 2. 猫咪数据来源 ----------
console.log('\n--- 模块2: 猫咪数据来源（admin/cat-source）---');
const csList = await api('GET', '/admin/cat-source/list', { ...H, query: { pageNum: 1, pageSize: 5 } });
ck('NF-08', '猫咪数据来源', '线索列表可用', csList.json?.code === 200 && Array.isArray(csList.json?.data?.records), 'code=' + csList.json?.code + ' total=' + csList.json?.data?.total);
const csDetail = await api('GET', '/admin/cat-source/105', H);
ck('NF-09', '猫咪数据来源', '线索详情可用（自动新建的#105）', csDetail.json?.code === 200 && csDetail.json?.data?.id === 105, 'code=' + csDetail.json?.code + ' id=' + csDetail.json?.data?.id);
const csGeo = await api('GET', '/admin/cat-source/geocode', { ...H, query: { address: '北京市朝阳区' } });
ck('NF-10', '猫咪数据来源', '地理编码接口可用', csGeo.json?.code === 200, 'code=' + csGeo.json?.code + ' msg=' + csGeo.json?.message);

// ---------- 3. 链接采集管理 ----------
console.log('\n--- 模块3: 链接采集管理（admin/cat-source-link）---');
const linkStats = await api('GET', '/admin/cat-source-link/stats', H);
ck('NF-11', '链接采集', '统计接口可用', linkStats.json?.code === 200, 'code=' + linkStats.json?.code + ' data=' + JSON.stringify(linkStats.json?.data).slice(0,100));
const linkList = await api('GET', '/admin/cat-source-link/list', { ...H, query: { pageNum: 1, pageSize: 5 } });
ck('NF-12', '链接采集', '链接列表可用', linkList.json?.code === 200 && Array.isArray(linkList.json?.data?.records), 'code=' + linkList.json?.code + ' total=' + linkList.json?.data?.total);
const linkTotal = Number(sql('SELECT COUNT(*) FROM cat_source_link;'));
ck('NF-13', '链接采集', '链接表数据完整（≥45条真实数据）', linkTotal >= 45, 'DB total=' + linkTotal);
const linkExport = await api('GET', '/admin/cat-source-link/export', H);
ck('NF-14', '链接采集', '导出待采集清单可用', linkExport.json?.code === 200, 'code=' + linkExport.json?.code);

// ---------- 4. 志愿者申请详情 ----------
console.log('\n--- 模块4: 志愿者申请/详情 (volunteer) ---');
const volMy = await api('GET', '/volunteer/my-apply', H);
ck('NF-15', '志愿者', '我的申请接口可用', volMy.json?.code === 200, 'code=' + volMy.json?.code);
const volAdmin = await api('GET', '/volunteer/admin/list', { ...H, query: { pageNum: 1, pageSize: 5 } });
ck('NF-16', '志愿者', '管理员审核列表可用', volAdmin.json?.code === 200, 'code=' + volAdmin.json?.code + ' total=' + volAdmin.json?.data?.total);
const volCounts = await api('GET', '/volunteer/admin/counts', H);
ck('NF-17', '志愿者', '审核计数接口可用', volCounts.json?.code === 200, 'code=' + volCounts.json?.code);

clearToken();
const pass = results.filter(r => r.verdict === 'PASS').length;
const fail = results.filter(r => r.verdict === 'FAIL').length;
console.log(`\n===== 新增功能回归结束: PASS ${pass} / FAIL ${fail} / 共 ${results.length} =====`);
console.log('RESULTS_JSON=' + JSON.stringify(results));

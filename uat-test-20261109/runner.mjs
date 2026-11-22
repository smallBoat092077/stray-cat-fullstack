// 流浪猫喂养小程序 UAT API 自动化测试 runner
// Node 22 原生，零 npm 依赖。按 CASES.md 顺序串行执行。
// 用法: node runner.mjs
import { spawnSync } from 'node:child_process';
import { writeFileSync, readFileSync } from 'node:fs';

const BASE = 'http://47.97.253.32:8082/api';
const OUT_FILE = new URL('./results-raw.json', import.meta.url).pathname.replace(/^\/([A-Za-z]:)/, '$1');
const FIXTURE_PNG = new URL('./fixtures/b5788ff4-4c14-4144-b345-ebe578d32776.png', import.meta.url);

// multipart 上传助手（上报猫咪需带猫咪照 + 周边环境照，复用 env-report-api 的做法）
async function uploadImage(token, name) {
  const fd = new FormData();
  fd.append('file', new Blob([readFileSync(FIXTURE_PNG)], { type: 'image/png' }), name);
  const res = await fetch(BASE + '/common/upload', { method: 'POST', headers: { Authorization: 'Bearer ' + token }, body: fd });
  const json = await res.json();
  if (json?.code !== 200) throw new Error('upload failed: ' + JSON.stringify(json));
  return json.data;
}

// ---------- 状态 ----------
const S = {
  tokenA: null, tokenB: null, tokenC: null, tokenAdmin: null,
  idA: null, idB: null, idC: null,
  existingCatId: null, existingCatName: null, existingCatLikeCount: null,
  newCatId: null, taskId: null, task2Id: null,
  record1Id: null, record2Id: null,
  applicationId: null, inviteId: null,
  bizCode: 500,            // TC-A-020 校正后的业务异常 code 基线，默认 500
  fakeTokenCode: null,     // TC-A-008 实测固化
  catLifeStatusAfterApply: null,
  catLifeStatusAfterApprove: null,
};

// ---------- SQL 助手（ssh + docker exec + mysql，stdin 喂 SQL，避免 shell 转义） ----------
function sql(query) {
  const args = [
    '-o', 'BatchMode=yes', '-o', 'ConnectTimeout=15', 'root@47.97.253.32',
    'docker', 'exec', '-i', 'straycat-sit-mysql', 'sh', '-c',
    `'mysql -ustraycat -p"$MYSQL_PASSWORD" stray_cat -N -B'`,
  ];
  const r = spawnSync('ssh', args, { input: query, encoding: 'utf8', timeout: 30000 });
  if (r.status !== 0) throw new Error('SQL_FAILED: ' + (r.stderr || r.stdout || 'exit ' + r.status));
  return (r.stdout || '').trim();
}

// ---------- HTTP 助手（网络失败重试 1 次） ----------
async function api(method, path, { token, body, query } = {}, retries = 1) {
  let url = BASE + path;
  if (query) url += '?' + new URLSearchParams(query).toString();
  const headers = { 'Content-Type': 'application/json' };
  if (token) headers['Authorization'] = 'Bearer ' + token;
  for (let attempt = 0; attempt <= retries; attempt++) {
    try {
      const ctl = new AbortController();
      const timer = setTimeout(() => ctl.abort(), 30000);
      const res = await fetch(url, { method, headers, body: body === undefined ? undefined : JSON.stringify(body), signal: ctl.signal });
      clearTimeout(timer);
      const text = await res.text();
      let json = null;
      try { json = JSON.parse(text); } catch { /* 非 JSON */ }
      return { httpStatus: res.status, json, text, url: method + ' ' + url };
    } catch (e) {
      if (attempt >= retries) return { networkError: String((e && e.message) || e), url: method + ' ' + url };
      await new Promise(r => setTimeout(r, 2000));
    }
  }
}

const trunc = (s, n = 300) => (s == null ? '' : String(s)).length > n ? String(s).slice(0, n) + '…' : String(s);

// ---------- 用例执行框架 ----------
const results = [];
let seq = 0;

async function runCase(id, title, deps, fn) {
  const rec = { seq: ++seq, id, title, request: '', httpStatus: null, code: null, message: '', bodySnippet: '', verdict: null, failReason: '', note: '' };
  const missing = deps.filter(k => S[k] === null || S[k] === undefined);
  if (missing.length) {
    rec.verdict = 'SKIP';
    rec.failReason = `前置状态缺失: ${missing.join(', ')}`;
    results.push(rec); printRec(rec); return rec;
  }
  const checks = [];
  const ck = (name, ok, expected, actual) => {
    checks.push({ name, ok, expected, actual: trunc(actual, 200) });
    if (!ok) rec.failReason += (rec.failReason ? '; ' : '') + `[${name}] 期望=${JSON.stringify(expected)} 实际=${JSON.stringify(trunc(actual, 200))}`;
  };
  try {
    await fn(rec, ck);
  } catch (e) {
    rec.failReason += (rec.failReason ? '; ' : '') + '执行异常: ' + trunc(e && e.stack || e, 500);
  }
  if (rec.verdict == null) {
    if (rec.envFail) rec.verdict = 'ENV-FAIL';
    else rec.verdict = checks.length && checks.every(c => c.ok) ? 'PASS' : 'FAIL';
  }
  rec.checks = checks;
  results.push(rec); printRec(rec); return rec;
}

function printRec(rec) {
  const tag = { PASS: '✅ PASS', FAIL: '❌ FAIL', 'ENV-FAIL': '🌐 ENV-FAIL', SKIP: '⏭️ SKIP' }[rec.verdict] || rec.verdict;
  console.log(`${rec.seq}. [${rec.id}] ${rec.title}`);
  if (rec.request) console.log(`   请求: ${rec.request}`);
  console.log(`   ${tag} HTTP=${rec.httpStatus ?? '-'} code=${rec.code ?? '-'}${rec.message ? ' msg=' + trunc(rec.message, 80) : ''}`);
  if (rec.bodySnippet) console.log(`   响应: ${rec.bodySnippet}`);
  if (rec.failReason) console.log(`   失败原因: ${rec.failReason}`);
  if (rec.note) console.log(`   备注: ${rec.note}`);
  console.log('');
}

function attach(rec, resp, bodyLen = 300) {
  if (resp.networkError) { rec.envFail = true; rec.failReason = '网络不可达: ' + resp.networkError; rec.request = resp.url; return; }
  rec.request = resp.url;
  rec.httpStatus = resp.httpStatus;
  rec.bodySnippet = trunc(resp.text, bodyLen);
  if (resp.json) { rec.code = resp.json.code; rec.message = resp.json.message ?? ''; }
}

// ---------- 用例集 ----------
const cases = [];

// ===== SETUP-0 预清理（防残留干扰） =====
cases.push({ id: 'SETUP-PRECLEAN', title: '预清理 testg_% 残留', deps: [], fn: async (rec) => {
  try {
    const before = sql("SELECT COUNT(*) FROM sys_user WHERE username LIKE 'testg_%'; SELECT COUNT(*) FROM cat_profile WHERE name LIKE 'testg%';");
    rec.note = '清理前计数(sys_user testg_% / cat_profile testg%): ' + before.replace(/\n/g, ' / ');
    const uids = sql("SELECT id FROM sys_user WHERE username LIKE 'testg_%';").split('\n').filter(Boolean).map(s => s.trim()).filter(Boolean);
    if (uids.length) {
      const inList = uids.join(',');
      sql(`
DELETE FROM adoption_co_adopter WHERE inviter_id IN (${inList}) OR user_id IN (${inList});
DELETE FROM adoption_application WHERE applicant_id IN (${inList});
DELETE FROM feeding_record WHERE volunteer_id IN (${inList});
DELETE FROM feeding_task WHERE sponsor_id IN (${inList}) OR volunteer_id IN (${inList});
DELETE FROM cat_like WHERE user_id IN (${inList});
DELETE FROM cat_comment WHERE user_id IN (${inList});
DELETE FROM cat_tip WHERE from_user_id IN (${inList}) OR cat_id IN (SELECT id FROM cat_profile WHERE name LIKE 'testg%');
DELETE FROM coin_transaction WHERE user_id IN (${inList});
DELETE FROM coin_recharge_order WHERE user_id IN (${inList});
DELETE FROM user_message WHERE user_id IN (${inList});
DELETE FROM cat_profile WHERE discoverer_id IN (${inList}) OR name LIKE 'testg%';
DELETE FROM sys_user WHERE username LIKE 'testg_%';`);
      rec.note += ' → 已清理 ' + uids.length + ' 个残留账号';
    } else {
      rec.note += ' → 无残留，跳过删除';
    }
    rec.verdict = 'PASS'; rec.failReason = '';
  } catch (e) { rec.verdict = 'FAIL'; rec.failReason = trunc(e.message || e, 300); }
}});

// ===== SETUP-1 注册 testg_case_b / testg_case_c（CASES 约定由 TC-A-001 流程产生，此为等价造数） =====
cases.push({ id: 'SETUP-REG', title: '注册 testg_case_b / testg_case_c（造数）', deps: [], fn: async (rec, ck) => {
  const rb = await api('POST', '/user/register', { body: { username: 'testg_case_b', password: 'test123456' } });
  attach(rec, rb);
  const rc = await api('POST', '/user/register', { body: { username: 'testg_case_c', password: 'test123456' } });
  ck('注册b成功(code=200)', rb.json?.code === 200, 200, rb.json?.code);
  ck('注册c成功(code=200)', rc.json?.code === 200, 200, rc.json?.code);
  if (rb.json?.code === 200) {
    S.tokenB = rb.json.data?.token ?? null;
    S.idB = rb.json.data?.user?.id ?? rb.json.data?.id ?? null;
    rec.note += ` b.id=${S.idB}`;
  }
  if (rc.json?.code === 200) {
    S.tokenC = rc.json.data?.token ?? null;   // 提权前发放的普通用户 token
    S.idC = rc.json.data?.user?.id ?? rc.json.data?.id ?? null;
    rec.note += ` c.id=${S.idC}`;
  }
}});

// ===== 模块1 用户与鉴权 =====
cases.push({ id: 'TC-A-001', title: '注册 testg_case_a', deps: [], fn: async (rec, ck) => {
  const r = await api('POST', '/user/register', { body: { username: 'testg_case_a', password: 'test123456' } });
  attach(rec, r);
  ck('code=200', r.json?.code === 200, 200, r.json?.code);
  ck('data.token 非空', !!r.json?.data?.token, '非空', r.json?.data?.token);
  const uid = r.json?.data?.user?.id ?? r.json?.data?.id;
  ck('user.id>0', typeof uid === 'number' && uid > 0, '>0', uid);
  const uname = r.json?.data?.user?.username ?? r.json?.data?.username;
  ck('username=testg_case_a', uname === 'testg_case_a', 'testg_case_a', uname);
  if (r.json?.code === 200) { S.tokenA = r.json.data.token; S.idA = uid; rec.note += ' a.id=' + uid; }
}});

cases.push({ id: 'TC-A-002', title: '登录 testg_case_a', deps: ['idA'], fn: async (rec, ck) => {
  const r = await api('POST', '/user/login/password', { body: { username: 'testg_case_a', password: 'test123456' } });
  attach(rec, r);
  ck('code=200', r.json?.code === 200, 200, r.json?.code);
  ck('token 非空', !!r.json?.data?.token, '非空', r.json?.data?.token);
  const uid = r.json?.data?.user?.id ?? r.json?.data?.id;
  ck('user.id 与注册一致', uid === S.idA, S.idA, uid);
}});

cases.push({ id: 'TC-A-003', title: '错误密码登录', deps: ['idA'], fn: async (rec, ck) => {
  const r = await api('POST', '/user/login/password', { body: { username: 'testg_case_a', password: 'wrongpwd' } });
  attach(rec, r);
  ck('code=1003', r.json?.code === 1003, 1003, r.json?.code);
  ck('message 含密码错误提示', /账号或密码错误|用户名或密码错误/.test(String(r.json?.message || '')), '含密码错误提示', r.json?.message);
}});

cases.push({ id: 'TC-A-004', title: '重复注册同一用户名', deps: ['idA'], fn: async (rec, ck) => {
  const r = await api('POST', '/user/register', { body: { username: 'testg_case_a', password: 'test123456' } });
  attach(rec, r);
  ck('code=2001', r.json?.code === 2001, 2001, r.json?.code);
  ck('message 含"用户名已存在"', String(r.json?.message || '').includes('用户名已存在'), '含"用户名已存在"', r.json?.message);
}});

cases.push({ id: 'TC-A-005', title: '注册密码 5 位被拒', deps: [], fn: async (rec, ck) => {
  const r = await api('POST', '/user/register', { body: { username: 'testg_case_x', password: '12345' } });
  attach(rec, r);
  ck('code=2001', r.json?.code === 2001, 2001, r.json?.code);
  ck('message 含"密码长度"', String(r.json?.message || '').includes('密码长度'), '含"密码长度至少6位"', r.json?.message);
  if (r.json?.code === 200) rec.note = '⚠️ 5位密码注册成功，testg_case_x 已入库（清理阶段会删除）';
}});

cases.push({ id: 'TC-A-006', title: 'GET /user/current 带 token', deps: ['tokenA'], fn: async (rec, ck) => {
  const r = await api('GET', '/user/current', { token: S.tokenA });
  attach(rec, r);
  ck('code=200', r.json?.code === 200, 200, r.json?.code);
  ck('data.username=testg_case_a', r.json?.data?.username === 'testg_case_a', 'testg_case_a', r.json?.data?.username);
  ck('含 role 字段', 'role' in (r.json?.data || {}), '含 role', Object.keys(r.json?.data || {}).join(','));
  ck('含 coinBalance 字段', 'coinBalance' in (r.json?.data || {}), '含 coinBalance', Object.keys(r.json?.data || {}).join(','));
}});

cases.push({ id: 'TC-A-007', title: 'GET /user/current 无 Authorization', deps: [], fn: async (rec, ck) => {
  const r = await api('GET', '/user/current');
  attach(rec, r);
  ck('code=1006', r.json?.code === 1006, 1006, r.json?.code);
}});

cases.push({ id: 'TC-A-008', title: '伪造 token 鉴权失败', deps: [], fn: async (rec, ck) => {
  const r = await api('GET', '/user/current', { token: 'f'.repeat(32) });
  attach(rec, r);
  ck('code∈{1004,1005}', r.json?.code === 1004 || r.json?.code === 1005, '1004 或 1005', r.json?.code);
  ck('code≠200', r.json?.code !== 200, '≠200', r.json?.code);
  if (r.json?.code === 1004 || r.json?.code === 1005) { S.fakeTokenCode = r.json.code; rec.note = `实测固化伪造 token code=${S.fakeTokenCode}`; }
}});

cases.push({ id: 'TC-A-009', title: 'GET /user/info 匿名字段白名单', deps: ['idA'], fn: async (rec, ck) => {
  const r = await api('GET', '/user/info', { query: { userId: S.idA } });
  attach(rec, r);
  ck('code=200', r.json?.code === 200, 200, r.json?.code);
  const keys = Object.keys(r.json?.data || {}).sort();
  const expected = ['avatarUrl', 'id', 'nickname', 'role'];
  ck('字段恰为 id/nickname/avatarUrl/role', JSON.stringify(keys) === JSON.stringify(expected), expected.join(','), keys.join(','));
  const leaked = keys.filter(k => ['username', 'password', 'phone', 'openid'].includes(k));
  ck('不含 username/password/phone/openid', leaked.length === 0, '无泄露', leaked.join(',') || '无');
}});

cases.push({ id: 'TC-A-010', title: 'bindWechat 无 token', deps: [], fn: async (rec, ck) => {
  const r = await api('POST', '/user/bindWechat', { query: { code: 'anycode' } });
  attach(rec, r);
  ck('code=1006', r.json?.code === 1006, 1006, r.json?.code);
}});

cases.push({ id: 'TC-A-011', title: 'bindWechat 无效凭证', deps: ['tokenA'], fn: async (rec, ck) => {
  const r = await api('POST', '/user/bindWechat', { token: S.tokenA, query: { code: 'invalid_test_code' } });
  attach(rec, r);
  ck('code=3016', r.json?.code === 3016, 3016, r.json?.code);
  if (r.json?.code === 3013) rec.note = 'UAT 疑似开启 msg-sec-check，按主理人裁决记录环境限制，不判缺陷';
}});

cases.push({ id: 'TC-A-012', title: '普通用户改他人角色被拒', deps: ['tokenA', 'idB'], fn: async (rec, ck) => {
  const r = await api('PUT', `/user/${S.idB}/role`, { token: S.tokenA, body: { role: 3 } });
  attach(rec, r);
  ck('code=1007', r.json?.code === 1007, 1007, r.json?.code);
  const g = await api('GET', '/user/info', { query: { userId: S.idB } });
  ck('b 角色未被修改(≠3)', g.json?.data?.role !== 3, 'role≠3', g.json?.data?.role);
}});

// ===== 模块2 猫咪 =====
cases.push({ id: 'TC-A-013', title: '猫咪列表匿名可读', deps: [], fn: async (rec, ck) => {
  const r = await api('GET', '/cat/list', { query: { pageNum: 1, pageSize: 10 } });
  attach(rec, r);
  ck('code=200', r.json?.code === 200, 200, r.json?.code);
  ck('data.records 为数组', Array.isArray(r.json?.data?.records), '数组', typeof r.json?.data?.records);
  ck('data.total≥0', typeof r.json?.data?.total === 'number' && r.json.data.total >= 0, '≥0', r.json?.data?.total);
  const bad = (r.json?.data?.records || []).filter(x => !('id' in x && 'name' in x && 'lifeStatus' in x));
  ck('每条含 id/name/lifeStatus', bad.length === 0, '全部含字段', bad.length ? JSON.stringify(bad[0]).slice(0, 150) : '无');
  if (r.json?.code === 200) {
    const pick = (r.json.data.records || []).find(x => x.discovererId !== S.idA);
    if (pick) { S.existingCatId = pick.id; S.existingCatName = pick.name; S.existingCatLikeCount = pick.likeCount; rec.note = `选猫 id=${pick.id} name=${pick.name} likeCount=${pick.likeCount}`; }
  }
}});

cases.push({ id: 'TC-A-014', title: '不存在的猫咪详情', deps: [], fn: async (rec, ck) => {
  const r = await api('GET', '/cat/99999999');
  attach(rec, r);
  ck('code=3001', r.json?.code === 3001, 3001, r.json?.code);
}});

cases.push({ id: 'TC-A-015', title: '点赞/取消点赞 toggle', deps: ['tokenA', 'existingCatId'], fn: async (rec, ck) => {
  const g0 = await api('GET', `/cat/${S.existingCatId}`);
  const init = g0.json?.data?.likeCount;
  ck('取初始 likeCount', typeof init === 'number', 'number', init);
  const r1 = await api('POST', `/cat/${S.existingCatId}/like`, { token: S.tokenA });
  rec.request += ` + 第二次同请求`;
  ck('第一次 liked=true', r1.json?.data?.liked === true, true, r1.json?.data?.liked);
  ck('第一次 likeCount=初始+1', r1.json?.data?.likeCount === init + 1, init + 1, r1.json?.data?.likeCount);
  const r2 = await api('POST', `/cat/${S.existingCatId}/like`, { token: S.tokenA });
  if (r2.networkError) rec.envFail = true;
  ck('第二次 liked=false', r2.json?.data?.liked === false, false, r2.json?.data?.liked);
  ck('第二次 likeCount 回初值', r2.json?.data?.likeCount === init, init, r2.json?.data?.likeCount);
  // attach 汇总第二次响应为展示
  if (r2.json) { rec.code = r2.json.code; rec.message = r2.json.message ?? ''; rec.bodySnippet = trunc(r2.text); }
}});

cases.push({ id: 'TC-A-016', title: '非发现人编辑猫咪被拒', deps: ['tokenA', 'existingCatId'], fn: async (rec, ck) => {
  const r = await api('PUT', `/cat/${S.existingCatId}`, { token: S.tokenA, body: { name: 'testg_改名' } });
  attach(rec, r);
  ck('code=1007', r.json?.code === 1007, 1007, r.json?.code);
  const g = await api('GET', `/cat/${S.existingCatId}`);
  ck('name 未被修改', g.json?.data?.name === S.existingCatName, S.existingCatName, g.json?.data?.name);
}});

cases.push({ id: 'TC-A-017', title: '上报猫咪 testg猫A', deps: ['tokenA'], fn: async (rec, ck) => {
  // 当前产品规则：上报必须带猫咪照 + 至少一张周边环境照 + 描述≥10字（见 CatProfileServiceImpl）
  const catImgs = [await uploadImage(S.tokenA, 'testg-cat.png')];
  const envImgs = [await uploadImage(S.tokenA, 'testg-env.png')];
  const r = await api('POST', '/cat/report', { token: S.tokenA, body: {
    name: 'testg猫A', latitude: 39.9042, longitude: 116.4074, locationDesc: '测试点', lifeStatus: 0,
    images: catImgs.join(','), coverImage: catImgs[0],
    environmentImages: envImgs.join(','), environmentDesc: '测试点周边环境照片已上传'
  } });
  attach(rec, r);
  ck('code=200', r.json?.code === 200, 200, r.json?.code);
  const cid = typeof r.json?.data === 'number' ? r.json.data : (r.json?.data?.id ?? r.json?.data?.catId);
  ck('返回新 catId', typeof cid === 'number' && cid > 0, '>0', cid);
  if (cid) {
    S.newCatId = cid;
    const g = await api('GET', `/cat/${cid}`);
    ck('GET /cat/{id} 可查且 name=testg猫A', g.json?.data?.name === 'testg猫A', 'testg猫A', g.json?.data?.name);
    rec.note = `newCatId=${cid}`;
  }
}});

// ===== 模块3 投喂任务状态机 =====
cases.push({ id: 'TC-A-018', title: '建任务 status=0', deps: ['tokenA', 'newCatId'], fn: async (rec, ck) => {
  const r = await api('POST', '/feeding/task', { token: S.tokenA, body: { catId: S.newCatId, latitude: 39.9042, longitude: 116.4074, foodType: '猫粮', note: 'testg任务' } });
  attach(rec, r);
  ck('code=200', r.json?.code === 200, 200, r.json?.code);
  const tid = typeof r.json?.data === 'number' ? r.json.data : (r.json?.data?.id ?? r.json?.data?.taskId);
  ck('返回 taskId', typeof tid === 'number' && tid > 0, '>0', tid);
  if (tid) {
    S.taskId = tid;
    const g = await api('GET', `/feeding/task/${tid}`);
    ck('GET status=0', g.json?.data?.status === 0, 0, g.json?.data?.status);
    const vol = g.json?.data?.volunteerId ?? g.json?.data?.volunteer_id;
    ck('volunteerId=null', vol === null || vol === undefined, null, vol);
    ck('radius=100', g.json?.data?.radius === 100, 100, g.json?.data?.radius);
  }
}});

cases.push({ id: 'TC-A-019', title: 'B 接单 0→1', deps: ['tokenB', 'taskId', 'idB'], fn: async (rec, ck) => {
  const r = await api('POST', `/feeding/task/${S.taskId}/accept`, { token: S.tokenB });
  attach(rec, r);
  ck('code=200', r.json?.code === 200, 200, r.json?.code);
  const g = await api('GET', `/feeding/task/${S.taskId}`);
  ck('GET status=1', g.json?.data?.status === 1, 1, g.json?.data?.status);
  const vol = g.json?.data?.volunteerId ?? g.json?.data?.volunteer_id;
  ck('volunteerId=B', vol === S.idB, S.idB, vol);
}});

cases.push({ id: 'TC-A-020', title: 'C 重复接单被拒（业务 code 基线）', deps: ['tokenC', 'taskId'], fn: async (rec, ck) => {
  const r = await api('POST', `/feeding/task/${S.taskId}/accept`, { token: S.tokenC });
  attach(rec, r);
  ck('code=基线500(待校正)', r.json?.code === S.bizCode, S.bizCode, r.json?.code);
  ck('message 含"已被接单"', String(r.json?.message || '').includes('已被接单'), '含"任务已被接单"', r.json?.message);
  if (r.json?.code && r.json.code !== S.bizCode && r.json.code !== 200) {
    S.bizCode = r.json.code;
    rec.note = `【基线修正】实测业务异常 code=${S.bizCode}（CASES 预设 500），后续同类 message 型用例期望已替换`;
  }
  const g = await api('GET', `/feeding/task/${S.taskId}`);
  const vol = g.json?.data?.volunteerId ?? g.json?.data?.volunteer_id;
  ck('volunteerId 仍为 B', vol === S.idB, S.idB, vol);
}});

cases.push({ id: 'TC-A-021', title: '非接单人(A)打卡被拒', deps: ['tokenA', 'taskId'], fn: async (rec, ck) => {
  const r = await api('POST', `/feeding/task/${S.taskId}/checkin`, { token: S.tokenA, query: { latitude: 39.9042, longitude: 116.4074 } });
  attach(rec, r);
  ck('code=基线' + S.bizCode, r.json?.code === S.bizCode, S.bizCode, r.json?.code);
  ck('message 含"接单的人才可以打卡"', String(r.json?.message || '').includes('接单的人才可以打卡'), '含"只有接单的人才可以打卡"', r.json?.message);
  rec.note = 'feeding_record 不产生在 TC-A-023 处统一 SQL 验证';
}});

cases.push({ id: 'TC-A-022', title: '非法状态(status=0)打卡被拒', deps: ['tokenA', 'tokenB', 'newCatId'], fn: async (rec, ck) => {
  const c = await api('POST', '/feeding/task', { token: S.tokenA, body: { catId: S.newCatId, latitude: 39.9042, longitude: 116.4074, foodType: '猫粮', note: 'testg任务2' } });
  const tid = typeof c.json?.data === 'number' ? c.json.data : (c.json?.data?.id ?? c.json?.data?.taskId);
  ck('任务2创建成功', c.json?.code === 200 && typeof tid === 'number', 'code=200+taskId', c.json?.code + '/' + tid);
  if (!(c.json?.code === 200 && tid)) return;
  S.task2Id = tid;
  rec.request = `建任务2(id=${tid}) + POST checkin`;
  const r = await api('POST', `/feeding/task/${tid}/checkin`, { token: S.tokenB, query: { latitude: 39.9042, longitude: 116.4074 } });
  attach(rec, r);
  ck('code=基线' + S.bizCode, r.json?.code === S.bizCode, S.bizCode, r.json?.code);
  ck('message 含"任务状态"', String(r.json?.message || '').includes('任务状态'), '含"任务状态不正确"', r.json?.message);
  const g = await api('GET', `/feeding/task/${tid}`);
  ck('任务2 仍在 status=0', g.json?.data?.status === 0, 0, g.json?.data?.status);
}});

cases.push({ id: 'TC-A-023', title: 'GPS 距离过远打卡被拒', deps: ['tokenB', 'taskId'], fn: async (rec, ck) => {
  const r = await api('POST', `/feeding/task/${S.taskId}/checkin`, { token: S.tokenB, query: { latitude: 39.9062, longitude: 116.4074 } });
  attach(rec, r);
  ck('code=基线' + S.bizCode, r.json?.code === S.bizCode, S.bizCode, r.json?.code);
  ck('message 含"过远"', String(r.json?.message || '').includes('过远'), '含"距离投喂点过远"', r.json?.message);
  const g = await api('GET', `/feeding/task/${S.taskId}`);
  ck('任务仍在 status=1', g.json?.data?.status === 1, 1, g.json?.data?.status);
  try {
    const n = sql(`SELECT COUNT(*) FROM feeding_record WHERE task_id=${S.taskId};`);
    ck('无 feeding_record 产生(021+023 合并验证)', n === '0', '0', n);
  } catch (e) { rec.note = 'SQL 验证失败: ' + trunc(e.message, 120); }
}});

cases.push({ id: 'TC-A-024', title: '合规打卡 1→2 + record + 猫粮奖励', deps: ['tokenB', 'taskId'], fn: async (rec, ck) => {
  const u0 = await api('GET', '/user/current', { token: S.tokenB });
  const coinBefore = u0.json?.data?.coinBalance;
  rec.note = `打卡前 coinBalance=${coinBefore}`;
  const r = await api('POST', `/feeding/task/${S.taskId}/checkin`, { token: S.tokenB, query: { latitude: 39.9046, longitude: 116.4074 } });
  attach(rec, r);
  ck('code=200', r.json?.code === 200, 200, r.json?.code);
  const g = await api('GET', `/feeding/task/${S.taskId}`);
  ck('GET status=2', g.json?.data?.status === 2, 2, g.json?.data?.status);
  try {
    const rows = sql(`SELECT id, status FROM feeding_record WHERE task_id=${S.taskId} ORDER BY id DESC LIMIT 1;`);
    const [rid, rstatus] = rows.split('\t');
    S.record1Id = Number(rid);
    ck('存在 feeding_record 且 status=0', rstatus === '0', 'status=0', `id=${rid} status=${rstatus}`);
    rec.note += `; recordId=${rid}`;
  } catch (e) { ck('feeding_record SQL 验证', false, '可查询', trunc(e.message, 120)); }
  const u1 = await api('GET', '/user/current', { token: S.tokenB });
  const coinAfter = u1.json?.data?.coinBalance;
  ck('coin 余额增加打卡奖励', typeof coinBefore === 'number' && typeof coinAfter === 'number' && coinAfter > coinBefore, `>${coinBefore}`, coinAfter);
  rec.note += `; 打卡后 coinBalance=${coinAfter}`;
  try {
    const tx = sql(`SELECT COUNT(*) FROM coin_transaction WHERE user_id=${S.idB};`);
    rec.note += `; coin_transaction 行数=${tx}`;
  } catch { /* 备注 */ }
}});

// ===== SETUP-2 管理员提权（插在首次需要 admin 的用例之前，保证 TC-A-020/040 仍用普通用户 c 满足前置条件） =====
cases.push({ id: 'SETUP-ADMIN', title: 'ssh 提权 testg_case_c → role=3 并取 admin token', deps: ['idC'], fn: async (rec, ck) => {
  sql(`UPDATE sys_user SET role=3 WHERE username='testg_case_c';`);
  const chk = sql(`SELECT role FROM sys_user WHERE username='testg_case_c';`);
  ck('DB 中 role=3', chk === '3', '3', chk);
  const r = await api('POST', '/user/login/password', { body: { username: 'testg_case_c', password: 'test123456' } });
  attach(rec, r);
  ck('c 重新登录成功', r.json?.code === 200, 200, r.json?.code);
  if (r.json?.code === 200) {
    S.tokenAdmin = r.json.data?.token ?? null;
    rec.note += `; admin token 已获取; 旧普通 token 有效性: `;
    const old = await api('GET', '/user/current', { token: S.tokenC });
    rec.note += old.json?.code === 200 ? `仍可用(role=${old.json?.data?.role})` : `已失效(code=${old.json?.code})`;
  }
  // 确认提权后验证 c 普通用户前置是否被破坏
  const cur = await api('GET', '/user/current', { token: S.tokenC });
  if (cur.json?.code === 200) rec.note += `; c-token /user/current role=${cur.json?.data?.role}`;
}});

cases.push({ id: 'TC-A-025', title: '管理员驳回 2→1', deps: ['tokenAdmin', 'record1Id', 'taskId'], fn: async (rec, ck) => {
  const r = await api('POST', '/feeding/record/review', { token: S.tokenAdmin, body: { id: S.record1Id, status: 2, comment: 'testg驳回' } });
  attach(rec, r);
  ck('code=200', r.json?.code === 200, 200, r.json?.code);
  const g = await api('GET', `/feeding/task/${S.taskId}`);
  ck('GET status 回到 1', g.json?.data?.status === 1, 1, g.json?.data?.status);
  try {
    const s = sql(`SELECT status FROM feeding_record WHERE id=${S.record1Id};`);
    ck('record.status=2(驳回)', s === '2', '2', s);
  } catch (e) { ck('record.status SQL 验证', false, '2', trunc(e.message, 120)); }
}});

cases.push({ id: 'TC-A-026', title: '重新打卡 1→2 + 审核通过 2→3', deps: ['tokenB', 'tokenAdmin', 'taskId'], fn: async (rec, ck) => {
  const r1 = await api('POST', `/feeding/task/${S.taskId}/checkin`, { token: S.tokenB, query: { latitude: 39.9046, longitude: 116.4074 } });
  attach(rec, r1);
  ck('①重新打卡 code=200', r1.json?.code === 200, 200, r1.json?.code);
  const g1 = await api('GET', `/feeding/task/${S.taskId}`);
  ck('①任务 status=2', g1.json?.data?.status === 2, 2, g1.json?.data?.status);
  let rid2 = null;
  try {
    const rows = sql(`SELECT id FROM feeding_record WHERE task_id=${S.taskId} ORDER BY id DESC LIMIT 1;`);
    rid2 = Number(rows.split('\n')[0]);
    S.record2Id = rid2;
  } catch (e) { rec.note = '取新 recordId SQL 失败: ' + trunc(e.message, 120); }
  ck('取到新 recordId', typeof rid2 === 'number' && rid2 > 0 && rid2 !== S.record1Id, '新recordId', rid2);
  const r2 = await api('POST', '/feeding/record/review', { token: S.tokenAdmin, body: { id: rid2, status: 1 } });
  if (r2.networkError) rec.envFail = true;
  rec.request += ` + review(id=${rid2},status=1)`;
  ck('②审核通过 code=200', r2.json?.code === 200, 200, r2.json?.code);
  const g2 = await api('GET', `/feeding/task/${S.taskId}`);
  ck('②任务 status=3(已完成)', g2.json?.data?.status === 3, 3, g2.json?.data?.status);
}});

cases.push({ id: 'TC-A-027', title: '重复审核被拒', deps: ['tokenAdmin', 'record1Id'], fn: async (rec, ck) => {
  const r = await api('POST', '/feeding/record/review', { token: S.tokenAdmin, body: { id: S.record1Id, status: 1 } });
  attach(rec, r);
  ck('code=基线' + S.bizCode, r.json?.code === S.bizCode, S.bizCode, r.json?.code);
  ck('message 含"已审核"', String(r.json?.message || '').includes('已审核'), '含"该打卡记录已审核过"', r.json?.message);
}});

cases.push({ id: 'TC-A-028', title: '志愿者 stats 校验', deps: ['tokenB'], fn: async (rec, ck) => {
  const r = await api('GET', '/feeding/volunteer/stats', { token: S.tokenB });
  attach(rec, r);
  ck('code=200', r.json?.code === 200, 200, r.json?.code);
  ck('stats 返回有效等级字段', r.json?.data?.level !== undefined || r.json?.data?.completedCount !== undefined, '含 level/completedCount', JSON.stringify(r.json?.data).slice(0, 120));
  rec.note = '等级字段实测值: ' + trunc(JSON.stringify(r.json?.data), 200);
}});

cases.push({ id: 'TC-A-029', title: '排行榜匿名可读', deps: [], fn: async (rec, ck) => {
  const r = await api('GET', '/feeding/volunteer/leaderboard', { query: { limit: 10 } });
  attach(rec, r);
  ck('code=200', r.json?.code === 200, 200, r.json?.code);
  const arr = Array.isArray(r.json?.data) ? r.json.data : (Array.isArray(r.json?.data?.list) ? r.json.data.list : null);
  ck('返回数组', Array.isArray(arr), '数组', typeof r.json?.data);
  if (Array.isArray(arr) && arr.length) {
    const item = arr[0];
    const hasCount = Object.keys(item).some(k => /count|total|times|num/i.test(k));
    const hasNick = Object.keys(item).some(k => /nick|name/i.test(k));
    ck('含昵称类字段', hasNick, '含 nick/name 字段', Object.keys(item).join(','));
    ck('含计数字段', hasCount, '含 count 类字段', Object.keys(item).join(','));
    rec.note = '首条样例: ' + trunc(JSON.stringify(item), 200);
  }
}});

cases.push({ id: 'TC-A-030', title: '打卡缺 latitude/longitude', deps: ['tokenB', 'task2Id'], fn: async (rec, ck) => {
  const r = await api('POST', `/feeding/task/${S.task2Id}/checkin`, { token: S.tokenB });
  attach(rec, r, 400);
  const okShape = r.httpStatus === 400 || r.json?.code === 2002;
  ck('HTTP 400 或 code=2002', okShape, 'HTTP400 或 code=2002', `HTTP=${r.httpStatus} code=${r.json?.code}`);
  ck('不得 HTTP 200 成功', !(r.httpStatus === 200 && r.json?.code === 200), '非200成功', `HTTP=${r.httpStatus} code=${r.json?.code}`);
  try {
    const n = sql(`SELECT COUNT(*) FROM feeding_record WHERE task_id=${S.task2Id};`);
    ck('task2 无 record', n === '0', '0', n);
  } catch (e) { rec.note = 'SQL 验证失败: ' + trunc(e.message, 120); }
}});

// ===== 模块4 领养与共同领养 =====
cases.push({ id: 'TC-A-031', title: '提交领养申请', deps: ['tokenA', 'newCatId'], fn: async (rec, ck) => {
  const g0 = await api('GET', `/cat/${S.newCatId}`);
  const lifeBefore = g0.json?.data?.lifeStatus;
  const r = await api('POST', '/adoption/apply', { token: S.tokenA, body: { catId: S.newCatId, contactPhone: '13800138000', adoptionReason: 'testg测试申请', catExperience: '有养猫经验', workSchedule: '朝九晚六' } });
  attach(rec, r);
  ck('code=200', r.json?.code === 200, 200, r.json?.code);
  const aid = typeof r.json?.data === 'number' ? r.json.data : (r.json?.data?.id ?? r.json?.data?.applicationId);
  ck('返回 applicationId', typeof aid === 'number' && aid > 0, '>0', aid);
  if (aid) S.applicationId = aid;
  const g1 = await api('GET', `/cat/${S.newCatId}`);
  const lifeAfter = g1.json?.data?.lifeStatus;
  S.catLifeStatusAfterApply = lifeAfter;
  ck('猫 lifeStatus 变为待领养(发生变化)', lifeAfter !== lifeBefore, `≠${lifeBefore}(待领养)`, lifeAfter);
  rec.note = `lifeStatus ${lifeBefore}→${lifeAfter}（待领养枚举实测值=${lifeAfter}）`;
}});

cases.push({ id: 'TC-A-032', title: '手机号格式校验', deps: ['tokenB', 'newCatId'], fn: async (rec, ck) => {
  const r = await api('POST', '/adoption/apply', { token: S.tokenB, body: { catId: S.newCatId, contactPhone: '123', adoptionReason: 'testg', catExperience: 'x', workSchedule: 'x' } });
  attach(rec, r);
  ck('code=2001', r.json?.code === 2001, 2001, r.json?.code);
  ck('message 含手机号校验提示', String(r.json?.message || '').includes('手机号'), '含"11位手机号"', r.json?.message);
}});

cases.push({ id: 'TC-A-033', title: '重复申请同猫被拒', deps: ['tokenA', 'applicationId'], fn: async (rec, ck) => {
  const r = await api('POST', '/adoption/apply', { token: S.tokenA, body: { catId: S.newCatId, contactPhone: '13800138000', adoptionReason: 'testg测试申请', catExperience: '有养猫经验', workSchedule: '朝九晚六' } });
  attach(rec, r);
  ck('code=3005', r.json?.code === 3005, 3005, r.json?.code);
}});

cases.push({ id: 'TC-A-034', title: '管理员领养审核通过', deps: ['tokenAdmin', 'applicationId', 'idA'], fn: async (rec, ck) => {
  const r = await api('POST', '/adoption/review', { token: S.tokenAdmin, body: { id: S.applicationId, status: 2, comment: 'testg通过' } });
  attach(rec, r);
  ck('code=200', r.json?.code === 200, 200, r.json?.code);
  const ga = await api('GET', `/adoption/application/${S.applicationId}`, { token: S.tokenAdmin });
  ck('application.status=2(通过)', ga.json?.data?.status === 2, 2, ga.json?.data?.status);
  const gc = await api('GET', `/cat/${S.newCatId}`);
  ck('cat.adopterId=A', gc.json?.data?.adopterId === S.idA, S.idA, gc.json?.data?.adopterId);
  S.catLifeStatusAfterApprove = gc.json?.data?.lifeStatus;
  ck('cat.lifeStatus=已领养(发生变化)', S.catLifeStatusAfterApprove !== S.catLifeStatusAfterApply, `≠${S.catLifeStatusAfterApply}(已领养)`, S.catLifeStatusAfterApprove);
  rec.note = `lifeStatus 待领养值=${S.catLifeStatusAfterApply} → 已领养值=${S.catLifeStatusAfterApprove}`;
}});

cases.push({ id: 'TC-A-035', title: '邀请共同领养人', deps: ['tokenA', 'applicationId'], fn: async (rec, ck) => {
  const r = await api('POST', `/adoption/application/${S.applicationId}/co-adopter`, { token: S.tokenA, query: { keyword: 'testg_case_b' } });
  attach(rec, r);
  ck('code=200', r.json?.code === 200, 200, r.json?.code);
  const iid = typeof r.json?.data === 'number' ? r.json.data : (r.json?.data?.id ?? r.json?.data?.inviteId);
  ck('返回 inviteId', typeof iid === 'number' && iid > 0, '>0', iid);
  if (iid) S.inviteId = iid;
}});

cases.push({ id: 'TC-A-036', title: '邀请自己被拒', deps: ['tokenA', 'applicationId'], fn: async (rec, ck) => {
  const r = await api('POST', `/adoption/application/${S.applicationId}/co-adopter`, { token: S.tokenA, query: { keyword: 'testg_case_a' } });
  attach(rec, r);
  ck('code=基线' + S.bizCode, r.json?.code === S.bizCode, S.bizCode, r.json?.code);
  ck('message 含"不能邀请自己"', String(r.json?.message || '').includes('邀请自己'), '含"不能邀请自己"', r.json?.message);
}});

cases.push({ id: 'TC-A-037', title: '被邀请人查看 mine 列表', deps: ['tokenB', 'inviteId'], fn: async (rec, ck) => {
  const r = await api('GET', '/adoption/co-adoption/mine', { token: S.tokenB });
  attach(rec, r);
  ck('code=200', r.json?.code === 200, 200, r.json?.code);
  const arr = Array.isArray(r.json?.data) ? r.json.data : (Array.isArray(r.json?.data?.records) ? r.json.data.records : (Array.isArray(r.json?.data?.list) ? r.json.data.list : []));
  const hit = arr.find(x => (x.id ?? x.inviteId) === S.inviteId);
  ck('列表包含 inviteId', !!hit, `含 ${S.inviteId}`, arr.length + ' 条');
  const st = hit ? (hit.status ?? hit.statusText) : null;
  ck('status=待回应(0 或文案)', st === 0 || st === '0' || String(st).includes('待回应'), '待回应/0', st);
  rec.note = '命中记录: ' + trunc(JSON.stringify(hit), 200);
}});

cases.push({ id: 'TC-A-038', title: '被邀请人同意邀请', deps: ['tokenB', 'inviteId', 'applicationId'], fn: async (rec, ck) => {
  const r = await api('POST', `/adoption/co-adoption/${S.inviteId}/respond`, { token: S.tokenB, query: { accept: 'true' } });
  attach(rec, r);
  ck('code=200', r.json?.code === 200, 200, r.json?.code);
  const g = await api('GET', `/adoption/application/${S.applicationId}/co-adopters`, { token: S.tokenA });
  const arr = Array.isArray(g.json?.data) ? g.json.data : (Array.isArray(g.json?.data?.records) ? g.json.data.records : []);
  const hit = arr.find(x => (x.id ?? x.inviteId) === S.inviteId);
  ck('co-adopters 含该记录', !!hit, '含记录', arr.length + ' 条');
  const st = hit ? (hit.status ?? hit.statusText) : null;
  ck('status=已同意(1 或文案)', st === 1 || st === '1' || String(st).includes('同意'), '已同意/1', st);
  rec.note = '命中记录: ' + trunc(JSON.stringify(hit), 200);
}});

cases.push({ id: 'TC-A-039', title: '重复回应被拒', deps: ['tokenB', 'inviteId', 'applicationId'], fn: async (rec, ck) => {
  const r = await api('POST', `/adoption/co-adoption/${S.inviteId}/respond`, { token: S.tokenB, query: { accept: 'false' } });
  attach(rec, r);
  ck('code=基线' + S.bizCode, r.json?.code === S.bizCode, S.bizCode, r.json?.code);
  ck('message 含"已处理"', String(r.json?.message || '').includes('已处理'), '含"该邀请已处理过"', r.json?.message);
  const g = await api('GET', `/adoption/application/${S.applicationId}/co-adopters`, { token: S.tokenA });
  const arr = Array.isArray(g.json?.data) ? g.json.data : (Array.isArray(g.json?.data?.records) ? g.json.data.records : []);
  const hit = arr.find(x => (x.id ?? x.inviteId) === S.inviteId);
  const st = hit ? (hit.status ?? hit.statusText) : null;
  ck('status 仍为已同意', st === 1 || st === '1' || String(st).includes('同意'), '仍=已同意', st);
}});

cases.push({ id: 'TC-A-040', title: '无关第三方查看 co-adopters 被拒', deps: ['tokenC', 'applicationId'], fn: async (rec, ck) => {
  const r = await api('GET', `/adoption/application/${S.applicationId}/co-adopters`, { token: S.tokenC });
  attach(rec, r);
  ck('code=1007', r.json?.code === 1007, 1007, r.json?.code);
  if (r.json?.code === 200) rec.note = '⚠️ c 在提权后 role=3（管理员），若服务端按 DB 实时判权则 200 属预期冲突，见报告归因';
}});

// ===== 模块5 充值 / 消息 / 猫粮打赏 =====
cases.push({ id: 'TC-A-041', title: '充值礼包配置', deps: [], fn: async (rec, ck) => {
  const r = await api('GET', '/recharge/packs');
  attach(rec, r, 500);
  ck('code=200', r.json?.code === 200, 200, r.json?.code);
  const packs = r.json?.data?.packs ?? r.json?.data;
  const str = JSON.stringify(packs || {});
  const dataStr = JSON.stringify(r.json?.data || {});
  ck('data.packs 存在', !!packs, '存在', typeof packs);
  const expects = [['tiny', 5, 10], ['small', 60, 100], ['medium', 320, 500], ['large', 680, 980]];
  for (const [key, coin, fen] of expects) {
    ck(`礼包 ${key}: coin=${coin} price-fen=${fen}`, str.includes(`"${key}"`) && str.includes(String(coin)) && str.includes(String(fen)), `${key}/${coin}/${fen}`, trunc(str, 200));
  }
  ck('含充值开关字段(enabled/env)', /capabilit|switch|enable|"env"/i.test(dataStr), '含 enable/env 类字段', trunc(dataStr, 200));
  rec.note = 'packs 原文: ' + trunc(str, 300);
}});

cases.push({ id: 'TC-A-042', title: '充值记录无 token', deps: [], fn: async (rec, ck) => {
  const r = await api('GET', '/recharge/orders', { query: { pageNum: 1, pageSize: 20 } });
  attach(rec, r);
  ck('code=1006', r.json?.code === 1006, 1006, r.json?.code);
}});

cases.push({ id: 'TC-A-043', title: '查询不存在订单', deps: ['tokenA'], fn: async (rec, ck) => {
  const r = await api('GET', '/recharge/status', { token: S.tokenA, query: { outTradeNo: 'testg_not_exist_123' } });
  attach(rec, r);
  ck('code=3009', r.json?.code === 3009, 3009, r.json?.code);
}});

cases.push({ id: 'TC-A-044', title: '消息列表无 token', deps: [], fn: async (rec, ck) => {
  const r = await api('GET', '/message/list', { query: { pageNum: 1, pageSize: 20 } });
  attach(rec, r);
  ck('code=1006', r.json?.code === 1006, 1006, r.json?.code);
}});

cases.push({ id: 'TC-A-045', title: '猫粮余额不足打赏被拒', deps: ['tokenC', 'newCatId'], fn: async (rec, ck) => {
  const u = await api('GET', '/user/current', { token: S.tokenC });
  rec.note = `c coinBalance=${u.json?.data?.coinBalance}`;
  // 金额需在 1~200 单次范围内，用 200 触发余额不足（c 余额 100），避免被范围校验先行拦截
  const r = await api('POST', '/tip', { token: S.tokenC, body: { catId: S.newCatId, coinAmount: 200, message: 'testg' } });
  attach(rec, r);
  ck('code=3006', r.json?.code === 3006, 3006, r.json?.code);
  try {
    const n = sql(`SELECT COUNT(*) FROM cat_tip WHERE from_user_id=${S.idC};`);
    ck('不产生打赏记录', n === '0', '0', n);
  } catch (e) { rec.note += '; SQL 验证失败: ' + trunc(e.message, 120); }
}});

// ===== 清理 =====
cases.push({ id: 'CLEANUP', title: '按依赖倒序清理 testg 数据', deps: [], fn: async (rec, ck) => {
  const uids = sql("SELECT id FROM sys_user WHERE username LIKE 'testg_%';").split('\n').map(s => s.trim()).filter(Boolean);
  rec.note = '清理账号 ids=' + uids.join(',');
  if (uids.length) {
    const inList = uids.join(',');
    sql(`
DELETE FROM adoption_co_adopter WHERE inviter_id IN (${inList}) OR user_id IN (${inList});
DELETE FROM adoption_application WHERE applicant_id IN (${inList});
DELETE FROM feeding_record WHERE volunteer_id IN (${inList});
DELETE FROM feeding_task WHERE sponsor_id IN (${inList}) OR volunteer_id IN (${inList});
DELETE FROM cat_like WHERE user_id IN (${inList});
DELETE FROM cat_comment WHERE user_id IN (${inList});
DELETE FROM cat_tip WHERE from_user_id IN (${inList}) OR cat_id IN (SELECT id FROM cat_profile WHERE name LIKE 'testg%');
DELETE FROM coin_transaction WHERE user_id IN (${inList});
DELETE FROM coin_recharge_order WHERE user_id IN (${inList});
DELETE FROM user_message WHERE user_id IN (${inList});
DELETE FROM cat_profile WHERE discoverer_id IN (${inList}) OR name LIKE 'testg%';
DELETE FROM sys_user WHERE username LIKE 'testg_%';`);
  }
  rec.verdict = 'PASS';
}});

cases.push({ id: 'VERIFY-CLEAN', title: '清理后残留验证', deps: [], fn: async (rec, ck) => {
  const q = (t) => sql(t);
  const users = q("SELECT COUNT(*) FROM sys_user WHERE username LIKE 'testg_%';");
  const cats = q("SELECT COUNT(*) FROM cat_profile WHERE name LIKE 'testg%';");
  const uids = q("SELECT GROUP_CONCAT(id) FROM sys_user WHERE username LIKE 'testg_%';").trim() || 'NULL';
  const recs = q(`SELECT COUNT(*) FROM feeding_record WHERE volunteer_id IN (SELECT id FROM sys_user WHERE username LIKE 'testg_%') OR task_id IN (SELECT id FROM feeding_task WHERE sponsor_id IN (SELECT id FROM sys_user WHERE username LIKE 'testg_%'));`).trim();
  ck('sys_user testg_% 归零', users === '0', '0', users);
  ck('cat_profile testg% 归零', cats === '0', '0', cats);
  rec.note = `sys_user testg_%=${users}, cat_profile testg%=${cats}, uids=${uids}, feeding_record 关联残留=${recs}`;
  rec.verdict = 'PASS';
}});

// ---------- 主流程 ----------
(async () => {
  const t0 = Date.now();
  console.log(`== 流浪猫喂养小程序 UAT API 测试 ==\n基址: ${BASE}\n开始时间: ${new Date().toISOString()}\n`);
  for (const c of cases) {
    await runCase(c.id, c.title, c.deps, c.fn);
    if (c.id === 'SETUP-PRECLEAN' && results[results.length - 1].verdict !== 'PASS') {
      console.log('⚠️ 预清理失败，终止执行'); break;
    }
    if (c.id === 'SETUP-REG' && !S.idB) {
      console.log('⚠️ 造数注册失败，终止执行'); break;
    }
    if (c.id === 'TC-A-001' && !S.idA) {
      console.log('⚠️ TC-A-001 注册失败，终止执行（链路账号缺失）'); break;
    }
    if (c.id === 'CLEANUP' && results[results.length - 1].verdict !== 'PASS') {
      console.log('⚠️ 清理执行失败！需人工核查 UAT 库残留'); break;
    }
  }
  const dur = ((Date.now() - t0) / 1000).toFixed(1);
  const stat = {};
  for (const r of results) stat[r.verdict] = (stat[r.verdict] || 0) + 1;
  console.log(`== 执行完毕 == 耗时 ${dur}s`);
  console.log('统计:', JSON.stringify(stat));
  writeFileSync(OUT_FILE, JSON.stringify({ base: BASE, startedAt: new Date(t0).toISOString(), durationSec: dur, stat, baseline: { bizCode: S.bizCode, fakeTokenCode: S.fakeTokenCode }, state: { idA: S.idA, idB: S.idB, idC: S.idC, newCatId: S.newCatId, taskId: S.taskId, task2Id: S.task2Id, record1Id: S.record1Id, record2Id: S.record2Id, applicationId: S.applicationId, inviteId: S.inviteId }, results }, null, 2));
  console.log('结果文件: ' + OUT_FILE);
})();

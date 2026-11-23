/**
 * UAT 验证：猫咪数据来源详情页手工回填（作者 / 原文地点 / 发布时间）
 * 运行：node uat-test-20261109/cat-source-backfill-uat.mjs
 */
import { spawnSync } from 'node:child_process';

const BASE = 'http://47.97.253.32:8082/api';
const HOST = 'root@47.97.253.32';
const STAMP = Date.now().toString().slice(-8);
const TITLE = `BACKFILL-UAT-${STAMP}`;
const POST_ID = `BACKFILL-${STAMP}`;
const ADMIN = { username: 'p0_uat_admin_1794611879', password: 'test123456' };
const NORMAL_USER = { username: `bf_uat_${STAMP}`, password: 'test123456' };
const results = [];
let clueId = null;
let adminToken = null;
let userToken = null;

function sql(query) {
  const r = spawnSync('ssh', ['-o', 'BatchMode=yes', '-o', 'ConnectTimeout=15', HOST,
    'docker', 'exec', '-i', 'straycat-sit-mysql', 'sh', '-c',
    `'mysql -ustraycat -p"$MYSQL_PASSWORD" stray_cat -N -B'`],
    { input: query, encoding: 'utf8', timeout: 30000 });
  if (r.status !== 0) throw new Error('SQL_FAILED: ' + (r.stderr || r.stdout || r.status));
  return (r.stdout || '').trim();
}

async function api(method, path, { token, body, query } = {}) {
  let url = BASE + path;
  if (query) url += '?' + new URLSearchParams(query).toString();
  const headers = { 'Content-Type': 'application/json' };
  if (token) headers.Authorization = `Bearer ${token}`;
  const r = await fetch(url, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body)
  });
  const json = await r.json().catch(() => ({}));
  return { status: r.status, json };
}

function check(name, ok, expected, actual, note = '') {
  results.push({ name, pass: !!ok, expected, actual, note });
  console.log(`${ok ? 'PASS' : 'FAIL'} ${name} expected=${JSON.stringify(expected)} actual=${JSON.stringify(actual)} ${note}`);
}

async function login(username, password) {
  const r = await api('POST', '/user/login/password', { body: { username, password } });
  if (r.json?.code !== 200) throw new Error('登录失败 ' + username + ': ' + JSON.stringify(r.json));
  return r.json.data.token;
}

function redisDel(token) {
  if (!token) return;
  try {
    spawnSync('ssh', ['-o', 'BatchMode=yes', HOST, 'docker', 'exec', 'straycat-sit-redis', 'sh', '-c',
      `redis-cli -a "$REDIS_PASSWORD" DEL token:${token} >/dev/null 2>&1 || true`],
      { encoding: 'utf8', timeout: 30000 });
  } catch (e) { /* 清理失败不阻断测试 */ }
}

try {
  // 准备管理员与普通用户
  adminToken = await login(ADMIN.username, ADMIN.password);
  const createdUser = await api('POST', '/admin/user/create', {
    token: adminToken,
    body: { ...NORMAL_USER, nickname: '回填权限测试', role: 0 }
  });
  check('创建临时普通用户', createdUser.json?.code === 200, 200, createdUser.json?.code);
  userToken = await login(NORMAL_USER.username, NORMAL_USER.password);

  const created = await api('POST', '/admin/cat-source/save', {
    token: adminToken,
    body: { platform: 'UAT回填测试', sourcePostId: POST_ID, title: TITLE }
  });
  check('创建测试线索', created.json?.code === 200, 200, created.json?.code);
  clueId = created.json?.data;
  if (!clueId) throw new Error('未拿到线索 id');

  const before = await api('GET', `/admin/cat-source/${clueId}`, { token: adminToken });
  check('初始字段为空', !before.json?.data?.author && !before.json?.data?.sourceLocation && !before.json?.data?.publishTime,
    'null/null/null', `${before.json?.data?.author}/${before.json?.data?.sourceLocation}/${before.json?.data?.publishTime}`);

  const filled = {
    author: '回填作者' + STAMP,
    sourceLocation: '湖北武汉洪山区测试路1号',
    publishTime: '2026-11-20 13:45:00'
  };
  const back = await api('POST', `/admin/cat-source/${clueId}/backfill`, { token: adminToken, body: filled });
  check('回填保存成功', back.json?.code === 200, 200, back.json?.code, back.json?.message || '');

  const after = await api('GET', `/admin/cat-source/${clueId}`, { token: adminToken });
  const d = after.json?.data || {};
  check('详情作者已更新', d.author === filled.author, filled.author, d.author);
  check('详情地点已更新', d.sourceLocation === filled.sourceLocation, filled.sourceLocation, d.sourceLocation);
  check('详情时间已更新', String(d.publishTime).slice(0, 19).replace('T', ' ') === filled.publishTime,
    filled.publishTime, d.publishTime);

  const list = await api('GET', '/admin/cat-source/list', {
    token: adminToken, query: { keyword: TITLE, pageNum: 1, pageSize: 10 }
  });
  const row = list.json?.data?.records?.[0] || {};
  check('列表同步作者', row.author === filled.author, filled.author, row.author);
  check('列表同步地点', row.sourceLocation === filled.sourceLocation, filled.sourceLocation, row.sourceLocation);
  check('列表同步时间', String(row.publishTime || '').slice(0, 19).replace('T', ' ') === filled.publishTime,
    filled.publishTime, row.publishTime);

  const cleared = await api('POST', `/admin/cat-source/${clueId}/backfill`, {
    token: adminToken, body: { author: '', sourceLocation: '', publishTime: '' }
  });
  const afterClear = await api('GET', `/admin/cat-source/${clueId}`, { token: adminToken });
  check('清空字段成功', cleared.json?.code === 200 && !afterClear.json?.data?.author
    && !afterClear.json?.data?.sourceLocation && !afterClear.json?.data?.publishTime,
  'code=200 且三字段为空', `code=${cleared.json?.code}, ${JSON.stringify(afterClear.json?.data)}`.slice(0, 160));

  const invalid = await api('POST', `/admin/cat-source/${clueId}/backfill`, {
    token: adminToken, body: { author: '', sourceLocation: '', publishTime: 'not-a-time' }
  });
  check('非法时间被拦截', invalid.json?.code === 2001, 2001, invalid.json?.code, invalid.json?.message || '');

  const anon = await api('POST', `/admin/cat-source/${clueId}/backfill`, { body: filled });
  check('匿名访问被拦截', anon.json?.code === 1006, 1006, anon.json?.code);

  const noRole = await api('POST', `/admin/cat-source/${clueId}/backfill`, { token: userToken, body: filled });
  check('非管理员被拦截', noRole.json?.code === 1007, 1007, noRole.json?.code);

  sql(`UPDATE external_cat_source SET status=4 WHERE id=${clueId};`);
  const reported = await api('POST', `/admin/cat-source/${clueId}/backfill`, { token: adminToken, body: filled });
  check('已上报禁止回填', reported.json?.code !== 200 && /已上报/.test(reported.json?.message || ''),
    '非200且提示已上报', `${reported.json?.code} ${reported.json?.message || ''}`);
  sql(`UPDATE external_cat_source SET status=0 WHERE id=${clueId};`);

  const logs = sql(`SELECT COUNT(*) FROM admin_operation_log WHERE action='CAT_SOURCE_BACKFILL' AND target_user_id=${clueId};`);
  check('操作日志已写入（两次成功回填）', Number(logs) >= 2, '>=2', logs);

  const detailBeforeStatus = await api('GET', `/admin/cat-source/${clueId}`, { token: adminToken });
  check('回填未改变审核状态', detailBeforeStatus.json?.data?.status === 0, 0, detailBeforeStatus.json?.data?.status);
} catch (e) {
  check('脚本执行异常', false, '无异常', e.message);
} finally {
  if (clueId) {
    try {
      await api('DELETE', `/admin/cat-source/${clueId}`, { token: adminToken });
      console.log('已清理测试线索 #' + clueId);
    } catch (e) { console.log('清理测试线索失败:', e.message); }
  }
  redisDel(adminToken);
  redisDel(userToken);
  try {
    sql(`DELETE FROM sys_user WHERE username='${NORMAL_USER.username}';`);
    console.log('已清理临时普通用户 ' + NORMAL_USER.username);
  } catch (e) { console.log('清理临时用户失败:', e.message); }

  const pass = results.filter((r) => r.pass).length;
  const fail = results.length - pass;
  console.log(`\n结果：${pass} PASS / ${fail} FAIL`);
  process.exitCode = fail ? 1 : 0;
}

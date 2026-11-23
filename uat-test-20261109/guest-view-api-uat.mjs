/**
 * UAT 接口验证：爱猫搬家 / 寻找爱猫「查看免登、发布需登录」
 * 运行：node uat-test-20261109/guest-view-api-uat.mjs
 */
import { spawnSync } from 'node:child_process';

const BASE = 'http://47.97.253.32:8082/api';
const HOST = 'root@47.97.253.32';
const results = [];

function sql(query) {
  const r = spawnSync('ssh', ['-o', 'BatchMode=yes', '-o', 'ConnectTimeout=15', HOST,
    'docker', 'exec', '-i', 'straycat-sit-mysql', 'sh', '-c',
    `'mysql -ustraycat -p"$MYSQL_PASSWORD" stray_cat -N -B'`],
    { input: query, encoding: 'utf8', timeout: 30000 });
  if (r.status !== 0) throw new Error('SQL_FAILED: ' + (r.stderr || r.stdout || r.status));
  return (r.stdout || '').trim();
}

function check(name, ok, detail = '') {
  results.push({ name, pass: !!ok, detail });
  console.log(`${ok ? 'PASS' : 'FAIL'} ${name} ${detail}`);
}

async function call(method, path, { body, token } = {}) {
  const headers = { 'Content-Type': 'application/json' };
  if (token) headers.Authorization = `Bearer ${token}`;
  const r = await fetch(BASE + path, {
    method, headers, body: body === undefined ? undefined : JSON.stringify(body)
  });
  return r.json();
}

// 取一条在架转让帖与一条寻猫启事做详情验证
const transferId = sql(`SELECT id FROM cat_transfer_post WHERE status=1 ORDER BY id DESC LIMIT 1;`) || '0';
const lostCatId = sql(`SELECT id FROM lost_cat_post ORDER BY id DESC LIMIT 1;`) || '0';

console.log(`[准备] transferId=${transferId} lostCatId=${lostCatId}`);

// ---- 1. 游客查看：GET 全部放行 ----
const tList = await call('GET', '/transfer/posts?pageNum=1&pageSize=5');
check('游客可看搬家列表', tList.code === 200, `code=${tList.code} total=${tList.data && tList.data.total}`);

const tDetail = await call('GET', `/transfer/post/${transferId}`);
check('游客可看搬家详情', tDetail.code === 200 && !!tDetail.data, `code=${tDetail.code}`);

const lList = await call('GET', '/lost-cat/list?pageNum=1&pageSize=5');
check('游客可看寻猫列表', lList.code === 200, `code=${lList.code}`);

const lDetail = await call('GET', `/lost-cat/detail/${lostCatId}`);
check('游客可看寻猫详情', lDetail.code === 200 && !!lDetail.data, `code=${lDetail.code}`);

// ---- 2. 失效 token：后端按 1004 返回（前端 allowGuest 降级重试的触发条件）----
const bad = await call('GET', '/transfer/posts?pageNum=1&pageSize=5', { token: 'expired_fake_token' });
check('失效 token 返回 1004（触发前端游客降级）', bad.code === 1004, `code=${bad.code}`);

// ---- 3. 发布：无 token 一律 1006 拦截 ----
const pTransfer = await call('POST', '/transfer/post', {
  body: { catName: '未登录发布测试', gender: 1, ageMonths: 6, contactName: 'x', contactPhone: '13800138000', photos: '/uploads/x.jpg' }
});
check('游客发布搬家被拦截', pTransfer.code === 1006, `code=${pTransfer.code} msg=${pTransfer.message}`);

const pLost = await call('POST', '/lost-cat/create', {
  body: { catName: '未登录寻猫测试', coatDesc: '狸花', images: '/uploads/x.jpg', lostDate: '2026-11-20', contactWay: 'phone', contactValue: '13800138000' }
});
check('游客发布寻猫被拦截', pLost.code === 1006, `code=${pLost.code} msg=${pLost.message}`);

// ---- 4. 游客看「我的」类接口仍应 1006（不能被免登放行误伤）----
const mineT = await call('GET', '/transfer/mine');
check('游客看我的搬家仍拦截', mineT.code === 1006, `code=${mineT.code}`);

const mineL = await call('GET', '/lost-cat/mine');
check('游客看我的寻猫仍拦截', mineL.code === 1006, `code=${mineL.code}`);

const pass = results.filter((r) => r.pass).length;
console.log(`\n结果：${pass} PASS / ${results.length - pass} FAIL`);
process.exitCode = results.length === pass ? 0 : 1;

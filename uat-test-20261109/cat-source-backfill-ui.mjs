/**
 * UAT 浏览器验证：猫咪来源详情页手工回填交互
 * 运行：node uat-test-20261109/cat-source-backfill-ui.mjs
 */
import { spawnSync } from 'node:child_process';
import { chromium } from 'playwright';

const BASE = 'http://47.97.253.32:8082/api';
const ADMIN_URL = 'http://47.97.253.32:8083/admin/#/cat-source';
const HOST = 'root@47.97.253.32';
const ADMIN = { username: 'p0_uat_admin_1794611879', password: 'test123456' };
const STAMP = Date.now().toString().slice(-8);
const TITLE = `BACKFILL-UI-${STAMP}`;
const results = [];
let clueId = null;
let token = null;

function sql(query) {
  const r = spawnSync('ssh', ['-o', 'BatchMode=yes', '-o', 'ConnectTimeout=15', HOST,
    'docker', 'exec', '-i', 'straycat-sit-mysql', 'sh', '-c',
    `'mysql -ustraycat -p"$MYSQL_PASSWORD" stray_cat -N -B'`],
    { input: query, encoding: 'utf8', timeout: 30000 });
  if (r.status !== 0) throw new Error('SQL_FAILED: ' + (r.stderr || r.stdout || r.status));
  return (r.stdout || '').trim();
}

async function api(method, path, { body } = {}) {
  const r = await fetch(BASE + path, {
    method,
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
    body: body === undefined ? undefined : JSON.stringify(body)
  });
  return r.json();
}

function check(name, ok, detail = '') {
  results.push({ name, pass: !!ok, detail });
  console.log(`${ok ? 'PASS' : 'FAIL'} ${name} ${detail}`);
}

let browser;
try {
  const login = await fetch(BASE + '/user/login/password', {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(ADMIN)
  }).then((r) => r.json());
  if (login.code !== 200) throw new Error('登录失败: ' + JSON.stringify(login));
  token = login.data.token;

  const created = await api('POST', '/admin/cat-source/save', {
    body: { platform: 'UAT回填测试', sourcePostId: `BACKFILL-UI-${STAMP}`, title: TITLE }
  });
  clueId = created.data;
  if (!clueId) throw new Error('创建线索失败: ' + JSON.stringify(created));

  browser = await chromium.launch({ headless: true });
  const page = await browser.newPage({ viewport: { width: 1440, height: 1000 } });
  await page.addInitScript(({ t, u }) => {
    localStorage.setItem('admin-token', t);
    localStorage.setItem('admin-user', JSON.stringify(u));
  }, { t: token, u: login.data.user });

  await page.goto(ADMIN_URL, { waitUntil: 'networkidle' });
  const row = page.locator('.el-table__row').filter({ hasText: TITLE }).first();
  await row.waitFor({ timeout: 20000 });
  await row.getByText('查看').click();
  await page.getByText('来源信息（可回填）').waitFor({ timeout: 10000 });
  check('详情页显示可回填标题', true);

  const authorInput = page.locator('input[placeholder="按原帖人工核对后填写"]');
  const locationInput = page.locator('input[placeholder="如：湖北武汉"]');
  const timeInput = page.locator('input[placeholder="选择发布时间"]');
  check('三个字段均为可编辑输入框', await authorInput.count() === 1
    && await locationInput.count() === 1 && await timeInput.count() === 1);

  await authorInput.fill('UI回填作者' + STAMP);
  await locationInput.fill('湖北武汉洪山区UI测试路');
  await timeInput.fill('2026-11-19 09:30:00');
  await timeInput.press('Tab');
  await page.screenshot({ path: 'output/uat_cat_source_backfill_before_save.png', fullPage: false });
  await page.getByRole('button', { name: '保存来源信息' }).click();
  await page.getByText('来源信息已保存').first().waitFor({ timeout: 10000 });
  check('点击保存后提示成功', true);

  // 关闭再打开，验证持久化与列表同步
  await page.locator('.drawer-back-bar button').click();
  await page.locator('.el-table__row').filter({ hasText: TITLE }).first().getByText('查看').click();
  await page.getByText('来源信息（可回填）').waitFor({ timeout: 10000 });
  const savedAuthor = await page.locator('input[placeholder="按原帖人工核对后填写"]').inputValue();
  const savedLocation = await page.locator('input[placeholder="如：湖北武汉"]').inputValue();
  const savedTime = await page.locator('input[placeholder="选择发布时间"]').inputValue();
  check('重新打开后字段值保留', savedAuthor === 'UI回填作者' + STAMP
    && savedLocation === '湖北武汉洪山区UI测试路'
    && String(savedTime).startsWith('2026-11-19 09:30'),
  `${savedAuthor} / ${savedLocation} / ${savedTime}`);
  await page.waitForTimeout(800);
  await page.screenshot({ path: 'output/uat_cat_source_backfill_detail.png', fullPage: false });

  // 已上报状态应为只读
  sql(`UPDATE external_cat_source SET status=4 WHERE id=${clueId};`);
  await page.reload({ waitUntil: 'networkidle' });
  await page.locator('.el-radio-button').filter({ hasText: '已上报' }).click();
  await page.waitForTimeout(500);
  await page.locator('.el-table__row').filter({ hasText: TITLE }).first().getByText('查看').click();
  await page.getByText('来源信息（可回填）').waitFor({ timeout: 10000 });
  check('已上报线索无编辑输入框', await page.locator('input[placeholder="按原帖人工核对后填写"]').count() === 0
    && await page.getByRole('button', { name: '保存来源信息' }).count() === 0);
  check('已上报线索仍显示作者文本', await page.getByText('UI回填作者' + STAMP).count() > 0);
  await page.screenshot({ path: 'output/uat_cat_source_backfill_reported.png', fullPage: false });
} catch (e) {
  check('脚本执行异常', false, e.message);
} finally {
  if (browser) await browser.close();
  if (clueId) {
    try {
      sql(`UPDATE external_cat_source SET status=0 WHERE id=${clueId};`);
      await api('DELETE', `/admin/cat-source/${clueId}`);
      console.log('已清理测试线索 #' + clueId);
    } catch (e) { console.log('清理失败:', e.message); }
  }
  const pass = results.filter((r) => r.pass).length;
  console.log(`\n结果：${pass} PASS / ${results.length - pass} FAIL`);
  process.exitCode = results.length === pass ? 0 : 1;
}

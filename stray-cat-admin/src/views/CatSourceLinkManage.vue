<template>
  <div class="page">
    <div class="page-head">
      <span class="page-title">链接采集管理</span>
      <div class="head-actions">
        <el-button size="small" @click="load">刷新</el-button>
        <el-button size="small" @click="openImport">批量导入</el-button>
        <el-button size="small" @click="onExport">导出待采集清单</el-button>
        <el-button size="small" type="primary" @click="openCreate">+ 新增链接</el-button>
      </div>
    </div>

    <el-alert
      type="info"
      :closable="false"
      show-icon
      class="tip"
      title="集中管理外部猫咪线索链接，替代「本地脚本 → 手工填 CSV → 粘贴 JSON」的割裂流程。选中链接点「回填到线索」，会自动写入猫咪数据来源：已有线索则更新来源链接，不存在则新建一条待审核线索。有效性判定基于是否含有效 token，最终请以「打开验证」人工确认。"
    />

    <!-- 统计卡 -->
    <div class="stat-row">
      <div class="stat-card" @click="setStatus(null)">
        <div class="stat-num">{{ stats.total || 0 }}</div>
        <div class="stat-label">全部链接</div>
      </div>
      <div class="stat-card warn" @click="setStatus(0)">
        <div class="stat-num">{{ stats.pending || 0 }}</div>
        <div class="stat-label">待采集</div>
      </div>
      <div class="stat-card ok" @click="setStatus(1)">
        <div class="stat-num">{{ stats.valid || 0 }}</div>
        <div class="stat-label">有效（含token）</div>
      </div>
      <div class="stat-card danger" @click="setStatus(2)">
        <div class="stat-num">{{ stats.invalid || 0 }}</div>
        <div class="stat-label">失效</div>
      </div>
      <div class="stat-card done" @click="setStatus(3)">
        <div class="stat-num">{{ stats.backfilled || 0 }}</div>
        <div class="stat-label">已回填线索</div>
      </div>
    </div>

    <div class="filter-row">
      <el-radio-group v-model="status" @change="reload">
        <el-radio-button :value="0">待采集</el-radio-button>
        <el-radio-button :value="1">有效</el-radio-button>
        <el-radio-button :value="2">失效</el-radio-button>
        <el-radio-button :value="3">已回填</el-radio-button>
        <el-radio-button :value="null">全部</el-radio-button>
      </el-radio-group>
      <el-select v-model="hasToken" placeholder="Token 状态" clearable style="width: 150px" @change="reload">
        <el-option label="含 token" :value="1" />
        <el-option label="无 token" :value="0" />
      </el-select>
      <el-input v-model="keyword" placeholder="标题 / 帖子ID / 链接" clearable style="width: 240px" @keyup.enter="reload" />
      <el-button size="small" @click="reload">搜索</el-button>
      <span class="muted">共 {{ total }} 条</span>
    </div>

    <!-- 批量操作条 -->
    <div class="batch-bar" v-if="selectedRows.length">
      <span>已选 {{ selectedRows.length }} 项</span>
      <el-button size="small" type="primary" :loading="checkBusy" @click="onBatchCheck">批量检测</el-button>
      <el-button size="small" type="success" :loading="backfillBusy" @click="openBackfill">回填到线索</el-button>
      <el-button size="small" type="danger" :loading="batchBusy" @click="onBatchDelete">批量删除</el-button>
      <el-button size="small" @click="clearSelection">取消选择</el-button>
    </div>

    <el-table :data="rows" v-loading="loading" size="small" border empty-text="暂无链接记录，点击「批量导入」开始"
      ref="tableRef" @selection-change="onSelectionChange">
      <el-table-column type="selection" width="42" />
      <el-table-column label="帖子" min-width="220">
        <template #default="{ row }">
          <div class="cell-title">{{ row.title || '（无标题）' }}</div>
          <div class="muted">{{ row.platform }} · {{ row.sourcePostId }}</div>
        </template>
      </el-table-column>
      <el-table-column label="链接" min-width="280">
        <template #default="{ row }">
          <template v-if="row.sourceUrl">
            <el-button size="small" type="primary" link @click="openUrl(row.sourceUrl)">打开验证 ↗</el-button>
            <el-button size="small" link @click="copyText(row.sourceUrl)">复制</el-button>
            <div class="muted link-preview">{{ row.sourceUrl }}</div>
          </template>
          <span v-else class="muted">—</span>
        </template>
      </el-table-column>
      <el-table-column label="Token" width="90">
        <template #default="{ row }">
          <el-tag size="small" :type="row.hasToken === 1 ? 'success' : 'info'">
            {{ row.hasToken === 1 ? '有效' : '无' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <el-tag size="small" :type="STATUS_MAP[row.linkStatus]?.type || 'info'">
            {{ STATUS_MAP[row.linkStatus]?.text || '待采集' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="回填线索" width="110">
        <template #default="{ row }">
          <span v-if="row.sourceClueId">#{{ row.sourceClueId }}</span>
          <span v-else class="muted">—</span>
        </template>
      </el-table-column>
      <el-table-column label="备注" min-width="140" show-overflow-tooltip>
        <template #default="{ row }">{{ row.note || '—' }}</template>
      </el-table-column>
      <el-table-column label="操作" width="200" fixed="right">
        <template #default="{ row }">
          <el-button size="small" type="primary" link @click="onCheck(row)">检测</el-button>
          <el-button size="small" type="primary" link @click="openEdit(row)">编辑</el-button>
          <el-button size="small" type="danger" link @click="onDelete(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <div class="pager">
      <el-pagination
        background
        layout="prev, pager, next"
        :total="total"
        :page-size="pageSize"
        :current-page="pageNum"
        @current-change="onPage"
      />
    </div>

    <!-- 批量导入弹窗 -->
    <el-dialog v-model="importVisible" title="批量导入链接" width="760px" :close-on-click-modal="false">
      <el-alert type="warning" :closable="false" show-icon class="tip"
        title="支持三种格式：① JSON（含 records / adoption_posts / lost_cat_posts 数组）；② CSV（含「帖子ID」「新链接」表头，直接粘贴 cat_source_links_to_collect.csv 内容）；③ 纯文本（每行一个完整链接）。同平台 + 帖子ID 重复的自动跳过。" />
      <el-form label-position="top" size="small">
        <el-form-item label="默认平台（JSON 未指定时使用）">
          <el-input v-model="importPlatform" placeholder="小红书" style="width: 220px" />
        </el-form-item>
        <el-form-item label="粘贴内容">
          <input ref="importFileRef" type="file" accept=".json,.csv,.txt" style="display:none" @change="onImportFile" />
          <el-button size="small" style="margin-bottom:8px" @click="$refs.importFileRef.click()">选择 JSON / CSV / TXT 文件</el-button>
          <el-input v-model="importRaw" type="textarea" :rows="14"
            placeholder='可粘贴 JSON / CSV / 每行一个链接，例如：https://www.xiaohongshu.com/explore/6b00...?xsec_token=...' />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="importVisible = false">取消</el-button>
        <el-button type="primary" :loading="importBusy" @click="onImport">导入</el-button>
      </template>
    </el-dialog>

    <!-- 新增/编辑弹窗 -->
    <el-dialog v-model="saveVisible" :title="saveForm.id ? '编辑链接 #' + saveForm.id : '新增链接'" width="640px"
      :close-on-click-modal="false">
      <el-form label-position="top" size="small">
        <el-form-item label="平台 *"><el-input v-model="saveForm.platform" placeholder="如：小红书" /></el-form-item>
        <el-form-item label="帖子 ID *"><el-input v-model="saveForm.sourcePostId" placeholder="平台内帖子唯一编号" /></el-form-item>
        <el-form-item label="标题 *"><el-input v-model="saveForm.title" placeholder="帖子标题" /></el-form-item>
        <el-form-item label="当前链接（尽量填含 token 的完整地址）">
          <el-input v-model="saveForm.sourceUrl" placeholder="https://www.xiaohongshu.com/explore/...?xsec_token=..." />
        </el-form-item>
        <el-form-item label="原始失效链接">
          <el-input v-model="saveForm.legacyUrl" placeholder="如 search_result/<id> 旧链接" />
        </el-form-item>
        <el-form-item label="采集状态">
          <el-select v-model="saveForm.linkStatus" style="width: 200px">
            <el-option v-for="(item, key) in STATUS_MAP" :key="key" :label="item.text" :value="Number(key)" />
          </el-select>
        </el-form-item>
        <el-form-item label="备注"><el-input v-model="saveForm.note" type="textarea" :rows="2" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="saveVisible = false">取消</el-button>
        <el-button type="primary" :loading="saveBusy" @click="onSave">保存</el-button>
      </template>
    </el-dialog>

    <!-- 回填弹窗 -->
    <el-dialog v-model="backfillVisible" title="回填到线索" width="560px" :close-on-click-modal="false">
      <el-alert type="info" :closable="false" show-icon class="tip"
        title="自动模式按帖子 ID 匹配线索并写入 sourceUrl；若线索还不存在，会自动新建一条待审核线索并写入来源链接——这样你在「猫咪数据来源 → 待审核」就能看到它。手动模式则只更新你指定的线索。" />
      <el-form label-position="top" size="small">
        <el-form-item label="回填方式">
          <el-radio-group v-model="backfillMode">
            <el-radio value="match">自动匹配（平台+帖子ID）</el-radio>
            <el-radio value="manual">手动指定目标线索</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="目标线索 ID" v-if="backfillMode === 'manual'">
          <el-input-number v-model="backfillClueId" :min="1" controls-position="right" style="width: 200px" />
          <div class="muted">可在「猫咪数据来源」页面查看线索 ID。</div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="backfillVisible = false">取消</el-button>
        <el-button type="primary" :loading="backfillBusy" @click="onBackfill">确认回填 {{ selectedRows.length }} 条</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import { catSourceLinkApi } from '../api';

const STATUS_MAP = {
  0: { text: '待采集', type: 'warning' },
  1: { text: '有效', type: 'success' },
  2: { text: '失效', type: 'danger' },
  3: { text: '已回填', type: 'info' }
};

const rows = ref([]);
const total = ref(0);
const pageNum = ref(1);
const pageSize = ref(20);
const loading = ref(false);
const status = ref(0);
const hasToken = ref(null);
const keyword = ref('');
const stats = reactive({ total: 0, pending: 0, valid: 0, invalid: 0, backfilled: 0, withToken: 0 });

const tableRef = ref();
const selectedRows = ref([]);

// 弹窗状态
const importVisible = ref(false);
const importRaw = ref('');
const importPlatform = ref('小红书');
const importBusy = ref(false);
const importFileRef = ref();

const saveVisible = ref(false);
const saveBusy = ref(false);
const saveForm = reactive(emptySave());

const backfillVisible = ref(false);
const backfillBusy = ref(false);
const backfillMode = ref('match');
const backfillClueId = ref(null);

const checkBusy = ref(false);
const batchBusy = ref(false);

function emptySave() {
  return {
    id: null, platform: '小红书', sourcePostId: '', title: '',
    sourceUrl: '', legacyUrl: '', linkStatus: 0, note: ''
  };
}

async function load() {
  loading.value = true;
  try {
    const params = {
      status: status.value === null ? undefined : status.value,
      hasToken: hasToken.value === null ? undefined : hasToken.value,
      keyword: keyword.value || undefined,
      pageNum: pageNum.value,
      pageSize: pageSize.value
    };
    const page = await catSourceLinkApi.list(params);
    rows.value = page.records || [];
    total.value = page.total || 0;
  } catch (e) { /* 拦截器已提示 */ }
  finally { loading.value = false; }
}

async function loadStats() {
  try {
    Object.assign(stats, await catSourceLinkApi.stats());
  } catch (e) { /* ignore */ }
}

function reload() {
  pageNum.value = 1;
  load();
}

function setStatus(s) {
  status.value = s;
  reload();
}

function onPage(p) {
  pageNum.value = p;
  load();
}

function onSelectionChange(val) {
  selectedRows.value = val;
}

function clearSelection() {
  tableRef.value?.clearSelection();
}

function openUrl(url) {
  window.open(url, '_blank', 'noopener');
}

async function copyText(text) {
  try {
    await navigator.clipboard.writeText(text);
    ElMessage.success('链接已复制');
  } catch (e) {
    const ta = document.createElement('textarea');
    ta.value = text;
    document.body.appendChild(ta);
    ta.select();
    document.execCommand('copy');
    document.body.removeChild(ta);
    ElMessage.success('链接已复制');
  }
}

// 导入
function openImport() {
  importRaw.value = '';
  importPlatform.value = '小红书';
  importVisible.value = true;
}

async function onImportFile(e) {
  const file = e.target.files && e.target.files[0];
  if (!file) return;
  try {
    importRaw.value = await file.text();
    ElMessage.success('文件已读取，点击「导入」开始解析');
  } catch (err) {
    ElMessage.error('文件读取失败：' + err.message);
  }
  e.target.value = '';
}

async function onImport() {
  if (!importRaw.value.trim()) {
    ElMessage.warning('请先粘贴内容或选择文件');
    return;
  }
  importBusy.value = true;
  try {
    const r = await catSourceLinkApi.importLinks(importRaw.value, importPlatform.value.trim() || '小红书');
    ElMessage.success(`导入 ${r.imported} 条，更新 ${r.updated} 条，跳过重复 ${r.skipped} 条`);
    importVisible.value = false;
    reload();
    loadStats();
  } catch (e) { /* 拦截器已提示 */ }
  finally { importBusy.value = false; }
}

// 新增/编辑
function openCreate() {
  Object.assign(saveForm, emptySave());
  saveVisible.value = true;
}

function openEdit(row) {
  Object.assign(saveForm, {
    id: row.id,
    platform: row.platform || '小红书',
    sourcePostId: row.sourcePostId || '',
    title: row.title || '',
    sourceUrl: row.sourceUrl || '',
    legacyUrl: row.legacyUrl || '',
    linkStatus: row.linkStatus == null ? 0 : row.linkStatus,
    note: row.note || ''
  });
  saveVisible.value = true;
}

async function onSave() {
  if (!saveForm.platform.trim() || !saveForm.sourcePostId.trim() || !saveForm.title.trim()) {
    ElMessage.warning('平台、帖子 ID、标题为必填项');
    return;
  }
  saveBusy.value = true;
  try {
    await catSourceLinkApi.save({ ...saveForm });
    ElMessage.success(saveForm.id ? '已保存' : '已新增');
    saveVisible.value = false;
    load();
    loadStats();
  } catch (e) { /* 拦截器已提示 */ }
  finally { saveBusy.value = false; }
}

async function onDelete(row) {
  try {
    await ElMessageBox.confirm(`确认删除链接「${row.title || row.sourcePostId}」？`, '提示', { type: 'warning' });
    await catSourceLinkApi.delete(row.id);
    ElMessage.success('已删除');
    reload();
    loadStats();
  } catch (e) { /* 取消或失败 */ }
}

async function onBatchDelete() {
  try {
    await ElMessageBox.confirm(`确认删除选中的 ${selectedRows.value.length} 条链接？`, '提示', { type: 'warning' });
    batchBusy.value = true;
    const ids = selectedRows.value.map(r => r.id);
    const n = await catSourceLinkApi.batchDelete(ids);
    ElMessage.success(`已删除 ${n} 条`);
    clearSelection();
    reload();
    loadStats();
  } catch (e) { /* 取消或失败 */ }
  finally { batchBusy.value = false; }
}

// 检测
async function onCheck(row) {
  try {
    await catSourceLinkApi.check(row.id);
    ElMessage.success('检测完成');
    load();
    loadStats();
  } catch (e) { /* 拦截器已提示 */ }
}

async function onBatchCheck() {
  checkBusy.value = true;
  try {
    const ids = selectedRows.value.map(r => r.id);
    const n = await catSourceLinkApi.checkBatch(ids);
    ElMessage.success(`已检测 ${n} 条`);
    load();
    loadStats();
  } catch (e) { /* 拦截器已提示 */ }
  finally { checkBusy.value = false; }
}

// 回填
function openBackfill() {
  backfillMode.value = 'match';
  backfillClueId.value = null;
  backfillVisible.value = true;
}

async function onBackfill() {
  if (backfillMode.value === 'manual' && !backfillClueId.value) {
    ElMessage.warning('请填写目标线索 ID');
    return;
  }
  backfillBusy.value = true;
  try {
    const r = await catSourceLinkApi.backfill({
      links: selectedRows.value.map(x => x.id),
      mode: backfillMode.value,
      clueId: backfillMode.value === 'manual' ? backfillClueId.value : null
    });
    ElMessage.success(`处理 ${r.updated} 条（新建线索 ${r.created || 0} 条），跳过 ${r.skipped} 条`);
    backfillVisible.value = false;
    clearSelection();
    reload();
    loadStats();
  } catch (e) { /* 拦截器已提示 */ }
  finally { backfillBusy.value = false; }
}

// 导出
async function onExport() {
  try {
    const csv = await catSourceLinkApi.exportLink();
    const blob = new Blob([csv], { type: 'text/csv;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = '待采集链接清单.csv';
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    URL.revokeObjectURL(url);
    ElMessage.success('已导出');
  } catch (e) { /* 拦截器已提示 */ }
}

onMounted(() => {
  load();
  loadStats();
});
</script>

<style scoped>
.page { padding: 16px; }
.page-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 12px; }
.page-title { font-size: 18px; font-weight: 600; }
.head-actions { display: flex; gap: 8px; }
.tip { margin-bottom: 12px; }
.stat-row { display: flex; gap: 12px; margin-bottom: 14px; flex-wrap: wrap; }
.stat-card { flex: 1; min-width: 130px; background: #f5f7fa; border: 1px solid #e4e7ed; border-radius: 8px; padding: 14px 16px; cursor: pointer; transition: box-shadow .2s; }
.stat-card:hover { box-shadow: 0 2px 10px rgba(0,0,0,.08); }
.stat-card.warn { background: #fdf6ec; border-color: #f5dab1; }
.stat-card.ok { background: #f0f9eb; border-color: #c2e7b0; }
.stat-card.danger { background: #fef0f0; border-color: #fbc4c4; }
.stat-card.done { background: #f4f4f5; border-color: #d3d4d6; }
.stat-num { font-size: 26px; font-weight: 700; color: #303133; line-height: 1.2; }
.stat-label { font-size: 12px; color: #909399; margin-top: 4px; }
.filter-row { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; margin-bottom: 12px; }
.batch-bar { display: flex; align-items: center; gap: 10px; padding: 8px 12px; margin-bottom: 12px; background: #f5f7fa; border: 1px solid #e4e7ed; border-radius: 6px; font-size: 13px; color: #303133; }
.muted { color: #909399; font-size: 12px; }
.cell-title { font-weight: 500; }
.link-preview { max-width: 280px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; margin-top: 2px; }
.pager { display: flex; justify-content: flex-end; margin-top: 12px; }
</style>

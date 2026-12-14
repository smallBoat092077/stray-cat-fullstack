<template>
  <div class="page">
    <div class="page-head">
      <div>
        <span class="page-title">上门喂养权限</span>
        <div class="muted head-sub">
          接单权限不由角色自带：「权限申请」处理志愿者的申请，「志愿者名单」做直接授予与撤销（自动留痕）
        </div>
      </div>
      <el-button size="small" @click="refreshAll">刷新</el-button>
    </div>

    <el-tabs v-model="activeTab" @tab-change="onTabChange">
      <!-- ==================== 权限申请 ==================== -->
      <el-tab-pane name="applies">
        <template #label>
          <span class="tab-label">
            权限申请
            <el-badge v-if="counts.pending" :value="counts.pending" class="tab-badge" />
          </span>
        </template>

        <el-alert
          type="info"
          :closable="false"
          show-icon
          class="guide-tip"
          title="首次申请者上门次数为 0、暂无评分属正常，请重点看「应急处理」与「养猫经验」。"
        />

        <div class="filter-row">
          <el-radio-group v-model="applyStatus" @change="onApplySearch">
            <el-radio-button :value="0">待审核</el-radio-button>
            <el-radio-button :value="1">已通过</el-radio-button>
            <el-radio-button :value="2">未通过</el-radio-button>
            <el-radio-button :value="''">全部</el-radio-button>
          </el-radio-group>
          <span class="muted">待审 {{ counts.pending || 0 }} 条</span>
        </div>

        <el-alert
          v-if="applyError"
          type="error"
          :closable="false"
          show-icon
          class="retry-tip"
          title="加载失败，请检查后端服务或网络后重试"
        >
          <template #default>
            <el-button size="small" type="danger" plain @click="loadApplies">重试</el-button>
          </template>
        </el-alert>

        <el-table :data="applies" v-loading="applyLoading" size="small" border empty-text="没有符合条件的申请">
          <el-table-column label="申请人" min-width="170">
            <template #default="{ row }">
              <div class="user-cell">
                <el-avatar :size="32" :src="imageUrl(row.applicantAvatar)">
                  {{ (row.applicantNickname || '?').slice(0, 1) }}
                </el-avatar>
                <div>
                  <div>{{ row.applicantNickname || '用户#' + row.applicantId }}</div>
                  <div class="muted">Lv.{{ row.volunteerLevel || 1 }}</div>
                </div>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="资质" min-width="170">
            <template #default="{ row }">
              <span :class="{ 'zero-hint': !row.doneCount }">上门 {{ row.doneCount || 0 }} 次</span>
              <span class="muted"> · 信用 {{ row.creditScore ?? '—' }} · </span>
              <span v-if="row.ratingAvg">{{ Number(row.ratingAvg).toFixed(1) }} 分（{{ row.reviewCount }} 条）</span>
              <span v-else class="muted">暂无评价</span>
            </template>
          </el-table-column>
          <el-table-column prop="serviceRegions" label="可服务区域" min-width="140" show-overflow-tooltip />
          <el-table-column prop="serviceTime" label="可服务时段" min-width="140" show-overflow-tooltip />
          <el-table-column prop="catExperience" label="养猫经验" min-width="160" show-overflow-tooltip />
          <el-table-column label="上门经验" min-width="140" show-overflow-tooltip>
            <template #default="{ row }">{{ row.visitExperience || '无（首次申请）' }}</template>
          </el-table-column>
          <el-table-column prop="emergencyPlan" label="应急处理" min-width="260" show-overflow-tooltip />
          <el-table-column prop="transport" label="交通" width="90" />
          <el-table-column label="提交时间" width="150">
            <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column label="状态" width="90">
            <template #default="{ row }">
              <el-tag :type="statusTagType(row.status)" size="small">{{ row.statusText }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="210" fixed="right">
            <template #default="{ row }">
              <template v-if="row.status === 0">
                <el-button size="small" type="primary" @click="approve(row)">通过</el-button>
                <el-button size="small" type="danger" plain @click="reject(row)">拒绝</el-button>
              </template>
              <el-button size="small" link type="primary" @click="openDetail(row)">详情</el-button>
            </template>
          </el-table-column>
        </el-table>

        <div class="pager">
          <el-pagination
            v-model:current-page="applyPage"
            :page-size="pageSize"
            :total="applyTotal"
            layout="total, prev, pager, next"
            @current-change="loadApplies"
          />
        </div>
      </el-tab-pane>

      <!-- ==================== 志愿者名单 ==================== -->
      <el-tab-pane label="志愿者名单" name="volunteers">
        <div class="filter-row">
          <el-input
            v-model="keyword"
            placeholder="搜索昵称或账号"
            clearable
            style="width: 220px"
            @keyup.enter="onSearch"
            @clear="onSearch"
          />
          <el-button type="primary" @click="onSearch">搜索</el-button>

          <el-radio-group v-model="grantFilter" @change="onSearch">
            <el-radio-button :value="''">全部</el-radio-button>
            <el-radio-button :value="true">已授权</el-radio-button>
            <el-radio-button :value="false">未授权</el-radio-button>
          </el-radio-group>

          <span class="muted">当前已授权 {{ grantedTotal }} 人 / 共 {{ total }} 名志愿者</span>
        </div>

        <el-alert
          v-if="error"
          type="error"
          :closable="false"
          show-icon
          class="retry-tip"
          title="加载失败，请检查后端服务或网络后重试"
        >
          <template #default>
            <el-button size="small" type="danger" plain @click="loadVolunteers">重试</el-button>
          </template>
        </el-alert>

        <el-table :data="rows" v-loading="loading" size="small" border empty-text="没有符合条件的志愿者">
          <el-table-column prop="userId" label="ID" width="70" />
          <el-table-column label="志愿者" min-width="180">
            <template #default="{ row }">
              <div class="user-cell">
                <el-avatar :size="32" :src="imageUrl(row.avatar)">{{ (row.nickname || '?').slice(0, 1) }}</el-avatar>
                <div>
                  <div>{{ row.nickname || '用户#' + row.userId }}</div>
                  <div class="muted">{{ row.role === 3 ? '管理员' : '志愿者' }}</div>
                </div>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="志愿者等级" width="100">
            <template #default="{ row }">Lv.{{ row.volunteerLevel || 1 }}</template>
          </el-table-column>
          <el-table-column label="上门完成" width="100">
            <template #default="{ row }">
              <span :class="{ 'zero-hint': !row.doneCount }">{{ row.doneCount || 0 }} 次</span>
            </template>
          </el-table-column>
          <el-table-column label="信用分" width="90">
            <template #default="{ row }">{{ row.creditScore ?? '—' }}</template>
          </el-table-column>
          <el-table-column label="服务评分" width="150">
            <template #default="{ row }">
              <template v-if="row.ratingAvg">
                <span>{{ Number(row.ratingAvg).toFixed(1) }} 分</span>
                <span class="muted"> / {{ row.reviewCount }} 条</span>
              </template>
              <span v-else class="muted">暂无评价</span>
            </template>
          </el-table-column>
          <el-table-column label="接单权限" width="110">
            <template #default="{ row }">
              <el-tag :type="row.canHomeFeeding ? 'success' : 'info'" size="small">
                {{ row.canHomeFeeding ? '已授予' : '未授予' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="账号状态" width="90">
            <template #default="{ row }">
              <span :class="row.status === 1 ? '' : 'danger-text'">{{ row.status === 1 ? '正常' : '已禁用' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="注册时间" width="170">
            <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="150" fixed="right">
            <template #default="{ row }">
              <el-button v-if="!row.canHomeFeeding" size="small" type="primary" @click="grant(row)">授予权限</el-button>
              <el-button v-else size="small" type="danger" plain @click="revoke(row)">撤销权限</el-button>
            </template>
          </el-table-column>
        </el-table>

        <div class="pager">
          <el-pagination
            v-model:current-page="pageNum"
            :page-size="pageSize"
            :total="total"
            layout="total, prev, pager, next"
            @current-change="loadVolunteers"
          />
        </div>
      </el-tab-pane>
    </el-tabs>

    <!-- 申请详情：长文本在表格里被截断，这里完整展示 -->
    <el-dialog v-model="detailVisible" title="权限申请详情" width="640px">
      <div v-if="detailRow" class="detail">
        <div class="detail-row"><span class="detail-label">申请人</span>{{ detailRow.applicantNickname || '用户#' + detailRow.applicantId }}</div>
        <div class="detail-row"><span class="detail-label">资质</span>{{ profileBrief(detailRow) }}</div>
        <div class="detail-row"><span class="detail-label">可服务区域</span>{{ detailRow.serviceRegions }}</div>
        <div class="detail-row"><span class="detail-label">可服务时段</span>{{ detailRow.serviceTime }}</div>
        <div class="detail-row"><span class="detail-label">交通方式</span>{{ detailRow.transport }}</div>
        <div class="detail-row"><span class="detail-label">养猫经验</span>{{ detailRow.catExperience }}</div>
        <div class="detail-row"><span class="detail-label">上门经验</span>{{ detailRow.visitExperience || '无（首次申请）' }}</div>
        <div class="detail-row"><span class="detail-label">应急处理</span>{{ detailRow.emergencyPlan }}</div>
        <div class="detail-row"><span class="detail-label">三项承诺</span>{{ detailRow.promiseAccepted ? '已勾选' : '未勾选' }}</div>
        <div class="detail-row"><span class="detail-label">提交时间</span>{{ formatTime(detailRow.createdAt) }}</div>
        <div class="detail-row" v-if="detailRow.reviewComment">
          <span class="detail-label">审核意见</span>{{ detailRow.reviewComment }}
        </div>
      </div>
      <template #footer>
        <template v-if="detailRow && detailRow.status === 0">
          <el-button type="danger" plain @click="reject(detailRow)">拒绝</el-button>
          <el-button type="primary" @click="approve(detailRow)">通过</el-button>
        </template>
        <el-button v-else @click="detailVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import { homeFeedingApi } from '../api';
import { formatTime, imageUrl } from '../utils/dict';

const pageSize = 20;

// ==================== tab ====================
const activeTab = ref('applies');
const counts = ref({ pending: 0, approved: 0, rejected: 0 });

// ==================== 权限申请 ====================
const applies = ref([]);
const applyTotal = ref(0);
const applyPage = ref(1);
const applyStatus = ref(0);
const applyLoading = ref(false);
const applyError = ref(false);
const detailVisible = ref(false);
const detailRow = ref(null);

// ==================== 志愿者名单 ====================
const rows = ref([]);
const total = ref(0);
const grantedTotal = ref(0);
const pageNum = ref(1);
const keyword = ref('');
const grantFilter = ref('');
const loading = ref(false);
const error = ref(false);
const volunteerLoaded = ref(false);

function statusTagType(status) {
  if (status === 0) {
    return 'warning';
  }
  if (status === 1) {
    return 'success';
  }
  if (status === 2) {
    return 'danger';
  }
  return 'info';
}

async function loadCounts() {
  try {
    const res = await homeFeedingApi.permissionApplyCounts();
    counts.value = {
      pending: res?.pending || 0,
      approved: res?.approved || 0,
      rejected: res?.rejected || 0
    };
  } catch (err) {
    // 角标失败不影响主流程
  }
}

async function loadApplies() {
  applyLoading.value = true;
  applyError.value = false;
  try {
    const params = { pageNum: applyPage.value, pageSize };
    if (applyStatus.value !== '' && applyStatus.value !== null) {
      params.status = applyStatus.value;
    }
    const page = await homeFeedingApi.permissionApplies(params);
    applies.value = page?.records || [];
    applyTotal.value = page?.total || 0;
  } catch (err) {
    applyError.value = true;
  } finally {
    applyLoading.value = false;
  }
}

function onApplySearch() {
  applyPage.value = 1;
  loadApplies();
}

function openDetail(row) {
  detailRow.value = row;
  detailVisible.value = true;
}

async function approve(row) {
  try {
    await ElMessageBox.confirm(
      `确认通过「${row.applicantNickname || '用户#' + row.applicantId}」的接单权限申请？\n通过后该志愿者可立即申请上门喂养订单。`,
      '通过申请',
      { type: 'info', confirmButtonText: '通过', cancelButtonText: '取消' }
    );
  } catch (cancel) {
    return;
  }
  await doReview(row, true, '');
}

async function reject(row) {
  let reason;
  try {
    const res = await ElMessageBox.prompt('拒绝原因会原样展示给申请人，请写清楚缺什么、怎么补。', '拒绝申请', {
      confirmButtonText: '拒绝',
      cancelButtonText: '取消',
      inputType: 'textarea',
      inputValidator: (value) => {
        const v = (value || '').trim();
        if (v.length < 5) {
          return '请至少填写 5 个字，让申请人知道如何改进';
        }
        if (v.length > 300) {
          return '最多 300 字';
        }
        return true;
      }
    });
    reason = (res.value || '').trim();
  } catch (cancel) {
    return;
  }
  await doReview(row, false, reason);
}

async function doReview(row, ok, comment) {
  try {
    await homeFeedingApi.reviewPermissionApply(row.id, { approve: ok, comment });
    ElMessage.success(ok ? '已通过，权限已开通' : '已拒绝，申请人会收到原因');
    detailVisible.value = false;
    await Promise.all([loadApplies(), loadCounts()]);
  } catch (err) {
    // 提示由 http 拦截器统一给
  }
}

// ==================== 志愿者名单 ====================
async function loadVolunteers() {
  loading.value = true;
  error.value = false;
  try {
    const params = { pageNum: pageNum.value, pageSize };
    if (keyword.value.trim()) {
      params.keyword = keyword.value.trim();
    }
    if (grantFilter.value !== '' && grantFilter.value !== null) {
      params.onlyGranted = grantFilter.value;
    }
    const [page, granted] = await Promise.all([
      homeFeedingApi.volunteers(params),
      homeFeedingApi.volunteers({ pageNum: 1, pageSize: 1, onlyGranted: true })
    ]);
    rows.value = page?.records || [];
    total.value = page?.total || 0;
    grantedTotal.value = granted?.total || 0;
    volunteerLoaded.value = true;
  } catch (err) {
    error.value = true;
  } finally {
    loading.value = false;
  }
}

function onSearch() {
  pageNum.value = 1;
  loadVolunteers();
}

/** 授予依据摘要，确认框里给管理员一眼可判的信息 */
function profileBrief(row) {
  const done = `${row.doneCount || 0} 次上门`;
  const credit = `信用 ${row.creditScore ?? '—'}`;
  const rating = row.ratingAvg ? `${Number(row.ratingAvg).toFixed(1)} 分（${row.reviewCount} 条评价）` : '暂无评价';
  return `${done}，${credit}，${rating}`;
}

async function grant(row) {
  try {
    await ElMessageBox.confirm(
      `确认为「${row.nickname || '用户#' + row.userId}」授予上门喂养接单权限？\n当前资质：${profileBrief(row)}\n\n直接授予会写一条留痕记录，权限来源可追溯。`,
      '授予接单权限',
      { type: 'info', confirmButtonText: '授予', cancelButtonText: '取消' }
    );
  } catch (cancel) {
    return;
  }
  try {
    await homeFeedingApi.permission({ userId: row.userId, enabled: true });
    ElMessage.success('已授予，该志愿者可申请上门喂养订单');
    loadVolunteers();
  } catch (err) {
    // 提示由 http 拦截器统一给
  }
}

async function revoke(row) {
  let reason;
  try {
    const res = await ElMessageBox.prompt(
      `撤销「${row.nickname || '用户#' + row.userId}」的接单权限。\n撤销后无法申请新订单，已接的单仍可正常完成。原因会展示给本人。`,
      '撤销接单权限',
      {
        type: 'warning',
        confirmButtonText: '撤销',
        cancelButtonText: '取消',
        inputType: 'textarea',
        inputValidator: (value) => ((value || '').trim().length >= 5 ? true : '请至少填写 5 个字')
      }
    );
    reason = (res.value || '').trim();
  } catch (cancel) {
    return;
  }
  try {
    await homeFeedingApi.permission({ userId: row.userId, enabled: false, reason });
    ElMessage.success('已撤销');
    loadVolunteers();
  } catch (err) {
    // 提示由 http 拦截器统一给
  }
}

// ==================== 生命周期 ====================
function onTabChange(name) {
  if (name === 'applies') {
    loadApplies();
  } else if (!volunteerLoaded.value) {
    loadVolunteers();
  }
}

function refreshAll() {
  loadCounts();
  if (activeTab.value === 'applies') {
    loadApplies();
  } else {
    loadVolunteers();
  }
}

onMounted(() => {
  loadCounts();
  loadApplies();
});
</script>

<style scoped>
.head-sub {
  margin-top: 4px;
  font-size: 12px;
  max-width: 760px;
}

.tab-label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.tab-badge {
  transform: translateY(-2px);
}

.guide-tip {
  margin-bottom: 12px;
}

.user-cell {
  display: flex;
  align-items: center;
  gap: 8px;
}

.zero-hint {
  color: var(--fg-muted);
}

.danger-text {
  color: #c45656;
}

.detail-row {
  display: flex;
  gap: 12px;
  padding: 8px 0;
  border-bottom: 1px solid var(--border-light, #ebeef5);
  font-size: 13px;
  line-height: 1.7;
}

.detail-row:last-child {
  border-bottom: none;
}

.detail-label {
  flex: none;
  width: 88px;
  color: var(--fg-muted);
}
</style>

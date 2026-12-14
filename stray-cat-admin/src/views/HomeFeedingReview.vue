<template>
  <div class="page">
    <div class="page-head">
      <div>
        <span class="page-title">上门喂养审核</span>
        <div class="muted head-sub">
          猫主同意接单后需平台放行，志愿者才能看到联系方式；服务评价先审后展示
        </div>
      </div>
      <el-button size="small" @click="reloadAll">刷新</el-button>
    </div>

    <el-tabs v-model="tab" @tab-change="onTabChange">
      <!-- ───────── 接单申请 ───────── -->
      <el-tab-pane name="applications">
        <template #label>接单申请{{ appTotal ? ' · ' + appTotal : '' }}</template>

        <el-alert
          v-if="appError"
          type="error"
          :closable="false"
          show-icon
          class="retry-tip"
          title="加载失败，请检查后端服务或网络后重试"
        >
          <template #default>
            <el-button size="small" type="danger" plain @click="loadApplications">重试</el-button>
          </template>
        </el-alert>

        <el-table
          :data="appRows"
          v-loading="appLoading"
          size="small"
          border
          empty-text="暂无待审核的接单申请"
        >
          <el-table-column prop="id" label="ID" width="70" />
          <el-table-column label="订单" width="90">
            <template #default="{ row }">#{{ row.orderId }}</template>
          </el-table-column>
          <el-table-column label="申请志愿者" min-width="200">
            <template #default="{ row }">
              <div>{{ row.volunteerNickname || '用户#' + row.volunteerId }}</div>
              <div class="muted">
                上门 {{ row.volunteerDoneCount || 0 }} 次 · 信用 {{ row.volunteerCreditScore ?? '—' }} ·
                {{ row.volunteerRatingAvg ? Number(row.volunteerRatingAvg).toFixed(1) + ' 分' : '暂无评价' }}
              </div>
            </template>
          </el-table-column>
          <el-table-column label="申请留言" min-width="220" show-overflow-tooltip>
            <template #default="{ row }">{{ row.message || '—' }}</template>
          </el-table-column>
          <el-table-column label="状态" width="130">
            <template #default="{ row }">
              <el-tag :type="APP_STATUS[row.status]?.type || 'info'" size="small">
                {{ APP_STATUS[row.status]?.text || row.statusText || '未知' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="提交时间" width="170">
            <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="160" fixed="right">
            <template #default="{ row }">
              <template v-if="row.status === 1">
                <el-button size="small" type="primary" @click="approveApp(row)">通过</el-button>
                <el-button size="small" type="danger" @click="rejectApp(row)">驳回</el-button>
              </template>
              <span v-else class="muted">{{ row.reviewComment || '已处理' }}</span>
            </template>
          </el-table-column>
        </el-table>

        <div class="pager">
          <el-pagination
            v-model:current-page="appPage"
            :page-size="pageSize"
            :total="appTotal"
            layout="total, prev, pager, next"
            @current-change="loadApplications"
          />
        </div>
      </el-tab-pane>

      <!-- ───────── 订单 ───────── -->
      <el-tab-pane label="订单" name="orders">
        <div class="filter-row">
          <el-select v-model="orderStatusFilter" placeholder="全部状态" clearable style="width: 170px" @change="onOrderFilterChange">
            <el-option v-for="(item, key) in ORDER_STATUS" :key="key" :label="item.text" :value="Number(key)" />
          </el-select>
          <span class="muted">后台只展示掩码联系方式，完整号码须接单志愿者经平台放行后由服务端解密</span>
        </div>

        <el-table :data="orderRows" v-loading="orderLoading" size="small" border empty-text="暂无订单">
          <el-table-column prop="id" label="ID" width="70" />
          <el-table-column label="猫咪" min-width="170">
            <template #default="{ row }">
              <div class="cat-cell">
                <el-image
                  v-if="row.catPhotos && row.catPhotos.length"
                  :src="imageUrl(row.catPhotos[0])"
                  :preview-src-list="row.catPhotos.map(imageUrl)"
                  preview-teleported
                  fit="cover"
                  class="cat-thumb"
                />
                <div>
                  <div>{{ row.catName || '未命名' }}</div>
                  <div class="muted">
                    {{ row.vaccinated === 1 ? '已免疫' : '未免疫' }} ·
                    {{ catAgeText(row.catAgeMonths) }}
                  </div>
                </div>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="猫主" min-width="120">
            <template #default="{ row }">
              <span>{{ row.ownerNickname || '用户#' + row.ownerId }}</span>
            </template>
          </el-table-column>
          <el-table-column label="服务地址" min-width="150" show-overflow-tooltip>
            <template #default="{ row }">{{ row.addressHint || '—' }}</template>
          </el-table-column>
          <el-table-column label="服务期" width="185">
            <template #default="{ row }">
              <span>{{ row.serviceStart || '—' }} ~ {{ row.serviceEnd || '—' }}</span>
              <div class="muted">每天 {{ row.feedTimesPerDay || '—' }} 次</div>
            </template>
          </el-table-column>
          <el-table-column label="参考价" width="90">
            <template #default="{ row }">{{ row.referencePrice != null ? '¥' + row.referencePrice : '—' }}</template>
          </el-table-column>
          <el-table-column label="联系方式" width="130">
            <template #default="{ row }">
              <span>{{ row.contactMasked || '—' }}</span>
              <div class="muted">{{ row.contactType === 2 ? '手机' : '微信' }}</div>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="110">
            <template #default="{ row }">
              <el-tag :type="ORDER_STATUS[row.status]?.type || 'info'" size="small">
                {{ ORDER_STATUS[row.status]?.text || row.statusText || '未知' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="接单志愿者" min-width="120">
            <template #default="{ row }">{{ row.volunteerNickname || '—' }}</template>
          </el-table-column>
          <el-table-column label="发布时间" width="170">
            <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
          </el-table-column>
        </el-table>

        <div class="pager">
          <el-pagination
            v-model:current-page="orderPage"
            :page-size="pageSize"
            :total="orderTotal"
            layout="total, prev, pager, next"
            @current-change="loadOrders"
          />
        </div>
      </el-tab-pane>

      <!-- ───────── 服务评价 ───────── -->
      <el-tab-pane name="reviews">
        <template #label>服务评价{{ reviewTotal ? ' · ' + reviewTotal : '' }}</template>

        <el-alert
          v-if="reviewError"
          type="error"
          :closable="false"
          show-icon
          class="retry-tip"
          title="加载失败，请检查后端服务或网络后重试"
        >
          <template #default>
            <el-button size="small" type="danger" plain @click="loadReviews">重试</el-button>
          </template>
        </el-alert>

        <el-table
          :data="reviewRows"
          v-loading="reviewLoading"
          size="small"
          border
          empty-text="暂无待审核的评价"
        >
          <el-table-column prop="id" label="ID" width="70" />
          <el-table-column label="订单 / 猫咪" width="140">
            <template #default="{ row }">
              <div>#{{ row.orderId }}</div>
              <div class="muted">{{ row.catName || '—' }}</div>
            </template>
          </el-table-column>
          <el-table-column label="猫主" min-width="110">
            <template #default="{ row }">{{ row.ownerNickname || '用户#' + row.ownerId }}</template>
          </el-table-column>
          <el-table-column label="被评志愿者" min-width="120">
            <template #default="{ row }">{{ row.volunteerNickname || '用户#' + row.volunteerId }}</template>
          </el-table-column>
          <el-table-column label="评分" width="150">
            <template #default="{ row }">
              <el-rate :model-value="row.rating" disabled size="small" />
            </template>
          </el-table-column>
          <el-table-column label="标签" min-width="180">
            <template #default="{ row }">
              <el-tag v-for="tag in (row.tags || [])" :key="tag" size="small" effect="plain" class="tag-item">
                {{ tag }}
              </el-tag>
              <span v-if="!row.tags || !row.tags.length" class="muted">—</span>
            </template>
          </el-table-column>
          <el-table-column label="评价内容" min-width="240">
            <template #default="{ row }">
              <div class="review-text">{{ row.content || '（未填写文字）' }}</div>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="90">
            <template #default="{ row }">
              <el-tag :type="REVIEW_STATUS[row.status]?.type || 'info'" size="small">
                {{ REVIEW_STATUS[row.status]?.text || row.statusText || '未知' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="提交时间" width="170">
            <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="150" fixed="right">
            <template #default="{ row }">
              <el-button size="small" type="primary" @click="approveReview(row)">通过</el-button>
              <el-button size="small" type="danger" @click="hideReview(row)">隐藏</el-button>
            </template>
          </el-table-column>
        </el-table>

        <div class="pager">
          <el-pagination
            v-model:current-page="reviewPage"
            :page-size="pageSize"
            :total="reviewTotal"
            layout="total, prev, pager, next"
            @current-change="loadReviews"
          />
        </div>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import { homeFeedingApi } from '../api';
import { formatTime, imageUrl } from '../utils/dict';

/** 订单状态，与后端 HomeFeedingOrder 常量一致 */
const ORDER_STATUS = {
  0: { text: '待接单', type: 'info' },
  1: { text: '待猫主处理', type: 'warning' },
  2: { text: '待平台审核', type: 'warning' },
  3: { text: '服务中', type: 'primary' },
  4: { text: '待评价', type: '' },
  5: { text: '已完成', type: 'success' },
  6: { text: '已取消', type: 'info' },
  7: { text: '已关闭', type: 'info' }
};

/** 接单申请状态，与后端 HomeFeedingApplication 常量一致 */
const APP_STATUS = {
  0: { text: '待猫主处理', type: 'info' },
  1: { text: '待平台审核', type: 'warning' },
  2: { text: '平台已通过', type: 'success' },
  3: { text: '猫主已拒绝', type: 'danger' },
  4: { text: '平台已驳回', type: 'danger' },
  5: { text: '志愿者已撤回', type: 'info' },
  6: { text: '已落选', type: 'info' }
};

const REVIEW_STATUS = {
  0: { text: '待审核', type: 'warning' },
  1: { text: '已通过', type: 'success' },
  2: { text: '已隐藏', type: 'danger' }
};

const tab = ref('applications');
const pageSize = 20;

// 接单申请
const appRows = ref([]);
const appTotal = ref(0);
const appPage = ref(1);
const appLoading = ref(false);
const appError = ref(false);

// 订单
const orderRows = ref([]);
const orderTotal = ref(0);
const orderPage = ref(1);
const orderLoading = ref(false);
const orderStatusFilter = ref(null);

// 评价
const reviewRows = ref([]);
const reviewTotal = ref(0);
const reviewPage = ref(1);
const reviewLoading = ref(false);
const reviewError = ref(false);

function catAgeText(months) {
  if (months === null || months === undefined) {
    return '月龄未知';
  }
  if (months < 12) {
    return months + ' 个月';
  }
  const years = Math.floor(months / 12);
  const rest = months % 12;
  return rest ? `${years} 岁 ${rest} 个月` : `${years} 岁`;
}

async function loadApplications() {
  appLoading.value = true;
  appError.value = false;
  try {
    const page = await homeFeedingApi.applications({ pageNum: appPage.value, pageSize });
    appRows.value = page?.records || [];
    appTotal.value = page?.total || 0;
  } catch (err) {
    appError.value = true;
  } finally {
    appLoading.value = false;
  }
}

async function loadOrders() {
  orderLoading.value = true;
  try {
    const params = { pageNum: orderPage.value, pageSize };
    if (orderStatusFilter.value !== null && orderStatusFilter.value !== '') {
      params.status = orderStatusFilter.value;
    }
    const page = await homeFeedingApi.orders(params);
    orderRows.value = page?.records || [];
    orderTotal.value = page?.total || 0;
  } catch (err) {
    // 提示由 http 拦截器统一给
  } finally {
    orderLoading.value = false;
  }
}

async function loadReviews() {
  reviewLoading.value = true;
  reviewError.value = false;
  try {
    const page = await homeFeedingApi.reviews({ pageNum: reviewPage.value, pageSize });
    reviewRows.value = page?.records || [];
    reviewTotal.value = page?.total || 0;
  } catch (err) {
    reviewError.value = true;
  } finally {
    reviewLoading.value = false;
  }
}

function onTabChange(name) {
  if (name === 'applications' && !appRows.value.length) {
    loadApplications();
  } else if (name === 'orders' && !orderRows.value.length) {
    loadOrders();
  } else if (name === 'reviews' && !reviewRows.value.length) {
    loadReviews();
  }
}

function onOrderFilterChange() {
  orderPage.value = 1;
  loadOrders();
}

function reloadAll() {
  if (tab.value === 'applications') {
    loadApplications();
  } else if (tab.value === 'orders') {
    loadOrders();
  } else {
    loadReviews();
  }
}

async function approveApp(row) {
  try {
    await ElMessageBox.confirm(
      `确认通过该接单申请？通过后订单进入服务中，志愿者将能看到猫主联系方式，并可自行联系上门。`,
      '放行接单',
      { type: 'info', confirmButtonText: '通过', cancelButtonText: '取消' }
    );
  } catch (cancel) {
    return;
  }
  try {
    await homeFeedingApi.reviewApplication(row.id, { approve: true, comment: '平台审核通过' });
    ElMessage.success('已通过，联系方式已对该志愿者开放');
    loadApplications();
  } catch (err) {
    // 提示由 http 拦截器统一给
  }
}

async function rejectApp(row) {
  let reason;
  try {
    const { value } = await ElMessageBox.prompt(
      '驳回后订单回到待处理，猫主可重新选择志愿者。请填写驳回原因（仅后台可见）',
      '驳回接单申请',
      {
        inputPlaceholder: '如：志愿者资质不足 / 服务时间不匹配',
        inputValidator: (val) => (val && val.trim() ? true : '驳回原因不能为空')
      }
    );
    reason = value.trim();
  } catch (cancel) {
    return;
  }
  try {
    await homeFeedingApi.reviewApplication(row.id, { approve: false, comment: reason });
    ElMessage.success('已驳回');
    loadApplications();
  } catch (err) {
    // 提示由 http 拦截器统一给
  }
}

async function approveReview(row) {
  try {
    await ElMessageBox.confirm(
      '通过后该评价会在志愿者公开档案里展示，确认内容无隐私、无联系方式、无人身攻击？',
      '通过评价',
      { type: 'info', confirmButtonText: '通过', cancelButtonText: '取消' }
    );
  } catch (cancel) {
    return;
  }
  try {
    await homeFeedingApi.auditReview(row.id, { approve: true, comment: '审核通过' });
    ElMessage.success('已通过，评价已展示');
    loadReviews();
  } catch (err) {
    // 提示由 http 拦截器统一给
  }
}

async function hideReview(row) {
  let reason;
  try {
    const { value } = await ElMessageBox.prompt(
      '隐藏后该评价不再公开展示，猫主仍可在订单里看到自己的评价状态。请填写隐藏原因',
      '隐藏评价',
      {
        inputPlaceholder: '如：含联系方式 / 内容不当',
        inputValidator: (val) => (val && val.trim() ? true : '隐藏原因不能为空')
      }
    );
    reason = value.trim();
  } catch (cancel) {
    return;
  }
  try {
    await homeFeedingApi.auditReview(row.id, { approve: false, comment: reason });
    ElMessage.success('已隐藏');
    loadReviews();
  } catch (err) {
    // 提示由 http 拦截器统一给
  }
}

onMounted(loadApplications);
</script>

<style scoped>
.head-sub {
  margin-top: 4px;
  font-size: 12px;
}

.tab-badge {
  margin-left: 4px;
}

.cat-cell {
  display: flex;
  align-items: center;
  gap: 8px;
}

.cat-thumb {
  width: 44px;
  height: 44px;
  border-radius: 8px;
  flex-shrink: 0;
  border: 0.5px solid var(--border);
}

.tag-item {
  margin: 0 4px 4px 0;
}

.review-text {
  white-space: pre-wrap;
  line-height: 1.5;
}
</style>

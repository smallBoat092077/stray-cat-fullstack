<template>
  <div class="page">
    <div class="page-head">
      <span class="page-title">猫咪数据来源</span>
      <div class="head-actions">
        <el-button size="small" @click="load">刷新</el-button>
        <el-button size="small" @click="openImport">导入 JSON</el-button>
        <el-button size="small" type="primary" @click="openCreate">+ 新增线索</el-button>
      </div>
    </div>

    <el-alert
      type="info"
      :closable="false"
      show-icon
      class="tip"
      title="AI 只生成结构化建议，不会直接写入业务数据。请人工核对来源、补齐图片与坐标后，再手工上报到寻猫启事 / 爱猫搬家 / 流浪猫上报。"
    />

    <div class="filter-row">
      <el-radio-group v-model="status" @change="reload">
        <el-radio-button :value="0">待审核</el-radio-button>
        <el-radio-button :value="1">待上报</el-radio-button>
        <el-radio-button :value="4">已上报</el-radio-button>
        <el-radio-button value="">全部</el-radio-button>
      </el-radio-group>
      <el-select v-model="category" placeholder="AI 分类" clearable style="width: 160px" @change="reload">
        <el-option v-for="(item, key) in CATEGORY_MAP" :key="key" :label="item" :value="key" />
      </el-select>
      <el-input v-model="keyword" placeholder="标题 / 作者 / 地点" clearable style="width: 240px" @keyup.enter="reload" />
      <el-button size="small" @click="reload">搜索</el-button>
      <span class="muted">共 {{ total }} 条</span>
    </div>

    <div class="batch-bar" v-if="selectedRows.length">
      <span>已选 {{ selectedRows.length }} 项</span>
      <el-button size="small" type="danger" :loading="batchBusy" @click="onBatchDelete">批量删除</el-button>
      <el-button size="small" @click="clearSelection">取消选择</el-button>
    </div>

    <el-table :data="rows" v-loading="loading" size="small" border empty-text="暂无外部线索"
      ref="tableRef" @selection-change="onSelectionChange">
      <el-table-column type="selection" width="42" :selectable="canSelect" />
      <el-table-column label="线索" min-width="240">
        <template #default="{ row }">
          <div class="cell-title">{{ row.title || '（无标题）' }}</div>
          <div class="muted">{{ row.author || '未知作者' }} · {{ row.sourcePostId }}</div>
        </template>
      </el-table-column>
      <el-table-column label="AI 分类" width="130">
        <template #default="{ row }">
          <el-tag size="small" :type="tagTypeOf(row.categoryFinal || row.categoryAi)">
            {{ CATEGORY_MAP[row.categoryFinal || row.categoryAi] || '其他' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="sourceLocation" label="原文地点" min-width="140" show-overflow-tooltip>
        <template #default="{ row }">{{ row.sourceLocation || '—' }}</template>
      </el-table-column>
      <el-table-column label="发布时间" width="160">
        <template #default="{ row }">{{ formatTime(row.publishTime) || '—' }}</template>
      </el-table-column>
      <el-table-column label="置信度" width="90">
        <template #default="{ row }">{{ row.confidence ? Math.round(row.confidence * 100) + '%' : '—' }}</template>
      </el-table-column>
      <el-table-column label="重复风险" width="100">
        <template #default="{ row }">
          <el-tag v-if="row.dupScore >= 70" size="small" type="danger">高 {{ row.dupScore }}</el-tag>
          <el-tag v-else-if="row.dupScore >= 40" size="small" type="warning">中 {{ row.dupScore }}</el-tag>
          <span v-else class="muted">低 {{ row.dupScore || 0 }}</span>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <el-tag size="small" :type="STATUS_MAP[row.status]?.type || 'info'">
            {{ STATUS_MAP[row.status]?.text || '未知' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="目标" width="150">
        <template #default="{ row }">
          <span v-if="row.status === 4">
            {{ REPORT_TYPE_MAP[row.reportType] || '业务记录' }} #{{ row.targetId }}
          </span>
          <span v-else class="muted">—</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="220" fixed="right">
        <template #default="{ row }">
          <el-button size="small" type="primary" link @click="openDetail(row)">查看</el-button>
          <el-button size="small" type="primary" link :disabled="row.status === 4" @click="openEdit(row)">编辑</el-button>
          <el-button size="small" type="danger" link :disabled="row.status === 4" @click="onDelete(row)">删除</el-button>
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

    <el-dialog v-model="saveVisible" :title="saveForm.id ? '编辑线索 #' + saveForm.id : '新增线索'" width="640px"
      :close-on-click-modal="false">
      <el-form label-position="top" size="small">
        <el-form-item label="平台 *">
          <el-input v-model="saveForm.platform" placeholder="如：小红书" />
        </el-form-item>
        <el-form-item label="帖子 ID *">
          <el-input v-model="saveForm.sourcePostId" placeholder="平台内帖子的唯一编号" />
        </el-form-item>
        <el-form-item label="原文链接">
          <el-input v-model="saveForm.sourceUrl" placeholder="https://..." />
        </el-form-item>
        <el-form-item label="标题 *">
          <el-input v-model="saveForm.title" placeholder="帖子标题" />
        </el-form-item>
        <el-form-item label="正文">
          <el-input v-model="saveForm.content" type="textarea" :rows="4" placeholder="帖子正文内容" />
        </el-form-item>
        <el-form-item label="作者">
          <el-input v-model="saveForm.author" placeholder="原作者昵称，仅后台可见" />
        </el-form-item>
        <el-form-item label="原文地点">
          <el-input v-model="saveForm.sourceLocation" placeholder="如：湖北武汉" />
        </el-form-item>
        <el-form-item label="发布时间">
          <el-date-picker v-model="saveForm.publishTime" type="datetime" value-format="YYYY-MM-DD HH:mm:ss"
            placeholder="选择发布时间" style="width: 100%" />
        </el-form-item>
        <el-form-item label="最终分类">
          <el-select v-model="saveForm.categoryFinal" style="width: 100%">
            <el-option v-for="(item, key) in CATEGORY_MAP" :key="key" :label="item" :value="key" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="saveVisible = false">取消</el-button>
        <el-button type="primary" :loading="saveBusy" @click="submitSave">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="importVisible" title="导入外部平台 JSON" width="720px">
      <el-alert
        type="warning"
        :closable="false"
        show-icon
        class="tip"
        title="仅导入公开帖子内容。请勿粘贴包含他人手机号、身份证等隐私的原文；作者昵称只用于后台溯源。"
      />
      <div class="import-actions">
        <input ref="fileRef" type="file" accept=".json,application/json" style="display: none" @change="onFileChange" />
        <el-button size="small" @click="$refs.fileRef.click()">选择 JSON 文件</el-button>
        <span class="muted">或直接粘贴 JSON 文本</span>
      </div>
      <el-input v-model="importRaw" type="textarea" :rows="14" placeholder='支持 { "meta": {...}, "adoption_posts": [], "lost_cat_posts": [] } 结构' />
      <template #footer>
        <el-button @click="importVisible = false">取消</el-button>
        <el-button type="primary" :loading="importBusy" @click="submitImport">导入</el-button>
      </template>
    </el-dialog>

    <el-drawer v-model="drawerVisible" size="62%" :close-on-click-modal="false">
      <template #header>
        <div class="drawer-header">
          <el-button link type="primary" size="small" @click="drawerVisible = false">← 返回列表</el-button>
          <span class="drawer-header-title">线索详情与审核</span>
        </div>
      </template>
      <div v-if="detail" class="drawer-body">
        <div class="drawer-back-bar">
          <el-button size="small" @click="drawerVisible = false">← 返回列表</el-button>
        </div>
        <div class="section">
          <div class="section-title">来源信息（可回填）</div>
          <div class="kv-grid">
            <div><span class="k">平台</span><span class="v">{{ detail.platform || '—' }}</span></div>
          </div>
          <el-form v-if="detail.status !== 4" label-position="top" size="small" class="source-backfill-form">
            <div class="source-backfill-grid">
              <el-form-item label="作者">
                <el-input v-model="backfillForm.author" placeholder="按原帖人工核对后填写" clearable />
              </el-form-item>
              <el-form-item label="原文地点">
                <el-input v-model="backfillForm.sourceLocation" placeholder="如：湖北武汉" clearable />
              </el-form-item>
              <el-form-item label="发布时间">
                <el-date-picker v-model="backfillForm.publishTime" type="datetime"
                  value-format="YYYY-MM-DD HH:mm:ss" placeholder="选择发布时间" style="width: 100%" clearable />
              </el-form-item>
            </div>
            <div class="actions">
              <el-button size="small" type="primary" :loading="backfillBusy" @click="submitBackfill">保存来源信息</el-button>
            </div>
          </el-form>
          <div v-else class="kv-grid">
            <div><span class="k">作者</span><span class="v">{{ detail.author || '—' }}</span></div>
            <div><span class="k">发布时间</span><span class="v">{{ formatTime(detail.publishTime) || '—' }}</span></div>
            <div><span class="k">原文地点</span><span class="v">{{ detail.sourceLocation || '—' }}</span></div>
          </div>
          <div class="raw-title">{{ detail.title || '（无标题）' }}</div>
          <div class="raw-content">{{ detail.content || '该条未采集正文，需人工核对原帖。' }}</div>
          <div class="tags" v-if="sourceTags.length">
            <el-tag v-for="tag in sourceTags" :key="tag" size="small" type="info">{{ tag }}</el-tag>
          </div>
          <div class="source-link" v-if="detail.sourceUrl">
            <el-button link type="primary" size="small" @click="openSource">查看原帖 ↗</el-button>
            <el-button link size="small" @click="copySource">复制链接</el-button>
          </div>
        </div>

        <div class="section">
          <div class="section-title">AI 结构化建议（仅供参考）</div>
          <div class="kv-grid">
            <div><span class="k">建议分类</span><span class="v">{{ CATEGORY_MAP[ai.category] || '其他' }}</span></div>
            <div><span class="k">置信度</span><span class="v">{{ ai.confidence ? Math.round(ai.confidence * 100) + '%' : '—' }}</span></div>
            <div><span class="k">品种 / 毛色</span><span class="v">{{ [ai.breed, ai.color].filter(Boolean).join(' / ') || '—' }}</span></div>
            <div><span class="k">健康线索</span><span class="v">{{ ai.health || '—' }}</span></div>
          </div>
          <div class="muted small">缺失字段：{{ (ai.missing || []).join('、') || '无' }}</div>
          <div class="muted small">{{ ai.basis || '' }}</div>
        </div>

        <div class="section" v-if="detail.status === 0">
          <div class="section-title">人工审核</div>
          <el-form label-position="top" size="small">
            <el-form-item label="最终分类">
              <el-select v-model="reviewForm.categoryFinal" style="width: 240px">
                <el-option v-for="(item, key) in CATEGORY_MAP" :key="key" :label="item" :value="key" />
              </el-select>
            </el-form-item>
            <el-form-item label="审核意见（驳回必填）">
              <el-input v-model="reviewForm.reviewNote" type="textarea" :rows="3" placeholder="如：已核对原帖、图片可用、地点明确" />
            </el-form-item>
          </el-form>
          <div class="actions">
            <el-button size="small" type="primary" :loading="busy" @click="submitReview(1)">审核通过</el-button>
            <el-button size="small" type="danger" :loading="busy" @click="submitReview(2)">驳回</el-button>
            <el-button size="small" :loading="busy" @click="submitReview(3)">忽略</el-button>
          </div>
        </div>

        <div class="section" v-if="detail.status === 1">
          <div class="section-title">审核已通过 · 手工上报</div>
          <el-alert
            type="warning"
            :closable="false"
            show-icon
            class="tip"
            title="上报身份为管理员代发，原帖作者联系方式不会公开；寻猫与流浪猫必须有准确坐标和本系统图片。"
          />
          <el-form label-position="top" size="small">
            <el-form-item label="上报目标">
              <el-radio-group v-model="reportForm.reportType">
                <el-radio-button :value="1">寻猫启事</el-radio-button>
                <el-radio-button :value="2">爱猫搬家</el-radio-button>
                <el-radio-button :value="3">流浪猫上报</el-radio-button>
              </el-radio-group>
            </el-form-item>

            <el-form-item label="省市区">
              <el-cascader
                v-model="regionPath"
                :options="regionOptions"
                :props="{ value: 'code', label: 'name', children: 'children', emitPath: true }"
                placeholder="选择省 / 市 / 区"
                clearable
                style="width: 100%"
                @change="onRegionChange"
              />
            </el-form-item>

            <el-form-item label="猫咪名字">
              <el-input v-model="reportForm.name" placeholder="请人工确认，不要用「寻猫启事」当猫名" />
            </el-form-item>

            <el-form-item label="地点描述">
              <el-input v-model="reportForm.addressDesc" placeholder="如：洪山区珞喻路附近" />
            </el-form-item>

            <el-form-item label="经纬度" v-if="reportForm.reportType !== 2">
              <div class="coord-row">
                <el-input-number v-model="reportForm.latitude" :precision="6" :controls="false" placeholder="纬度" />
                <el-input-number v-model="reportForm.longitude" :precision="6" :controls="false" placeholder="经度" />
                <el-button size="small" :loading="geoBusy" @click="resolveCoords">按地点解析</el-button>
              </div>
              <div class="muted small">按上方省市区 + 地点描述解析坐标，结果仅供参考，请核对后上报。</div>
            </el-form-item>

            <el-form-item label="猫咪照片（必须上传到本系统）">
              <div class="upload-row">
                <input ref="imageInput" type="file" accept="image/*" multiple style="display: none" @change="onImageChange" />
                <el-button size="small" @click="$refs.imageInput.click()">选择照片</el-button>
                <span class="muted">最多 6 张</span>
              </div>
              <div class="thumbs" v-if="imagePaths.length">
                <div v-for="(img, i) in imagePaths" :key="img + i" class="thumb-wrap">
                  <el-image :src="img" fit="cover" class="thumb" :preview-src-list="imagePaths" />
                  <el-button size="small" type="danger" link @click="removeImage(i)">移除</el-button>
                </div>
              </div>
            </el-form-item>

            <template v-if="reportForm.reportType === 1">
              <el-form-item label="毛色花纹">
                <el-input v-model="reportForm.coatDesc" />
              </el-form-item>
              <el-form-item label="走失时间">
                <el-date-picker
                  v-model="reportForm.lostAt"
                  type="datetime"
                  value-format="YYYY-MM-DD HH:mm:ss"
                  placeholder="请人工确认，原帖发布时间不等于走失时间"
                  style="width: 100%"
                />
              </el-form-item>
            </template>

            <template v-if="reportForm.reportType === 2">
              <el-form-item label="品种">
                <el-input v-model="reportForm.breed" />
              </el-form-item>
              <el-form-item label="月龄">
                <el-input-number v-model="reportForm.ageMonths" :min="0" :max="240" :controls="false" />
              </el-form-item>
              <el-form-item label="性别">
                <el-select v-model="reportForm.gender" style="width: 160px">
                  <el-option label="公" value="公" />
                  <el-option label="母" value="母" />
                  <el-option label="未知" value="未知" />
                </el-select>
              </el-form-item>
              <el-form-item label="转让原因">
                <el-input v-model="reportForm.reason" type="textarea" :rows="2" />
              </el-form-item>
              <el-form-item label="领养要求">
                <el-input v-model="reportForm.requirement" type="textarea" :rows="2" />
              </el-form-item>
              <el-form-item label="联系手机号（默认取当前管理员手机号）">
                <el-input v-model="reportForm.contactPhone" placeholder="11 位手机号，仅用于领养申请联系" />
              </el-form-item>
            </template>

            <template v-if="reportForm.reportType === 3">
              <el-form-item label="性别">
                <el-select v-model="reportForm.genderCode" style="width: 160px">
                  <el-option label="母" :value="0" />
                  <el-option label="公" :value="1" />
                  <el-option label="未知" :value="2" />
                </el-select>
              </el-form-item>
              <el-form-item label="年龄估计">
                <el-input v-model="reportForm.ageEstimate" placeholder="如：3个月左右" />
              </el-form-item>
              <el-form-item label="生活状态">
                <el-select v-model="reportForm.lifeStatus" style="width: 160px">
                  <el-option label="流浪中" :value="0" />
                  <el-option label="待领养" :value="2" />
                </el-select>
              </el-form-item>
              <el-form-item label="周边环境照片（必须上传到本系统）">
                <input ref="envInput" type="file" accept="image/*" multiple style="display: none" @change="onEnvChange" />
                <el-button size="small" @click="$refs.envInput.click()">选择环境照片</el-button>
                <div class="thumbs" v-if="envPaths.length">
                  <el-image v-for="img in envPaths" :key="img" :src="img" fit="cover" class="thumb" :preview-src-list="envPaths" />
                </div>
              </el-form-item>
              <el-form-item label="周边环境描述">
                <el-input v-model="reportForm.environmentDesc" type="textarea" :rows="2" placeholder="至少 10 个字，方便志愿者找到它" />
              </el-form-item>
            </template>
          </el-form>
          <div class="actions">
            <el-button size="small" type="primary" :loading="busy" @click="submitReport">确认上报</el-button>
          </div>
        </div>

        <div class="section" v-if="detail.status === 4">
          <el-result icon="success" title="已上报" :sub-title="`目标：${REPORT_TYPE_MAP[detail.reportType] || '业务记录'} #${detail.targetId}`" />
        </div>
      </div>
    </el-drawer>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import http from '../api/http';
import { catSourceApi } from '../api';
import { formatTime } from '../utils/dict';
import { loadRegionTree, regionNames } from '../utils/region';

const CATEGORY_MAP = {
  adoption: '领养信息',
  lost_cat: '寻猫启事',
  found_stray: '流浪猫',
  rescue_appeal: '救助求助',
  other: '其他'
};

const STATUS_MAP = {
  0: { text: '待审核', type: 'warning' },
  1: { text: '待上报', type: 'primary' },
  2: { text: '驳回', type: 'danger' },
  3: { text: '忽略', type: 'info' },
  4: { text: '已上报', type: 'success' }
};

const REPORT_TYPE_MAP = { 1: '寻猫启事', 2: '爱猫搬家', 3: '流浪猫上报' };

const status = ref(0);
const category = ref('');
const keyword = ref('');
const rows = ref([]);
const total = ref(0);
const pageNum = ref(1);
const pageSize = ref(20);
const loading = ref(false);
const busy = ref(false);
const backfillBusy = ref(false);
const geoBusy = ref(false);
const tableRef = ref();
const selectedRows = ref([]);
const batchBusy = ref(false);
const saveVisible = ref(false);
const saveBusy = ref(false);
const saveForm = reactive(emptySaveForm());

const importVisible = ref(false);
const importRaw = ref('');
const importBusy = ref(false);
const fileRef = ref();

const drawerVisible = ref(false);
const detail = ref(null);
const backfillForm = reactive({ author: '', sourceLocation: '', publishTime: '' });
const reviewForm = reactive({ categoryFinal: '', reviewNote: '' });
const regionOptions = ref([]);
const regionPath = ref([]);
const imageInput = ref();
const envInput = ref();

function emptySaveForm() {
  return {
    id: null,
    platform: '',
    sourcePostId: '',
    sourceUrl: '',
    author: '',
    title: '',
    content: '',
    sourceLocation: '',
    publishTime: '',
    categoryFinal: 'other'
  };
}

function emptyReport() {
  return {
    reportType: 3,
    name: '',
    description: '',
    provinceCode: '',
    cityCode: '',
    districtCode: '',
    addressDesc: '',
    latitude: null,
    longitude: null,
    images: '',
    catName: '',
    coatDesc: '',
    lostAt: '',
    breed: '',
    ageMonths: null,
    gender: '未知',
    neutered: 0,
    vaccinated: 0,
    healthNote: '',
    personality: '',
    addressHint: '',
    reason: '',
    requirement: '',
    photos: '',
    contactName: '',
    contactPhone: '',
    genderCode: 2,
    ageEstimate: '',
    color: '',
    healthStatus: 0,
    lifeStatus: 0,
    locationName: '',
    environmentImages: '',
    environmentDesc: ''
  };
}
const reportForm = reactive(emptyReport());

const ai = computed(() => {
  try {
    return JSON.parse(detail.value?.aiSuggestion || '{}');
  } catch (e) {
    return {};
  }
});

const sourceTags = computed(() => {
  try {
    const raw = JSON.parse(detail.value?.rawJson || '{}');
    return Array.isArray(raw.tags) ? raw.tags : [];
  } catch (e) {
    return [];
  }
});

const imagePaths = computed(() => pathsOf(reportForm.images).map(resolveImage));
const envPaths = computed(() => pathsOf(reportForm.environmentImages).map(resolveImage));

function tagTypeOf(cat) {
  if (cat === 'lost_cat') return 'danger';
  if (cat === 'adoption') return 'success';
  if (cat === 'found_stray' || cat === 'rescue_appeal') return 'warning';
  return 'info';
}

function resolveImage(path) {
  const p = (path || '').trim();
  if (!p) return '';
  if (/^https?:\/\//i.test(p)) return p;
  const base = http.defaults.baseURL || '';
  return base && !p.startsWith(base) ? `${base}${p}` : p;
}

function pathsOf(value) {
  return String(value || '').split(',').map((x) => x.trim()).filter(Boolean);
}

function reload() {
  pageNum.value = 1;
  load();
}

async function load() {
  loading.value = true;
  try {
    const params = {
      pageNum: pageNum.value,
      pageSize: pageSize.value
    };
    if (status.value !== null && status.value !== '') params.status = status.value;
    if (category.value) params.category = category.value;
    if (keyword.value) params.keyword = keyword.value;
    const page = await catSourceApi.list(params);
    rows.value = page?.records || [];
    total.value = page?.total || 0;
  } catch (e) {
    // 提示由 http 拦截器统一给
  } finally {
    loading.value = false;
  }
}

function onPage(page) {
  pageNum.value = page;
  load();
}

function canSelect(row) {
  return row.status !== 4;
}

function onSelectionChange(rows) {
  selectedRows.value = rows;
}

function clearSelection() {
  tableRef.value?.clearSelection();
  selectedRows.value = [];
}

function openCreate() {
  Object.assign(saveForm, emptySaveForm());
  saveVisible.value = true;
}

function openEdit(row) {
  Object.assign(saveForm, {
    id: row.id,
    platform: row.platform || '',
    sourcePostId: row.sourcePostId || '',
    sourceUrl: row.sourceUrl || '',
    author: row.author || '',
    title: row.title || '',
    content: row.content || '',
    sourceLocation: row.sourceLocation || '',
    publishTime: row.publishTime ? String(row.publishTime).slice(0, 19).replace('T', ' ') : '',
    categoryFinal: row.categoryFinal || row.categoryAi || 'other'
  });
  saveVisible.value = true;
}

async function submitSave() {
  if (!saveForm.platform.trim() || !saveForm.sourcePostId.trim() || !saveForm.title.trim()) {
    ElMessage.warning('平台 / 帖子 ID / 标题为必填项');
    return;
  }
  saveBusy.value = true;
  try {
    const id = await catSourceApi.save({ ...saveForm });
    ElMessage.success(saveForm.id ? '已保存' : '已新增线索');
    saveVisible.value = false;
    load();
    return id;
  } catch (e) {
    // 提示由 http 拦截器统一给
  } finally {
    saveBusy.value = false;
  }
}

async function onDelete(row) {
  try {
    await ElMessageBox.confirm(`确认删除线索「${row.title || row.sourcePostId}」？删除后不可恢复。`, '删除确认', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消'
    });
  } catch (e) {
    return;
  }
  try {
    await catSourceApi.delete(row.id);
    ElMessage.success('已删除');
    load();
  } catch (e) {
    // 提示由 http 拦截器统一给
  }
}

async function onBatchDelete() {
  if (!selectedRows.value.length) return;
  const count = selectedRows.value.length;
  try {
    await ElMessageBox.confirm(`确认删除选中的 ${count} 条线索？已上报的会自动跳过，删除后不可恢复。`, '批量删除确认', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消'
    });
  } catch (e) {
    return;
  }
  batchBusy.value = true;
  try {
    const ids = selectedRows.value.map((r) => r.id);
    const deleted = await catSourceApi.batchDelete(ids);
    const skipped = count - (deleted || 0);
    ElMessage.success(`已删除 ${deleted || 0} 条${skipped > 0 ? '，跳过 ' + skipped + ' 条（已上报）' : ''}`);
    clearSelection();
    load();
  } catch (e) {
    // 提示由 http 拦截器统一给
  } finally {
    batchBusy.value = false;
  }
}

function openImport() {
  importRaw.value = '';
  importVisible.value = true;
}

async function onFileChange(e) {
  const file = e.target.files?.[0];
  if (!file) return;
  importRaw.value = await file.text();
  e.target.value = '';
}

async function submitImport() {
  if (!importRaw.value.trim()) {
    ElMessage.warning('请选择文件或粘贴 JSON 文本');
    return;
  }
  importBusy.value = true;
  try {
    const res = await catSourceApi.importJson(importRaw.value);
    ElMessage.success(`导入 ${res.imported} 条，跳过重复 ${res.skipped} 条`);
    importVisible.value = false;
    reload();
  } catch (e) {
    // 提示由 http 拦截器统一给
  } finally {
    importBusy.value = false;
  }
}

async function openDetail(row) {
  busy.value = true;
  try {
    const data = await catSourceApi.detail(row.id);
    detail.value = data;
    Object.assign(backfillForm, {
      author: data.author || '',
      sourceLocation: data.sourceLocation || '',
      publishTime: toDateTime(data.publishTime)
    });
    reviewForm.categoryFinal = data.categoryFinal || data.categoryAi || 'other';
    reviewForm.reviewNote = data.reviewNote || '';
    resetReportForm(data);
    drawerVisible.value = true;
  } catch (e) {
    // 提示由 http 拦截器统一给
  } finally {
    busy.value = false;
  }
}

async function submitBackfill() {
  if (!detail.value || detail.value.status === 4) return;
  backfillBusy.value = true;
  try {
    const payload = {
      author: String(backfillForm.author || '').trim(),
      sourceLocation: String(backfillForm.sourceLocation || '').trim(),
      publishTime: backfillForm.publishTime || ''
    };
    await catSourceApi.backfill(detail.value.id, payload);
    detail.value.author = payload.author || null;
    detail.value.sourceLocation = payload.sourceLocation || null;
    detail.value.publishTime = payload.publishTime || null;
    let hint = '来源信息已保存';
    if (detail.value.status === 1) {
      if (!reportForm.addressDesc.trim() && payload.sourceLocation) {
        reportForm.addressDesc = payload.sourceLocation;
      }
      if (!reportForm.locationName && payload.sourceLocation) {
        reportForm.locationName = payload.sourceLocation;
      }
      if (!reportForm.lostAt && payload.publishTime) {
        reportForm.lostAt = payload.publishTime;
      }
      hint += '，上报表单空值已补入，请核对地点与时间';
    }
    ElMessage.success(hint);
    load();
  } catch (e) {
    // 提示由 http 拦截器统一给
  } finally {
    backfillBusy.value = false;
  }
}

function resetReportForm(data) {
  Object.assign(reportForm, emptyReport());
  regionPath.value = [];
  const suggestion = ai.value;
  reportForm.name = suggestion.catName || '';
  reportForm.description = data.content || data.title || '';
  reportForm.addressDesc = data.sourceLocation || '';
  reportForm.locationName = data.sourceLocation || '';
  reportForm.coatDesc = [suggestion.color, suggestion.breed].filter(Boolean).join('，');
  reportForm.reason = data.content || data.title || '';
  reportForm.lostAt = toDateTime(data.publishTime);
}

function toDateTime(value) {
  if (!value) return '';
  if (typeof value === 'string') return value.slice(0, 19).replace('T', ' ');
  const d = new Date(value);
  return Number.isNaN(d.getTime()) ? '' : d.toLocaleString('zh-CN', { hour12: false }).replace(/\//g, '-');
}

function openSource() {
  const url = detail.value?.sourceUrl;
  if (!url) return;
  const win = window.open(url, '_blank', 'noopener,noreferrer');
  if (!win) {
    ElMessage.warning('浏览器拦截了新窗口，请点「复制链接」后自行打开');
  }
}

async function copySource() {
  const url = detail.value?.sourceUrl;
  if (!url) return;
  try {
    await navigator.clipboard.writeText(url);
    ElMessage.success('链接已复制');
  } catch (e) {
    // 非 https / 老浏览器降级：用隐藏 textarea + execCommand
    const ta = document.createElement('textarea');
    ta.value = url;
    ta.style.position = 'fixed';
    ta.style.opacity = '0';
    document.body.appendChild(ta);
    ta.select();
    const ok = document.execCommand('copy');
    document.body.removeChild(ta);
    ElMessage[ok ? 'success' : 'warning'](ok ? '链接已复制' : '复制失败，请手动选择链接');
  }
}

async function resolveCoords() {
  const prefix = regionNames({
    provinceCode: reportForm.provinceCode,
    cityCode: reportForm.cityCode,
    districtCode: reportForm.districtCode
  });
  const parts = [prefix, reportForm.addressDesc].filter(Boolean);
  if (!parts.length) {
    ElMessage.warning('请先选择省市区并填写地点描述');
    return;
  }
  geoBusy.value = true;
  try {
    const res = await catSourceApi.geocode(parts.join(''));
    if (res?.success && res.latitude != null && res.longitude != null) {
      reportForm.latitude = Number(res.latitude);
      reportForm.longitude = Number(res.longitude);
      ElMessage.success('已填入坐标，请核对后上报');
    } else if (res && res.geoConfigured === false) {
      ElMessage.warning('后端未配置腾讯地图 key，请手动填写或地图选点');
    } else {
      ElMessage.warning('未能解析出坐标，请手动填写或地图选点');
    }
  } catch (e) {
    // 提示由 http 拦截器统一给
  } finally {
    geoBusy.value = false;
  }
}

function onRegionChange(path) {
  reportForm.provinceCode = path?.[0] || '';
  reportForm.cityCode = path?.[1] || '';
  reportForm.districtCode = path?.[2] || '';
}

async function submitReview(targetStatus) {
  if (targetStatus === 2 && !reviewForm.reviewNote.trim()) {
    ElMessage.warning('驳回需填写审核意见');
    return;
  }
  busy.value = true;
  try {
    await catSourceApi.review(detail.value.id, {
      status: targetStatus,
      reviewNote: reviewForm.reviewNote
    });
    ElMessage.success(targetStatus === 1 ? '已通过，请继续上报' : '已处理');
    if (targetStatus === 1) {
      detail.value.status = 1;
    } else {
      drawerVisible.value = false;
    }
    load();
  } catch (e) {
    // 提示由 http 拦截器统一给
  } finally {
    busy.value = false;
  }
}

async function uploadToSystem(files, field) {
  const list = Array.from(files || []);
  if (!list.length) return;
  const uploaded = [];
  for (const file of list) {
    const fd = new FormData();
    fd.append('file', file);
    const url = await http.post('/common/upload', fd, {
      headers: { 'Content-Type': 'multipart/form-data' }
    });
    if (url) uploaded.push(url);
  }
  reportForm[field] = pathsOf(`${reportForm[field]},${uploaded.join(',')}`).join(',');
}

async function onImageChange(e) {
  await uploadToSystem(e.target.files, 'images');
  e.target.value = '';
}

async function onEnvChange(e) {
  await uploadToSystem(e.target.files, 'environmentImages');
  e.target.value = '';
}

function removeImage(index) {
  const list = pathsOf(reportForm.images);
  list.splice(index, 1);
  reportForm.images = list.join(',');
}

async function submitReport() {
  if (!reportForm.provinceCode) {
    ElMessage.warning('请选择省市区');
    return;
  }
  if (!reportForm.name.trim()) {
    ElMessage.warning('请填写猫咪名字');
    return;
  }
  if (!pathsOf(reportForm.images).length) {
    ElMessage.warning('请上传猫咪照片');
    return;
  }
  if (reportForm.reportType === 3 && !reportForm.environmentDesc.trim()) {
    ElMessage.warning('请填写周边环境描述');
    return;
  }
  busy.value = true;
  try {
    const targetId = await catSourceApi.report(detail.value.id, { ...reportForm });
    ElMessage.success(`上报成功：${REPORT_TYPE_MAP[reportForm.reportType]} #${targetId}`);
    drawerVisible.value = false;
    load();
  } catch (e) {
    // 提示由 http 拦截器统一给
  } finally {
    busy.value = false;
  }
}

onMounted(async () => {
  load();
  try {
    regionOptions.value = await loadRegionTree();
  } catch (e) {
    // 区域字典失败不阻断列表
  }
});
</script>

<style scoped>
.page { padding: 16px; }
.page-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 12px; }
.page-title { font-size: 18px; font-weight: 600; }
.head-actions { display: flex; gap: 8px; }
.tip { margin-bottom: 12px; }
.filter-row { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; margin-bottom: 12px; }
.batch-bar { display: flex; align-items: center; gap: 10px; padding: 8px 12px; margin-bottom: 12px; background: #f5f7fa; border: 1px solid #e4e7ed; border-radius: 6px; font-size: 13px; color: #303133; }
.muted { color: #909399; font-size: 12px; }
.small { font-size: 12px; }
.cell-title { font-weight: 500; }
.pager { display: flex; justify-content: flex-end; margin-top: 12px; }
.drawer-header { display: flex; align-items: center; gap: 14px; }
.drawer-header-title { font-size: 16px; font-weight: 600; }
.drawer-body { padding-right: 8px; }
.drawer-back-bar { display: flex; justify-content: flex-start; margin-bottom: 16px; }
.section { margin-bottom: 22px; padding-bottom: 18px; border-bottom: 1px solid #ebeef5; }
.section:last-child { border-bottom: none; }
.section-title { font-size: 14px; font-weight: 600; margin-bottom: 12px; }
.kv-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px 16px; margin-bottom: 10px; }
.kv-grid .k { color: #909399; font-size: 12px; margin-right: 8px; }
.kv-grid .v { font-size: 13px; }
.source-backfill-form { margin-bottom: 10px; }
.source-backfill-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 0 16px; }
.raw-title { font-weight: 500; margin: 10px 0 6px; }
.raw-content { font-size: 13px; line-height: 1.7; color: #606266; white-space: pre-wrap; }
.tags { display: flex; gap: 6px; flex-wrap: wrap; margin-top: 8px; }
.source-link { margin-top: 8px; display: flex; align-items: center; gap: 12px; }
.source-link a { font-size: 13px; color: #409eff; }
.actions { display: flex; gap: 8px; justify-content: flex-end; }
.coord-row { display: flex; gap: 8px; align-items: center; }
.upload-row { display: flex; gap: 8px; align-items: center; }
.thumbs { display: flex; gap: 10px; flex-wrap: wrap; margin-top: 8px; }
.thumb-wrap { display: flex; flex-direction: column; align-items: center; gap: 2px; }
.thumb { width: 72px; height: 72px; border-radius: 4px; }
</style>

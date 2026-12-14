<template>
  <div class="page">
    <div class="page-head">
      <span class="page-title">养猫人格测试</span>
      <el-button size="small" @click="loadAll">刷新</el-button>
    </div>

    <el-tabs v-model="activeTab" class="personality-tabs">
      <!-- 题库管理 -->
      <el-tab-pane label="题库管理" name="question">
        <div class="filter-row">
          <el-select v-model="questionDimension" placeholder="全部维度" clearable style="width: 160px" @change="reloadQuestions">
            <el-option v-for="d in DIMENSIONS" :key="d.value" :label="d.label" :value="d.value" />
          </el-select>
          <el-select v-model="questionStatus" placeholder="全部状态" clearable style="width: 130px" @change="reloadQuestions">
            <el-option label="启用" :value="1" />
            <el-option label="草稿" :value="0" />
          </el-select>
          <el-input v-model="keyword" placeholder="题干 / 场景标签 / 变体组" clearable style="width: 240px" @keyup.enter="reloadQuestions" />
          <el-button size="small" @click="reloadQuestions">搜索</el-button>
          <span class="muted">共 {{ total }} 题 · 答题测评每次按维度抽 10 题</span>
          <el-button size="small" class="filter-action" @click="openImport">批量导入 JSON</el-button>
          <el-button size="small" type="primary" @click="openQuestionDialog()">新增题目</el-button>
        </div>

        <div class="batch-bar" v-if="selectedRows.length">
          <span>已选 {{ selectedRows.length }} 题</span>
          <el-button size="small" type="danger" :loading="batchBusy" @click="onBatchDelete">批量删除</el-button>
          <el-button size="small" @click="clearSelection">取消选择</el-button>
        </div>

        <el-table :data="rows" v-loading="loading" size="small" border empty-text="暂无题目"
          ref="tableRef" @selection-change="onSelectionChange">
          <el-table-column type="selection" width="42" />
          <el-table-column prop="id" label="ID" width="70" />
          <el-table-column label="维度" width="110">
            <template #default="{ row }">
              <el-tag size="small">{{ dimensionText(row.dimension) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="title" label="题干" min-width="240" show-overflow-tooltip />
          <el-table-column label="场景标签" width="110" show-overflow-tooltip>
            <template #default="{ row }">{{ row.sceneTag || '—' }}</template>
          </el-table-column>
          <el-table-column label="变体组" width="110" show-overflow-tooltip>
            <template #default="{ row }">{{ row.variantGroup || '—' }}</template>
          </el-table-column>
          <el-table-column label="选项数" width="80">
            <template #default="{ row }">{{ parseOptions(row.optionsJson).length }}</template>
          </el-table-column>
          <el-table-column label="状态" width="90">
            <template #default="{ row }">
              <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">
                {{ row.status === 1 ? '启用' : '草稿' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="sort" label="排序" width="70" />
          <el-table-column label="操作" width="150" fixed="right">
            <template #default="{ row }">
              <el-button size="small" @click="openQuestionDialog(row)">编辑</el-button>
              <el-button size="small" type="danger" @click="removeQuestion(row)">删除</el-button>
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
      </el-tab-pane>

      <!-- 人格卡配置 -->
      <el-tab-pane label="人格卡配置" name="type">
        <div class="filter-row">
          <span class="muted">共 {{ types.length }} 型 · 8 型人格卡片配置</span>
          <el-button size="small" type="primary" class="filter-action" @click="openTypeDialog()">新增人格卡</el-button>
        </div>

        <el-table :data="types" v-loading="loading" size="small" border empty-text="暂无人格卡">
          <el-table-column prop="id" label="ID" width="70" />
          <el-table-column prop="code" label="类型码" width="100" />
          <el-table-column prop="name" label="称号" min-width="160" show-overflow-tooltip />
          <el-table-column label="标签" min-width="200" show-overflow-tooltip>
            <template #default="{ row }">{{ tagsText(row.tagsJson) }}</template>
          </el-table-column>
          <el-table-column prop="breed" label="品种" width="140" show-overflow-tooltip />
          <el-table-column label="状态" width="90">
            <template #default="{ row }">
              <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">
                {{ row.status === 1 ? '启用' : '草稿' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="sort" label="排序" width="70" />
          <el-table-column label="操作" width="150" fixed="right">
            <template #default="{ row }">
              <el-button size="small" @click="openTypeDialog(row)">编辑</el-button>
              <el-button size="small" type="danger" @click="removeType(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>
    </el-tabs>

    <!-- 题目 dialog -->
    <el-dialog v-model="questionDialog.visible" :title="questionForm.id ? '编辑题目' : '新增题目'" width="760px">
      <el-form label-width="100px" size="small">
        <el-form-item label="维度" required>
          <el-select v-model="questionForm.dimension" style="width: 100%">
            <el-option v-for="d in DIMENSIONS" :key="d.value" :label="d.label" :value="d.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="题干" required>
          <el-input v-model="questionForm.title" type="textarea" :rows="2" maxlength="200" show-word-limit
            placeholder="如：下班回家，猫扑过来蹭你，你会？" />
        </el-form-item>
        <el-form-item label="场景标签">
          <el-input v-model="questionForm.sceneTag" placeholder="如：出门 / 吃饭 / 睡觉 / 猫犯错 / 社交 / 铲屎" />
        </el-form-item>
        <el-form-item label="变体组">
          <el-input v-model="questionForm.variantGroup" placeholder="同组同维度每次最多出 1 题，如：home_comeback" />
        </el-form-item>
        <el-form-item label="选项与权重" required>
          <div class="option-list">
            <div v-for="(opt, i) in questionForm.options" :key="i" class="option-card">
              <div class="option-row">
                <span class="option-key">{{ optionLabel(i) }}</span>
                <el-input v-model="opt.label" placeholder="选项文本" />
                <el-button size="small" :disabled="questionForm.options.length <= 4" @click="removeOption(i)">删除</el-button>
              </div>
              <div class="weights-row">
                <span class="muted">权重</span>
                <span v-for="d in DIMENSIONS" :key="d.value" class="weight-item">
                  {{ d.value }}
                  <el-input-number v-model="opt.weights[d.value]" :min="0" :max="10" size="small" controls-position="right" />
                </span>
              </div>
            </div>
            <el-button size="small" :disabled="questionForm.options.length >= 6" @click="addOption">+ 添加选项</el-button>
            <span class="muted option-hint">4 ~ 6 个选项，每项填写 E/O/C/A/N 五个权重；提交时序列化为 optionsJson</span>
          </div>
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="questionForm.sort" :min="0" :max="9999" controls-position="right" />
        </el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="questionForm.status" :active-value="1" :inactive-value="0" active-text="启用" inactive-text="草稿" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button size="small" @click="questionDialog.visible = false">取消</el-button>
        <el-button size="small" type="primary" :loading="saving" @click="saveQuestion">保存</el-button>
      </template>
    </el-dialog>

    <!-- 人格卡 dialog -->
    <el-dialog v-model="typeDialog.visible" :title="typeForm.id ? '编辑人格卡' : '新增人格卡'" width="720px">
      <el-form label-width="110px" size="small">
        <el-form-item label="类型码" required>
          <el-input v-model="typeForm.code" placeholder="EO / EA / EC / EN / OC / OA / CA / NA" />
        </el-form-item>
        <el-form-item label="称号" required>
          <el-input v-model="typeForm.name" placeholder="如：人间小暖炉" />
        </el-form-item>
        <el-form-item label="英文副标题">
          <el-input v-model="typeForm.enName" placeholder="如：THE WARM HEARTH" />
        </el-form-item>
        <el-form-item label="匹配品种">
          <el-input v-model="typeForm.breed" placeholder="如：布偶猫" />
        </el-form-item>
        <el-form-item label="品种解读">
          <el-input v-model="typeForm.breedDesc" type="textarea" :rows="2" maxlength="300" show-word-limit />
        </el-form-item>
        <el-form-item label="网感标签">
          <el-input v-model="typeForm.tagsText" type="textarea" :rows="2" placeholder="一行一个，保存时序列化为 tagsJson" />
        </el-form-item>
        <el-form-item label="一句话人设">
          <el-input v-model="typeForm.oneLiner" maxlength="120" placeholder="如：走到哪儿都能把猫缘攒满" />
        </el-form-item>
        <el-form-item label="人设解读">
          <el-input v-model="typeForm.readingsText" type="textarea" :rows="3" placeholder="一行一条（建议 3 条），保存时序列化为 readingsJson" />
        </el-form-item>
        <el-form-item label="生存指南">
          <el-input v-model="typeForm.survivalTip" type="textarea" :rows="3" placeholder="同款猫友生存指南" />
        </el-form-item>
        <el-form-item label="推荐文章 ID">
          <el-input v-model="typeForm.articleIdsText" placeholder="一行一个文章 ID，保存时序列化为 recommendArticleIds" />
        </el-form-item>
        <el-form-item label="原型中心向量">
          <div class="weights-row center-row">
            <span v-for="d in DIMENSIONS" :key="d.value" class="weight-item">
              {{ d.value }}
              <el-input-number v-model="typeForm.center[d.value]" :min="0" :max="100" size="small" controls-position="right" />
            </span>
            <span class="muted">0 ~ 100，保存时序列化为 centerJson</span>
          </div>
        </el-form-item>
        <el-form-item label="卡片主色">
          <el-input v-model="typeForm.color" placeholder="如：#FF8A65" />
        </el-form-item>
        <el-form-item label="封面图 URL">
          <el-input v-model="typeForm.coverUrl" placeholder="可留空，前端用渐变兜底" />
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="typeForm.sort" :min="0" :max="9999" controls-position="right" />
        </el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="typeForm.status" :active-value="1" :inactive-value="0" active-text="启用" inactive-text="草稿" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button size="small" @click="typeDialog.visible = false">取消</el-button>
        <el-button size="small" type="primary" :loading="saving" @click="saveType">保存</el-button>
      </template>
    </el-dialog>

    <!-- 批量导入 dialog -->
    <el-dialog v-model="importVisible" title="批量导入题目 JSON" width="720px">
      <el-alert
        type="warning"
        :closable="false"
        show-icon
        class="tip"
        title="JSON 原文直接提交后端解析与校验，前端不做解析；请确认内容不含无关隐私信息。"
      />
      <div class="import-actions">
        <input ref="fileRef" type="file" accept=".json" style="display: none" @change="onFileChange" />
        <el-button size="small" @click="$refs.fileRef.click()">选择 JSON 文件</el-button>
        <span class="muted">或直接粘贴 JSON 文本</span>
      </div>
      <el-input v-model="importRaw" type="textarea" :rows="14" placeholder='支持题目数组 JSON，如 [{ "dimension": "E", "title": "...", "optionsJson": "..." }]' />
      <template #footer>
        <el-button size="small" @click="importVisible = false">取消</el-button>
        <el-button size="small" type="primary" :loading="importBusy" @click="submitImport">导入</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import { catPersonalityApi } from '../api';

const DIMENSIONS = [
  { value: 'E', label: '社交电量' },
  { value: 'O', label: '脑洞指数' },
  { value: 'C', label: '秩序感' },
  { value: 'A', label: '共情力' },
  { value: 'N', label: '细腻度' }
];

const activeTab = ref('question');
const questionDimension = ref('');
const questionStatus = ref('');
const keyword = ref('');
const rows = ref([]);
const types = ref([]);
const total = ref(0);
const pageNum = ref(1);
const pageSize = ref(20);
const loading = ref(false);
const saving = ref(false);
const batchBusy = ref(false);
const tableRef = ref();
const selectedRows = ref([]);

const questionDialog = reactive({ visible: false });
const typeDialog = reactive({ visible: false });

const importVisible = ref(false);
const importRaw = ref('');
const importBusy = ref(false);
const fileRef = ref();

function emptyOption() {
  return { label: '', weights: { E: 0, O: 0, C: 0, A: 0, N: 0 } };
}

const emptyQuestion = () => ({
  id: null,
  dimension: 'E',
  title: '',
  sceneTag: '',
  variantGroup: '',
  options: [emptyOption(), emptyOption(), emptyOption(), emptyOption()],
  sort: 0,
  status: 1
});
const questionForm = reactive(emptyQuestion());

const emptyType = () => ({
  id: null,
  code: '',
  name: '',
  enName: '',
  breed: '',
  breedDesc: '',
  tagsText: '',
  oneLiner: '',
  readingsText: '',
  survivalTip: '',
  articleIdsText: '',
  center: { E: 50, O: 50, C: 50, A: 50, N: 50 },
  color: '',
  coverUrl: '',
  sort: 0,
  status: 1
});
const typeForm = reactive(emptyType());

function dimensionText(value) {
  return DIMENSIONS.find((d) => d.value === value)?.label || value || '—';
}

// 选项序号：0 -> A，1 -> B，...
function optionLabel(index) {
  return typeof index === 'number' && index >= 0 && index < 26
    ? String.fromCharCode(65 + index)
    : '—';
}

// 本地容错解析：解析失败时把原文返回给展示层
function parseJson(value, fallback) {
  if (value === null || value === undefined || value === '') return fallback;
  try {
    return typeof value === 'string' ? JSON.parse(value) : value;
  } catch (err) {
    return value;
  }
}

function normalizeWeights(weights) {
  const src = weights && typeof weights === 'object' ? weights : {};
  return {
    E: Number(src.E) || 0,
    O: Number(src.O) || 0,
    C: Number(src.C) || 0,
    A: Number(src.A) || 0,
    N: Number(src.N) || 0
  };
}

function parseOptions(json) {
  const parsed = parseJson(json, []);
  if (!Array.isArray(parsed)) return [];
  return parsed.map((opt) => ({
    label: typeof opt === 'string' ? opt : (opt?.label ?? opt?.text ?? ''),
    weights: normalizeWeights(typeof opt === 'string' ? {} : opt?.weights)
  }));
}

function linesText(value) {
  if (Array.isArray(value)) return value.join('\n');
  if (value && typeof value === 'object') return JSON.stringify(value);
  return value ? String(value) : '';
}

function parseLines(text) {
  return String(text || '')
    .split('\n')
    .map((s) => s.trim())
    .filter(Boolean);
}

function parseIds(text) {
  return parseLines(text)
    .map((s) => Number(s))
    .filter((n) => Number.isFinite(n));
}

function tagsText(json) {
  const parsed = parseJson(json, []);
  return Array.isArray(parsed) ? (parsed.join('、') || '—') : (parsed || '—');
}

async function loadQuestions() {
  loading.value = true;
  try {
    const params = { pageNum: pageNum.value, pageSize: pageSize.value };
    if (questionDimension.value) params.dimension = questionDimension.value;
    if (questionStatus.value !== '' && questionStatus.value !== null) params.status = questionStatus.value;
    if (keyword.value) params.keyword = keyword.value;
    const page = await catPersonalityApi.questions(params);
    rows.value = Array.isArray(page) ? page : (page?.records || []);
    total.value = Array.isArray(page) ? page.length : (page?.total || 0);
  } catch (err) {
    // 提示由 http 拦截器统一给
  } finally {
    loading.value = false;
  }
}

async function loadTypes() {
  loading.value = true;
  try {
    const data = await catPersonalityApi.types();
    types.value = Array.isArray(data) ? data : (data?.records || []);
  } catch (err) {
    // 提示由 http 拦截器统一给
  } finally {
    loading.value = false;
  }
}

function loadAll() {
  loadQuestions();
  loadTypes();
}

function reloadQuestions() {
  pageNum.value = 1;
  loadQuestions();
}

function onPage(page) {
  pageNum.value = page;
  loadQuestions();
}

function onSelectionChange(list) {
  selectedRows.value = list;
}

function clearSelection() {
  tableRef.value?.clearSelection();
  selectedRows.value = [];
}

// ---------- 题库 ----------
function openQuestionDialog(row) {
  if (row) {
    const opts = parseOptions(row.optionsJson);
    Object.assign(questionForm, {
      id: row.id,
      dimension: row.dimension || 'E',
      title: row.title || '',
      sceneTag: row.sceneTag || '',
      variantGroup: row.variantGroup || '',
      options: opts.length ? opts : [emptyOption(), emptyOption(), emptyOption(), emptyOption()],
      sort: row.sort ?? 0,
      status: row.status ?? 1
    });
  } else {
    Object.assign(questionForm, emptyQuestion());
  }
  questionDialog.visible = true;
}

function addOption() {
  if (questionForm.options.length < 6) questionForm.options.push(emptyOption());
}

function removeOption(i) {
  if (questionForm.options.length <= 4) return;
  questionForm.options.splice(i, 1);
}

async function saveQuestion() {
  if (!questionForm.title.trim()) {
    ElMessage.warning('题干必填');
    return;
  }
  if (questionForm.options.length < 4 || questionForm.options.length > 6) {
    ElMessage.warning('选项数量需为 4 ~ 6 个');
    return;
  }
  if (questionForm.options.some((opt) => !String(opt.label || '').trim())) {
    ElMessage.warning('请填写全部选项文本');
    return;
  }
  saving.value = true;
  try {
    await catPersonalityApi.saveQuestion({
      id: questionForm.id,
      dimension: questionForm.dimension,
      title: questionForm.title.trim(),
      sceneTag: questionForm.sceneTag.trim(),
      variantGroup: questionForm.variantGroup.trim(),
      optionsJson: JSON.stringify(questionForm.options.map((opt) => ({
        label: String(opt.label).trim(),
        weights: normalizeWeights(opt.weights)
      }))),
      sort: Number(questionForm.sort),
      status: Number(questionForm.status)
    });
    ElMessage.success('已保存');
    questionDialog.visible = false;
    loadQuestions();
  } catch (err) {
    // 提示由 http 拦截器统一给
  } finally {
    saving.value = false;
  }
}

async function removeQuestion(row) {
  try {
    await ElMessageBox.confirm(`确认删除题目「${row.title}」？删除后不可恢复。`, '删除题目', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消'
    });
  } catch (cancel) {
    // 提示由 http 拦截器统一给
    return;
  }
  try {
    await catPersonalityApi.deleteQuestion(row.id);
    ElMessage.success('已删除');
    loadQuestions();
  } catch (err) {
    // 提示由 http 拦截器统一给
  }
}

async function onBatchDelete() {
  if (!selectedRows.value.length) return;
  const count = selectedRows.value.length;
  try {
    await ElMessageBox.confirm(`确认删除选中的 ${count} 道题目？删除后不可恢复。`, '批量删除确认', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消'
    });
  } catch (cancel) {
    // 提示由 http 拦截器统一给
    return;
  }
  batchBusy.value = true;
  try {
    let deleted = 0;
    for (const row of selectedRows.value) {
      await catPersonalityApi.deleteQuestion(row.id);
      deleted += 1;
    }
    ElMessage.success(`已删除 ${deleted} 道题目`);
    clearSelection();
    loadQuestions();
  } catch (err) {
    // 提示由 http 拦截器统一给
  } finally {
    batchBusy.value = false;
  }
}

// ---------- 批量导入 ----------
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
    const res = await catPersonalityApi.importQuestions(importRaw.value);
    ElMessage.success(`导入 ${res.imported} 题，跳过 ${res.skipped} 题`);
    importVisible.value = false;
    reloadQuestions();
  } catch (err) {
    // 提示由 http 拦截器统一给
  } finally {
    importBusy.value = false;
  }
}

// ---------- 人格卡 ----------
function openTypeDialog(row) {
  if (row) {
    Object.assign(typeForm, {
      id: row.id,
      code: row.code || '',
      name: row.name || '',
      enName: row.enName || '',
      breed: row.breed || '',
      breedDesc: row.breedDesc || '',
      tagsText: linesText(parseJson(row.tagsJson, [])),
      oneLiner: row.oneLiner || '',
      readingsText: linesText(parseJson(row.readingsJson, [])),
      survivalTip: row.survivalTip || '',
      articleIdsText: linesText(parseJson(row.recommendArticleIds, [])),
      center: normalizeWeights(parseJson(row.centerJson, {})),
      color: row.color || '',
      coverUrl: row.coverUrl || '',
      sort: row.sort ?? 0,
      status: row.status ?? 1
    });
  } else {
    Object.assign(typeForm, emptyType());
  }
  typeDialog.visible = true;
}

async function saveType() {
  if (!typeForm.code.trim() || !typeForm.name.trim()) {
    ElMessage.warning('类型码与称号必填');
    return;
  }
  saving.value = true;
  try {
    await catPersonalityApi.saveType({
      id: typeForm.id,
      code: typeForm.code.trim(),
      name: typeForm.name.trim(),
      enName: typeForm.enName.trim(),
      breed: typeForm.breed.trim(),
      breedDesc: typeForm.breedDesc.trim(),
      tagsJson: JSON.stringify(parseLines(typeForm.tagsText)),
      oneLiner: typeForm.oneLiner.trim(),
      readingsJson: JSON.stringify(parseLines(typeForm.readingsText)),
      survivalTip: typeForm.survivalTip.trim(),
      recommendArticleIds: JSON.stringify(parseIds(typeForm.articleIdsText)),
      centerJson: JSON.stringify(normalizeWeights(typeForm.center)),
      color: typeForm.color.trim(),
      coverUrl: typeForm.coverUrl.trim(),
      sort: Number(typeForm.sort),
      status: Number(typeForm.status)
    });
    ElMessage.success('已保存');
    typeDialog.visible = false;
    loadTypes();
  } catch (err) {
    // 提示由 http 拦截器统一给
  } finally {
    saving.value = false;
  }
}

async function removeType(row) {
  try {
    await ElMessageBox.confirm(`确认删除人格卡「${row.name}」？删除后不可恢复。`, '删除人格卡', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消'
    });
  } catch (cancel) {
    // 提示由 http 拦截器统一给
    return;
  }
  try {
    await catPersonalityApi.deleteType(row.id);
    ElMessage.success('已删除');
    loadTypes();
  } catch (err) {
    // 提示由 http 拦截器统一给
  }
}

onMounted(loadAll);
</script>

<style scoped>
.page { padding: 16px; }
.page-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 12px; }
.page-title { font-size: 18px; font-weight: 600; }
.personality-tabs :deep(.el-tabs__header) { margin-bottom: 16px; }
.filter-row { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; margin-bottom: 12px; }
.filter-action { margin-left: auto; }
.batch-bar { display: flex; align-items: center; gap: 10px; padding: 8px 12px; margin-bottom: 12px; background: #f5f7fa; border: 1px solid #e4e7ed; border-radius: 6px; font-size: 13px; color: #303133; }
.muted { color: #909399; font-size: 12px; }
.pager { display: flex; justify-content: flex-end; margin-top: 12px; }
.tip { margin-bottom: 12px; }
.import-actions { display: flex; align-items: center; gap: 10px; margin-bottom: 10px; }

.option-list { width: 100%; display: flex; flex-direction: column; gap: 8px; }
.option-card { border: 1px solid var(--border, #e4e7ed); border-radius: 6px; padding: 8px; }
.option-row { display: flex; align-items: center; gap: 8px; }
.option-key { width: 20px; flex-shrink: 0; font-weight: 600; color: var(--accent, #409eff); text-align: center; }
.option-hint { font-size: 12px; }
.weights-row { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; margin-top: 8px; padding-left: 28px; }
.center-row { padding-left: 0; margin-top: 0; }
.weight-item { display: inline-flex; align-items: center; gap: 4px; font-size: 12px; color: #606266; }
.weight-item :deep(.el-input-number) { width: 96px; }
</style>

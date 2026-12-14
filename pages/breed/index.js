const api = require('../../utils/api');

/**
 * C 路线「外观品种推测」（1.4.4）：高置信诚实拒识。
 * - 结果两态：命中（有把握才给品种）/ 认不出（默认，约 80%，诚实拒识）
 * - 游客可用；照片与结果只存在本页 data，退出即消失，不写 Storage、不落库、结果不可分享
 * - 审核口径：只说「外观品种推测 / 趣味识别」，不出现鉴定/血统认证/纯种判定，不宣称准确率
 */
const INITIAL = {
  phase: 'idle',            // idle | picking | loading | result | error
  resultState: '',          // matched | unmatched
  imagePath: '',
  breed: '',
  breedCn: '',
  breedIntro: '',
  confidenceText: '',
  unmatchedTitle: '',
  unmatchedDesc: '',
  disclaimer: '',
  errorMsg: '',
  loadingElapsed: 0
};

const FALLBACK_DISCLAIMER = '根据外观推测，仅供参考，不能作为血统或领养决策依据';

// 整次识别（解码降采样 + 上传 + 等待结果）的兜底总时长：略长于后端 30s 读超时与接口层 35s 兜底，
// 即使卡在降采样、上传回调不触发等任何环节，到点也一定结束等待并按「认不出」展示
const TOTAL_TIMEOUT_MS = 36000;
// 单步降采样保护时长：Canvas 读图/导出卡住时到点放弃降采样，回退上传原图
const CANVAS_TIMEOUT_MS = 4000;
const IMAGE_INFO_TIMEOUT_MS = 2500;

// 审核口径：不展示百分比数字（避免「100%」被视作变相宣称准确率），
// 改为定性档位。展示值取自后端 top1p，仅作趣味参考，不参与门限判定。
function matchLevelText(value) {
  const n = Number(value);
  if (!Number.isFinite(n)) return '外观匹配度 · 仅供参考';
  if (n >= 0.98) return '外观匹配度 很高';
  if (n >= 0.95) return '外观匹配度 较高';
  return '外观匹配度 中等';
}

Page({
  data: Object.assign({}, INITIAL),

  onLoad() {
    this.hideShare();
    this.reset();
  },

  onShow() {
    this.hideShare();
  },

  onHide() {
    this.reset();
  },

  onUnload() {
    this.reset();
  },

  // 结果不可分享：隐藏胶囊转发入口，避免具体品种结论被当作分享卡片传播
  hideShare() {
    try {
      if (wx.hideShareMenu) {
        wx.hideShareMenu();
      }
    } catch (e) {
      // 基础库不支持时忽略，不影响识别主流程
    }
  },

  reset() {
    this._seq = (this._seq || 0) + 1;
    if (this._watchdog) {
      clearTimeout(this._watchdog);
      this._watchdog = null;
    }
    this.stopLoadingTicker();
    this.setData(Object.assign({}, INITIAL));
  },

  // 等待期间每秒刷新已等待秒数，让用户知道没有卡死；结果/错误/离开页面时停止
  startLoadingTicker() {
    this.stopLoadingTicker();
    this._loadingTimer = setInterval(() => {
      if (this.data.phase !== 'loading') {
        return;
      }
      this.setData({ loadingElapsed: (this.data.loadingElapsed || 0) + 1 });
    }, 1000);
  },

  stopLoadingTicker() {
    if (this._loadingTimer) {
      clearInterval(this._loadingTimer);
      this._loadingTimer = null;
    }
  },

  // 超时兜底：无论卡在哪一步，统一按「认不出」展示，不留错误态歧义
  showTimeoutResult() {
    this.setData({
      phase: 'result',
      resultState: 'unmatched',
      unmatchedTitle: '这张没认出来',
      unmatchedDesc: '这次识别等得有点久，已先按认不出处理，照片不会保存；换一张更清晰、光线更充足的照片再试试',
      disclaimer: FALLBACK_DISCLAIMER
    });
  },

  onChooseImage() {
    if (this.data.phase === 'loading') {
      return;
    }
    wx.showActionSheet({
      itemList: ['拍照', '从相册选择'],
      success: (res) => {
        const source = res.tapIndex === 0 ? ['camera'] : ['album'];
        this.setData({ phase: 'picking', errorMsg: '' });
        wx.chooseMedia({
          count: 1,
          mediaType: ['image'],
          sizeType: ['original'],
          sourceType: source,
          success: (media) => {
            const file = media.tempFiles && media.tempFiles[0];
            if (!file) {
              this.setData({ phase: 'idle' });
              return;
            }
            this.runRecognize(file.tempFilePath);
          },
          fail: () => {
            // 用户取消选图不算错误
            this.setData({ phase: 'idle' });
          }
        });
      },
      fail: () => {
        // 取消 actionSheet 保持原状态
      }
    });
  },

  async runRecognize(filePath) {
    const seq = (this._seq = (this._seq || 0) + 1);
    if (this._watchdog) {
      clearTimeout(this._watchdog);
      this._watchdog = null;
    }
    this.setData({
      phase: 'loading',
      imagePath: filePath,
      resultState: '',
      errorMsg: '',
      loadingElapsed: 0
    });
    this.startLoadingTicker();
    // 页面级看门狗：覆盖「降采样 → 上传 → 等待」整条链路，
    // 防止某一步（如离屏 canvas 取图）悄悄挂起时不进入接口层计时，页面一直转圈
    const watchdog = setTimeout(() => {
      this._watchdog = null;
      if (seq !== this._seq) {
        return;
      }
      this._seq += 1; // 作废本次在途流程，后续迟到结果/异常不再改页面
      this.stopLoadingTicker();
      this.showTimeoutResult();
    }, TOTAL_TIMEOUT_MS);
    this._watchdog = watchdog;
    try {
      // 方案①：原图取图后做离屏 canvas 等比降采样（≤1024px）+ JPEG q=0.9，
      // 在保留识别质量的同时把上传体积控制在可接受范围；降采样失败则回退原图路径，不阻塞主流程
      const uploadPath = await this.downsample(filePath) || filePath;
      const result = await api.breedApi.recognize(uploadPath);
      if (seq !== this._seq) {
        // 等待期间页面已重置/离开或已按超时处理，丢弃迟到的结果
        return;
      }
      if (!result || result.degraded) {
        this.showError('识别服务暂不可用，请稍后再试');
        return;
      }
      if (result.rejected) {
        this.showError(result.message || '图片未通过内容安全检查，请更换照片');
        return;
      }

      const disclaimer = result.disclaimer || FALLBACK_DISCLAIMER;
      if (result.matched) {
        this.setData({
          phase: 'result',
          resultState: 'matched',
          breed: result.breed || '',
          breedCn: result.breedCn || '未知品种',
          breedIntro: result.breedIntro || '',
          confidenceText: matchLevelText(result.confidence),
          disclaimer
        });
      } else {
        this.setData({
          phase: 'result',
          resultState: 'unmatched',
          unmatchedTitle: result.unmatchedTitle || '这张没把握认出具体品种',
          unmatchedDesc: result.unmatchedDesc
            || '很多家猫是田园猫或混血，本就没有单一品种；认不出是正常情况',
          disclaimer
        });
      }
    } catch (e) {
      if (seq !== this._seq) {
        // 已被看门狗按超时处理，丢弃迟到异常
        return;
      }
      this.showError((e && e.message) || '网络异常，请重试');
    } finally {
      if (this._watchdog === watchdog) {
        clearTimeout(watchdog);
        this._watchdog = null;
      }
      this.stopLoadingTicker();
    }
  },

  // 读取图片宽高（px），供等比降采样计算比例；失败或超时返回 null，不抛错、不挂起
  getImageSize(path) {
    return new Promise((resolve) => {
      let done = false;
      let guard = null;
      const finish = (value) => {
        if (done) {
          return;
        }
        done = true;
        if (guard) {
          clearTimeout(guard);
        }
        resolve(value);
      };
      guard = setTimeout(() => finish(null), IMAGE_INFO_TIMEOUT_MS);
      try {
        wx.getImageInfo({
          src: path,
          success: (res) => finish({ width: res.width, height: res.height }),
          fail: () => finish(null)
        });
      } catch (e) {
        finish(null);
      }
    });
  },

  // 把图片按比例画到离屏 canvas，导出为 JPEG 临时文件（q=0.9），返回 tempFilePath；
  // canvas 节点不可用、导出失败、卡住超时均返回 null，保证上层可回退原图上传
  renderToCanvas(src, width, height, quality) {
    return new Promise((resolve) => {
      let done = false;
      let guard = null;
      const finish = (value) => {
        if (done) {
          return;
        }
        done = true;
        if (guard) {
          clearTimeout(guard);
        }
        resolve(value);
      };
      guard = setTimeout(() => finish(null), CANVAS_TIMEOUT_MS);
      try {
        wx.createSelectorQuery()
          .select('#breed-downsample-canvas')
          .fields({ node: true, size: true })
          .exec((res) => {
            try {
              if (!res || !res[0] || !res[0].node) {
                finish(null);
                return;
              }
              const canvas = res[0].node;
              // 小程序 Canvas 2D 取图用 node.createImage()，不存在全局 wx.createImage；
              // 基础库不支持时直接放弃降采样，回退上传原图，避免回调永远不触发导致页面卡死
              if (typeof canvas.createImage !== 'function') {
                finish(null);
                return;
              }
              canvas.width = width;
              canvas.height = height;
              const ctx = canvas.getContext('2d');
              const img = canvas.createImage();
              img.onload = () => {
                try {
                  ctx.clearRect(0, 0, width, height);
                  ctx.drawImage(img, 0, 0, width, height);
                  wx.canvasToTempFilePath({
                    canvas,
                    x: 0,
                    y: 0,
                    width,
                    height,
                    destWidth: width,
                    destHeight: height,
                    fileType: 'jpg',
                    quality,
                    success: (f) => finish(f && f.tempFilePath ? f.tempFilePath : null),
                    fail: () => finish(null)
                  });
                } catch (e) {
                  finish(null);
                }
              };
              img.onerror = () => finish(null);
              img.src = src;
            } catch (e) {
              finish(null);
            }
          });
      } catch (e) {
        finish(null);
      }
    });
  },

  // 方案① 降采样：等比缩放到最长边 ≤ maxEdge（默认 1024px）后导出 JPEG q=0.9；
  // 最长边未超限时直接返回原图路径（保留最高质量）；任一步失败返回 null，
  // 由 runRecognize 回退到原图上传，绝不阻塞识别主流程
  async downsample(filePath, maxEdge) {
    const limit = maxEdge || 1024;
    const quality = 0.9;
    try {
      const size = await this.getImageSize(filePath);
      if (!size || !size.width || !size.height) {
        return null;
      }
      const maxNow = Math.max(size.width, size.height);
      if (maxNow <= limit) {
        return filePath;
      }
      const scale = limit / maxNow;
      const targetW = Math.round(size.width * scale);
      const targetH = Math.round(size.height * scale);
      return await this.renderToCanvas(filePath, targetW, targetH, quality);
    } catch (e) {
      return null;
    }
  },

  showError(message) {
    this.setData({
      phase: 'error',
      errorMsg: message || '识别失败，请重试',
      resultState: ''
    });
  },

  goRecognize() {
    wx.navigateTo({ url: '/pages/recognize/index' });
  },

  goWiki() {
    wx.navigateTo({ url: '/pages/wiki/index' });
  }
});

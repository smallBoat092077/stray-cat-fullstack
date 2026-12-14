const api = require('../../utils/api');

/**
 * 首页「识别流浪猫」一期：花纹比对。
 * 游客可用；照片与结果只存在本页 data，退出即消失，不写 Storage、不落库、不分享结果。
 */
const INITIAL = {
  phase: 'idle',            // idle | picking | loading | result | error
  imagePath: '',
  result: null,
  topMatch: null,
  resultTitle: '',
  resultDesc: '',
  confidenceText: '',
  confidenceClass: '',
  errorMsg: ''
};

function percent(value) {
  const n = Number(value);
  return Number.isFinite(n) ? Math.round(n * 100) : 0;
}

Page({
  data: Object.assign({}, INITIAL),

  onLoad() {
    this.reset();
  },

  onHide() {
    this.reset();
  },

  onUnload() {
    this.reset();
  },

  reset() {
    this.setData(Object.assign({}, INITIAL));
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
          sizeType: ['compressed'],
          sourceType: source,
          success: (media) => {
            const file = media.tempFiles && media.tempFiles[0];
            if (!file) {
              this.setData({ phase: 'idle' });
              return;
            }
            this.runMatch(file.tempFilePath);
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

  async runMatch(filePath) {
    this.setData({
      phase: 'loading',
      imagePath: filePath,
      result: null,
      topMatch: null,
      errorMsg: ''
    });
    try {
      const result = await api.recognizeApi.match(filePath);
      if (!result || result.degraded) {
        this.showError('识别服务暂不可用，请稍后再试');
        return;
      }
      if (result.rejected) {
        this.showError(result.rejectReason === 'content_risk'
          ? (result.message || '图片未通过内容安全检查，请更换照片')
          : '照片中未检测到猫咪，请重拍');
        return;
      }

      const first = result.matches && result.matches[0];
      const confidence = result.confidence || 'low';
      const hasMatch = !!first && (confidence === 'high' || confidence === 'medium');
      const pct = hasMatch ? percent(first.similarity) : 0;

      let resultTitle = '没有找到匹配的猫咪';
      let resultDesc = '可以换一张更清晰的照片，或去看看猫咪百科';
      let confidenceText = '未匹配';
      let confidenceClass = 'tag-info';
      let topMatch = null;

      if (hasMatch && confidence === 'high') {
        resultTitle = `找到啦：${first.catName || '未知猫咪'}`;
        resultDesc = `相似度 ${pct}% · 请对照照片人工核对`;
        confidenceText = '高相似';
        confidenceClass = 'tag-success';
      } else if (hasMatch) {
        resultTitle = `可能是 ${first.catName || '未知猫咪'}`;
        resultDesc = `相似度 ${pct}% · 仅供参考`;
        confidenceText = '待核对';
        confidenceClass = 'tag-warning';
      }

      if (hasMatch) {
        topMatch = {
          catId: first.catId,
          catName: first.catName || '未知猫咪',
          color: first.color || '花色未登记',
          similarityText: `${pct}%`,
          coverImage: first.coverImage
            ? api.resolveImageUrl(first.coverImage)
            : '/images/default-cat.png'
        };
      }

      this.setData({
        phase: 'result',
        result,
        topMatch,
        resultTitle,
        resultDesc,
        confidenceText,
        confidenceClass
      });
    } catch (e) {
      this.showError((e && e.message) || '网络异常，请重试');
    }
  },

  showError(message) {
    this.setData({
      phase: 'error',
      errorMsg: message || '识别失败，请重试',
      result: null,
      topMatch: null
    });
  },

  onCatTap(e) {
    const id = e.currentTarget.dataset.id;
    if (!id) {
      return;
    }
    wx.navigateTo({ url: `/pages/cat/detail?id=${id}` });
  },

  goWiki() {
    wx.navigateTo({ url: '/pages/wiki/index' });
  }
});

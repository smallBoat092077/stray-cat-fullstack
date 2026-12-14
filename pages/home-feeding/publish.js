const { homeFeedingApi, uploadFile, resolveImageUrl, genIdempotencyKey } = require('../../utils/api');

Page({
  data: {
    form: {
      catName: '',
      vaccinated: 2,
      catAgeMonths: '',
      personality: '',
      fedBefore: 0,
      healthNote: '',
      addressHint: '',
      addressDetail: '',
      addressText: '',
      latitude: null,
      longitude: null,
      contactType: 1,
      contactValue: '',
      serviceStart: '',
      serviceEnd: '',
      feedTimesPerDay: 1,
      referencePrice: ''
    },
    photos: [],
    submitting: false,
    idemKey: ''
  },

  onLoad() {
    const app = getApp();
    if (!app.globalData.userInfo) {
      wx.showToast({ title: '请先登录', icon: 'none' });
      setTimeout(() => wx.navigateBack(), 800);
    }
  },

  onInput(e) {
    const key = e.currentTarget.dataset.key;
    this.setData({ [`form.${key}`]: e.detail.value });
  },

  onPick(e) {
    const { key, val } = e.currentTarget.dataset;
    this.setData({ [`form.${key}`]: Number(val) });
  },

  onStartDate(e) {
    this.setData({ 'form.serviceStart': e.detail.value });
  },

  onEndDate(e) {
    this.setData({ 'form.serviceEnd': e.detail.value });
  },

  onChoosePhotos() {
    const remain = 6 - this.data.photos.length;
    if (remain <= 0) {
      return wx.showToast({ title: '最多上传 6 张', icon: 'none' });
    }
    wx.chooseMedia({
      count: remain,
      mediaType: ['image'],
      sourceType: ['album', 'camera'],
      sizeType: ['compressed'],
      success: (res) => {
        const files = (res.tempFiles || []).map((f) => f.tempFilePath);
        if (!files.length) return;
        this.uploadPhotos(files);
      },
      fail: (err) => {
        // 用户主动取消不提示；真正失败才提示
        if (err && err.errMsg && err.errMsg.indexOf('cancel') === -1) {
          wx.showToast({ title: '选择照片失败', icon: 'none' });
        }
      }
    });
  },

  async uploadPhotos(files) {
    // 先用本地临时路径立即占位显示，避免"选完没反应"
    const startIndex = this.data.photos.length;
    const placeholders = files.map((local) => ({ local, remote: '', uploading: true }));
    const photos = this.data.photos.concat(placeholders).slice(0, 6);
    this.setData({ photos });

    let failed = 0;
    for (let i = 0; i < files.length; i++) {
      try {
        const url = await uploadFile(files[i]);
        const idx = startIndex + i;
        if (idx < 6) {
          this.setData({ [`photos[${idx}].remote`]: resolveImageUrl(url), [`photos[${idx}].uploading`]: false });
        }
      } catch (e) {
        failed++;
        const idx = startIndex + i;
        if (idx < 6) {
          // 上传失败的图直接从列表移除，避免提交时带上无效地址
          const next = this.data.photos.slice();
          next.splice(idx, 1);
          this.setData({ photos: next });
        }
      }
    }
    if (failed) {
      wx.showToast({ title: `${failed} 张上传失败，请重试`, icon: 'none' });
    }
  },

  onRemovePhoto(e) {
    const index = e.currentTarget.dataset.index;
    const photos = this.data.photos.slice();
    photos.splice(index, 1);
    this.setData({ photos });
  },

  onChooseLocation() {
    wx.chooseLocation({
      success: (res) => {
        this.setData({
          'form.addressHint': res.name || res.address || '',
          // 选点返回的完整地址含省市区，交给服务端反推区域编码；不落库、他人不可见
          'form.addressText': res.address || '',
          'form.latitude': res.latitude,
          'form.longitude': res.longitude
        });
      },
      fail: () => {
        wx.showToast({ title: '未选择位置', icon: 'none' });
      }
    });
  },

  async onSubmit() {
    if (this.data.submitting) {
      return;
    }
    const f = this.data.form;
    if (!f.catName.trim()) {
      return wx.showToast({ title: '请填写猫咪名称', icon: 'none' });
    }
    if (!f.addressHint) {
      return wx.showToast({ title: '请选择喂养地址', icon: 'none' });
    }
    if (!f.contactValue.trim()) {
      return wx.showToast({ title: '请填写联系方式', icon: 'none' });
    }
    if (f.contactType === 2 && !/^1\d{10}$/.test(f.contactValue.trim())) {
      return wx.showToast({ title: '手机号格式不正确', icon: 'none' });
    }

    // 只提交已上传成功的远程地址；仍在上传的直接拦截
    if (this.data.photos.some((p) => p.uploading)) {
      return wx.showToast({ title: '照片还在上传，请稍候', icon: 'none' });
    }
    const catPhotos = this.data.photos
      .map((p) => p.remote)
      .filter(Boolean)
      .map((url) => url.replace(getApp().globalData.baseUrl, ''));

    const payload = {
      catName: f.catName.trim(),
      catPhotos,
      vaccinated: f.vaccinated,
      catAgeMonths: f.catAgeMonths ? Number(f.catAgeMonths) : null,
      personality: f.personality,
      fedBefore: f.fedBefore,
      healthNote: f.healthNote,
      addressHint: f.addressHint,
      addressText: f.addressText,
      addressDetail: f.addressDetail,
      latitude: f.latitude,
      longitude: f.longitude,
      contactType: f.contactType,
      contactValue: f.contactValue.trim(),
      serviceStart: f.serviceStart || null,
      serviceEnd: f.serviceEnd || null,
      feedTimesPerDay: f.feedTimesPerDay ? Number(f.feedTimesPerDay) : 1,
      referencePrice: f.referencePrice ? Number(f.referencePrice) : null
    };

    // 幂等键：同一页面一次发布意图复用同一个键（响应丢失后用户再点也不会重复扣粮）
    const idemKey = this.data.idemKey || genIdempotencyKey('pub');
    payload.idempotencyKey = idemKey;
    this.setData({ submitting: true, idemKey });
    try {
      await homeFeedingApi.publish(payload);
      wx.showToast({ title: '发布成功', icon: 'success' });
      setTimeout(() => {
        wx.redirectTo({ url: '/pages/home-feeding/list' });
      }, 700);
    } catch (e) {
      // 错误提示由 request 统一处理
    } finally {
      this.setData({ submitting: false });
    }
  }
});

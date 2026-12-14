// 添加到桌面引导弹窗
// 微信小程序没有直接添加到桌面的 JS API，本组件只做「分平台步骤引导」，
// 真正的添加动作由用户在微信右上角菜单里手动完成。
// platform 判定失败或开发者工具环境时，默认按安卓展示，并允许用户手动切换。

const STEPS = {
  android: [
    { t: '点右上角「···」', d: '打开本小程序后，点屏幕右上角的三个点按钮' },
    { t: '选「添加到桌面」', d: '在弹出的菜单里找到并点击「添加到桌面」' },
    { t: '允许快捷方式权限', d: '若提示需要权限，请开启微信的「创建桌面快捷方式」后重试' }
  ],
  ios: [
    { t: '点右上角「···」', d: '打开本小程序后，点屏幕右上角的三个点按钮' },
    { t: '选「添加到主屏幕」', d: '菜单里点「添加到主屏幕」（部分版本先点「在浏览器中打开」）' },
    { t: '点 Safari 的「分享」', d: '在打开的页面底部点分享图标，选「添加到主屏幕」后确认' }
  ]
};

Component({
  properties: {
    show: {
      type: Boolean,
      value: false
    }
  },

  data: {
    platform: 'android',
    steps: STEPS.android
  },

  lifetimes: {
    attached() {
      let platform = 'android';
      try {
        const info = wx.getSystemInfoSync();
        if (info && info.platform === 'ios') {
          platform = 'ios';
        }
      } catch (e) {
        // 取不到平台信息时按安卓展示，用户可手动切换
      }
      this.setData({ platform, steps: STEPS[platform] });
    }
  },

  methods: {
    switchPlatform(e) {
      const platform = e.currentTarget.dataset.platform;
      if (!platform || platform === this.data.platform) {
        return;
      }
      this.setData({ platform, steps: STEPS[platform] });
    },

    onClose() {
      this.triggerEvent('close');
    },

    // 阻止点击弹窗内容时穿透到遮罩
    stopTap() {}
  }
});

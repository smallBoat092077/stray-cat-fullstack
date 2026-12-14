/**
 * 微信朋友圈「单页模式」判定。
 *
 * 从朋友圈卡片点开小程序时场景值为 1154：无登录态、禁止页面跳转、
 * button open-type 被禁用、本地存储独立、tabBar 不渲染，且微信会渲染
 * 固定顶部导航栏与底部「前往小程序」操作栏。页面据此隐藏交互元素、
 * 只保留纯内容，避免用户点到不可用能力。
 */
function getEnterScene() {
  try {
    const opts = (wx.getEnterOptionsSync && wx.getEnterOptionsSync()) ||
      (wx.getLaunchOptionsSync && wx.getLaunchOptionsSync()) || {};
    return Number(opts.scene || 0);
  } catch (e) {
    return 0;
  }
}

function isSinglePage() {
  return getEnterScene() === 1154;
}

module.exports = {
  getEnterScene,
  isSinglePage
};

// 激励视频广告（微信流量主）
// 两个广告位，各自独立实例（一个 adUnitId 对应一个 RewardedVideoAd 实例，不能共用，否则 onClose 串台）：
// - GAME：猫遇猫舍 · 记忆翻牌小游戏（2026-12-07 用户提供；历史曾用 adunit-54c7108abd764406，已替换）
// - UTILITY：工具增益 · 图片压缩保存到相册 / 每日签到领猫粮（新 ID，2026-12-07 接入）
// 未配置 ID 或运行期报错则入口隐藏/静默放行，不影响主流程（降级策略见调用方）。
const GAME_AD_UNIT_ID = 'adunit-42e84af61e518212';
const UTILITY_AD_UNIT_ID = 'adunit-4f0c6870b57a363b';

// 兼容旧引用：memory.js 之外若有代码读取该常量，仍指向游戏广告位
const REWARDED_VIDEO_AD_UNIT_ID = GAME_AD_UNIT_ID;

// 按 adUnitId 缓存实例 + 状态，互不干扰
const _slots = {};

function getSlot(adUnitId) {
  if (!adUnitId) return null;
  if (_slots[adUnitId]) return _slots[adUnitId];
  const slot = { ad: null, broken: false };
  // createRewardedVideoAd 在广告位未开通/ID 非法时会直接抛异常，
  // 必须在这里吞掉并标记 broken，否则调用方的 Promise 永远不 settle（曾导致跳关卡死）。
  try {
    slot.ad = wx.createRewardedVideoAd({ adUnitId });
    // 单个实例 run 期出错只标记为坏，不影响另一个广告位
    slot.ad.onError(() => { slot.broken = true; });
  } catch (e) {
    slot.broken = true;
  }
  _slots[adUnitId] = slot;
  return slot;
}

// 广告入口是否展示（未配置 ID 或该实例运行期报错则不展示）
// 不传 adUnitId 时默认游戏广告位，保持 memory.js 原调用方式不变
function rewardedAvailable(adUnitId) {
  const id = adUnitId || GAME_AD_UNIT_ID;
  const slot = _slots[id];
  return !!id && !(slot && slot.broken);
}

// 拉起激励视频。resolve(true)=完整看完；resolve(false)=未配置/中途退出/加载失败。
// 加载失败自动重试一次，重试仍失败按未看完处理，绝不阻塞主流程。
// 不传 adUnitId 时默认游戏广告位，保持 memory.js 原调用方式不变。
function showRewardedVideo(adUnitId) {
  return new Promise((resolve) => {
    let slot, ad;
    try {
      slot = getSlot(adUnitId || GAME_AD_UNIT_ID);
      if (!slot || !slot.ad) { resolve(false); return; }
      ad = slot.ad;
      const onClose = (res) => {
        ad.offClose(onClose);
        resolve(!!(res && res.isEnded));
      };
      ad.offClose(onClose);
      ad.onClose(onClose);
      ad.show().catch(() => {
        ad.load()
          .then(() => ad.show())
          .catch(() => { slot.broken = true; resolve(false); });
      });
    } catch (e) {
      // 任何同步异常（广告位未开通/组件坏掉）都必须 resolve，绝不悬挂
      if (slot) slot.broken = true;
      resolve(false);
    }
  });
}

module.exports = {
  REWARDED_VIDEO_AD_UNIT_ID,
  GAME_AD_UNIT_ID,
  UTILITY_AD_UNIT_ID,
  rewardedAvailable,
  showRewardedVideo
};

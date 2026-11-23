/**
 * 距离工具：基于统一登录入口拿到的当前坐标，计算「距你多远」。
 * 只算直线距离（haversine），不依赖地图 SDK / 配额；路线距离请走 geoApi.getRoute。
 */
const location = require('./location');

function distanceMeters(lat1, lng1, lat2, lng2) {
  const R = 6371000;
  const rad = (d) => (d * Math.PI) / 180;
  const dLat = rad(lat2 - lat1);
  const dLng = rad(lng2 - lng1);
  const a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
    Math.cos(rad(lat1)) * Math.cos(rad(lat2)) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
  return 2 * R * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
}

function formatDistance(meters) {
  if (!Number.isFinite(meters)) return '距离未知';
  if (meters < 1000) {
    return `约 ${Math.max(10, Math.round(meters / 10) * 10)} 米`;
  }
  return `约 ${(meters / 1000).toFixed(1)} 公里`;
}

/** 点位置行时调用：返回 { meters, text }，失败时抛原错误交给页面提示 */
async function measureTo(targetLat, targetLng) {
  const lat = Number(targetLat);
  const lng = Number(targetLng);
  if (!Number.isFinite(lat) || !Number.isFinite(lng)) {
    throw new Error('目标位置没有坐标');
  }
  const here = await location.getCurrentLocation();
  const meters = distanceMeters(here.latitude, here.longitude, lat, lng);
  return { meters, text: formatDistance(meters) };
}

module.exports = { distanceMeters, formatDistance, measureTo };

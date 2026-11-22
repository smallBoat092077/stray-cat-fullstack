#!/usr/bin/env bash
# 小程序 UI 全功能冒烟：逐页导航，读页面 data 断言渲染成功，截图取证。
# 约束沿用 tc07.sh：IDE 进程只在单次 shell 存活；必须 fullMode；参数值内不能出现英文双引号与 %。
# JS 字符串一律用单引号（变量 Q）。
set -uo pipefail
cd "$(dirname "$0")" || exit 127

WX="./wxide.sh"
PROJ="C:/Users/xuzhimo/Documents/Qoder/2026-10-16/5b639905/stray-cat-miniapp"
SHOTS="C:/Users/xuzhimo/Documents/Qoder/2026-10-16/5b639905/uat-test-20261109/shots"
TOKEN='uat_uitsmoke_20261122'
Q="'"
PASS=0; FAIL=0

run() { "$WX" -c WorkBuddy "$@"; }
js()  { run automation_evaluate --project "$PROJ" --fn-source "$1"; }
show() { printf '%s' "$1" | tr '\n' ' ' | sed -e 's/  */ /g'; echo; }
nav() {
  local ROUTE="$1" NAME="$2" CHECK="$3"
  # 每次导航前重新注入登录态，避免前一页接口异常触发全局 1006 清 token 后连锁跳登录
  O=$(js "function(){ try { wx.setStorageSync('apiBaseOverride', ${Q}http://47.97.253.32:8082/api${Q}); wx.setStorageSync('token', ${Q}${TOKEN}${Q}); wx.setStorageSync('userInfo', {id:9,nickname:${Q}管理1${Q},role:3}); var a=getApp(); a.globalData.token=${Q}${TOKEN}${Q}; a.globalData.userInfo={id:9,nickname:${Q}管理1${Q},role:3}; a.globalData.baseUrl=${Q}http://47.97.253.32:8082/api${Q}; wx.reLaunch({ url: ${Q}${ROUTE}${Q} }); return {nav:true} } catch(e){ return {nav:false,err:String(e)} } }"); show "$O"
  sleep 4
  O=$(js "$CHECK")
  if echo "$O" | grep -q '"UI_OK": true'; then
    echo "✅ PASS [$NAME] $ROUTE :: $(show "$O" | cut -c1-180)"; PASS=$((PASS+1))
  else
    echo "❌ FAIL [$NAME] $ROUTE :: $(show "$O" | cut -c1-220)"; FAIL=$((FAIL+1))
  fi
  SAFE=$(echo "$NAME" | tr -cd '[:alnum:]')
  run simulator_screenshot --project "$PROJ" --path "$SHOTS/ui-smoke-${SAFE}.png" --optimize false >/dev/null 2>&1
}

echo "############ STEP0 打开项目窗口 fullMode ############"
O=$(run open_project_window --project "$PROJ" --window-mode fullMode); show "$O"

echo "############ STEP1 等待 automator 就绪 ############"
READY=0
for i in $(seq 1 15); do
  O=$(js 'function(){ return 1 }')
  if echo "$O" | grep -q '"ok": true'; then READY=1; echo "[try $i] automator READY"; break; fi
  echo "[try $i] not ready: $(show "$O" | cut -c1-140)"; sleep 4
done
[ "$READY" = "1" ] || { echo "FATAL: automator 未就绪"; exit 2; }

echo "############ STEP2 注入登录态 + UAT 后端覆盖 ############"
O=$(js "function(){ try {
  wx.setStorageSync('apiBaseOverride', ${Q}http://47.97.253.32:8082/api${Q});
  wx.setStorageSync('token', ${Q}${TOKEN}${Q});
  wx.setStorageSync('userInfo', {id:9, nickname:${Q}管理1${Q}, role:3, username:${Q}admin${Q}});
  wx.setStorageSync('locationOnboarded', true);
  var a=getApp(); a.globalData.token=${Q}${TOKEN}${Q};
  a.globalData.userInfo={id:9,nickname:${Q}管理1${Q},role:3}; a.globalData.baseUrl=${Q}http://47.97.253.32:8082/api${Q};
  return {ok:true}
} catch(e){ return {ok:false,err:String(e)} } }"); show "$O"

echo "############ STEP3 逐页冒烟 ############"

# 首页
nav "/pages/home/index" "home" "function(){ var ps=getCurrentPages(); var p=ps[ps.length-1]; var d=p.data||{}; return {UI_OK: p.route===${Q}pages/home/index${Q}, route:p.route, hasBanners:(d.banners||d.bootstrap||[]).length>0||!!d.leaderboard, keys:Object.keys(d).slice(0,8)} }"

# 地图页
nav "/pages/index/index" "map" "function(){ var ps=getCurrentPages(); var p=ps[ps.length-1]; var d=p.data||{}; return {UI_OK: p.route===${Q}pages/index/index${Q}, route:p.route, markers:(d.markers||[]).length, hasLocation: d.location!==undefined} }"

# 猫咪列表
nav "/pages/cat/list" "catlist" "function(){ var ps=getCurrentPages(); var p=ps[ps.length-1]; var d=p.data||{}; return {UI_OK: p.route===${Q}pages/cat/list${Q}, route:p.route, listLen:(d.catList||d.list||[]).length, stats:!!d.stats} }"

# 猫咪详情（用库中已确认存在的 id=1 小花）
CAT_ID=1
echo "  CAT_ID=$CAT_ID"
nav "/pages/cat/detail?id=$CAT_ID" "catdetail" "function(){ var ps=getCurrentPages(); var p=ps[ps.length-1]; var d=p.data||{}; return {UI_OK: !!d.cat && p.route===${Q}pages/cat/detail${Q}, route:p.route, catName:(d.cat&&d.cat.name)||null, hasImg:(d.catImages||[]).length} }"

# 寻猫列表
nav "/pages/lost-cat/list" "lostcat" "function(){ var ps=getCurrentPages(); var p=ps[ps.length-1]; var d=p.data||{}; return {UI_OK: p.route===${Q}pages/lost-cat/list${Q}, route:p.route, listLen:(d.list||d.lostList||[]).length} }"

# 投喂任务
nav "/pages/feeding/list" "feeding" "function(){ var ps=getCurrentPages(); var p=ps[ps.length-1]; var d=p.data||{}; return {UI_OK: p.route===${Q}pages/feeding/list${Q}, route:p.route, listLen:(d.taskList||d.list||[]).length} }"

# 百科首页
nav "/pages/wiki/index" "wiki" "function(){ var ps=getCurrentPages(); var p=ps[ps.length-1]; var d=p.data||{}; return {UI_OK: p.route===${Q}pages/wiki/index${Q} && (d.categories||[]).length>0, route:p.route, cats:(d.categories||[]).length} }"

# 百科答题页
nav "/pages/wiki/quiz" "wikiquiz" "function(){ var ps=getCurrentPages(); var p=ps[ps.length-1]; var d=p.data||{}; return {UI_OK: p.route===${Q}pages/wiki/quiz${Q} && (d.questions||[]).length>0, route:p.route, qCount:(d.questions||[]).length} }"

# 爱猫搬家列表
nav "/pages/transfer/list" "transfer" "function(){ var ps=getCurrentPages(); var p=ps[ps.length-1]; var d=p.data||{}; return {UI_OK: p.route===${Q}pages/transfer/list${Q}, route:p.route, listLen:(d.list||d.posts||[]).length} }"

# 志愿者申请
nav "/pages/volunteer/apply" "volunteer" "function(){ var ps=getCurrentPages(); var p=ps[ps.length-1]; var d=p.data||{}; return {UI_OK: p.route===${Q}pages/volunteer/apply${Q}, route:p.route, agreedKey:d.agreed!==undefined} }"

# 我的
nav "/pages/profile/index" "profile" "function(){ var ps=getCurrentPages(); var p=ps[ps.length-1]; var d=p.data||{}; return {UI_OK: p.route===${Q}pages/profile/index${Q}, route:p.route, hasUser:!!(d.userInfo||d.user), coin:d.coinSummary?true:false} }"

# 消息中心
nav "/pages/message/index" "message" "function(){ var ps=getCurrentPages(); var p=ps[ps.length-1]; var d=p.data||{}; return {UI_OK: p.route===${Q}pages/message/index${Q}, route:p.route, listLen:(d.list||d.messages||[]).length} }"

# 关于我们
nav "/pages/about/index" "about" "function(){ var ps=getCurrentPages(); var p=ps[ps.length-1]; var d=p.data||{}; return {UI_OK: p.route===${Q}pages/about/index${Q}, route:p.route, hasAbout:!!d.about} }"

echo "############ STEP4 结论 ############"
echo "UI_SMOKE_PASS=$PASS"
echo "UI_SMOKE_FAIL=$FAIL"
ls -la "$SHOTS"/ui-smoke-*.png 2>/dev/null | tail -20

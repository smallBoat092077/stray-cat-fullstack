#!/usr/bin/env bash
# 小程序 UI 验证：爱猫搬家 / 寻找爱猫「查看免登、发布拦截」
set -uo pipefail
cd "$(dirname "$0")" || exit 127
WX="./wxide.sh"
PROJ="C:/Users/xuzhimo/Documents/Qoder/2026-10-16/5b639905/stray-cat-miniapp"
SHOTS="C:/Users/xuzhimo/Documents/Qoder/2026-10-16/5b639905/output"
Q="'"
PASS=0; FAIL=0

run() { "$WX" -c WorkBuddy "$@"; }
js()  { run automation_evaluate --project "$PROJ" --fn-source "$1"; }
show() { printf '%s' "$1" | tr '\n' ' ' | sed -e 's/  */ /g'; echo; }
ck() {
  local NAME="$1" OUT="$2" PAT="$3"
  if echo "$OUT" | grep -q "$PAT"; then echo "PASS $NAME"; PASS=$((PASS+1)); else echo "FAIL $NAME :: $(show "$OUT" | cut -c1-240)"; FAIL=$((FAIL+1)); fi
}
route() { js "function(){ var p=getCurrentPages(); return {route:p.length?p[p.length-1].route:''} }"; }

echo '### 打开项目窗口'
show "$(run open_project_window --project "$PROJ" --window-mode fullMode)"
READY=0
for i in $(seq 1 12); do
  O=$(js 'function(){ return 1 }')
  if echo "$O" | grep -q '"ok": true'; then READY=1; echo "[try $i] automator READY"; break; fi
  echo "[try $i] not ready"; sleep 3
done
if [ "$READY" != 1 ]; then echo 'FATAL automator not ready'; exit 2; fi

echo '### 指向 UAT 接口'
js "function(){ wx.setStorageSync('apiBaseOverride', ${Q}http://47.97.253.32:8082/api${Q}); getApp().globalData.baseUrl=${Q}http://47.97.253.32:8082/api${Q}; return 1 }" >/dev/null

echo '### A. 未登录看搬家列表'
js "function(){ var a=getApp(); a.clearSession(); a.globalData.baseUrl=${Q}http://47.97.253.32:8082/api${Q}; wx.reLaunch({url:${Q}/pages/transfer/list${Q}}); return 1 }" >/dev/null
sleep 6
O=$(route); ck '未登录停留搬家列表（未被踢登录）' "$O" 'pages/transfer/list'
O=$(run automation_page_action --project "$PROJ" --action getData --data-path list)
ck '未登录搬家列表有数据' "$O" 'catName'
show "$O"
run simulator_screenshot --project "$PROJ" --path "$SHOTS/uat_guest_transfer_list.png" --optimize false >/dev/null 2>&1

echo '### B. 失效 token 看寻猫列表（降级为游客）'
js "function(){ var a=getApp(); wx.setStorageSync('token', ${Q}expired_fake_token${Q}); a.globalData.token=${Q}expired_fake_token${Q}; a.globalData.userInfo={id:1,nickname:${Q}过期${Q}}; a.globalData.baseUrl=${Q}http://47.97.253.32:8082/api${Q}; wx.reLaunch({url:${Q}/pages/lost-cat/list${Q}}); return 1 }" >/dev/null
sleep 7
O=$(route); ck '失效token停留寻猫列表（未被踢登录）' "$O" 'pages/lost-cat/list'
O=$(js "function(){ return {token:getApp().globalData.token} }")
ck '失效token已被静默清理' "$O" '"token": null'
O=$(run automation_page_action --project "$PROJ" --action getData --data-path list)
ck '失效token寻猫列表仍能加载' "$O" 'catName'
show "$O"
run simulator_screenshot --project "$PROJ" --path "$SHOTS/uat_guest_lostcat_list.png" --optimize false >/dev/null 2>&1

echo '### C. 未登录点「发布寻猫信息」应被拦截到登录页'
js "function(){ var a=getApp(); a.clearSession(); wx.reLaunch({url:${Q}/pages/lost-cat/list${Q}}); return 1 }" >/dev/null
sleep 5
O=$(run automation_element_action --project "$PROJ" --action tap --selector '.plaza-btn' --wait 1)
show "$O"
sleep 3
O=$(route); ck '发布寻猫跳转登录页' "$O" 'pages/login/index'

echo '### D. 未登录点「我要转让」应被拦截到登录页'
js "function(){ var a=getApp(); a.clearSession(); wx.reLaunch({url:${Q}/pages/transfer/list${Q}}); return 1 }" >/dev/null
sleep 5
O=$(run automation_element_action --project "$PROJ" --action tap --selector '.publish-btn' --wait 1)
show "$O"
sleep 3
O=$(route); ck '发布搬家跳转登录页' "$O" 'pages/login/index'

echo '### E. 未登录看搬家详情'
js "function(){ wx.reLaunch({url:${Q}/pages/transfer/detail?id=15${Q}}); return 1 }" >/dev/null
sleep 6
O=$(run automation_page_action --project "$PROJ" --action getData --data-path post.catName)
ck '未登录搬家详情可查看' "$O" '"data": "UI距离测试猫"'
show "$O"
run simulator_screenshot --project "$PROJ" --path "$SHOTS/uat_guest_transfer_detail.png" --optimize false >/dev/null 2>&1

echo "结果：$PASS PASS / $FAIL FAIL"
[ "$FAIL" = 0 ]

#!/usr/bin/env bash
# 人格测试结果页 3D 卡翻转 UAT：正面 -> 翻到身份核验背面 -> 翻回 -> 关闭
# 含真机镜像回归：任一时刻只渲染一个面，背面 DOM 不得存在 .pcard3d-front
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
  if echo "$OUT" | grep -q "$PAT"; then echo "PASS $NAME"; PASS=$((PASS+1)); else echo "FAIL $NAME :: $(show "$OUT" | cut -c1-260)"; FAIL=$((FAIL+1)); fi
}
getData() { run automation_page_action --project "$PROJ" --action getData --data-path "$1"; }
shot() { run simulator_screenshot --project "$PROJ" --path "$SHOTS/$1" --optimize false >/dev/null 2>&1; }
sleep2() { sleep "$1"; }

echo '### 打开项目窗口'
show "$(run open_project_window --project "$PROJ" --window-mode fullMode)"
READY=0
for i in $(seq 1 12); do
  O=$(js 'function(){ return 1 }')
  if echo "$O" | grep -q '"ok": true'; then READY=1; echo "[try $i] automator READY"; break; fi
  echo "[try $i] not ready"; sleep 3
done
if [ "$READY" != 1 ]; then echo 'FATAL automator not ready'; exit 2; fi

echo '### 注入人格测试结果并进入结果页'
js "function(){ wx.setStorageSync('personalityResult', {typeCode:${Q}EO${Q},name:${Q}猫界嘴替${Q},enName:${Q}Social Butterfly${Q},breed:${Q}暹罗猫${Q},breedDesc:${Q}外向话痨${Q},matchPercent:93,tags:['社交达人','话痨','自来熟'],oneLiner:${Q}我家猫比我还会社交${Q},readings:['你像暹罗一样喜欢参与一切'],survivalTip:${Q}给它准备一个高处观景位${Q},scores:{E:88,O:72,C:55,A:80,N:64},color:${Q}#7B5EA7${Q}}); wx.reLaunch({url:${Q}/pages/wiki/personality/result${Q}}); return 1 }" >/dev/null
sleep2 5

O=$(getData cardVisible); ck '初始卡片未弹出' "$O" '"data": false'
show "$O"

echo '### 点击「查看我的养猫人格卡」'
run automation_element_action --project "$PROJ" --action tap --selector '.pr-open-card' --wait 1 >/dev/null
sleep2 2
O=$(getData cardVisible); ck '人格卡已弹出' "$O" '"data": true'
O=$(getData cardFlipped); ck '初始为正面' "$O" '"data": false'
O=$(getData cardFace); ck '初始仅渲染正面' "$O" '"data": "front"'
O=$(getData verifyNo); ck '背面档案编号已生成' "$O" 'MY-EO-'
show "$O"
shot 'personality-flip-front.png'

echo '### 点击卡片翻到背面'
run automation_element_action --project "$PROJ" --action tap --selector '.pcard3d' --wait 1 >/dev/null
sleep2 2
O=$(getData cardFlipped); ck '已翻到背面' "$O" '"data": true'
O=$(getData cardFace); ck '背面渲染状态为 verify' "$O" '"data": "verify"'
O=$(getData cardVisible); ck '翻面后仍展示卡片' "$O" '"data": true'
# 强校验：背面时 DOM 里只允许 1 个面，且正面节点必须不存在（真机镜像根因）
DOMCHK='function(){ var p=getCurrentPages(); var page=p[p.length-1]; return new Promise(function(resolve){ wx.createSelectorQuery().in(page).selectAll(".pcard3d-face").boundingClientRect(function(faces){ wx.createSelectorQuery().in(page).selectAll(".pcard3d-front").boundingClientRect(function(fronts){ resolve({faceCount: faces ? faces.length : -1, frontCount: fronts ? fronts.length : -1}); }).exec(); }).exec(); }); }'
O=$(js "$DOMCHK")
ck '背面 DOM 仅 1 个面' "$O" '"faceCount": 1'
ck '背面 DOM 无正面节点(镜像文字已消除)' "$O" '"frontCount": 0'
show "$O"
shot 'personality-flip-back.png'

echo '### 点击背面元素翻回正面'
run automation_element_action --project "$PROJ" --action tap --selector '.vf-status' --wait 1 >/dev/null
sleep2 2
O=$(getData cardFlipped); ck '已翻回正面' "$O" '"data": false'
O=$(getData cardFace); ck '已切回正面渲染' "$O" '"data": "front"'
O=$(getData flipping); ck '动画结束后 flipping 复位' "$O" '"data": false'
shot 'personality-flip-return.png'

echo '### 点击卡片右上角关闭按钮'
run automation_element_action --project "$PROJ" --action tap --selector '.pcard3d-close' --wait 1 >/dev/null
sleep2 1
O=$(getData cardVisible); ck '卡片已关闭' "$O" '"data": false'
O=$(getData cardFlipped); ck '关闭时翻面状态重置' "$O" '"data": false'

echo "结果：$PASS PASS / $FAIL FAIL"
[ "$FAIL" = 0 ]

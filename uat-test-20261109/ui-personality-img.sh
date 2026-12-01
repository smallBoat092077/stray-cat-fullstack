#!/usr/bin/env bash
# 验证人格卡猫咪背景图（JPG）在各入口加载正常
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

echo '### 打开项目窗口'
show "$(run open_project_window --project "$PROJ" --window-mode fullMode)" >/dev/null
READY=0
for i in $(seq 1 12); do
  O=$(js 'function(){ return 1 }')
  if echo "$O" | grep -q '"ok": true'; then READY=1; break; fi
  sleep 3
done
if [ "$READY" != 1 ]; then echo 'FATAL automator not ready'; exit 2; fi

echo '### 先进入人格测试结果页'
js "function(){ wx.setStorageSync('personalityResult', {typeCode:${Q}EO${Q},name:${Q}猫界嘴替${Q},enName:${Q}Social Butterfly${Q},breed:${Q}暹罗猫${Q},matchPercent:93,tags:['社交达人','话痨'],oneLiner:${Q}我家猫比我还会社交${Q},scores:{E:88,O:72,C:55,A:80,N:64},color:${Q}#7B5EA7${Q}}); wx.reLaunch({url:${Q}/pages/wiki/personality/result${Q}}); return 1 }" >/dev/null
sleep 4
O=$(getData cover); ck '结果页 cover 为 JPG' "$O" '/images/personality/EO.jpg'
show "$O"

echo '### 逐型验证 cover 映射（结果页直接调用 build）'
CODES='EO EA EC EN OC OA CA NA'
for CODE in $CODES; do
  O=$(js "function(){ var p=getCurrentPages(); var page=p[p.length-1]; if(!page.build) return {ok:false,route:'no-build'}; page.build({typeCode:${Q}${CODE}${Q},name:${Q}测试${Q},matchPercent:80,scores:{E:70,O:70,C:70,A:70,N:70}}); return {ok:true,cover:page.data.cover} }")
  ck "$CODE 映射为 JPG" "$O" "/images/personality/${CODE}.jpg"
done

echo '### 还原 EO 数据 + 弹卡截图'
js "function(){ var p=getCurrentPages(); var page=p[p.length-1]; page.build({typeCode:${Q}EO${Q},name:${Q}猫界嘴替${Q},enName:${Q}Social Butterfly${Q},breed:${Q}暹罗猫${Q},matchPercent:93,tags:['社交达人','话痨'],oneLiner:${Q}我家猫比我还会社交${Q},scores:{E:88,O:72,C:55,A:80,N:64},color:${Q}#7B5EA7${Q}}); return 1 }" >/dev/null
sleep 2
run automation_element_action --project "$PROJ" --action tap --selector '.pr-open-card' --wait 1 >/dev/null
sleep 2
shot 'personality-jpg-front.png'
echo '### 截图已生成'

echo "结果：$PASS PASS / $FAIL FAIL"
[ "$FAIL" = 0 ]

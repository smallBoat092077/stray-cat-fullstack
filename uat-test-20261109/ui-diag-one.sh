#!/usr/bin/env bash
set -uo pipefail
cd "$(dirname "$0")" || exit 127
WX="./wxide.sh"; PROJ="C:/Users/xuzhimo/Documents/Qoder/2026-10-16/5b639905/stray-cat-miniapp"
TOKEN='uat_uitsmoke_20261122'; Q="'"
run() { "$WX" -c WorkBuddy "$@"; }
js()  { run automation_evaluate --project "$PROJ" --fn-source "$1"; }
show() { printf '%s' "$1" | tr '\n' ' ' | sed -e 's/  */ /g'; echo; }
run open_project_window --project "$PROJ" --window-mode fullMode >/dev/null 2>&1
for i in $(seq 1 15); do O=$(js 'function(){return 1}'); echo "$O"|grep -q '"ok": true' && break; sleep 4; done
echo "=== 注入登录态 ==="
js "function(){ try { wx.setStorageSync('apiBaseOverride', ${Q}http://47.97.253.32:8082/api${Q}); wx.setStorageSync('token', ${Q}${TOKEN}${Q}); wx.setStorageSync('userInfo',{id:9,nickname:${Q}管理1${Q},role:3}); var a=getApp(); a.globalData.token=${Q}${TOKEN}${Q}; a.globalData.userInfo={id:9,nickname:${Q}管理1${Q},role:3}; a.globalData.baseUrl=${Q}http://47.97.253.32:8082/api${Q}; return {ok:true, storageToken:wx.getStorageSync('token'), gdToken:a.globalData.token} } catch(e){return {err:String(e)}} }"
echo "=== reLaunch 到 cat/list 立即检查 ==="
js "function(){ wx.reLaunch({url:${Q}/pages/cat/list${Q}}); var a=getApp(); return {gdToken:a.globalData.token, stToken:wx.getStorageSync('token')} }"
sleep 2
js "function(){ var p=getCurrentPages().slice(-1)[0]; var a=getApp(); return {route:p.route, gdToken:a.globalData.token, stToken:wx.getStorageSync('token'), listLen:(p.data.catList||p.data.list||[]).length} }"
sleep 3
echo "=== 3秒后 ==="
js "function(){ var p=getCurrentPages().slice(-1)[0]; var a=getApp(); return {route:p.route, gdToken:a.globalData.token, stToken:wx.getStorageSync('token'), listLen:(p.data.catList||p.data.list||[]).length} }"

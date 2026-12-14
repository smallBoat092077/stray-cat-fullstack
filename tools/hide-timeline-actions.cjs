/**
 * 第二批：隐藏单页模式下不可用的交互元素（路由/登录/发布/表单）。
 * 精确按页面+元素特征替换，幂等。保留本地筛选/图片预览/展开/重试。
 */
const fs = require('fs');
const path = require('path');
const ROOT = path.resolve(__dirname, '..');

// 每个页面要隐藏的行：给出原始片段的唯一锚点，替换为加 wx:if 的版本
const RULES = {
  'pages/about/index': [
    ['<view class="contact-row" bindtap="callAdmin" wx:if="{{about.phone}}">',
     '<view class="contact-row" bindtap="callAdmin" wx:if="{{!singlePage && about.phone}}">'],
    ['<view class="contact-row" bindtap="copyEmail" wx:if="{{about.email}}">',
     '<view class="contact-row" bindtap="copyEmail" wx:if="{{!singlePage && about.email}}">']
  ],
  'pages/wiki/index': [
    // 已在前面手工改过 3 处，这里补文章卡片跳转：去掉 bindtap 但保留展示（用 data 禁用）
    ['<view class="art-card" wx:for="{{articles}}" wx:key="id" data-id="{{item.id}}" bindtap="goArticle">',
     '<view class="art-card" wx:for="{{articles}}" wx:key="id" data-id="{{item.id}}" bindtap="{{singlePage ? \'\' : \'goArticle\'}}">']
  ],
  'pages/volunteer/leaderboard': [
    ['<view class="login-hint card" wx:if="{{!mine && !loading}}" bindtap="goLogin">',
     '<view class="login-hint card" wx:if="{{!singlePage && !mine && !loading}}" bindtap="goLogin">'],
    ['<button class="btn-primary empty-btn" bindtap="goFeeding">去投喂</button>',
     '<button class="btn-primary empty-btn" bindtap="goFeeding" wx:if="{{!singlePage}}">去投喂</button>']
  ],
  'pages/lost-cat/list': [
    ['<button class="btn-primary plaza-btn" bindtap="goCreate">发布寻猫信息</button>',
     '<button class="btn-primary plaza-btn" bindtap="goCreate" wx:if="{{!singlePage}}">发布寻猫信息</button>'],
    ['<view class="plaza-mine" bindtap="goMine">我的发布 ›</view>',
     '<view class="plaza-mine" bindtap="goMine" wx:if="{{!singlePage}}">我的发布 ›</view>'],
    ['<view class="empty-region-link" bindtap="onViewCity">看看全市的猫 ›</view>',
     '<view class="empty-region-link" bindtap="onViewCity" wx:if="{{!singlePage}}">看看全市的猫 ›</view>'],
    ['<view class="cat-card" wx:for="{{list}}" wx:key="id" data-id="{{item.id}}" bindtap="goDetail">',
     '<view class="cat-card" wx:for="{{list}}" wx:key="id" data-id="{{item.id}}" bindtap="{{singlePage ? \'\' : \'goDetail\'}}">']
  ],
  'pages/lost-cat/detail': [
    ['<button class="loc-btn loc-btn-primary" bindtap="onNavigate">导航到这里</button>',
     '<button class="loc-btn loc-btn-primary" bindtap="onNavigate" wx:if="{{!singlePage}}">导航到这里</button>'],
    ['<button class="loc-btn loc-btn-copy" bindtap="onCopyAddress">复制地址</button>',
     '<button class="loc-btn loc-btn-copy" bindtap="onCopyAddress" wx:if="{{!singlePage}}">复制地址</button>'],
    ['<button class="btn-primary clue-btn" bindtap="onProvideClue">我见过这只猫</button>',
     '<button class="btn-primary clue-btn" bindtap="onProvideClue" wx:if="{{!singlePage}}">我见过这只猫</button>'],
    ['<button class="btn-outline plaza-back" bindtap="goPlaza">返回寻猫广场</button>',
     '<button class="btn-outline plaza-back" bindtap="goPlaza" wx:if="{{!singlePage}}">返回寻猫广场</button>']
  ],
  'pages/transfer/list': [
    ['<input class="search-input" placeholder="搜索猫咪名字 / 品种" confirm-type="search"',
     '<input class="search-input" wx:if="{{!singlePage}}" placeholder="搜索猫咪名字 / 品种" confirm-type="search"'],
    ['<text class="search-btn" bindtap="onSearch">搜索</text>',
     '<text class="search-btn" bindtap="onSearch" wx:if="{{!singlePage}}">搜索</text>'],
    ['<view class="publish-btn" bindtap="goPublish">＋ 我要转让</view>',
     '<view class="publish-btn" bindtap="goPublish" wx:if="{{!singlePage}}">＋ 我要转让</view>'],
    ['<view class="empty-link" bindtap="goPublish">我要转让 ›</view>',
     '<view class="empty-link" bindtap="goPublish" wx:if="{{!singlePage}}">我要转让 ›</view>'],
    ['<view class="card cat-card" wx:for="{{list}}" wx:key="id" data-id="{{item.id}}" bindtap="goDetail">',
     '<view class="card cat-card" wx:for="{{list}}" wx:key="id" data-id="{{item.id}}" bindtap="{{singlePage ? \'\' : \'goDetail\'}}">']
  ],
  'pages/transfer/detail': [
    ['<button class="btn-outline report-btn" bindtap="onReport">举报</button>',
     '<button class="btn-outline report-btn" bindtap="onReport" wx:if="{{!singlePage}}">举报</button>'],
    ['<button class="btn-primary apply-btn" bindtap="onApply" disabled="{{closed}}">',
     '<button class="btn-primary apply-btn" bindtap="onApply" wx:if="{{!singlePage}}" disabled="{{closed}}">']
  ]
};

let applied = 0, skipped = 0, missing = [];
for (const [rel, rules] of Object.entries(RULES)) {
  const p = path.join(ROOT, rel + '.wxml');
  let src = fs.readFileSync(p, 'utf8');
  for (const [from, to] of rules) {
    if (src.includes(to)) { skipped++; continue; }
    if (src.includes(from)) {
      src = src.replace(from, to);
      applied++;
    } else {
      missing.push(rel + ' :: ' + from.slice(0, 70));
    }
  }
  fs.writeFileSync(p, src, 'utf8');
}
console.log('APPLIED', applied, 'SKIPPED', skipped);
if (missing.length) {
  console.log('MISSING (需人工确认):');
  missing.forEach((m) => console.log('  ', m));
}

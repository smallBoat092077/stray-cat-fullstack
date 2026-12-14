/**
 * 养猫人格测试结果「短码」——小程序端实现
 *
 * 把结果分享快照 t=EO&s=82,61,45,90,73&m=87（30 字符）
 * 压成 12 位短码，例如 EOMKTPVA9NRF，好友打开后原样还原整张结果卡。
 *
 * 格式：2 位人格型明文 + 9 位载荷 + 1 位校验 = 12 位
 * 载荷：E/O/C/A/N/m 共 6 个数（各 0~100，7 bit），两两打包成 14 bit，
 *       每组用 3 个 Base32 字符表示，3 组共 9 字符。
 * 字符集：0123456789ABCDEFGHJKMNPQRSTVWXYZ（去掉 I/L/O/U，防手输误读）
 *
 * 兼容性：全程普通 Number 运算，数值最大 32767，不使用大整数、不做 32 位
 * 位移，低版本 iOS WebView 也可正常解析。
 * 短码自携带全部信息，不落库、不含 openid / userId / 昵称 / 答卷。
 */

var ALPHABET = '0123456789ABCDEFGHJKMNPQRSTVWXYZ';
var TYPE_CODES = ['EO', 'EA', 'EC', 'EN', 'OC', 'OA', 'CA', 'NA'];
var DIM_KEYS = ['E', 'O', 'C', 'A', 'N'];
var CODE_LEN = 12;

function clamp(v, min, max, fallback) {
  var n = Number(v);
  if (!isFinite(n)) return fallback;
  return Math.max(min, Math.min(max, Math.round(n)));
}

function checksum(body) {
  var sum = 0;
  for (var i = 0; i < body.length; i++) {
    sum = (sum + body.charCodeAt(i) * (i + 1)) % 32;
  }
  return sum;
}

/** 两个 0~100 的数 -> 3 个 Base32 字符（v = a*128+b，最大 12900 < 32768） */
function packPair(a, b) {
  var v = a * 128 + b;
  return ALPHABET.charAt(Math.floor(v / 1024)) +
    ALPHABET.charAt(Math.floor(v / 32) % 32) +
    ALPHABET.charAt(v % 32);
}

/** 3 个 Base32 字符 -> 两个数；非法字符返回 null */
function unpackTriple(s) {
  var i0 = ALPHABET.indexOf(s.charAt(0));
  var i1 = ALPHABET.indexOf(s.charAt(1));
  var i2 = ALPHABET.indexOf(s.charAt(2));
  if (i0 < 0 || i1 < 0 || i2 < 0) return null;
  var v = i0 * 1024 + i1 * 32 + i2;
  return [Math.floor(v / 128), v % 128];
}

/** 归一化：大写 + 剥离连字符/空格，便于手输与易读格式 */
function normalize(code) {
  return String(code || '').toUpperCase().replace(/[^0-9A-Z]/g, '');
}

/**
 * 生成短码
 * @param {string} typeCode 8 型之一
 * @param {object} scores { E, O, C, A, N }
 * @param {number} matchPercent 匹配度
 * @returns {string} 12 位短码；非法类型返回空串
 */
function encodeShortCode(typeCode, scores, matchPercent) {
  var t = String(typeCode || '').toUpperCase();
  if (TYPE_CODES.indexOf(t) === -1) return '';
  var nums = [];
  for (var i = 0; i < DIM_KEYS.length; i++) {
    nums.push(clamp(scores && scores[DIM_KEYS[i]], 0, 100, 0));
  }
  nums.push(clamp(matchPercent, 60, 98, 87));

  var payload = packPair(nums[0], nums[1]) +
    packPair(nums[2], nums[3]) +
    packPair(nums[4], nums[5]);
  var body = t + payload;
  return body + ALPHABET.charAt(checksum(body));
}

/**
 * 解析短码
 * @returns {null | { t, scores:{E,O,C,A,N}, m, sid:'' }}
 *          null = 非法，调用方应回落旧参数 / 本人态，不要白屏或报错
 */
function decodeShortCode(code) {
  var c = normalize(code);
  if (c.length !== CODE_LEN) return null;

  var body = c.slice(0, CODE_LEN - 1);
  if (ALPHABET.charAt(checksum(body)) !== c.charAt(CODE_LEN - 1)) return null;

  var t = body.slice(0, 2);
  if (TYPE_CODES.indexOf(t) === -1) return null;

  var payload = body.slice(2);
  var nums = [];
  for (var g = 0; g < 3; g++) {
    var pair = unpackTriple(payload.slice(g * 3, g * 3 + 3));
    if (!pair) return null;
    nums.push(pair[0], pair[1]);
  }

  var scores = {};
  for (var k = 0; k < DIM_KEYS.length; k++) {
    scores[DIM_KEYS[k]] = clamp(nums[k], 0, 100, 0);
  }
  return { t: t, scores: scores, m: clamp(nums[5], 60, 98, 87), sid: '' };
}

/** 易读分组展示：EO-MKTPVA9NR-F（解析时自动剥离连字符） */
function pretty(code) {
  var c = normalize(code);
  if (c.length !== CODE_LEN) return c;
  return c.slice(0, 2) + '-' + c.slice(2, 11) + '-' + c.slice(11);
}

/** 展开成旧版 t/s/m options 形状，供平滑兼容使用 */
function expandToShareOptions(code) {
  var d = decodeShortCode(code);
  if (!d) return null;
  var arr = [];
  for (var i = 0; i < DIM_KEYS.length; i++) arr.push(d.scores[DIM_KEYS[i]]);
  return { t: d.t, s: arr.join(','), m: String(d.m), c: normalize(code) };
}

module.exports = {
  ALPHABET: ALPHABET,
  TYPE_CODES: TYPE_CODES,
  DIM_KEYS: DIM_KEYS,
  CODE_LEN: CODE_LEN,
  encodeShortCode: encodeShortCode,
  decodeShortCode: decodeShortCode,
  expandToShareOptions: expandToShareOptions,
  pretty: pretty,
  normalize: normalize
};

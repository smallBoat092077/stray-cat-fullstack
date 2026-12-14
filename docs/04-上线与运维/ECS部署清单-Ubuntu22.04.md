# ECS 部署清单（Ubuntu 22.04）

目标机器：阿里云 ECS 经济型 e `ecs.e-c1m1.large`（2 核 2 G，ESSD Entry 40G），华东1 杭州 `cn-hangzhou-b`，Ubuntu 22.04.5 LTS，公网 `47.97.253.32`（EIP）。
实测规格（`ssh root@47.97.253.32` 后取到）：**内存总量只有 1736 MB，开机未装业务已用 339 MB**，磁盘 40G 剩 33G，已有 1G swap（`/www/swap`，写在 fstab 里）。
`cn-hangzhou` 这个地域要记住：以后备案时接入商选阿里云，备案地就跟着实例地域走。
现状 → 目标：后端 jar 跑在本机 8080，MySQL/Redis 跑在本机 VMware（192.168.156.132），对外靠 ngrok。
部署完成后：三样都在这台 ECS 上，ngrok 退役，7x24 在线。

> **两个阶段，别混**
> - **阶段 A（无域名）**：只有 IP，用 `http://47.97.253.32:8080/api` 给体验版真机（开「开发调试」跳过域名校验）用。**微信消息推送要求 HTTPS，所以阶段 A 收不到真实发货回调**，只能用核对清单第 5 步的伪造签名法自测。
> - **阶段 B（备案域名下来后）**：Nginx + HTTPS + 合法域名，才能提审、才能收支付回调。
> 第 0~7 步两个阶段共用，第 8 步是阶段 B 才需要。

> **当前进度（2026-10-25 实测）**：第 0~7 步的服务侧全部跑通，**安全组 8080 也已放行**——本机 `curl http://47.97.253.32:8080/api/cat/list` 返回 200。`systemctl is-active stray-cat` = `active`（7 秒启动完），`/api/recharge/packs` 仍是预期的 `{"enabled":false}` 降级，文档接口已关（`/api/v3/api-docs` 响应体 `{"code":9001}`，`/api/doc.html` 只是没有数据的壳），内存 `used=767MB / available=778MB`。
> 2026-10-25 又部署了一次带 `/geo/route` 的新 jar（旧 jar 留在 `/opt/stray-cat/app/stray-cat-server-1.0.0.jar.bak-20261025`，回滚就是两个 `mv` 反过来 + `systemctl restart`），并把 `tencent.map.key` 追加进了 `/opt/stray-cat/config/application.yml`（文件仍是 `straycat:straycat 600`，追加前先存了 `application.yml.bak.2026-10-25-0258`）。线上实测：匿名 `GET /api/geo/route` → `1006`，带 token → `source=tencent 529米/480秒/51点`，差分解码正确。
> **阶段 A 现在没有卡点了**，`baseUrl` 填 `http://47.97.253.32:8080/api` 就能真机跑。剩下的都是阶段 B 的事（备案域名 + HTTPS + 合法域名 + 支付回调）。

> **两台机器的分工（2026-11-06 定）**：生产 = 包年轻量服务器 `47.95.149.170`（Docker Compose，`baseUrl: http://47.95.149.170/api`）。旧 ECS `47.97.253.32:8080` **不停机，改作 UAT 环境**（验证新 jar 再上生产）。两边的库是 2026-11-03 那次迁移动的手，之后各写各的，**数据分叉是有意的**，别把 UAT 的数据当生产账看；UAT 上也别开微信回调（消息推送地址只能有一个，现指向生产域名）。

---

## 发版记录（每次换 jar 在这里加一行，回滚照抄）

流程固定四步：`systemctl stop stray-cat` → `scp` 新 jar 到 `/opt/stray-cat/app/stray-cat-server-1.0.0.jar.new` → `cp -a` 备份 + `mv` 覆盖 + `chown straycat:straycat` `chmod 644` → `systemctl start stray-cat`。**必须先 stop**，否则 jar 被 JVM 占用，`mv` 覆盖不了正在跑的文件。

| 时间 | jar md5 | 内容 | 备份文件（回滚就 `cp -a` 反向覆盖 + restart） |
| --- | --- | --- | --- |
| 2026-10-25 03:50 | — | 带 `/geo/route` 差分路线 | `…jar.bak-20261025-0350` |
| 2026-10-25 04:10 | — | 猫咪详情投喂记录 + 打卡照片落库 | `…jar.bak-20261025-0410` |
| 2026-10-25 04:55 | `693197d62d6519798d4e40d126bc9c87` | 后台审核角色（`@RequireRole` + `RoleInterceptor` + 领养/打卡审核接口） | `…jar.bak-20261025-0455` |
| 2026-10-25 06:54 | `0c2dbb1f17509df17fafab0b284602c7` | 打赏即委托投喂：任务四态 0 待接单 / 1 已接单 / 2 已投喂待审核 / 3 已完成，审核通过志愿者信用积分 +1，`/feeding/task/list?mine=true` | `…jar.bak-20261025-0654` |
| 2026-10-25 08:28 | `cad41a2664ba00646dac9e2138d0cb8c` | 领养申请联系方式（手机号必填）、任务详情/列表带出接单人身份与已完成次数、`/feeding/record/mine` 我的投喂记录 | `…jar.bak-20261025-0828` |
| 2026-11-06 00:41（47.95.149.170 / Docker） | `83722015fa35100359c90925927133c8` | 消息中心与通知线：`user_message` 表（启动迁移自动建）、`/message/list`、`/unread-count`、`/read`、`/templates`，打赏/接单/打卡/审核/领养全链路落站内消息，微信订阅消息发送（模板 ID 走 `WX_TPL_*`，未配则只落站内），领养满 30/60/90 天回访催办（cron 可覆盖） | `/opt/stray-cat/app/stray-cat-server-1.0.0.jar.pre-notify.bak` |
| 2026-11-06 01:28（47.95.149.170 / Docker） | jar 不变 | 时区修复：compose 里 `app` 服务加 `TZ: Asia/Shanghai` + `-Duser.timezone=Asia/Shanghai`（容器默认 UTC 让 `LocalDateTime.now()` 写库晚 8 小时）。改的是 compose 的 `command`，所以必须 `docker compose up -d app` 重建容器，`docker restart` 不生效。随后跑 `sql/fix-timestamps-20261106.sql` 纠正历史行 | `/opt/stray-cat/backup/pre-tzfix-20261106-0138.sql.gz` |
| 2026-11-06 06:59（47.95.149.170 / Docker） | `bfff7c066fc6867fb03da6c4a15b1181` | 猫咪评论 + 人气猫咪：`GET /cat/popular`、`GET/POST /cat/{catId}/comments`、`GET /cat/comments/{id}/replies`、`DELETE /cat/comments/{id}`，回复落一条 `COMMENT_REPLY` 站内消息（不占微信订阅模板）。上线前先跑 `sql/cat-comment-20261106.sql`（建 `cat_comment` + 加 `cat_profile.comment_count`，脚本可重复执行） | jar `…jar.bak-20261106-0657`；库 `/opt/stray-cat/backup/pre-comment-20261106-0656.sql.gz` |
| 2026-11-08 21:21（47.97.253.32 / Docker **SIT**） | `c2104c9dc461352424a09077e0ddbe2c` | 账号密码用户绑定微信 `POST /user/bindWechat`；共同领养（启动建 `adoption_co_adopter`，接口 `/adoption/application/{id}/co-adopter`、`/adoption/co-adoption/mine`、`/adoption/co-adoption/{id}/respond`，审核结果同步通知共同领养人）；志愿者等级（`sys_user.volunteer_level` + 历史回填，接口 `/feeding/volunteer/stats`、`/feeding/volunteer/leaderboard`）。UAT 上 compose 命令必须带 `-f docker-compose-sit.yml`，裸跑会加载到目录里遗留的、引用 `/opt/stray-cat/.env` 的 `docker-compose.yml` 而报错 | `app/stray-cat-server-1.0.0.jar.bak3-20261108-2120` |
| 2026-11-09 18:43（47.97.253.32 / Docker **SIT**） | `4116093360e132840abd8342e2429a43` | 自动化测试缺陷修复三项：① `POST /adoption/apply` 加同人同猫在途申请查重（返回 `3005`，此前 `ADOPTION_ALREADY_APPLIED` 定义未使用）；② `GlobalExceptionHandler` 补 `MissingServletRequestParameterException`→`2002`、`MethodArgumentTypeMismatchException`→`2001`（此前缺参落 `9001 系统异常`，影响 9 处必填 query 参数接口）；③ `GET /user/info` 改用 `UserPublicVO`（仅 id/nickname/avatarUrl/role，此前实体全字段序列化暴露 13 个键名）。回归 4/4 PASS | `app/stray-cat-server-1.0.0.jar.bak4-20261109-1842` |
| 2026-11-09 22:02（47.97.253.32 / Docker **SIT**） | `7926a732df50c319106e02418e6c842b` | 上报周边环境：`cat_profile` 加 `images`（猫咪多图，详情轮播）/`environment_images`（环境照最多6张）/`environment_desc`（环境描述10–200字），启动迁移自动加列并把历史 `cover_image` 回填进 `images`；`POST /cat/report` 服务端强校验（缺环境照 2002、描述<10字或>6张 2001），环境描述并入 `msg_sec_check`。详情页新增「周边环境」卡片与多图轮播，投喂记录标题加「最近 N 次」。接口回归 13/13 PASS（`uat-test-20261109/env-report-api.mjs`）+ 模拟器 E1 验证（`ui-env-check.sh`，截图 shots/env-detail-scrolled.png）。**注意：SIT 真实 jar 路径是 `/opt/stray-cat-sit/stray-cat-deploy/app/`，`/opt/stray-cat/app/` 是遗留目录别误传** | `/opt/stray-cat-sit/stray-cat-deploy/app/stray-cat-server-1.0.0.jar.bak5-20261109-2205` |
| 2026-11-09 22:56（47.97.253.32 / Docker **SIT**） | `f220e058c06b983a487b5882875dd949` | 订阅消息推送收尾：① 共同领养三处通知补 `templateData`（此前传 null，配了模板也不推微信）；`application.yml` 新增 `co-adoption-invite`/`co-adoption-result` 占位符（`WX_TPL_CO_ADOPTION_INVITE`/`WX_TPL_CO_ADOPTION_RESULT`）；② `user_message` 加 `push_status`（0仅站内/1已推送/2无订阅额度/3推送失败/4未绑定微信）与 `push_error`，启动迁移自动加列；`WxSubscribeClient.send` 改返回 `SendResult` 并回写；③ 小程序：领养列表邀请/回应时机加订阅授权，消息中心新增「开启微信通知」横幅（`/message/templates` 非空才显示，一次攒齐所有类型额度）与「未推送」原因提示。验证：未配模板 5/5 PASS（push_status=0）、配假模板 6/6 PASS（有 openid→3 `errcode=40003`、无 openid→4）、模拟器消息中心 3 条消息横幅+提示全部正确（截图 shots/message-push.png）。验证后 `app.env` 已还原（备份 `/opt/stray-cat-sit/app.env.bak-pushtest-20261109`），测试数据清零 | `/opt/stray-cat-sit/stray-cat-deploy/app/stray-cat-server-1.0.0.jar.bak6-20261109-2244` |
| 2026-11-09 23:08（47.95.149.170 / Docker **生产**） | `f220e058c06b983a487b5882875dd949` | 一次性把 4 批改动发生产：① 自动化缺陷修复三项（`apply` 查重 3005、缺参 2002 / 类型错 2001、`/user/info` 改 `UserPublicVO` 仅 4 键）；② 上报周边环境（`cat_profile` 加 `images`/`environment_images`/`environment_desc`，历史 `cover_image` 回填 `images`，`reportCat` 强校验）；③ 志愿者等级列 `volunteer_level` + 历史回填；④ 订阅消息收尾（`user_message.push_status`/`push_error`、共同领养模板键 `WX_TPL_CO_ADOPTION_*`、共同领养 3 处通知补模板数据）。启动迁移 5 条全部执行，日志无 ERROR，`/api/message/templates` 仍返回原有 7 键不变。**替换方式用 `cat new > jar` 原地覆盖会让旧 JVM 关闭时报 `NoClassDefFoundError: GracefulShutdownCallback`（无害，新进程正常）；想避免就用文档里的 `mv` 方式**。生产库备份 `/opt/stray-cat/backup/pre-subscribe-20261109-2308.sql.gz` | `/opt/stray-cat/app/stray-cat-server-1.0.0.jar.bak-20261109-2308`（md5 `e223c314db00dfb7ef3342b871ec0034`） |
| 2026-11-09 23:20（47.97.253.32 / Docker **SIT**） | `cc3819777a3d492d5a3d5c5163d055c2` | 用户信息字段白名单：`SysUser` 实体不再直接作为响应体。新增 `UserProfileVO`（本人视角：id/username/nickname/avatarUrl/openid/wechatBound/role/creditScore/coinBalance/volunteerLevel/status/createdAt）与 `UserAdminVO`（后台列表视角，**不含 openid/unionId**），替换 `/user/current`、`/user/bindWechat`、`PUT /user/info`、登录/注册的 `user`、`GET /admin/users` 五处；`SysUser.unionId` 补 `WRITE_ONLY` 兜底。**注意：`password`/`sessionKey`/`phone`/`realName`/`idCard` 自初始提交起已有 `WRITE_ONLY`，之前记录的「这些字段会外泄」不成立，真实外泄面是 `openid`/`unionId`/`updatedAt` 及未来新增列**。验证 `user-vo-verify.mjs` 13/13 PASS（含 bindWechat 非法 code 走 3016、管理端列表逐行无敏感键、匿名 1006、`/user/info` 仍 4 键） | `/opt/stray-cat-sit/stray-cat-deploy/app/stray-cat-server-1.0.0.jar.bak7-20261109-2320`（md5 `f220e058c06b983a487b5882875dd949`，即当前生产版本） |
| 2026-11-09 23:25（47.95.149.170 / Docker **生产**） | `cc3819777a3d492d5a3d5c5163d055c2` | 上一条（用户信息字段白名单）发生产，与 UAT 验证制品 md5 完全一致。启动 23.5s，`Started` 计数 1，近 5 分钟 **ERROR=0**，**无 `GracefulShutdownCallback` 异常**（本次用 `mv` 换 jar，验证了「`mv` 不产生该噪音」的结论）。生产实测 `prod-uservo-verify.mjs` **13/13 PASS**：普通用户/管理员 `/user/current` 无敏感键、`wechatBound` 与 openid 一致（已绑定 true / 未绑定 false）、`/admin/users` 逐行无 openid/unionId 且展示列齐备、匿名 1006、`/user/info` 仍 4 键、猫咪列表/模板 7 键/志愿者榜正常。**验证方式：临时 Redis token（只写缓存，不碰业务库），用完即删并复查残留=0**。备份 `/opt/stray-cat/backup/pre-uservo-20261109-2324.sql.gz`（9.8K，`gzip -t` 通过） | `/opt/stray-cat/app/stray-cat-server-1.0.0.jar.bak-uservo-20261109-2325`（md5 `f220e058c06b983a487b5882875dd949`） |
| 2026-11-19 10:38（47.95.149.170 / Docker **生产**） | `938c8e5fded0d837064defc492b9e304` | ① 花纹样本支持从猫咪档案选图登记：新增 `POST /admin/recognize/register-from-archive`（路径校验→猫存在→归属 CatAvatarUtil→磁盘文件→转发 Python register），RecognizerClient 加字节流 register 重载；后台样本页「从档案选图登记」对话框，手动上传入口保留。UAT 已验证（5 猫登记成功+识别闭环 cat21 similarity=1.0）。② 后台概览物料面板加「最近短码」下拉（GET /admin/share/links，选中填入 sid 显示渠道/活动/落地页/PV）。发布方式：mv 换 jar 后 **`docker compose up -d` 不会重建 bind-mount 容器，必须 `docker restart`**，启动 27.8s 无 ERROR。后台静态入口 `index-DDD9xl8z.js`。生产实测：归属/穿越校验拒绝 ✓、短码列表 ✓、`/wxa/code` 出码 ✓、猫 1/2/3 档案图登记成功（样本库 3→9 特征、1→5 猫） | 回滚：jar `/opt/stray-cat/app/stray-cat-server-1.0.0.jar.bak-archreg-20261119`（md5 `d6985b2afd74344664b0e2a3434cee61`）、后台静态 `/opt/stray-cat/nginx/webroot/admin.bak-20261119-shortcode` |
| 2026-11-19 00:23（47.95.149.170 / Docker **生产**，仅后台静态） | jar 不变 | 后台 UI 两项：① 所有弹框（el-dialog/el-message-box/弹框内表格/下拉日期等浮层）固定中性白底深字、去毛玻璃，不再随主题（根因：弹框底色引用了主题变量 `--glass-hi`，多彩主题下是半透明品红）；② 左侧菜单按功能模块分组为二级菜单（审核中心/猫咪与投喂/用户中心/内容运营），进入页面自动展开所属分组。改动文件 `src/styles.css`、`src/views/Layout.vue`（commit `36264bb`），headless Edge 真机截图验证菜单分组/弹框/下拉浮层均正常。入口 `index-B2DOpWVi.js`，原子切换 + nginx reload，线上 4 项探测全 200 | 回滚：`mv admin admin.new && mv admin.bak.20261119 admin`（备份目录 `/opt/stray-cat/nginx/webroot/admin.bak.20261119`） |
| 2026-11-19 01:13（47.95.149.170 / Docker **生产**） | `d6985b2afd74344664b0e2a3434cee61` | **11-10~11-18 UAT 全部验收改动一次性发生产**：区域划分三页筛选+天气切和风（`QWEATHER_HOST/KEY` 已入 app.env）、首页三大功能（爱猫搬家/百科答题/工具箱+三关小游戏）、后台主题化与 WikiManage/TransferReview、管理员新增用户+重置密码+操作日志、账号安全全套（阶梯锁定/邮箱绑定/QQ SMTP 真实发信 `MAIL_*` 已入 app.env/验证码自助重置）、关于我们（`app_about`+`GET /about`+后台配置页）、我的猫咪（`GET /cat/mine`）。后台前端同步更新（入口 `index-zjYqodcL.js`）。**事故记录：预建表时误用了含 mysqldump 默认 `DROP TABLE IF EXISTS` 的 UAT 结构导出，把生产 22 张表连同数据清空**（01:09），**01:20 用 01:05 备份 `pre-prod-20261119.sql.gz` 完整恢复**（sys_user=22、cat_profile=11、user_message=96 等），随后重启应用迁移幂等补齐新列（region 字典列、location_name、email 等），无数据丢失；新库需手动 `POST /admin/region/sync` 同步区域字典（3622 条）否则天气反查为空。冒烟全过：/about、/cat/stats=11、/cat/mine、/admin/users 带 lockStage/lockUntil、/admin/user/{id}/reset-password、security-events、改密+失败计数+踢会话、天气真实数据（武汉 晴 5℃）、QQ SMTP 真实投递到达 1689256638@qq.com。`stray_cat_mig` 是 11 月初迁移演练遗留空库，可忽略 | 回滚：jar `/opt/stray-cat/app/stray-cat-server-1.0.0.jar.bak-prod-20261119`（md5 `09b853220a5fdb883c52d83062607966`）、后台静态 `/opt/stray-cat/nginx/webroot/admin.bak.20261119`、配置 `/opt/stray-cat/app.env.bak-preprod-20261119`、库 `/opt/stray-cat/backup/pre-prod-20261119.sql.gz` |

| 2026-12-02 04:32（47.95.149.170 / Docker **生产**） | `bb626971e67bc5b4b7cef11e34fd1348` | **养猫人格测试后端 + 后台管理页上线**：复用 UAT 已验收 jar（UAT 25/25 PASS），本地重构建后台 dist `index-zM0s8lSk.js`（含 `PersonalityManage-B1g-K-ap.js`，旧 `index-TxSFTuiG.js`）；启动幂等建 `personality_question`/`personality_type`/`personality_result` 3 表（36→39 表）+ 冷启动种子 75 题/8 型（结果表 0）。公网冒烟 `/api/wiki/personality/questions`、`/types` 200，`/my`、`/admin/personality/questions` 未登录 1006，旧功能（cat/list、transfer/posts、lost-cat/list、recharge/packs）与后台入口全绿，nginx 502=0。**安全加固**：UAT jar 打包了 actuator `include: health,info,metrics,prometheus`，经 `/api` 反代公网可达（首轮冒烟发现 `/metrics` 返回真实指标名），已在生产外部 `config/application.yml` 追加 `include: health` + `show-details: never` 收窄，`/info`、`/metrics`、`/prometheus` 不再返回真实数据。**过程事故**：04:35 用 `printf` 追加 YAML 时 `\n` 被写成字面 `/n`，导致 04:35:52/04:36:00 两次 `Application run failed`（约 24s 不可用），04:36 从备份恢复并改用文件 `cat` 追加，04:36:16 启动成功 11.491s；**远端改 YAML 一律用文件传输/heredoc，禁止 `printf` 拼 `\n`**。报告 `生产部署与验证报告-人格测试-20261202.md`。**未动小程序**（1.2.0 驳回处理中、1.3.1 待真机复验） | 回滚：jar `app/stray-cat-server-1.0.0.jar.bak-personality-20261202-0432`、后台 `nginx/webroot/admin.bak-personality-20261202-0432`、配置 `config/application.yml.bak-actuator-20261202`、库 `backup/pre-personality-20261202-0429/stray_cat.sql.gz` |

**2026-11-02 迁到包年轻量服务器 47.95.149.170 之后，上面那套 `systemctl` 四步作废**，改成绑定挂载换文件：

```bash
# 本地：mvn -o -DskipTests package
scp stray-cat-server/target/stray-cat-server-1.0.0.jar root@47.95.149.170:/opt/stray-cat/app/stray-cat-server-1.0.0.jar.new
ssh root@47.95.149.170 'cd /opt/stray-cat/app && md5sum stray-cat-server-1.0.0.jar.new'   # 与本地对比
ssh root@47.95.149.170 'cd /opt/stray-cat/app \
  && cp -a stray-cat-server-1.0.0.jar stray-cat-server-1.0.0.jar.bak-$(date +%Y%m%d-%H%M) \
  && mv stray-cat-server-1.0.0.jar.new stray-cat-server-1.0.0.jar \
  && docker restart straycat-app'
# compose 里 app 的 jar 是 bind mount，改文件不会让 docker compose up -d 重建容器，必须 restart
# 反过来：改 app.env / .env 里的变量必须 `docker compose up -d app`（重建才会重读 env_file），docker restart 不会重读
sleep 30 && ssh root@47.95.149.170 'docker logs --since 2m straycat-app 2>&1 | grep -E "Started StrayCat|迁移|ERROR"'
```

06:54 这次同时改了库（本地 VM 和 ECS 都跑过，属于**不可回滚的加列**，旧 jar 忽略新列所以能直接回滚）：

```sql
ALTER TABLE stray_cat.feeding_task
  ADD COLUMN tip_id BIGINT COMMENT '来源打赏记录ID' AFTER sponsor_id,
  ADD INDEX idx_sponsor (sponsor_id);
```

线上验证方式（跑完即清，别留测试数据）：`POST /api/user/register` 建 3 个临时号 → `UPDATE sys_user SET role=3 WHERE id=<审核号>` → 打赏 → `mine=true` 查到 `status=0` → 接单 `1` → 打卡 `2`（此时 `completed_at` 仍为空、志愿者 +50 猫粮）→ 审核通过 `3` 且志愿者 `credit_score` 100→101 → 再走一遍驳回确认退回 `1` 且能重新打卡。最后按 `user_id IN (...)` 删 `feeding_record / feeding_task / cat_tip / coin_transaction / sys_user`，并把 `cat_profile.coin_total`、`life_status` 改回原值。

---

## 第 0 步 这台机器预装了宝塔面板，先决定怎么处理

阿里云这台实例带 BT-Panel：`ss -lntp` 看到 `BT-Panel` 监听 **`0.0.0.0:8888`**，`/www/server/` 下只有 `panel` 和一堆 project 目录壳。

- [ ] **好消息**：面板没装 nginx/mysql/php-fpm/redis，`/etc/init.d/` 里除了 `bt` 没有别的，也没有任何站点 vhost。所以第 2 步的 apt 安装**不会和它抢端口或抢配置文件**。
- [ ] **纪律**：以后**只从 apt 装组件，永远不要点面板「软件商店」里的 LNMP**。面板装的是 `/www/server/nginx` 这类自编译版本，和 apt 的两套配置、两套服务管理混在一起，出问题极难查。
- [ ] **必须马上处理的安全问题**：8888 是面板登录口，暴露在公网等于把机器的 root 网页入口挂出来（面板历史上有过未授权访问漏洞）。在**阿里云安全组**里把 8888 的来源改成你自己家的宽带 IP（不是 0.0.0.0/0）；如果你不确定怎么改，就先把 8888 这条规则**删掉**，需要时再加回来。
- [ ] 内存只有 1.7G，面板常驻约 50 MB。不用它就关掉，省下来的内存给 JVM：
  ```bash
  /etc/init.d/bt stop          # 停面板及其 python 进程，约省 50 MB
  update-rc.d bt disable       # 面板用的是 sysv 脚本，别让它开机自启
  ```
  想留着看监控就只改安全组，别停。**不要执行卸载**——它会连带清 `/www` 下的 swap 和备份目录。

## 第 1 步 安全基线（登录已经打通，这步只做剩下的）

登录现状（2026-10-24 已实测通过，不用再折腾）：实例创建时选的是**密钥对**，所以 sshd 是 `PermitRootLogin yes` + `PasswordAuthentication no`，本机 `ssh root@47.97.253.32` 报 `Permission denied (publickey)`。解法是用**云助手**（控制台 → 实例 → 更多 → 运维和编排 → 发送命令，Shell / root）把本机 `~/.ssh/id_ed25519.pub` 追加进 `/root/.ssh/authorized_keys`：

```bash
mkdir -p /root/.ssh && chmod 700 /root/.ssh
echo 'ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIIuOZtHaBfhc5ivVH0Va2a27A1+Gu721ZgGlRlgDihB7 xuzhimo-pc' >> /root/.ssh/authorized_keys
sort -u /root/.ssh/authorized_keys -o /root/.ssh/authorized_keys && chmod 600 /root/.ssh/authorized_keys
```

> 别去点「重置实例密码」：密码能设上，但 `PasswordAuthentication no` 是镜像写死的，SSH 照样只收密钥，白折腾一趟重启。

```bash
# 1. 时区（日志和订单时间都用得上）
timedatectl set-timezone Asia/Shanghai

# 2. swap：面板已经建了 1G 的 /www/swap 且写进 /etc/fstab（重启不丢），够用但偏薄，
#    这台只有 1736 MB，再加 1G 更稳
swapon --show
fallocate -l 1G /swapfile2 && chmod 600 /swapfile2 && mkswap /swapfile2 && swapon /swapfile2
echo '/swapfile2 none swap sw 0 0' >> /etc/fstab
sysctl vm.swappiness=10 && echo 'vm.swappiness=10' >> /etc/sysctl.d/99-swap.conf

# 3. 自动安全更新（ufw 面板已装且在跑，别再 apt 装一遍）
apt update && apt -y install unattended-upgrades fail2ban
dpkg-reconfigure -plow unattended-upgrades
```

**防火墙：这台机器上 ufw 已经是 `active`，默认策略 `DROP incoming`，规则由宝塔在管。** 所以**不要**执行 `ufw default deny`、`ufw enable`、更不要 `ufw reset`/`ufw disable`——那会打乱面板的规则，还可能把自己锁在 8888 外面。只按需加规则：

```bash
ufw status numbered        # 现有：8888,20,21,22,80,443,888,31936,39000:40000
ufw allow 8080/tcp         # 阶段 A 体验版直连 jar 要用；切 HTTPS 后 ufw delete 掉
```

- [ ] **8888 现在是 `ALLOW IN Anywhere`**，等于把面板登录口挂在公网。在**阿里云安全组**里把 8888 的来源改成你家宽带 IP（或先删这条规则，要用再加）。顺手把 20/21（FTP）和 888、31936、39000:40000 这些本项目用不到的也关掉
- [ ] 安全组最终只留：22（可限来源）、80、443，阶段 A 临时加 8080
- [ ] **绝对不要在安全组放 3306 / 6379**。公网上裸奔的 MySQL/Redis 几小时内就会被扫（Redis 未设密码被写 crontab 是常见挖矿入口）。ufw 的 DROP 默认策略是第二道保险，但别依赖它

## 第 2 步 装运行时

apt 源里四个包都有（已确认候选版本：openjdk 21.0.12 / mysql-server 8.0.46 / redis 6.0.16 / nginx 1.18）：

```bash
apt -y install openjdk-21-jre-headless mysql-server redis-server nginx
systemctl enable --now mysql redis-server nginx
mysql --version
redis-server --version   # 6.0.16，不是你 VM 上的 7.x；本项目只用 GEO 和 SETNX，够用
```

**这台只有 1736 MB，MySQL 必须先减负再建库**，否则 `performance_schema` 一项就能常驻 200~400 MB，配上 JVM 直接 OOM：

```bash
cat > /etc/mysql/mysql.conf.d/zz-lowmem.cnf <<'EOF'
[mysqld]
performance_schema = OFF
innodb_buffer_pool_size = 128M
innodb_buffer_pool_instances = 1
max_connections = 40
table_open_cache = 400
EOF
systemctl restart mysql
free -m    # mysqld 稳定后应 < 350 MB
```

- [ ] `max_connections=40` 够用：`application.yml` 里 HikariCP 的 `maximum-pool-size` 是 20
- [ ] 关掉 performance_schema 就没有 `performance_schema` 库可查了，本项目不需要；以后要调优再临时打开
- [ ] 再次提醒：MySQL/Nginx 只从 apt 装，别点面板软件商店

## 第 3 步 建库建表

> **这一步有个 Ubuntu 特有的坑，我第一次写错了，照旧版做会得到一个永远起不来的服务。**
> Ubuntu 的 `mysql-server` 装完后 `root@localhost` 的认证插件是 **`auth_socket`、密码为空**：命令行 `mysql` 是以 root 身份走 Unix socket 免密登进去的，**根本不校验密码**。后果有两个：
> ① `mysql -e "SELECT 1"` 通过**不能证明任何凭据是对的**（我之前的预检就是被这个骗过去的）；
> ② JDBC 走 TCP 时 `auth_socket` 用不了，无论 yml 里写什么密码都是 `Access denied for user 'root'@'localhost'`。
> 正确做法是**别给 root 设密码**（保持 auth_socket，它在 TCP 上永远无法被爆破），另建一个只授权到本库的专用账号给应用用。

```bash
# 1) 建库
mysql -e "CREATE DATABASE IF NOT EXISTS stray_cat DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;"

# 2) root 的本地免密凭据文件（auth_socket 下 password 其实用不到，写上是为了 mysqldump/cron 不报错）
cat > /root/.my.cnf <<'EOF'
[client]
user=root
EOF
chmod 600 /root/.my.cnf

# 3) 给应用建最小权限账号：密码只在服务器生成，不进聊天记录
umask 077
DPW=$(openssl rand -hex 16)
printf '%s\n' "$DPW" > /root/.db-pass
mysql <<SQL
CREATE USER IF NOT EXISTS 'straycat'@'localhost' IDENTIFIED WITH caching_sha2_password BY '$DPW';
GRANT ALL PRIVILEGES ON stray_cat.* TO 'straycat'@'localhost';
FLUSH PRIVILEGES;
SQL

# 4) 真实预检：必须走 TCP + 密码，这才是 JDBC 的那条路
#    （用 --no-defaults，否则 /etc/mysql 下的全局 [client] 段会把 user 覆盖回 root）
MYSQL_PWD="$DPW" mysql --no-defaults -h 127.0.0.1 -P 3306 -u straycat stray_cat -N \
  -e "SELECT CONCAT('TCP_LOGIN_OK tables=', (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='stray_cat'))"

# 5) 建表（基础 7 张表 + 种子数据）
# 本机执行：scp stray-cat-server/sql/init.sql root@47.97.253.32:/tmp/
mysql stray_cat < /tmp/init.sql
```

- [ ] 应用配置里 `spring.datasource.username` 填 **`straycat`**、密码取 `/root/.db-pass`，**不要用 root**
- [ ] `caching_sha2_password` + 本机 TCP 首次认证要取公钥，靠的就是 JDBC URL 里那个 `allowPublicKeyRetrieval=true`，删掉它会报 `Public Key Retrieval is not allowed`
- [ ] 启动日志里 `迁移失败 [ALTER TABLE sys_user ADD UNIQUE INDEX uk_username]: Duplicate key name 'uk_username'` 是**无害的**：`init.sql` 已经建过这个唯一索引，`DatabaseMigration` 再建一次撞名。它每次启动都会 WARN 一遍，不是故障
- [ ] Ubuntu 的 MySQL 默认 `bind-address = 127.0.0.1`，**保持不动**，后端就走本机（已确认：`ss -lntp` 里 3306/33060 只在 `127.0.0.1`）
- [ ] **Redis 设密码（2026-10-24 已做完并验证，下面是要点，重做时照抄）**

Ubuntu 的 redis 只有一个配置文件 `/etc/redis/redis.conf`（属主 `redis:redis`），没有 drop-in 目录；redis 是**顺序解析、后写的指令覆盖先写的**，所以最省事的做法是在文件**末尾追加**，而不是去改中间那行被注释的 `# requirepass`：

```bash
umask 077
PW=$(openssl rand -hex 16)          # 只在服务器内存里，不进聊天记录
printf '%s\n' "$PW" > /root/.redis-pass   # 600，需要时 cat 一下
cp -n /etc/redis/redis.conf /etc/redis/redis.conf.bak.$(date +%F)
cat >> /etc/redis/redis.conf <<EOF
requirepass $PW
maxmemory 128mb
maxmemory-policy volatile-lru
appendonly no
EOF
systemctl restart redis-server
redis-cli ping                      # 期望：NOAUTH Authentication required.
redis-cli -a "$PW" --no-auth-warning ping          # 期望：PONG
```

  - **必须设密码**：`application.yml` 里客户端是带密码连接的，服务端没设密码时 Redis 直接报 `Client sent AUTH, but no password is set`
  - **淘汰策略用 `volatile-lru`，不要用 `allkeys-lru`**。`cat:geo` 是 `CatGeoInitializer` 在启动时写进 Redis 的、**没有 TTL**，`allkeys-lru` 在内存打满时可以把它淘汰掉，而它不会自动重建 —— 表现是地图悄悄变空。`volatile-lru` 只淘汰带 TTL 的键（也就是 `token:*`），最坏情况是有人被踢回登录页，可接受
  - `maxmemory 128mb` 足够：本项目 Redis 只放 token（7 天 TTL）和 GEO 集合，几千个会话也就几百 KB
  - **追加块只跑一遍**：这个脚本没有幂等保护，贴两次就有两条 `requirepass`，Redis 认最后一条，而应用配置里填的是第一条 → 日志刷 `WRONGPASS invalid username-password pair`。重做前先 `cp /etc/redis/redis.conf.bak.日期 /etc/redis/redis.conf` 恢复干净文件，再 `grep -c '^requirepass' /etc/redis/redis.conf` 确认结果是 `1`
- 其余表/列不用管：`DatabaseMigration` 启动时自动补 `adoption_follow_up`、`coin_recharge_order` 以及 `session_key/username/password/coin_balance/coin_total`；`CatGeoInitializer` 会用 DB 里有坐标的猫重建 `cat:geo`。**所以 Redis 不需要迁数据**。

## 第 4 步 要不要迁现有数据

现有库里绝大部分是我造的测试数据（`paytest01`、`msgsec11`、若干测试猫咪和打赏），**建议不迁**，ECS 上从干净库开始：

```bash
# 想保留真实数据时才用这条（本机执行，走的是本机→VMware→ECS 两段）
mysqldump -h 192.168.156.132 -uroot -p123 --single-transaction \
  --default-character-set=utf8mb4 stray_cat > /tmp/stray_cat.sql
scp /tmp/stray_cat.sql root@47.97.253.32:/tmp/
ssh root@47.97.253.32 "mysql stray_cat < /tmp/stray_cat.sql"   # 凭据走 /root/.my.cnf
```

迁了旧库要记得：`token:*` 在 Redis 里，不迁就所有人重新登录（体验阶段无所谓）。

> 上面这条要本机能跑 `mysqldump`；本机访问 MySQL 走的是 node 的 mysql2（`init_db.js`），当前 PATH 里确认没有 mysql/mysqldump。不必为导数据临时装客户端，别迁了，干净库更省事。

## 第 5 步 部署 jar + systemd

```bash
useradd -r -s /usr/sbin/nologin straycat
mkdir -p /opt/stray-cat/{app,uploads,logs}
# 本机执行：scp stray-cat-server/target/stray-cat-server-1.0.0.jar root@47.97.253.32:/opt/stray-cat/app/
chown -R straycat:straycat /opt/stray-cat
```

**配置放外部文件，不要改包里的 `application.yml`。** Spring Boot 会自动读 `工作目录/config/application.yml` 并按属性覆盖 jar 内配置，密钥也就不进 git 了：
（这条和核对清单第 4 步的 systemd `Environment=` 注入二选一即可，外部文件更好维护；无论哪种都别把密钥写回仓库里的 `application.yml`。）

```bash
mkdir -p /opt/stray-cat/config
# 属主必须是运行 jar 的那个用户：straycat。只 chmod 600 而留 root:root 的话，
# 服务读不到这个文件，Spring 会静默回落到 jar 内的 application.yml（里面是 VMware 的
# 192.168.156.132 和开发密码），表现为一堆莫名其妙的连不上，日志里还没有"文件不存在"。
chown straycat:straycat /opt/stray-cat/config
chmod 700 /opt/stray-cat/config
```

配置文件本身由本节末尾的脚本一次性生成，**这里不要提前 `tee` 占位内容**——上一版文档在这段放了 `（内容见下）` 的字面量，照着粘就得到一个 213 字节的假 YAML，服务起来连的还是 jar 里的开发库。

> 下面这段是**成品**，不用手抄：直接执行本节末尾的 `bash` 脚本，它会把两个已存在的密码从 `/root/.db-pass` 和 `/root/.redis-pass` 读进来、交互式（不回显、不进 history）问你要 AppSecret，然后生成这个文件。这里贴出来是为了能看懂生成了什么。

```yaml
# /opt/stray-cat/config/application.yml —— 生产环境覆盖项
# 没列出来的配置（server.port / context-path、multipart、xpay.packs 三个礼包、mybatis-plus 其余设置）
# 全部沿用 jar 内的 application.yml —— Spring 是按属性逐条合并，不是整文件替换。

file:
  upload-path: /opt/stray-cat/uploads   # 默认 ./uploads 会随启动目录漂移，必须写绝对路径

spring:
  datasource:
    url: jdbc:mysql://127.0.0.1:3306/stray_cat?useUnicode=true&characterEncoding=utf-8&useSSL=false&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true
    username: straycat         # 不是 root —— root 是 auth_socket，TCP 上永远连不上
    password: <自动取自 /root/.db-pass>
    hikari:
      minimum-idle: 2          # jar 内是 5/20；这台 1736 MB，MySQL 只给了 max_connections=40
      maximum-pool-size: 10
  data:
    redis:
      host: 127.0.0.1
      port: 6379
      password: <自动取自 /root/.redis-pass>

wechat:
  appid: wx3f05ea02cf194e9a
  secret: <你粘贴的、重置后的新 AppSecret>
  msg-sec-check:
    enabled: true
    strict: false              # 提审前改 true

# 拿到虚拟支付密钥后去掉注释填值；不填时充值页显示「暂时无法购买」，是预期降级
# xpay:
#   offer-id: 你的OfferID
#   app-key: 你的现网AppKey      # 只存在于这个 600 权限的文件里
#   push-token: 你的消息推送Token
#   env: 0
#   reconcile-enabled: false    # 回调跑通后改 true

# 腾讯位置服务 WebAPI（导航页的真实步行路线）。不填也能跑：/geo/route 退化成两点直线，
# 前端显示「直线距离」。填了之后 source 变 tencent，地图上就是沿马路的真实折线。
# tencent:
#   map:
#     key: 你的腾讯位置服务key
#     mode: walking

# 生产日志收紧：jar 内是 com.straycat=debug + SQL 走 StdOut，公网机器上会刷满 journal 还可能带出用户内容
logging:
  level:
    com.straycat: info
    com.straycat.mapper: info
    # 「内容安全通过」那条是 debug 级，单独留着才能在 journalctl 里核对每条 UGC 真的过了检测（第 7 步要用）
    com.straycat.service.impl.ContentSecurityServiceImpl: debug

# 在线接口文档在公网上等于把全部接口清单公开，关掉；本地联调再临时打开
springdoc:
  api-docs:
    enabled: false
  swagger-ui:
    enabled: false
knife4j:
  enable: false

# jar 里 SQL 走 StdOutImpl（直接 System.out，不经 slf4j），所以光调 logging.level 压不住，
# 必须换成 Slf4jImpl 再由上面 mapper=info 收掉；否则每条 SQL + 参数（含用户留言原文）都进 journal
mybatis-plus:
  configuration:
    log-impl: org.apache.ibatis.logging.slf4j.Slf4jImpl
```

**这段 YAML 不用手抄**，下面的脚本会整份生成并把三个密钥填进去（`heredoc` 里 `$DPW/$RPW/$WXS` 会被展开）。

- [ ] **`wechat.secret` 用之前先重置**。查过了：`stray-cat-server` 目录**根本不在 git 仓库里**，`stray-cat-miniapp` 那个仓库只有一个初始提交且**没有配 remote**，所以当前这个明文 AppSecret（`bfcd90…1c03`）还没泄露到任何地方。但它写在 jar 里、jar 又要放到有公网 IP 的机器上，重置一次只要一分钟：公众平台 → 开发 → 开发管理 → AppSecret → 重置
- [ ] 顺手把仓库里 `stray-cat-server/src/main/resources/application.yml` 的 `secret` 改成 `${WECHAT_SECRET:}`，本地开发用环境变量或 IDE 配置注入，免得哪天 push 时带出去

生成这个文件的脚本（**在 `ssh root@47.97.253.32` 的交互会话里整段粘贴**，因为有 `read -rs` 隐藏输入；用云助手/heredoc 远程执行会读不到终端）。整段可直接执行，**不需要往里粘上面那份 YAML**：

```bash
set -euo pipefail
umask 077
DPW=$(cat /root/.db-pass)                 # 第 3 步生成的 MySQL 应用账号密码
RPW=$(cat /root/.redis-pass)              # 第 3 步生成的 Redis 密码
read -rs -p '粘贴重置后的微信 AppSecret: ' WXS; echo
[ -n "$DPW" ] && [ -n "$RPW" ] && [ -n "$WXS" ] || { echo '有项取空，中止'; exit 1; }
[ "${#WXS}" -eq 32 ] || { echo "AppSecret 长度 ${#WXS}，应为 32，中止"; exit 1; }
MYSQL_PWD="$DPW" mysql --no-defaults -h 127.0.0.1 -u straycat stray_cat -N -e "SELECT 1" >/dev/null \
  || { echo 'MySQL 应用账号 TCP 登录不通'; exit 1; }
redis-cli -a "$RPW" --no-auth-warning ping >/dev/null || { echo 'Redis 密码不通'; exit 1; }
if [ -f /opt/stray-cat/config/application.yml ]; then
  cp -a /opt/stray-cat/config/application.yml "/root/application.yml.bak.$(date +%F-%H%M)"
fi
T=$(mktemp)
cat > "$T" <<YAML
file:
  upload-path: /opt/stray-cat/uploads

spring:
  datasource:
    url: jdbc:mysql://127.0.0.1:3306/stray_cat?useUnicode=true&characterEncoding=utf-8&useSSL=false&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true
    username: straycat
    password: $DPW
    hikari:
      minimum-idle: 2
      maximum-pool-size: 10
  data:
    redis:
      host: 127.0.0.1
      port: 6379
      password: $RPW

wechat:
  appid: wx3f05ea02cf194e9a
  secret: $WXS
  msg-sec-check:
    enabled: true
    strict: false

logging:
  level:
    com.straycat: info
    com.straycat.mapper: info
    com.straycat.service.impl.ContentSecurityServiceImpl: debug

springdoc:
  api-docs:
    enabled: false
  swagger-ui:
    enabled: false
knife4j:
  enable: false

mybatis-plus:
  configuration:
    log-impl: org.apache.ibatis.logging.slf4j.Slf4jImpl

# tencent:
#   map:
#     key: 你的腾讯位置服务key
#     mode: walking
YAML
install -m 600 -o straycat -g straycat "$T" /opt/stray-cat/config/application.yml
rm -f "$T"
ls -l /opt/stray-cat/config/application.yml
# 只打印结构不打印值，避免把密钥抄进终端历史/聊天记录
awk '{ if ($1 ~ /^(password|secret|app-key|push-token|offer-id):/) { sub(/:.*$/, ": <已隐藏>") } ; print }' \
  /opt/stray-cat/config/application.yml
```

- [ ] 最后一条 `awk` 只是给人看结构用的。**不要用 `cat`/`tail` 去看这个文件**，也不要把它的输出贴给任何人（包括我）——上一次就是这样把 Redis 密码明文带进了聊天，那个密码至今还在 `requirepass` 里生效，需要轮换
- [ ] 生成完立刻 `systemctl restart stray-cat`，再看 `journalctl -u stray-cat -e | grep -E 'Started StrayCat|Exception|Access denied|WRONGPASS'`

**以后拿到腾讯位置服务 key 怎么加**（不用重跑上面的脚本，直接追加）：

```bash
cat >> /opt/stray-cat/config/application.yml <<'EOF'

tencent:
  map:
    key: 粘贴你的key
    mode: walking
EOF
chown straycat:straycat /opt/stray-cat/config/application.yml
systemctl restart stray-cat
```

- [ ] key 在 lbs.qq.com → 应用管理 → 我的应用 → 该 key 的「设置」里再做两步：**授权 IP 填 `47.97.253.32`**（请求是服务器发的，不是你本机 IP），并按提示开通「路线规划」产品的调用配额。个人 key 有日配额，`/geo/route` 现在要求登录才能调（匿名 GET 会被 1006 挡掉），就是为了不让公网脚本白刷你的额度
- [ ] 本机联调时把 key 放 `stray-cat-server/config/application.yml`（和 ECS 同一个「外部配置」机制，只覆盖列出的属性），或设环境变量 `TENCENT_MAP_KEY`。**别写回 `src/main/resources/application.yml`**，那份在仓库里
- [ ] 生效验证：`curl -s "http://127.0.0.1:8080/api/geo/route?catId=12&fromLatitude=31.23&fromLongitude=121.47" -H "Authorization: Bearer <token>"`，`data.source` 从 `straight` 变成 `tencent`、`polyline` 的点数从 2 变成几十个，就是真路线了；没配 key 或腾讯报错时会自动退回 `straight`，导航页照常显示距离，不会白屏

```ini
# /etc/systemd/system/stray-cat.service
[Unit]
Description=Stray Cat Server
After=network.target mysql.service redis-server.service

[Service]
Type=simple
User=straycat
WorkingDirectory=/opt/stray-cat
ExecStart=/usr/bin/java -Xms192m -Xmx384m -XX:MaxMetaspaceSize=256m -XX:+UseSerialGC \
  -jar /opt/stray-cat/app/stray-cat-server-1.0.0.jar
SuccessExitStatus=143
Restart=always
RestartSec=5
NoNewPrivileges=true
PrivateTmp=true

[Install]
WantedBy=multi-user.target
```

```bash
systemctl daemon-reload && systemctl enable --now stray-cat
journalctl -u stray-cat -f      # 看到「迁移: ...」「Redis GEO 初始化完成」「Started StrayCatApplication」且无 ERROR
```

- [ ] **堆参数别往回调**：这台总量 1736 MB，装完业务后大致是 系统+面板+云盾 ≈ 340 MB、MySQL ≈ 300 MB、Redis ≈ 30 MB、Nginx ≈ 10 MB，留给 JVM 的实际只有 500 MB 上下，所以 `-Xmx384m` + `UseSerialGC`（小堆下比 G1 省几十兆）。跑起来后 `free -m` 的 available 应保持在 200 MB 以上，掉了就把堆再降
- [ ] 想多挤一点内存出来，就按第 0 步把面板停掉（约 50 MB）
- [ ] 以后发版：`scp` 新 jar → `systemctl restart stray-cat`（先停后传，否则 jar 被占用重命名失败）

## 第 6 步 换 IP 必须同步的两处外部配置

这步最容易漏，漏了表现为「本地好好的，线上全挂」：

1. **微信公众平台 → 开发 → 开发设置 → 服务器 IP 白名单**：加 `47.97.253.32`。不加时 `cgi-bin/token` 返回 `errcode 40164`，msgSecCheck 与虚拟支付查单会一起失效
2. **小程序 `app.js` 的 `baseUrl`**：改成 `http://47.97.253.32:8080/api`（阶段 A）或 `https://api.你的域名/api`（阶段 B），重新编译上传体验版
3. ngrok 退役后可以把 `request` 头里的 `ngrok-skip-browser-warning` 留着，无害
4. 这个 IP 是**弹性公网 IP（EIP）**，不是固定公网 IP（metadata 里 `eipv4` 有值、`public-ipv4` 404）。好处：以后换实例只要把 EIP 解绑再绑上去，**第 6 步的白名单和 `baseUrl` 都不用改**。要注意的只有到期释放时 EIP 若继续保留会单独计费，释放前在控制台确认

## 第 7 步 验证顺序（逐条跑，别跳）

```bash
# ① 本机接口
curl -s "http://127.0.0.1:8080/api/cat/list?pageSize=1" | head -c 120
# ② 公网接口（阶段 A；阶段 B 走 nginx）—— 这条要在**本机 Windows** 或手机 4G 上跑，
#    在实例内部 curl 自己的公网 IP 可能因为不走 NAT 而直接失败，别据此判断防火墙有问题
curl -s "http://47.97.253.32:8080/api/cat/list?pageSize=1" | head -c 120
# ③ 内存与连接
free -m && ss -lntp | grep -E '3306|6379|8080'   # 3306/6379 必须只出现在 127.0.0.1
# ④ 上传链路（图片由 Spring 通过 /api/uploads/** 提供，不需要 nginx 额外配）
curl -s -X POST "http://127.0.0.1:8080/api/common/upload" -H "Authorization: Bearer $TOKEN" \
     -F file=@/tmp/1.jpg          # 返回 /uploads/xxx.jpg，然后浏览器打开 http://47.97.253.32:8080/api/uploads/xxx.jpg
```

- [ ] **文档接口别只看 HTTP 状态码**。这个项目所有异常都被 `GlobalExceptionHandler` 兜成 `200 + {"code":9001,...}`，所以 `curl -o /dev/null -w '%{http_code}'` 对 `/api/swagger-ui.html`、`/api/v3/api-docs` 永远是 200，**看起来像没关掉**。要断言响应体：

```bash
for p in /api/v3/api-docs /api/swagger-ui/index.html; do
  printf '%s -> %s\n' "$p" "$(curl -s "http://127.0.0.1:8080$p" | head -c 80)"
done
# 期望两条都是 {"code":9001,"message":"系统异常"...}，出现 "openapi":"3.x" 或 swagger-ui 的 HTML 才是真没关掉
```

  `/api/doc.html` 仍会返回 knife4j 的静态壳（它是打进 jar 的静态页，`knife4j.enable=false` 管不到），但里面点不开任何接口——没有 `/v3/api-docs` 数据源。阶段 B 上了 nginx 之后可以顺手 `location = /api/doc.html { return 404; }` 彻底挡掉
- [ ] **公网 8080 走不通先查安全组**（2026-10-25 已放行，当前是通的）。诊断顺序：实例内 `curl 127.0.0.1:8080` 通 + `ufw status | grep 8080` 已 ALLOW + 本机 `curl http://47.97.253.32:8080` 返回 `000` → 卡在阿里云**安全组**，控制台 → 实例 → 安全组 → 配置规则 → 入方向加 `TCP/8080` 来源 `0.0.0.0/0`（**别选成系统自带的那条 ICMP 规则，它改不了端口**）。这道门和 ufw 是独立的，`ss` 显示监听、ufw 放行都不代表公网能进
- [ ] **8080 对公网开放后一定有扫描器来**：日志里已经看到 `Invalid character found in method name [0x16 0x03 0x03 ...]`（有人拿 HTTPS 打明文端口）和 `No static resource mcp`（探 `/mcp`）。这些不是 bug，但说明阶段 B 要尽快把 8080 从安全组里撤掉、只留 nginx 的 443
- [ ] **内容安全**：用真实微信登录的账号发一条打赏留言，`journalctl -u stray-cat | grep 内容安全` 要看到「内容安全通过」；若看到 `errcode=40001` 是 access_token 被别处顶掉（代码会自动清缓存，下一条恢复）；`40164` 就是第 6 步白名单没加
- [ ] **支付回调（阶段 B 才能真测）**：后台消息推送 URL 填 `https://api.你的域名/api/xpay/notify`，保存时后台发 GET 校验；阶段 A 用伪造签名的 curl 自测（见核对清单第 5 步）
- [ ] **体验版真机**：手机 → 小程序右上角胶囊 → 开发调试 → 打开调试，重启小程序后才生效

## 第 8 步 阶段 B：Nginx + HTTPS

备案域名解析到这台 ECS 后：

```bash
# 证书二选一：阿里云免费 DV 证书（下载 nginx 格式）或 certbot
apt -y install certbot python3-certbot-nginx
mkdir -p /etc/nginx/ssl

# /etc/nginx/sites-available/stray-cat
server {
    listen 443 ssl http2;
    server_name api.你的域名;
    ssl_certificate     /etc/nginx/ssl/fullchain.pem;
    ssl_certificate_key /etc/nginx/ssl/privkey.pem;

    client_max_body_size 20m;        # 不设的话上传直接 413（nginx 默认 1m）
    proxy_read_timeout 60s;

    location /api/ {
        proxy_pass http://127.0.0.1:8080;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
    }
}
server { listen 80; server_name api.你的域名; return 301 https://$host$request_uri; }
```

```bash
nginx -t && systemctl reload nginx
```

- [ ] `proxy_pass` 保留原始 query string（回调验签依赖 `signature/timestamp/nonce`），上面的写法就是默认透传，别加 `?` 或 rewrite
- [ ] 切完 HTTPS 就把安全组里的 8080 撤掉，只留 443
- [ ] 后台「服务器域名」填 `https://api.你的域名`（request + uploadFile 各一次，不带 `/api`）
- [ ] 证书自动续期：`systemctl list-timers | grep certbot` 确认，续期后 `--deploy-hook "systemctl reload nginx"`

## 第 9 步 日常运维

```bash
# /opt/stray-cat/bin/backup-db.sh —— crontab 只调这个脚本，密钥不进 cron 行
mkdir -p /opt/stray-cat/bin /opt/stray-cat/logs
cat > /opt/stray-cat/bin/backup-db.sh <<'SH'
#!/bin/bash
set -euo pipefail
umask 077
export MYSQL_PWD=$(cat /root/.db-pass)
/usr/bin/mysqldump --no-defaults -h 127.0.0.1 -u straycat --single-transaction \
  --default-character-set=utf8mb4 stray_cat \
  | gzip > "/opt/stray-cat/logs/db-$(date +%F).sql.gz"
find /opt/stray-cat/logs -name 'db-*.sql.gz' -mtime +7 -delete
SH
chmod 700 /opt/stray-cat/bin/backup-db.sh
```

```
# crontab -e（root 身份）。注意 crontab 里 % 必须写成 \% —— 上面的脚本已经处理了日期，这里不用转义
0 3 * * * /opt/stray-cat/bin/backup-db.sh
```

- [ ] 先手动跑一次验证：`/opt/stray-cat/bin/backup-db.sh && ls -l /opt/stray-cat/logs/db-*.sql.gz && zcat /opt/stray-cat/logs/db-$(date +%F).sql.gz | head -3`
- [ ] **`--no-defaults` 不能省**：Ubuntu 的 `/etc/mysql` 里有全局 `[client]` 组，会盖掉 `--defaults-extra-file`，实测会被解析成 `root` 然后报 `ERROR 1698`
- [ ] 备份文件落在 `/opt/stray-cat/logs`，和应用同盘。真正怕丢数据要拉一份出机器：`scp` 到本机，或者开通云盘/OSS

- 日志：`journalctl -u stray-cat --since "10 min ago"`；`logging.level.com.straycat: debug` 会打很多，稳定后可降 info
- **免费试用到期前**：控制台看剩余额度，到期会转按量付费开始扣钱；不打算续就在费用中心设余额告警，或到期前手动释放实例（先 `mysqldump` 导出留档）
- 重启机器后自检：`systemctl status stray-cat mysql redis-server nginx && free -m`

## 常见故障对照

| 现象 | 原因 | 处理 |
| --- | --- | --- |
| 外部配置像没生效，日志里还在连 `192.168.156.132` | `config/application.yml` 属主是 root，`straycat` 读不到，Spring 静默回落 jar 内配置 | `chown straycat:straycat`（第 5 步） |
| 地图页没有猫、`GET /cat/nearby` 空 | Redis 到 `maxmemory` 后按 `allkeys-lru` 淘汰了无 TTL 的 `cat:geo` | 用 `volatile-lru`；已丢了就 `systemctl restart stray-cat` 重建 |
| jar 起来了、本机 curl 通，公网 curl 不通 | ufw 默认 DROP 且没放行 8080，或安全组没加规则 | 第 1 步 `ufw allow 8080/tcp` + 安全组同步；两道都要过 |
| 面板 8888 突然打不开 | 你按第 0 步把来源限制成宽带 IP，而家里宽带 IP 变了 | 安全组里更新来源 IP，别改回 0.0.0.0/0 |
| 从实例内部 curl 自己的公网 IP 失败 | 阿里云 EIP 不走实例本地 NAT 回环 | 正常现象，见第 7 步 ②，从本机测 |
| 日志 `SQLAccessDenied`／`Access denied for user 'root'@'localhost' (using password: YES)` | Ubuntu 的 MySQL root 是 `auth_socket`，只能本机 CLI，TCP 上永远登不进 | 用第 3 步的 `straycat` 应用账号；外部配置里 `username` 改成它 |
| 日志 `WRONGPASS invalid username-password pair` | `redis.conf` 里有多条 `requirepass`（同一个块贴了两遍），Redis 取最后一条，而配置里填的是另一条 | `grep -n '^requirepass' /etc/redis/redis.conf` 只应有一条；恢复 `.bak` 后只追加一次 |
| `mysql -e "SELECT 1"` 通，但应用连不上 | `auth_socket` 下 CLI 免密成功，不代表 TCP 凭据可用 | 第 3 步预检走 `mysql --no-defaults -h 127.0.0.1 -u straycat` |
| 上传返回 200 但图片 404 | `file.upload-path` 用了默认相对路径，落在别的目录 | 外部配置写绝对路径（第 5 步） |
| 上传直接 413 | nginx `client_max_body_size` 默认 1m | 调到 20m（第 8 步） |
| 服务反复重启、进程消失 | OOM | `free -m` + `dmesg \| grep -i kill`，确认 swap 已加、`-Xmx` 没超 |
| 启动报 `Unknown database 'stray_cat'` | 第 3 步建库没做 | 执行 init.sql |
| Redis 报 `Client sent AUTH, but no password is set` | 服务端没设 requirepass | 第 3 步设密码，或把 yml 的 password 置空 |
| msgSecCheck / 查单全失效，日志 `40164` | 新公网 IP 不在白名单 | 第 6 步 |
| 日志 `40001 invalid credential` | 别处重复调 `cgi-bin/token` 顶掉了 | 代码会自动清缓存；多实例部署改 `/cgi-bin/stable_token` |
| 页面时间比真实时间晚 8 小时 | Docker 迁移后 `app` 容器是 UTC，实体里的 `LocalDateTime.now()` 直接写进 `DATETIME` 列；MySQL 侧 `--default-time-zone=+08:00`，所以 `DEFAULT CURRENT_TIMESTAMP` / `ON UPDATE CURRENT_TIMESTAMP` 那些列一直是对的，同一事件会出现相差 8 小时的两行 | compose 的 `app` 加 `TZ: Asia/Shanghai` 并给 `java` 加 `-Duser.timezone=Asia/Shanghai`，然后 `docker compose up -d app`（改 `command` 必须重建，`docker restart` 无效）。历史行用 `sql/fix-timestamps-20261106.sql` 按 id 逐条 +8h，别用时间范围扫——范围本身分不清新旧 |
| 体验版能连、正式版不能 | 正式版强制校验合法域名 | 必须走阶段 B（备案 + HTTPS） |

---

## 附录 本机图形化工具看生产库（SSH 隧道，不放 3306）

需求：在 Windows 上用 Navicat / DBeaver 查 `stray_cat`，同时**安全组永远不开 3306**。

- [ ] 连法只有一个：**SSH 隧道 + 隧道内的 127.0.0.1:3306**。工具里填两处：
  - SSH/隧道页：主机 `47.97.253.32`，端口 22，用户 `root`，密钥 `~/.ssh/id_ed25519`（本机这把无口令；`Downloads/caozhou.pem` 不存在，别选它）
  - 数据库/常规页：主机 **`127.0.0.1`**（不是 `47.97.253.32`），端口 3306，密码见下
- [ ] **MySQL 用户不能用 `root`**。Ubuntu 的 root 是 `auth_socket`，TCP 上永远是 `Access denied for user 'root'@'localhost'`——隧道里的 root 是 Linux 登录用户（SSH 页），和 MySQL 用户是两回事。
- [ ] 读账号用 `navicat_ro`：只读、且是 `mysql_native_password`，老版本客户端也能连。密码只在 ECS 的 `/root/.navicat-pass`（600，属主 root），**不进仓库、不进聊天、不进截图**。
  ```sql
  -- 建号语句备查（执行时密码从文件读，不写进命令行）
  CREATE USER 'navicat_ro'@'localhost' IDENTIFIED WITH mysql_native_password BY '<见 /root/.navicat-pass>';
  GRANT SELECT, SHOW VIEW ON stray_cat.* TO 'navicat_ro'@'localhost';
  ```
  要改数据就临时用 `straycat`（`caching_sha2_password`，需要客户端支持 MySQL 8 插件：Navicat ≥ 12.1，或 DBeaver 勾上驱动属性 `allowPublicKeyRetrieval=true`）。
- [ ] 2059 `Authentication plugin 'caching_sha2_password' cannot be loaded` → 客户端太老（Navicat 12.0.18 就是这个），换 `navicat_ro` 或升级。
- [ ] DBeaver 报 `Public Key Retrieval is not allowed` → 驱动属性里加 `allowPublicKeyRetrieval=true`，或直接改用 URL 连接：`jdbc:mysql://127.0.0.1:3306/stray_cat?allowPublicKeyRetrieval=true&useSSL=false`。

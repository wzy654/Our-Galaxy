# Our Galaxy · 我们的宇宙

专属于两个人的私人数字记忆空间。核心理念：**记录过去，陪伴现在，创造未来。**

当前已完成 **账号、空间与共同回忆 MVP**，并在其上落地了刷新令牌体系、三维星图坐标持久化、回忆时间线、旅行轨迹、那年今日和 AI 虚拟伴侣。电影感宇宙首页、穿梭过渡和沉浸式三维回忆星海是前端的主线体验；空间创建、加入、邀请、个人资料和 AI 对话都收进轻量弹窗，不打断沉浸感。

前后端连接真实 MySQL 8 与 Redis，支持注册登录、访问令牌自动续期与轮换、退出即失效、情侣空间邀请、回忆 CRUD、标签、受控图片上传、回忆图片拖拽定位、个人昵称与头像管理，以及带长期记忆档案的 AI 伴侣对话。AI 伴侣每轮对话都会读取当前空间的真实回忆作为上下文，可以自然地引用你们一起经历过的事，而不是凭空编造。你还可以在回忆星图里封存一封带照片的信，等到约定的时间再拆开。

## 技术架构

- 前端：Vue 3、TypeScript、Vite、Pinia、Vue Router、Axios、Element Plus（按需引入）、SCSS、Three.js
- 后端：Java 17、Spring Boot 3、Maven Wrapper、MyBatis Plus、Spring Security、JWT、Flyway
- 数据：MySQL 8、Redis
- 接口：统一 `/api` 前缀、`ApiResponse<T>` 统一响应、SpringDoc OpenAPI
- 文件：本地存储、真实图片内容校验、空间成员鉴权下载；头像使用个人隔离路径，仅本人可读取和设置
- 鉴权：短期访问令牌 + 长期刷新令牌，刷新令牌单次使用、轮换发放，检测到重放即撤销整个令牌家族
- AI：OpenAI 兼容协议接入 DeepSeek，伴侣档案用 Markdown 维护并支持版本回滚，长期记忆由模型结构化输出后写回档案；每轮对话自动注入当前空间的真实回忆摘要
- 部署：Docker Compose 为可选开发方式；当前验收使用本机便携式 MySQL/Redis，不依赖 Docker

## 目录结构

```text
Our Galaxy/
├── backend/
│   ├── src/main/java/com/ourgalaxy/
│   │   ├── ai/                 # AI 伴侣：档案、版本、对话、模型客户端
│   │   ├── auth/               # 注册、登录、刷新、退出、JWT 与限流
│   │   ├── capsule/            # 时间胶囊、信箱与拆封权限
│   │   ├── common/             # 安全配置、统一响应、异常与实体基类
│   │   ├── file/               # 上传、图片校验、鉴权下载
│   │   ├── memory/             # 回忆、图片关联、标签、星图坐标与 AI 摘要
│   │   ├── space/              # 空间、成员与邀请
│   │   ├── system/             # 健康检查
│   │   └── user/               # 用户
│   ├── src/main/resources/
│   │   ├── application.yml
│   │   ├── application-test.yml
│   │   └── db/migration/       # Flyway 迁移
│   ├── src/test/java/com/ourgalaxy/
│   │   ├── ai/                 # AI 档案、提示词、记忆与客户端单元测试
│   │   ├── integration/        # 真实 MySQL/Redis 集成测试
│   │   └── system/             # 安全与健康检查测试
│   ├── Dockerfile
│   ├── pom.xml
│   └── mvnw
├── frontend/
│   ├── src/
│   │   ├── api/                # Axios 与业务 API
│   │   ├── types/               # 接口类型与自动生成的组件声明
│   │   ├── assets/styles/      # 设计 Token 与全局样式
│   │   ├── components/         # 页头、鉴权图片、空间/资料/AI/时间胶囊弹窗
│   │   ├── components/cosmic/  # 宇宙背景与穿梭过渡
│   │   ├── components/memories/# 回忆表单、详情与三维星图场景
│   │   ├── router/             # 路由与认证守卫
│   │   ├── stores/             # Pinia 状态
│   │   ├── types/
│   │   ├── utils/              # Three.js 场景与导航工具
│   │   └── views/              # 首页、认证、回忆
│   ├── Dockerfile
│   ├── package.json
│   └── vite.config.ts
├── docs/database/er.md          # 完整 ER 图与约束说明
├── deploy/                      # 后续 Nginx 配置目录
├── .local/                      # 本机便携式 MySQL/Redis，不提交 Git
├── docker-compose.yml
├── .env.example
└── README.md
```

## 环境要求

- JDK 17 或更高版本；项目通过 `maven.compiler.release=17` 生成 Java 17 字节码
- Maven 3.9+（可选，项目自带 Maven Wrapper 3.9.9）
- Node.js 22+ 与 npm
- MySQL 8 与 Redis；本机已安装便携版，也可使用已有服务
- Docker Engine 与 Docker Compose 仅在选用容器启动时需要

后端通过 `.mvn/settings.xml` 使用阿里云 Central 镜像，不修改全局 Maven 配置。本次开发环境使用 JDK 21 编译 Java 17 目标字节码、Node.js 24 和 npm 11。

## 环境配置

复制根目录模板并填写真实值：

```bash
cp .env.example .env
```

至少填写 `DB_PASSWORD`、`REDIS_PASSWORD` 和 `JWT_SECRET`；测试变量可使用默认值：

| 变量 | 用途 |
| --- | --- |
| `DB_PASSWORD` | MySQL 应用账号密码 |
| `REDIS_PASSWORD` | Redis 访问密码 |
| `JWT_SECRET` | JWT 签名密钥，至少 32 字节 |
| `JWT_ACCESS_TOKEN_MINUTES` | 访问令牌有效期，默认 30 分钟 |
| `JWT_REFRESH_TOKEN_DAYS` | 刷新令牌有效期，默认 7 天（取值范围 1-90） |
| `LLM_API_KEY` | AI 伴侣的模型服务密钥；留空时 AI 功能返回"服务未配置" |
| `AI_MAX_SHARED_MEMORIES` | 每轮注入 AI 的真实回忆条数上限，默认 30 |
| `TEST_DB_NAME` | 集成测试数据库，默认 `our_galaxy_test` |
| `TEST_REDIS_DATABASE` | 集成测试 Redis 逻辑库，默认 `15` |

其余 AI 相关变量（`LLM_BASE_URL`、`LLM_MODEL`、上下文长度与输出 token 上限等）见 `.env.example`。不要提交 `.env`，也不要把密钥写入前端代码。

Maven 和 Java 子进程不会自动读取 `.env`。在 Git Bash 中必须先导出：

```bash
set -a
. ./.env
set +a
```

在 PowerShell 中则导入到当前进程：

```powershell
Get-Content .env | ForEach-Object {
  if ($_ -match '^([^#][^=]*)=(.*)$') {
    [Environment]::SetEnvironmentVariable($matches[1], $matches[2], 'Process')
  }
}
```

## 本机 MySQL 与 Redis

本机便携版已安装在 `.local/`，当前数据目录分别为 `.local/mysql/data/` 和 `.local/redis/data/`。MySQL 绑定 `127.0.0.1:13306`，Redis 绑定 `127.0.0.1:16379`（端口写入 `.env`，避免与系统自带服务冲突）；应用库 `our_galaxy` 与测试库 `our_galaxy_test` 已创建，Flyway 按版本自动执行。

这些进程目前是开发会话中的后台进程，不是 Windows 服务，重启电脑后需要重新启动。

### 启动 MySQL

在项目根目录执行：

```powershell
& "D:\java\mysql-8.0.34-winx64\bin\mysqld.exe" --defaults-file="D:\Our-Galaxy\.local\mysql\my.ini"
```

配置见 `.local/mysql/my.ini`：UTC、`utf8mb4`、`utf8mb4_0900_ai_ci`、仅监听本机。

### 启动 Redis

```powershell
& ".\.local\redis\Redis-8.10.3-Windows-x64-cygwin\redis-server.exe" ".local/redis/redis.conf"
```

注意：这是 Cygwin 版 Redis，配置路径必须用**相对路径**（基于当前工作目录），传 Windows 绝对路径会因 `/cygdrive/d/...` 路径拼接失败而启动报错。若要后台运行：

```powershell
Start-Process -FilePath ".\.local\redis\Redis-8.10.3-Windows-x64-cygwin\redis-server.exe" `
  -ArgumentList '.local/redis/redis.conf' -WorkingDirectory (Get-Location) -WindowStyle Hidden
```

配置见 `.local/redis/redis.conf`，启用 AOF 持久化并设置 `requirepass`（本地密码 `1234`，与 `.env` 中的 `REDIS_PASSWORD` 保持一致；`.env.example` 留空以便他人按需填写）。配置里已写明端口 `16379` 与密码，无需再传命令行参数。验证连接：

```powershell
& ".\.local\redis\Redis-8.10.3-Windows-x64-cygwin\redis-cli.exe" -p 16379 -a 1234 ping
```

预期返回 `PONG`。

## 本地启动应用

### 1. 启动后端

先确保 MySQL、Redis 已启动。当前机器的 JDK 不在 `PATH` 中，因此显式指定 `JAVA_HOME` 和 Java 可执行文件：

```powershell
cd backend
Get-Content ../.env | ForEach-Object {
  if ($_ -match '^([^#][^=]*)=(.*)$') {
    [Environment]::SetEnvironmentVariable($matches[1], $matches[2], 'Process')
  }
}
$env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-21.0.11.10-hotspot"

mvn -q test package
& "$env:JAVA_HOME\bin\java.exe" -jar target/our-galaxy-backend-0.1.0-SNAPSHOT.jar
```

注意：本机 `mvnw` 缺少 Wrapper jar 且无法写入本地仓库，请直接使用系统 `mvn`。其他机器若已将 Java 加入 `PATH`，可把最后一行改为 `java -jar target/our-galaxy-backend-0.1.0-SNAPSHOT.jar`。后端默认监听 `8080`。

应用启动时自动执行 Flyway。已执行的迁移禁止修改；schema 变更必须新增 `V10__...sql` 等版本文件。

### 2. 启动前端

另开一个终端：

```bash
cd frontend
npm ci
npm run dev
```

前端默认监听 `http://localhost:5173`，通过 Vite 代理将 `/api` 转发到 `http://localhost:8080`。首页健康状态来自后端真实响应，不使用模拟数据。

## Docker Compose（可选）

当前验收没有使用 Docker。填写 `.env` 后，也可选择容器化开发环境：

```bash
docker compose up --build -d
docker compose ps
docker compose logs -f backend
```

服务包含 MySQL 8、Redis、后端和前端；后端的 JWT、上传目录及持久化卷已接入 Compose。该编排仍为开发用途，不包含 HTTPS 和生产级 Nginx，本次未在无 Docker 的机器上执行容器验收。

## 健康检查与接口文档

- 前端入口：<http://localhost:5173>
- 应用存活检查：<http://localhost:8080/api/system/health>
- OpenAPI JSON：<http://localhost:8080/v3/api-docs>
- Swagger UI：<http://localhost:8080/swagger-ui.html>

主要接口：

- `POST /api/auth/register`、`POST /api/auth/login`、`POST /api/auth/refresh`
- `GET /api/auth/me`、`POST /api/auth/logout`
- `GET /api/spaces/current`、`POST /api/spaces`、`PUT /api/spaces/{id}`（修改名称、纪念日与简介，纪念日传 null 表示清除）
- `POST /api/spaces/invitations`、`DELETE /api/spaces/invitations`（作废邀请码）、`POST /api/spaces/join`
- `GET/POST /api/memories`（保留完整列表接口）
- `GET /api/memories/overview?date=2026-12-17`（首页统计与那年今日）
- `GET /api/memories/stars`（星图及时间线摘要，包含可选经纬度）
- `GET /api/memories/search?keyword=看海`（当前空间匹配的回忆 ID）
- `GET /api/files/{id}/thumbnail?size=256`（支持 256 和 512，默认 256）
- `GET/PUT/DELETE /api/memories/{id}`
- `PATCH /api/memories/{id}/position`
- `GET /api/capsules`（信封列表及服务器时间）、`POST /api/capsules`（创建并封存）
- `GET /api/capsules/{id}`（信封或已拆信件）、`POST /api/capsules/{id}/open`（到期拆封）
- `POST /api/capsules/{id}/memory`（收信人确认后将已拆封的信保存为共同回忆）
- `POST /api/files`、`POST /api/files/avatar`、`GET /api/files/{id}`
- `PUT /api/users/me`
- `GET /api/ai/companion`、`POST /api/ai/conversation/messages`（`GET` 返回 `sharedMemoryCount`）
- `PUT /api/ai/profile`、`POST /api/ai/profile/revisions/{version}/restore`
- `POST /api/ai/conversation/reset`

统一响应示例：

```json
{
  "code": 0,
  "message": "success",
  "data": {
    "status": "UP",
    "service": "our-galaxy-backend",
    "version": "0.1.0",
    "scope": "APPLICATION",
    "timestamp": "2026-11-25T00:00:00Z"
  },
  "timestamp": "2026-11-25T00:00:00Z"
}
```

## 浏览与编辑回忆

- 登录后的首页按浏览器本地日期展示「那年今日」，最多展示三条往年同月同日的回忆，点击可直接打开详情。没有匹配时隐藏该区域。
- 星图左上角的「时间线」按年月倒序展示回忆，可按年份筛选，或搜索标题、正文、标签、地点和日期。日期格式为 `YYYY-MM-DD`，可输入部分日期。时间线每批展示 50 条。
- 星图和时间线共用摘要列表。视口内的照片按需加载，同时最多请求 4 张。缩略图经原图权限校验后按需生成，在原图旁缓存为方形 PNG。新增、修改和删除时复用未变更的照片与镜头，打开详情才加载原图。
- **升级时同步部署前后端。** Flyway V5 为已有回忆设置初始版本 1。调用 `PUT /api/memories/{id}` 需要携带详情返回的 `contentVersion`，缺少时返回 400，版本过期时返回 409。发生冲突时表单保留草稿，请先复制内容，再重新打开最新版本。编辑正文不会改变星图位置，拖动只使用独立的坐标接口。

## 回忆地点与旅行轨迹

创建和编辑回忆时可粘贴十进制度坐标，先纬度后经度，最多 7 位小数。地点名称和坐标相互独立，清空坐标可移除定位。经纬度仅在当前空间内共享，拖动星图照片不会改变地理坐标。

打开回忆星图左上角的「旅行轨迹」，按开始和结束日期筛选，点击地图编号或右侧站点查看对应回忆。选中「回放路线」可以逐站浏览。未填写经纬度的回忆可在列表下方点击「补坐标」编辑。

- 按回忆日期升序连线，同日按回忆 ID 升序。不会根据地点名称自动推断坐标。筛选日期包含起止两天。
- 距离按相邻站点的球面距离累加。路线只展示回忆之间的连线，无法还原实际行驶路线或交通里程。
- 地图使用 Leaflet 和 [world-atlas 的 Natural Earth 陆地轮廓](https://github.com/topojson/world-atlas)，在首次打开地图时随应用加载。不请求第三方瓦片或定位服务，底图不含街道。依赖许可见 `frontend/public/map-licenses.txt`。

## 时间胶囊

从首页的时间胶囊入口或回忆星图打开信箱，选择「写一封信」。选择收信人、填写标题与正文、设置本地开启时间，确认后立即封存，无法修改或撤回。标题在信封上可见，私密信息请写在正文里。

| 收信人 | 谁能看信封 | 到期后谁能拆封和阅读 |
| --- | --- | --- |
| 自己 `SELF` | 仅本人 | 仅本人 |
| 伴侣 `PARTNER` | 寄信人和收信人 | 仅收信人，寄信时伴侣须已加入空间 |
| 我们 `BOTH` | 当前空间成员 | 任一成员可拆封，双方可重读，之后加入的伴侣也可阅读 |

- 两人均已加入时，“我们”可选“共同拆封”（`jointOpening: true`）。到期后双方各调用一次开启接口，无需同时在线。第一人确认后返回 `waitingForPartner: true`，重复确认无效。第二人确认后才公开正文和照片。
- 拆封后，收信人可以写回信并单独设定时间、附照片。创建时传 `replyToId`，私信回复原作者，写给自己的信仅本人可回复和阅读，共同信件回复给双方。详情页可在原信与回信间跳转。
- 收信人可在拆封后选择「保存为共同回忆」。标题、正文和照片将复制到空间，当前及以后加入的成员均可查看，正文可能作为 AI 伴侣的上下文发送给模型服务。保存接口要求 `confirmSharing: true` 和拆封时本地相对 UTC 的偏移分钟数 `utcOffsetMinutes`，例如北京时间为 480。回忆以拆封日为日期，带“时间胶囊”标签和金色星标。重复保存返回同一条有效回忆，编辑、删除回忆不改变原信。删除后可从原信重新保存。
- 星图中的胶囊星可点击，信箱显示倒计时。首页提示可拆封数量和下次开启时间。提醒仅在站内显示。
- 后端按 UTC 判断是否到期。提前拆封返回 409。到期后仍需主动拆封，首次开启人和时间只记录一次。拆封前无法通过详情、原图或缩略图接口读取信件内容。胶囊采用服务端访问控制，正文在数据库中明文保存，不自动加入 AI 对话上下文。
- 创建时提交 JSON，包含 `title`（最多 200 字符）、`content`（最多 20,000 字符）、`recipient` 和 `openAt`（ISO 8601 时间，含时区）。附照片时使用 `multipart/form-data`，将 JSON 放在 `letter` 部分，照片使用重复的 `photos` 字段，最多 3 张，合计不超过 10 MB。

## 空间隔离与文件安全

- 前端不能指定或切换其他情侣空间；`couple_id` 由后端从 JWT 用户和成员关系推导。
- 所有详情、修改、删除和文件查询都带当前空间条件。
- 创建空间和加入空间使用用户行锁、空间行锁与邀请行锁，限制每个用户一个空间、每个空间最多两名成员。
- 会变资源统一按「空间 -> 邀请码」的顺序加锁：加入空间、生成邀请码、作废邀请码都先锁定空间行再动邀请码行。若两个操作以相反顺序加锁，并发时会交叉持锁触发 MySQL 死锁。
- 邀请码为 12 位随机字符（保留易误字母已移除），同一空间同时只保留一个有效邀请码，重复请求幂等返回同一个码；邀请码可作废，作废后旧码立即失效且可重新生成。
- 邀请码过期后会把状态置为 `EXPIRED`，作废则置为 `REVOKED`，避免过期记录长期堆积。
- 仅空间所有者可以生成与作废邀请码，伴侣成员尝试会返回 403。
- 登录使用 Redis 限流；退出后将 token ID 写入 Redis 拒绝列表，原 token 立即失效。
- 刷新令牌一次只能用一次，刷新时轮换发放新令牌；旧令牌被重放时整个令牌家族立即撤销。
- 回忆文件访问必须验证当前空间成员关系；头像文件使用 `purpose=AVATAR` 和 `couple_id=NULL`，仅上传者本人可读取和设置。
- `purpose=MEMORY` 与 `purpose=AVATAR` 互斥：头像不能挂到回忆，回忆图片不能设为头像。
- 前端使用 Authorization 请求获取 Blob，不把文件 URL 当作公开资源。
- 图片仅支持 JPEG/PNG/GIF，校验真实文件内容、大小和像素数，物理文件名随机化。
- AI 档案、会话和消息都按 `(couple_id, user_id)` 隔离，每位成员与 AI 伴侣各有一段独立对话。
- 注入 AI 的真实回忆同样按当前空间过滤，只包含本情侣空间内的记录。

## 并发一致性

- AI 发送使用 Redis 分布式锁（`ai:send:lock:{userId}`），`SET NX` + 过期时间保证同一用户同时只有一条对话在生成；锁被占用时返回 409「上一条消息还在生成，请稍候」。
- 锁值使用随机令牌，解锁通过 Lua 脚本比对令牌后再删除，避免误删其他会话持有的锁；令牌不匹配时保留原锁。
- 锁设置了 2 分钟过期时间，即使进程异常退出也能自动释放；请求结束（无论成功或失败）都会在 `finally` 中释放锁，不会残留 key。
- 回忆坐标保存只更新 `position_x`/`position_y`/`position_z` 三列，避免"读-改-写"整个对象把其它字段的并发修改覆盖掉。

## 编译与测试

后端：

```bash
cd backend
set -a
. ../.env
set +a
export JAVA_HOME="D:/JDK"
./mvnw -q test package
```

集成测试使用 `our_galaxy_test` 和 Redis 逻辑库 `15`，请勿指向生产数据。

前端：

```bash
cd frontend
npm ci
npm run type-check
npm test
npm run build
```

### 验收记录（2026-12-17）

- 隔离 MySQL 8 与 Redis 实例上完成 Flyway V1–V9 迁移，42 个后端测试通过。时间胶囊测试覆盖提前拆封、到期未拆、重复拆封、收信权限、跨空间访问、附件鉴权、双人确认、回信权限与共享副本隔离。邀请并发测试使用已提交的账号，断言加入成功、生成邀请码的返回值及最终成员数。
- 前端 43 个测试通过，类型检查和生产构建通过。胶囊测试覆盖倒计时、封存、主动拆封、跨设备刷新失败后的恢复和星球点击。星图测试使用模拟渲染器和 300 个星点，验证视口筛选、并发限制与纹理复用，未测量真实设备帧率。

### 历史验收记录（2026-12-07）

- Flyway V1-V4 执行成功，共 17 张业务表。
- `mvn test`：26 个后端测试通过，0 失败、0 错误，覆盖 AI 档案与记忆、真实回忆注入、刷新令牌轮换与重放撤销、星图坐标持久化与越界拒绝、跨空间隔离与文件权限。
- `npm test`：21 个前端测试通过；`npm run type-check` 与 `npm run build` 均成功。
- 真实模型联调：AI 在被问起"第一次一起看海"时，准确引用了回忆中的地点与细节，而不是编造。
- 前端包体积：主入口 chunk 从约 1.0 MB 降到 47 kB（gzip 19 kB），Element Plus 改为按需引入，路由与大型弹窗全部懒加载，Three.js 独立成块仅在场景路由加载。
- 后端编译验证使用 JDK 21 + 系统 `mvn`；`mvnw` 在本机缺少 Wrapper jar 且无法写入本地 Maven 仓库，换机器时改用 `mvn` 即可。

## 数据库迁移

- 迁移目录：`backend/src/main/resources/db/migration`
- 当前版本：`V9__capsule_memory.sql`
- 共 17 张表：`user`、`couple_space`、`couple_member`、`couple_invitation`、`memory_event`、`file_object`、`memory_media`、`memory_tag`、`capsule`、`ai_record`、`ai_profile`、`ai_profile_revision`、`ai_conversation`、`ai_message`、`place_memory`、`place_media`、`annual_report`
- 所有空间业务表包含 `couple_id`；个人头像文件是例外，`file_object.couple_id` 允许为 `NULL`，通过 `purpose` 和 `uploader_id` 限制所有权。
- `DATETIME(6)` 统一为 UTC，`DATE` 表示不带时区的日历日期
- 删除采用逻辑删除，关联恢复复用历史记录以避免唯一键冲突

## 当前边界与下一阶段

时间胶囊已支持封存、到期拆封、共同拆封、重读、回信和保存为共同回忆。

足迹地图已支持旅行轨迹，地点聚合、年度报告与未来模拟器尚未实现。
## 本机联调示例数据

`scripts/seed-demo.py` 可通过本机后端接口创建示例空间、伴侣账号、12 段带坐标和原创插画的回忆，以及 6 封时间胶囊。插画和城市附近的示意坐标仅供联调。脚本只连接 `127.0.0.1:8080`，不会随应用启动自动执行。

先安装 Python 的 Pillow，再运行默认预览

```powershell
python -m pip install Pillow
python -X utf8 scripts/seed-demo.py
```

确认要写入本机数据库时，设置 `DEMO_EMAIL`、`DEMO_PASSWORD`、`DEMO_PARTNER_EMAIL` 和 `DEMO_PARTNER_PASSWORD` 环境变量，再执行

```powershell
python -X utf8 scripts/seed-demo.py --apply
```

主账号需先注册。伴侣账号不存在时会注册并加入示例空间。已有其他空间的主账号会被拒绝写入，同名回忆会跳过。运行后请清除密码环境变量，切勿将凭据提交到仓库。生成的插画保存在 Git 忽略的 `.local/seed-scenes`。

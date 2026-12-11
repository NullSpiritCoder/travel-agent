# 旅游规划 Agent Demo

基于 Spring AI 的旅游规划对话应用：用户输入自然语言（如「北京 3 天怎么玩」），系统识别意图后调用天气/景点工具，由 Java 规则引擎产出结构化行程骨架，LLM 只负责语言组织，前端以 SSE 流式渲染天级日程卡片。

## 功能特性

- **意图路由**：一次 LLM 调用识别 `plan / weather / attraction / chat`，分别走流式工作流、工具链、闲聊直答或追问分支
- **流式输出**：SSE 逐 token 推送，nginx 已配置 `proxy_buffering off` 保证实时性
- **工具调用**：和风天气（实时天气）、高德 MCP（景点检索），未配置 Key 时自动降级
- **规则引擎**：节奏强度、防晒/降雨提示等由 Java 判定，提示词只约束语言表达
- **登录鉴权**：登录即注册（PBKDF2 口令散列），Bearer Token 鉴权，单用户单会话
- **多轮历史**：对话窗口 + 滚动摘要（超长对话自动压缩），会话列表侧栏管理

## 技术栈

| 层 | 技术 |
|---|---|
| 后端 | Spring Boot 4.0.x · Java 21 · Spring AI 2.0.x · MyBatis-Plus · PostgreSQL 16 |
| 前端 | Vue 3 · Vite 6 · Element Plus（独立目录 `frontend/`） |
| 部署 | Docker Compose 单机（nginx + backend + postgres） |

## 目录结构

```
├── backend/                 # Spring Boot 后端
│   ├── src/main/java/com/demo/travel/
│   ├── src/main/resources/  # application*.yml、logback-spring.xml
│   └── Dockerfile
├── frontend/                # Vue 3 前端（Vite）
├── deploy/                  # 生产部署
│   ├── docker-compose.yml   # nginx + backend + postgres 编排
│   ├── nginx.conf           # 静态资源 + /api 反代（SSE 不缓冲）
│   ├── config/application.yml  # 外置应用配置（挂载进容器）
│   └── .env.example         # 环境变量模板（复制为 .env 填写，勿提交）
├── docs/
│   ├── requirements.md      # 详细需求与验收清单
│   └── schema.sql           # 数据库建表脚本
└── AGENTS.md                # 代码约束（命名/事务/日志等）
```

## 本地开发

前置：JDK 21、Maven 3.9+、PostgreSQL 16、Node 20+。

**1. 初始化数据库**（只需一次）

```bash
createdb -U postgres travel_agent
psql -U postgres -d travel_agent -f docs/schema.sql
```

**2. 配置环境变量**

参考 `deploy/.env.example` 新建本地 env 文件（如 `docs/local.env`，**不要提交**），至少包含：

```properties
LLM_API_KEY=你的Key
DB_URL=jdbc:postgresql://localhost:5432/travel_agent
DB_USERNAME=你的用户
DB_PASSWORD=你的密码
```

缺 `LLM_API_KEY` 会启动失败（快速失败校验）；和风/高德 Key 缺失只降级对应功能。
在 IDEA 运行配置的「环境变量」处指定该 env 文件即可。

**3. 启动后端**

IDEA 直接运行 `TravelAgentApplication`，或：

```bash
cd backend && mvn spring-boot:run
```

默认端口 `8080`。

**4. 启动前端**

```bash
cd frontend
npm install
npm run dev        # http://localhost:5173，默认直连 http://localhost:8080
```

**5. 运行测试**

```bash
cd backend && mvn test
```

## 生产部署（Docker 单机）

架构：`浏览器 → nginx :80（dist 静态资源 + /api 反代）→ backend :8080 → postgres :5432`，三个服务仅通过内部网络互通，只暴露 80。

**1. 本地构建产物**

```bash
cd backend && mvn -DskipTests package        # 产出 target/travel-agent-1.0.0-SNAPSHOT.jar
cd frontend && VITE_API_BASE=/ npm run build # 同源部署，产出 dist/
```

**2. 上传到服务器**，保持相对布局（compose 按相对路径引用）：

```
/opt/travel-agent/
├── backend/{Dockerfile, target/*.jar}
├── frontend/dist/
├── deploy/            # 含已填好的 .env
└── docs/schema.sql
```

**3. 启动**

```bash
cd /opt/travel-agent/deploy
docker compose config          # 语法自检
docker compose up -d --build
```

首次启动时 postgres 自动执行 `schema.sql` 建表（仅空数据卷时执行一次）；nginx 已配好 SSE 免缓冲和长超时。

**4. 验证**

```bash
docker compose ps                                          # 三个容器 Up / postgres healthy
docker compose logs backend | head -50                     # 确认无 Key 缺失等启动错误
docker compose exec postgres psql -U travel -d travel_agent -c '\dt'   # 三张表齐全
```

## 运维命令

```bash
docker compose logs -f backend      # 实时日志（另有落盘 JSON 日志：deploy/logs/travel-agent.log）
docker compose restart backend      # 重启单个服务
docker compose up -d                # 配置/镜像变更后重建
docker compose down                 # 停止并删除容器（数据卷保留）
docker compose down -v              # ⚠️ 连数据卷一起删除，数据不可恢复，仅限初始化阶段使用
```

**数据库备份**（容器运行时执行）：

```bash
docker compose exec -T postgres pg_dump -U travel travel_agent > backup_$(date +%F).sql
```

## 环境变量清单

| 变量 | 说明 | 缺失时 |
|---|---|---|
| `LLM_API_KEY` | LLM 接口密钥 | 启动失败（快速失败校验） |
| `LLM_BASE_URL` | OpenAI 兼容接口地址 | 使用 application.yml 默认值 |
| `LLM_MODEL` | 模型名 | 使用默认值 |
| `LLM_ENABLE_THINKING` | 思考模式开关（false 提速） | 默认 true |
| `QWEATHER_KEY` / `QWEATHER_HOST` | 和风天气 | 天气功能降级 |
| `AMAP_KEY` | 高德 MCP 景点检索 | 景点回退骨架数据 |
| `DB_URL` / `DB_USERNAME` / `DB_PASSWORD` | PostgreSQL 连接 | 启动失败 |
| `CORS_ALLOWED_ORIGINS` | 跨域白名单（逗号分隔） | 默认 `http://localhost:5173`（生产同源部署可不依赖） |
| `LOG_DIR` | logback 文件日志目录 | 默认 `logs`（容器内 `/app/logs`） |

配置优先级（低 → 高）：jar 内 application.yml → jar profile 文件 → 外置 `deploy/config/application.yml` → 环境变量（`.env`）。**密钥只允许放 `.env`，任何 yml 都不存真实 Key。**

## 已知限制

- Token 保存在服务内存：仅支持单实例部署，服务重启后需重新登录
- `schema.sql` 仅在数据卷首次初始化时自动执行；后续表结构变更需手动 `psql -f` 执行
- 生产环境未配置 HTTPS，接入域名后建议由 certbot 或云负载均衡补齐（国内域名需 ICP 备案）

## 相关文档

- 需求与验收清单：`docs/requirements.md`
- 开发约束（命名、事务、日志、禁止项）：`AGENTS.md`

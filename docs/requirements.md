旅游规划 Agent 需求文档
版本：v1.0
目标读者：开发人员 / AI 编程助手
配套文件：AGENTS.md（项目硬性约束，AI 每次会话自动加载）

0. 硬性约束（最高优先级，违反即打回）
前后端分离。后端只暴露 REST JSON API，前端独立运行。禁止使用 Thymeleaf、JSP、FreeMarker 或任何服务端模板引擎。

后端是 Maven 项目。pom.xml 必须放在 backend/ 根目录，application.yml 必须在 src/main/resources/ 根下。

版本基线锁定：Java 21 + Spring Boot 4.0.x + Spring AI 2.0.0 GA + MyBatis-Plus 3.5.18（mybatis-plus-spring-boot4-starter） 。Spring AI 2.0 的硬性前提是 Spring Boot 4.0/4.1 和 Java 21，MyBatis-Plus 从 3.5.13 起才提供 Boot 4 专用 starter，三者必须一起对齐。

命名规范：业务接口 XxxService，实现 XxxServiceImpl（放在 service/impl 下）；数据持久层接口 XxxMapper（放在 mapper 包下）；实体 XxxEntity（entity 包）；入参 XxxRequest（dto 包）；出参 XxxResponse / XxxVO（vo 包）。

所有 Key 和环境敏感配置从环境变量读取，application.yml 中使用 ${ENV_VAR} 占位，禁止硬编码到代码或提交到仓库。

LLM 只做语言组织与方案组装。注意事项（tips）的条件判断由 Java 规则引擎完成；路线编排（景点按天分配与时间安排）由模型基于系统打包的事实生成（每天 1–2 个景点；用户指定景点优先，不足再按候选列表补齐，且去重）。Java 规则引擎负责硬约束校验与兜底纠正（R1–R2，见 §8）：天数一致、景点去重且均来自候选、每日景点数 1–2；R3 为注释规则（降水日排室外景点时提示室内备选，不强制重排）；tips 一律以规则引擎结果为准。Prompt 中必须写明“不要增加或删除系统给定的事实”。

1. 项目概述
做一个旅游规划 Demo Agent。用户以自然语言提供城市 + 天数（1–7 天） + 天气预报文本（可选，缺失时由 Java 调用天气服务获取），系统返回每日旅游路线和注意事项（雨具、防晒、登山装备等）。前端为简约聊天界面：左侧会话栏占 10%，右侧聊天区占 90%。

核心设计原则：统一入口 + 意图识别分流。用户消息先由 LLM 意图识别（结构化输出，抽取城市 / 天数 / 天气文本），再分两支：
- 规划意图（槽位齐全）→ Workflow 分支：候选景点与天气事实由 Java 调用 Provider 获取并打包，规则引擎生成 tips，模型只负责组织行程正文；校验默认关闭（流式输出 Markdown 正文），可通过配置开启结构化校验（JSON + R1–R2 校验/兜底 + R3 提示兜底，非流式）。
- 天气 / 景点 / 闲聊 → Agent 分支：模型通过 @Tool（WeatherTools / AttractionTools）自动调用取数并回答，工具循环由 Spring AI 自动执行。
默认 SSE 流式返回；rawText 为唯一正文与落库内容，tips 由 Java 生成并随事件单独下发；槽位缺失时直接追问，不跑规划。会话历史注入：请求开始时组装「滚动摘要 + 未压缩原文」，未压缩量达到阈值（默认 5 对或 3500 字符，可配置）时在请求前同步压缩为 ≤300 字摘要（压缩前推送 SSE status 提示），供意图识别（多轮补槽 / 指代消解）、规划与 agent 调用共用。

2. 技术栈
层	选型	版本 / 说明
语言	Java	21
后端框架	Spring Boot	4.0.x（推荐 4.0.10，2026-11 发布）
Agent 框架	Spring AI	2.0.0 GA，spring-ai-starter-model-openai，@Tool + @ToolParam
ORM	MyBatis-Plus	3.5.18，mybatis-plus-spring-boot4-starter（不是 boot3-starter）
数据库	PostgreSQL	驱动 org.postgresql:postgresql，scope=runtime
构建	Maven	pom.xml 在 backend/ 根目录
前端	Vue 3 + Vite + Element Plus	独立 frontend/ 目录
前端 HTTP	Axios	npm install axios
日志	Lombok + Logback	@Slf4j + logback-spring.xml（控制台人读；文件 ECS 结构化 JSON，按天 + 10MB 滚动）
3. 完整 Maven 后端目录结构
text
travel-agent/
├── AGENTS.md
├── docs/requirements.md
├── docs/schema.sql                            ← 建表 DDL
├── backend/
│   ├── pom.xml                                   ← Maven 核心，必须有
│   └── src/
│       ├── main/
│       │   ├── java/com/demo/travel/
│       │   │   ├── TravelApplication.java        ← 启动类（根包）
│       │   │   ├── controller/
│       │   │   │   ├── ConversationController.java
│       │   │   │   └── ChatController.java
│       │   │   ├── service/
│       │   │   │   ├── ConversationService.java          ← 接口
│       │   │   │   ├── PlanOrchestratorService.java      ← 接口
│       │   │   │   ├── RuleEngineService.java            ← 接口
│       │   │   │   └── impl/
│       │   │   │       ├── ConversationServiceImpl.java
│       │   │   │       ├── PlanOrchestratorServiceImpl.java
│       │   │   │       └── RuleEngineServiceImpl.java
│       │   │   ├── mapper/                       ← MyBatis-Plus Mapper
│       │   │   │   ├── ConversationMapper.java
│       │   │   │   └── MessageMapper.java
│       │   │   ├── entity/
│       │   │   │   ├── ConversationEntity.java
│       │   │   │   └── MessageEntity.java
│       │   │   ├── dto/
│       │   │   │   └── ChatRequest.java
│       │   │   ├── vo/
│       │   │   │   ├── PlanResponse.java
│       │   │   │   ├── DailyPlan.java
│       │   │   │   └── ConversationVO.java
│       │   │   ├── tool/
│       │   │   │   ├── WeatherTools.java
│       │   │   │   └── AttractionTools.java
│       │   │   ├── provider/
│       │   │   │   ├── WeatherProvider.java
│       │   │   │   ├── AttractionProvider.java
│       │   │   │   └── impl/
│       │   │   │       ├── QWeatherProvider.java
│       │   │   │       └── AmapProvider.java
│       │   │   ├── config/
│       │   │   │   ├── CorsConfig.java
│       │   │   │   ├── MybatisPlusConfig.java    ← @MapperScan
│       │   │   │   └── AiConfig.java
│       │   │   └── common/
│       │   │       ├── ApiResponse.java
│       │   │       └── GlobalExceptionHandler.java
│       │   └── resources/
│       │       ├── application.yml               ← 主配置（必须有）
│       │       ├── application-dev.yml
│       │       ├── application-prod.yml
│       │       ├── logback-spring.xml            ← 日志配置（控制台人读 + 文件 ECS JSON）
│       │       └── mapper/                       ← 自定义 SQL XML（可选）
│       │           └── ConversationMapper.xml
│       └── test/java/com/demo/travel/
└── frontend/
    └── src/
        ├── components/
        │   ├── Sidebar.vue
        │   ├── ChatPanel.vue
        │   └── PlanCard.vue
        └── api/chat.js
关键点：TravelApplication 放在根包 com.demo.travel 下，Spring Boot 自动扫描子包；@MapperScan("com.demo.travel.mapper") 加在 MybatisPlusConfig 上，否则 Mapper 接口不会被代理。

4. pom.xml 完整依赖片段
xml
<project>
    <modelVersion>4.0.0</modelVersion>

    <parent>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-parent</artifactId>
        <version>4.0.10</version>
        <relativePath/>
    </parent>

    <groupId>com.demo</groupId>
    <artifactId>travel-agent</artifactId>
    <version>1.0.0-SNAPSHOT</version>

    <properties>
        <java.version>21</java.version>
        <spring-ai.version>2.0.0</spring-ai.version>
        <mybatis-plus.version>3.5.18</mybatis-plus.version>
    </properties>

    <dependencyManagement>
        <dependencies>
            <dependency>
                <groupId>org.springframework.ai</groupId>
                <artifactId>spring-ai-bom</artifactId>
                <version>${spring-ai.version}</version>
                <type>pom</type>
                <scope>import</scope>
            </dependency>
            <dependency>
                <groupId>com.baomidou</groupId>
                <artifactId>mybatis-plus-bom</artifactId>
                <version>${mybatis-plus.version}</version>
                <type>pom</type>
                <scope>import</scope>
            </dependency>
        </dependencies>
    </dependencyManagement>

    <dependencies>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-web</artifactId>
        </dependency>

        <dependency>
            <groupId>org.springframework.ai</groupId>
            <artifactId>spring-ai-starter-model-openai</artifactId>
        </dependency>

        <dependency>
            <groupId>com.baomidou</groupId>
            <artifactId>mybatis-plus-spring-boot4-starter</artifactId>
        </dependency>

        <dependency>
            <groupId>org.postgresql</groupId>
            <artifactId>postgresql</artifactId>
            <scope>runtime</scope>
        </dependency>

        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-test</artifactId>
            <scope>test</scope>
        </dependency>

        <dependency>
            <groupId>org.projectlombok</groupId>
            <artifactId>lombok</artifactId>
            <optional>true</optional>
        </dependency>
    </dependencies>

    <build>
        <plugins>
            <plugin>
                <groupId>org.springframework.boot</groupId>
                <artifactId>spring-boot-maven-plugin</artifactId>
            </plugin>
        </plugins>
    </build>
</project>
不要引入 mybatis-plus-spring-boot3-starter。Boot 4 必须用 mybatis-plus-spring-boot4-starter，坐标写错会在启动时报 NoClassDefFoundError 或自动配置不生效。

5. application.yml 配置
application.yml（主配置）
yaml
spring:
  application:
    name: travel-agent
  profiles:
    active: ${SPRING_PROFILES_ACTIVE:dev}
  datasource:
    url: ${DB_URL:jdbc:postgresql://localhost:5432/travel_agent}
    username: ${DB_USERNAME:postgres}
    password: ${DB_PASSWORD:postgres}
    driver-class-name: org.postgresql.Driver
  ai:
    openai:
      api-key: ${LLM_API_KEY}
      base-url: ${LLM_BASE_URL:https://api.openai.com}
      chat:
        options:
          model: ${LLM_MODEL:gpt-4o-mini}
          temperature: 0.3
          # DashScope 兼容扩展开关：false 关闭思考模式提速
          extra-body:
            enable_thinking: ${LLM_ENABLE_THINKING:false}
    # MCP 客户端自动配置关闭：景点 MCP 由 AmapProvider 管理（启动就绪后异步预热，请求时兜底懒初始化）
    mcp:
      client:
        enabled: false
    retry:
      # LLM 调用失败重试：首次 + 1 次重试（Spring AI 默认 max-attempts=10 偏激进）
      max-attempts: 2
      backoff:
        initial-interval: 1s
        multiplier: 2
        max-interval: 10s

# 规划校验开关：false=流式生成不校验；true=JSON 结构化生成 + R1–R2 校验/兜底（R3 提示兜底，非流式内部模式）
plan:
  validation:
    enabled: ${PLAN_VALIDATION_ENABLED:false}

# 历史对话摘要：未压缩内容达到 5 对或 3500 字符时，请求前同步压缩为 ≤300 字摘要（“对”=一问一答）
history:
  summary:
    trigger-pairs: ${HISTORY_SUMMARY_TRIGGER_PAIRS:5}
    trigger-chars: ${HISTORY_SUMMARY_TRIGGER_CHARS:3500}
    max-chars: ${HISTORY_SUMMARY_MAX_CHARS:300}

# 高德 MCP Server（Streamable HTTP）：地址与 key 分开配置（key 由代码拼到请求端点，放地址里会被 SDK 丢弃）；
# 应用就绪后异步预热连接，日志即可确认连通性；AMAP_MCP_URL 可整体覆盖地址
amap:
  mcp-url: ${AMAP_MCP_URL:https://mcp.amap.com/mcp}
  key: ${AMAP_KEY:}
  # 单次初始化/调用超时（毫秒）；正常配置下初始化仅 1–2 秒，8s 足够
  timeout-ms: ${AMAP_TIMEOUT_MS:8000}

# CORS：前端开发地址（逗号分隔）
cors:
  allowed-origins: ${CORS_ALLOWED_ORIGINS:http://localhost:5173}

mybatis-plus:
  mapper-locations: classpath*:/mapper/**/*.xml
  configuration:
    map-underscore-to-camel-case: true
  global-config:
    db-config:
      id-type: auto

server:
  port: 8080
application-dev.yml（开发环境）
yaml
logging:
  level:
    com.demo.travel: DEBUG
    org.springframework.ai: DEBUG
application-prod.yml（生产环境）
yaml
logging:
  level:
    com.demo.travel: INFO
日志说明（M7）：logback-spring.xml 统一输出两路——控制台为人读格式（ISO 时间 + 级别 + 线程 + Logger + 消息，UTF-8）；文件 logs/travel-agent.log 为 ECS 结构化 JSON（Spring Boot 原生 StructuredLogEncoder，无额外依赖），按天 + 10MB 滚动、保留 7 天、总量上限 200MB，日志目录可用环境变量 LOG_DIR 覆盖。日志级别只由 application-{dev,prod}.yml 的 logging.level 控制（dev 打开 Spring AI DEBUG 打印完整请求/响应消息与 tool_calls），logback 只负责挂 Appender。业务代码统一 Lombok @Slf4j，禁止 System.out / printStackTrace。
环境变量清单（LLM_API_KEY 启动前必须设置）：
注入方式：本地开发不把 Key 写进 application.yml（默认值为空），IDEA 启动时指定 docs/local.env（勿提交/上传）；生产用 deploy/.env（Docker env_file）。

变量	用途	是否必需
LLM_API_KEY	LLM API Key	必需
LLM_BASE_URL	OpenAI 兼容接口地址	有默认值
LLM_MODEL	模型名	有默认值
LLM_ENABLE_THINKING	是否开启模型深度思考（false 提速）	有默认值（false）
PLAN_VALIDATION_ENABLED	规划是否开启结构化校验（JSON + 非流式）	有默认值（false）
CORS_ALLOWED_ORIGINS	前端开发地址（CORS 放行，逗号分隔）	有默认值（http://localhost:5173）
DB_URL / DB_USERNAME / DB_PASSWORD	PostgreSQL 连接	有默认值（仅 dev）
AMAP_KEY	高德 Key（单独配置，由代码拼入 MCP 请求端点）	有默认值（空；未配置且地址无内嵌 key 时景点回退北京骨架数据）
AMAP_MCP_URL	高德 MCP Server 地址（Streamable HTTP，不含 key）	有默认值（https://mcp.amap.com/mcp）
QWEATHER_KEY	和风天气 Key	可选（天气服务）
QWEATHER_HOST	和风天气 API Host	可选，默认 https://nd7byknhh7.re.qweatherapi.com
Key 缺失的兜底策略：@PostConstruct 中仅校验 LLM_API_KEY，缺失则启动失败并输出明确文案。AMAP_KEY / AMAP_MCP_URL 不校验：地址或 key 为空（兼容旧写法：地址内嵌非空 key 参数也算已配置）、预热/初始化失败或调用失败时，景点回退北京骨架数据，且启动日志会明确提示“跳过预热”或初始化失败原因。QWEATHER_KEY 缺失时跳过启动热门城市缓存，天气服务返回固定文案“天气服务未配置，请用户提供天气文本”；热门城市缓存加载失败同样不阻塞启动，天气服务走降级文案。

6. 数据库设计（schema.sql）
sql
DROP TABLE IF EXISTS message;
DROP TABLE IF EXISTS conversation;
DROP TABLE IF EXISTS user_account;

CREATE TABLE user_account (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    username    VARCHAR(50) NOT NULL UNIQUE,
    password    VARCHAR(255) NOT NULL,
    email       VARCHAR(100),
    enabled     BOOLEAN NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE TABLE conversation (
    id                      BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id                 BIGINT,
    title                   VARCHAR(100) NOT NULL,
    history_summary         TEXT,
    summary_upto_message_id BIGINT,
    pinned                  BOOLEAN NOT NULL DEFAULT FALSE,
    created_at              TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE TABLE message (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    conversation_id  BIGINT NOT NULL,
    role             VARCHAR(20) NOT NULL,
    content          TEXT,
    created_at       TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_conversation_user
    ON conversation (user_id);

CREATE INDEX idx_message_conversation
    ON message (conversation_id, created_at);

不使用数据库外键约束；多表操作的一致性由 Service 层 @Transactional 保证。

conversation.history_summary 存较早历史对话的滚动摘要（≤300 字）；summary_upto_message_id 记录已压缩到的消息 ID，未压缩消息 = 该 ID 之后的 user/assistant 成对消息（压缩按对截断，不拆散一问一答）。两字段均可为 NULL（新会话未压缩）。conversation.updated_at 为最后更新时间（每轮对话落库时刷新，列表排序依据）；pinned 为置顶标志。已有库升级 DDL：
sql
ALTER TABLE conversation ADD COLUMN history_summary TEXT;
ALTER TABLE conversation ADD COLUMN summary_upto_message_id BIGINT;
ALTER TABLE conversation ADD COLUMN updated_at TIMESTAMP NOT NULL DEFAULT now();
UPDATE conversation SET updated_at = created_at;
ALTER TABLE conversation ADD COLUMN pinned BOOLEAN NOT NULL DEFAULT FALSE;
会话列表排序：pinned DESC, updated_at DESC, id DESC（置顶优先，刚对话过的排最前）。修改标题 / 置顶不刷新 updated_at，只有新一轮对话落库（saveExchange）才刷新。
实体与 Mapper 规范：

java
@Data
@TableName("conversation")
public class ConversationEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String title;
    private Boolean pinned;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}

@Mapper
public interface ConversationMapper extends BaseMapper<ConversationEntity> {}
java
public interface ConversationService {
    ConversationVO create(String firstMessage);
}

@Service
public class ConversationServiceImpl
        extends ServiceImpl<ConversationMapper, ConversationEntity>
        implements ConversationService { ... }
ServiceImpl 已自动注入 baseMapper，不要手动 @Autowired Mapper。

7. 接口契约
除 POST /api/auth/login 外，所有 /api/** 接口须在请求头携带 Authorization: Bearer {token}，缺失或失效返回 HTTP 401 + {"code":"UNAUTHORIZED","message":"请先登录"}；会话与消息接口按登录用户隔离，访问他人会话按不存在处理（BAD_REQUEST「会话不存在」）。

7.1 会话管理
方法	路径	说明
POST	/api/conversations	新建会话，请求体 {"firstMessage":"..."}，落库 conversation 表
GET	/api/conversations?keyword=	列表 / 搜索，keyword 对 title 做模糊查询，走 ConversationMapper 而非内存过滤；置顶优先，再按最后更新时间倒序
PUT	/api/conversations/{id}/title	修改会话标题，请求体 {"title":"..."}（去首尾空白后不能为空，超 100 字截断）；不刷新 updated_at
PUT	/api/conversations/{id}/pinned	置顶 / 取消置顶，请求体 {"pinned":true|false}（不能为空）；不刷新 updated_at
DELETE	/api/conversations/{id}	删除会话及其全部消息（同一事务，不可恢复）；会话不存在返回 BAD_REQUEST
GET	/api/conversations/{id}/messages	历史消息，按 created_at 升序
POST	/api/chat	统一聊天入口，请求体 ChatRequest（message / conversationId / deepThinking / stream），默认返回 SSE 流；stream=false 时返回调试 JSON（ChatReply）
7.2 聊天接口契约（SSE + 调试 JSON）
所有成功响应统一包装为 {code:"OK", result:<T>, message:"success"}；SSE 为流式例外，事件体为纯 JSON 字符串。

SSE 事件（Content-Type: text/event-stream），按顺序：

event	data 示例	说明
status	{"text":"正在整理历史对话…"}	可选：历史压缩开始提示，前端以临时文案展示（同“生成中”），不落库
meta	{"intent":"plan"}	意图识别结果：plan / weather / attraction / chat
tips	{"tips":["雨伞","防滑鞋"]}	仅 plan 意图下发，Java 规则引擎生成
delta	{"text":"## 第 1 天\n..."}	正文增量（Markdown），可能多次
done	{"conversationId":1,"finishReason":"stop","elapsedMs":16820}	结束事件，含落库会话 ID 与总耗时
error	{"code":"PLAN_FAILED","message":"..."}	出错时替代 done

非 plan 意图无 tips 事件。chat 意图直接采用意图识别同一次调用生成的 reply 作为回答（不二次调用模型，reply 为空时兜底走 agent）；weather / attraction 的 delta 流为 agent（自动工具循环）回答；plan 槽位不足时 delta 为追问文案，不跑规划。

stream=false 调试模式返回 ChatReply：

json
{
  "conversationId": 1,
  "intent": "plan",
  "tips": ["雨伞", "防滑鞋"],
  "rawText": "## 第 1 天\n...",
  "elapsedMs": 16820
}

7.3 统一错误响应
json
{ "code": "PLAN_FAILED", "result": null, "message": "未找到景点，请更换城市" }
HTTP 状态码约定：400 参数错误（JSON 解析失败 / 类型不匹配）；401 未登录或 token 失效（code=UNAUTHORIZED）；417 后端未捕获异常（code=INTERNAL_ERROR）；业务失败（PLAN_FAILED，如无景点、LLM 不可用、槽位引导）以 200 + code/message 返回，前端按 message 展示；SSE 路径以 error 事件下发。

7.4 登录鉴权（登录即注册）
方法	路径	说明
POST	/api/auth/login	请求体 {"username":"...","password":"..."}；用户名不存在时自动注册（密码 PBKDF2 加盐哈希落库，不存明文；用户名 ≤50 字，密码 6–64 位）；返回 {"token":"...","userId":1,"username":"..."}；密码错误 / 账号禁用返回业务错误（200 + 错误码）
POST	/api/auth/logout	使当前 token 失效（服务端内存会话表移除）
GET	/api/auth/me	校验 token 并返回 {"userId":1,"username":"..."}；失效返回 UNAUTHORIZED
token 为登录签发的 UUID 字符串，存于服务端内存（后端重启后需重新登录）；登录接口本身不鉴权，其余 /api/** 一律经拦截器校验。同一用户重复登录会使旧令牌立即失效（单端登录），旧端下次请求返回 401。

8. 规划生成流程
text
用户消息
  → 历史组装（按 conversationId，新会话/无历史则跳过）：
      · 读 conversation.history_summary + summary_upto_message_id 之后的未压缩消息；
      · 未压缩量达到阈值（默认 5 对或 3500 字符，history.summary.trigger-pairs / trigger-chars 可配置）时，
        请求前同步调用摘要模型压缩为 ≤300 字（history.summary.max-chars）滚动摘要，
        先推送 SSE status 提示，成功后更新 history_summary / summary_upto_message_id（此时历史只剩摘要，最近对话为空）；
      · 未达阈值或压缩失败（降级）时，历史 = 摘要 + 未压缩原文；
      · 组装为提示词块（【较早对话摘要】+【最近对话】用户：…/助手：…），供下方三个调用共用。
  → 意图识别调用（历史块 + 当前消息 → LLM 结构化输出 intent / city / days / weatherText / reply）
      · intent=plan 且城市或天数缺失 → 直接返回 reply 追问（不跑规划，追问也落库）
      · intent=plan 且城市无法解析（城市搜索无结果）/ 天数越界 → 固定引导文案
  → plan 分支（Workflow，模型侧不调用工具）：
      · Java 直接调用 Provider 取数（用户已给天气文本则不查天气服务；AttractionProvider 经高德 MCP 检索真实景点，未配置/不可用时回退北京骨架数据）
      · Java 用天气 + 景点标签运行规则引擎生成 tips（固定事实）
      · Java 打包事实给模型：历史块 + 用户消息 + 天气结果 + 候选景点（含 outdoor / walkingLevel 标签）+ 用户指定景点 + tips
      · 校验关闭（默认）：模型流式输出 Markdown 正文，R2–R3 仅由 Prompt 内嵌约束（不校验）；R3 由 Prompt 要求模型在正文写出室内备选提示
      · 校验开启：模型输出 JSON（dailyPlans + rawText）→ R1–R2 校验，违反带反馈重试 1 次 → 仍违反 Java 兜底纠正 → R3 由 Java 在 routeNote 条件补提示（已含“室内”则不重复）→ 返回 rawText（非流式，SSE 单次 delta）
      · 正文（rawText）落库
  → weather / attraction 分支（Agent）：
      · 模型通过 @Tool（WeatherTools / AttractionTools）自动取数并流式回答，工具循环由 Spring AI 自动执行
      · 用户消息前拼接历史块（供多轮上下文与指代消解）
      · 回答落库
  → chat 分支（直出）：
      · 直接采用意图识别同一次调用生成的 reply 作为回答（不二次调用模型）；reply 为空时兜底走 Agent 分支
      · 回答落库
  → SSE 事件：[status] → meta → [tips] → delta* → done（conversationId / 耗时）
天气服务说明：启动时调用一次热门城市查询 GET {QWEATHER_HOST}/geo/v2/city/top（请求头 X-QW-Api-Key），内存缓存 name → {lat（2 位小数）、lon（2 位小数）、adm2、adm1、country}，key 为 name；日常预报调用 GET {QWEATHER_HOST}/weather/v1/daily/{latitude}/{longitude}（请求头 X-QW-Api-Key，不使用 JWT），查询参数 days / localTime / lang 按官方文档传入。热门城市列表实测只返回约 10 条且含区级（如海淀、浦东新区），因此缓存未命中时调用城市搜索 GET {QWEATHER_HOST}/geo/v2/city/lookup?location={城市名}&number=1&lang=zh 按需解析全国城市，解析结果写入内存缓存（输入名与解析名双 key，容量上限 200 个，超出后不缓存但仍可实时解析）；槽位城市校验与日报查询共用该解析逻辑，支持全国城市。单次超时 3 秒，失败自动重试 1 次；仍失败返回“天气服务暂不可用，请用户提供天气文本”。

景点数据说明：AmapProvider 通过高德 MCP Server（Streamable HTTP，地址来自配置 `amap.mcp-url`，默认 `https://mcp.amap.com/mcp`，可用 `AMAP_MCP_URL` 整体覆盖；鉴权 key 单独配置在 `amap.key`，由代码作为 query 参数拼到请求端点）检索真实景点：调用 MCP 工具 maps_text_search（keywords=景点，city=城市名），解析返回 pois 的 name / address / typecode，按 typecode 前缀推断字段——type：1101→公园广场、1102→风景名胜、1401→博物馆、1402→展览馆、1403→美术馆、1404→图书馆、1405→科技馆、1406→天文馆，其余→景点；outdoor：公园广场/风景名胜为室外，博物馆/展览馆/美术馆/图书馆/科技馆/天文馆及纪念馆/寺庙道观/教堂/回教寺（110204–110207）为室内，未知类型默认室外（降水规则宁可保守）；walkingLevel：名称含 山/长城 为 HIGH，含 广场/博物馆/纪念馆/美术馆/图书馆/展览馆 为 LOW，其余 MEDIUM。结果按名称去重，最多取 20 个。

MCP 客户端在应用就绪后（ApplicationReadyEvent）通过虚拟线程异步预热连接（不阻塞启动），成功打印脱敏地址与工具清单，失败打印降级提示，启动日志即可确认连通性；请求路径仍保留懒初始化兜底（Spring AI MCP 自动配置关闭，`spring.ai.mcp.client.enabled: false`）。单次初始化/调用超时 `amap.timeout-ms`（默认 8000ms，环境变量 AMAP_TIMEOUT_MS 可覆盖；正常配置下初始化仅 1–2 秒），调用失败自动重试 1 次。注意 MCP SDK 2.0.0 的 Streamable HTTP transport 内置 DEFAULT_ENDPOINT="/mcp"，发请求时用 URI.resolve 重新拼接 baseUrl，若 baseUrl 自带查询串（高德 `?key=...`）会被丢弃，服务端返回 INVALID_USER_KEY 且 SDK 一直等待响应直至超时；因此 key 不放在地址里，由 AmapProvider 初始化时把地址拆为 base（协议+主机）与 endpoint（路径+query），并将独立配置的 key 拼接到 endpoint 后传入。MCP 地址或 key 为空（兼容旧写法：地址内嵌非空 key 参数）、初始化失败或调用失败时降级返回北京骨架数据（故宫博物院、天安门广场、颐和园、天坛公园、香山公园，5 个均为室外，故宫/香山 HIGH），初始化失败后 60 秒内不再重试以免拖慢请求；MCP 正常返回但 pois 为空时返回空列表（触发“未找到景点，请更换城市”），不回退骨架。AttractionProvider 接口保持抽象，可替换其他实现。

规则引擎（Java 写死，LLM 不参与判断）：

职责一：tips 生成（触发条件 → 推荐物品）：

触发条件	推荐物品
天气含“雨 / 降雨 / 雷阵雨 / 暴雨”	雨伞、雨衣、防水鞋套
天气含“晴 / 高温 / 炎热 / 35℃以上”	防晒霜、遮阳伞、墨镜、帽子
景点标签含“山 / 登山 / 徒步 / 索道”	登山杖、能量胶、防滑鞋
景点标签含“海滨 / 海滩 / 海岛 / 沿海”	遮阳伞、防晒霜、拖鞋、防水袋
天气含“降温 / 大风 / 低温”	保暖外套、防风衣
天数 ≥ 5 或含爬山	轻便背包、水壶、常用药品
命中的物品去重后作为 tips 传给模型，Prompt 明确“以下注意事项已由系统确定，请自然融入，不要增加或删除”；返回前 Java 以规则引擎结果强制覆盖 tips，模型增删无效。

职责二：硬约束校验（作用于模型输出，只守底线，不干预时间编排）：

编号	规则	违反处理
R1	天数一致：dailyPlans 天数 == 用户天数；景点全部来自候选列表且全局去重；用户点名景点必须包含	带反馈重试 1 次；仍违反 → Java 兜底截断/补位/去重
R2	每日景点数 1–2 个（上限为常量 PLAN_MAX_ATTRACTIONS_PER_DAY，默认 2，可调）	重试；仍超出 → Java 截断至上限
R3	注释规则：降水日（天气文本含雨/雪）排了 outdoor=true 的景点时，当天提示可改选室内备选并列出候选中的室内景点（排除当天已排）；不判违规、不重排，用户/模型安排优先	tips 雨具仍由规则引擎固定生成；校验开启时 Java 仅在 routeNote 缺失提示时条件补齐（已含“室内”关键词则不追加）

说明：本期不再写死“每天 1 个景点”，由模型自由分配 1–2 个并自行安排时间；规则引擎只守 R1–R2 与 tips 生成，R3 为注释规则，不交换景点（用户/模型编排优先）。MCP 真实数据按 typecode 推断室内/室外；降级骨架数据全为室外，室内备选清单逻辑由规则引擎单测夹具覆盖。步行强度（walkingLevel）仅作为事实提供给模型参考（如避开高温天高强度安排），不做硬性约束。

9. 验收用例（逐条可测）
编号	输入 / 操作	期望
A1	杭州 3 天，天气含“小雨”	正文含 3 天安排；tips 含雨伞/雨衣；无“晴天防晒”矛盾项；降水日排室外景点时正文提示室内备选并列出室内候选（校验关闭时由 Prompt 约束；校验开启时 routeNote 含提示）
A2	三亚 2 天，晴	tips 含防晒/遮阳；景点（type 或名称）含海滨时含拖鞋/防水袋（高德类型无“海滨”标签，海滨子项由规则引擎单测夹具覆盖）
A3	黄山 1 天，晴	景点含山岳时 tips 含登山杖/能量胶（可由“香山公园”覆盖集成链路）
A4	天数 0 或 8	意图识别返回后 Java 判断越界，返回“天数需在 1–7”，不跑规划分支
A5	用户未给天气，QWEATHER_KEY 已配置	日志可见 WeatherProvider 调用（tool.getWeatherForecast 或 provider 日志）；返回真实预报或明确失败文案
A6	景点 API 返回空	返回“未找到景点，请更换城市”，不编造景点；MCP 正常返回空 pois 时直接提示（单测注入空结果验证），不回退骨架
A7	外部服务调用失败（模拟超时）	自动重试 1 次；仍失败友好提示“服务暂时不可用”
A8	前端 localhost:5173 请求后端	CORS 放行，不报跨域错误
A9	新建会话后查 conversation 表	有记录，id 与接口返回一致
A10	连续发两条消息后查 message 表	按 conversation_id 落库，role 区分 user / assistant
A11	关键词搜索会话	只返回 title 匹配的会话，走 ConversationMapper 查询
A12	mvn spring-boot:run	启动成功，无 NoClassDefFoundError，PostgreSQL 连接正常；logs/travel-agent.log 已生成，每行为 ECS 结构化 JSON（含 @timestamp / log.level / message 等字段）
A13	手动删掉 LLM_API_KEY 启动	启动失败，错误文案明确指出缺失的环境变量
A14	北京 3 天，用户天气文本注明第 2 天下雨	tips 含雨具；第 2 天排室外景点时正文含室内备选提示与室内候选清单，不强制重排；降级骨架数据全为室外时给出通用提示
A15	SSE 流式（curl -N 或前端 fetch 流）	依次收到 [status] / meta / tips / delta* / done 事件；done 携带 conversationId 与 elapsedMs，正文与库中 assistant 消息一致

A16	同一会话连续对话超过 5 对（或 3500 字符）后再发消息	压缩触发时先收到 status 事件（正在整理历史对话…），随后正常回答；查库 conversation.history_summary 已写入 ≤300 字摘要、summary_upto_message_id 指向压缩末端消息；后续提问能引用早期上下文（如“改成 5 天”）
A17	会话改名 / 置顶 / 删除 / 排序	悬停会话项出现 ⋯，修改标题后列表与顶部标题同步更新；置顶后该会话排最前并显示“置顶”标，取消置顶恢复原序；删除为红色菜单项（带垃圾桶图标），二次确认后会话与消息同时删除（查库两表均无数据），删除当前会话后回到新对话状态；在某会话中继续对话后，该会话自动回到列表顶部（updated_at 刷新）
A18	登录闭环	未登录打开页面为欢迎页（居中输入框，无左侧会话栏，右上角有“登录”按钮可主动登录）；输入消息点发送 → 弹出登录窗；首次用户名登录自动注册并签发 token，登录成功即进入首页并立即加载会话列表（不等模型回复），待发消息自动发出（左侧出现新对话）；右上角圆形头像（用户名首字），点击弹出“用户名 + 退出登录”，退出后回到欢迎页且会话清空；已登录刷新直接进入首页；换账号登录看不到他人会话；同一账号在新窗口重新登录后，旧窗口下次操作返回 401 并回到欢迎页（单端登录）；后端重启后旧 token 失效，操作时返回 401 并回到欢迎页
10. 错误处理与边界
场景	行为
未登录 / token 失效	除登录外的 /api/** 返回 HTTP 401 + {"code":"UNAUTHORIZED","message":"请先登录"}；前端清除本地 token 并切回欢迎页
用户名或密码错误	业务错误（200 + BAD_REQUEST），前端在登录窗内展示 message
天数非法	意图识别返回后 Java 判断越界，直接返回引导提示，不跑规划分支
城市无法识别	意图识别 city 经城市搜索解析无结果 → 提示确认城市名称；天气服务未就绪（缓存为空）或城市搜索接口不可用时跳过校验，规划按无天气降级
槽位缺失	意图识别 reply 追问（缺省用固定文案），追问内容落库 assistant 消息
意图识别失败	解析重试 1 次仍失败 → 兜底按 chat 分支处理（agent 直接回答）
天气 API 超时	单次 3 秒，自动重试 1 次；仍失败返回降级文案
景点数据（MCP）超时 / 空结果	单次 8 秒（AMAP_TIMEOUT_MS 可覆盖），启动就绪后异步预热连接（成功/失败均打日志），重试 1 次；仍失败降级北京骨架数据；返回为空 → 提示“未找到景点，请更换城市”
LLM 超时	流式按 HTTP 连接超时；调试模式 30 秒超时，返回 PLAN_FAILED
模型重试	仅校验开启时生效：规则校验失败最多带反馈重试 1 次（MAX_ATTEMPTS=2）；仍失败由 Java 兜底纠正
SSE 客户端断开	停止生成，本轮不落 assistant 消息
Key 缺失	@PostConstruct 仅校验 LLM_API_KEY，缺失启动失败
非流式接口未捕获异常统一返回 HTTP 417（code=INTERNAL_ERROR）；SSE 路径以 error 事件下发。

11. 扩展预留（本期不实现，但接口必须抽象）
WeatherProvider / AttractionProvider / ConversationRepository / ChatModel 均为接口注入，换供应商、换存储、换模型不改业务代码。未来可加 RAG 景点知识库、地图展示、导出 PDF；多轮记忆已实现（滚动摘要 + 未压缩原文注入，见 §8）。景点 Provider 已接入高德 MCP（Streamable HTTP），接口保持抽象可替换；天气城市解析已实现 city-lookup 全国按需解析（热门名单仅作启动预热）。本期只要求抽象到位，不实现。

12. 里程碑（严格按序，每阶段手动验收）
里程碑	内容	验收门槛
M1	Maven 骨架 + PostgreSQL 连接 + ConversationMapper 跑通一次 insert/select + ConversationServiceImpl 可注入调用	mvn spring-boot:run 启动成功；查库有数据；不引入 Spring AI
M2	WeatherProvider（热门城市缓存 + 经纬度日报）/ AttractionProvider（写死北京 5 景点骨架）接口 + 实现 + 单测	mvn test 通过；Provider 能拿到真实数据或 mock 数据
M3	引入 Spring AI 2.0.0，定义 @Tool（天气 + 骨架景点），标准 Function Calling 跑通 /api/chat	日志可见 Tool 入参出参；模型按需调用
M4	规则引擎（tips 生成 + 硬约束校验 R1–R2 与兜底 + R3 室内备选注释）+ PlanOrchestratorService（Java 直调 Provider 取数、事实打包、模型出方案、校验开关）+ 统一聊天入口（意图识别 + plan/agent 分支 + SSE）+ 会话/消息落库	A1、A2、A3、A6、A9、A10、A14、A15 手动跑通
M5	REST 接口全量 + CORS + 统一错误（含 417）+ 外部调用重试降级	A4、A7、A8、A11 通过；Postman 可跑
M6	Vue 3 前端（左右 1:9、会话栏、SSE 流式消费、Markdown 正文 + tips 面板、会话 ⋯ 菜单改名/置顶）	npm run dev 可用；跨域正常；rawText 按 Markdown 渲染，tips 展示为标签，深度思考开关可切换；A17 通过
M7	Lombok + Logback 结构化日志 + A1–A14 全量验收	输出验收结果表，未通过项逐条修复
M8	登录鉴权（登录即注册 + Bearer token + 会话按用户隔离）+ 前端欢迎页 / 登录窗 / 头像菜单 / 会话栏按登录态显隐	A18 通过
M1 的硬性要求：只做“空项目能启动 + 连上 PostgreSQL + 一个 Mapper 跑通 CRUD”，先不要引入 Spring AI。等数据库层稳了再加 AI 依赖，避免版本问题、依赖冲突、数据库配置三件事搅在一起。

13. 前端最小要求
登录与欢迎页：未携带有效登录态时整页为欢迎页——屏幕中央标题「今天想去哪？」+ 输入框，无左侧会话栏；输入首条消息点发送时校验登录，未登录弹出登录窗（登录即注册，提示“首次登录将自动创建账号”），登录成功后该消息自动发出并进入首页正常对话界面（左侧会话栏，该消息即新对话）。已登录（本地 token 经 /api/auth/me 校验通过）刷新后直接进入首页。右上角固定圆形头像（用户名首字），点击弹出小菜单：用户名 + 红色“退出登录”，退出后清空会话回到欢迎页。所有请求携带 Authorization: Bearer token，401 统一清除登录态回到欢迎页。

左右 1:9 布局，CSS Flexbox 即可。

左侧：新建对话 按钮、搜索输入框、会话列表。会话项悬停显示 ⋯ 菜单（修改标题 / 置顶 / 取消置顶 / 红色删除），菜单弹层与搜索框同款圆角、字号与标题一致；删除带垃圾桶图标与二次确认，级联删除会话与消息。置顶会话带"置顶"小标并排在最前，时间显示最后更新时间；列表按置顶优先 + 最近更新倒序，刚对话过的会话自动回到顶部。新建时调 POST /api/conversations，切换时调 GET /api/conversations/{id}/messages。

右侧：消息列表 + 输入框。发送消息调 POST /api/chat（SSE 流式消费 status/meta/tips/delta/done/error，status 作为“生成中”临时文案展示，首个 delta 后清除），流式渲染正文，等待时显示 loading。所有非流式接口返回统一包装 {code, result, message}，前端 api 层取 result 渲染，错误时展示 message。

规划结果直接渲染 rawText（Markdown，标题/表格/列表），tips 以标签面板展示（来自 tips 事件）；深度思考开关对应请求体 deepThinking。

初始化命令：npm create vite@latest frontend -- --template vue，然后 npm install element-plus axios。

跨域开发期由后端 CorsConfig 放行 http://localhost:5173。


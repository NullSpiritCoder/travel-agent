# 项目硬性约束
- 前后端分离。后端 Spring Boot 4.0.x + Java 21 + Spring AI 2.0.x + MyBatis-Plus-spring-boot4-starter。
- 目录必须包含 pom.xml、application.yml、mapper、entity、service/impl。
- Service 接口 XxxService，实现 XxxServiceImpl，Mapper 接口 XxxMapper。
- 禁止 Thymeleaf / JSP / 服务端模板。前端独立 frontend/，Vue 3 + Vite。
- 所有 Key 从环境变量读取，禁止硬编码。
- 工具方法用 @Tool + @ToolParam，返回小 record，日志必须打工具入参出参。
- 规则引擎用 Java 写，LLM 只做语言组织，不做条件判断。
- 详细需求见 docs/requirements.md。

# 代码规范
- 类、字段、方法必须写中文 Javadoc；record 用 @param 逐项说明组件，VO 不暴露密码等敏感字段。
- Service 层写操作（含多表组合写）必须在实现方法上标注 @Transactional；启动类保留 @EnableTransactionManagement。
- 日志统一使用 Lombok @Slf4j，禁止 System.out / printStackTrace。
- 禁止魔法值：角色、错误码、标题长度等使用常量或枚举。
- 接口与实现分离：Controller 只做参数校验与响应包装，业务逻辑放 Service。
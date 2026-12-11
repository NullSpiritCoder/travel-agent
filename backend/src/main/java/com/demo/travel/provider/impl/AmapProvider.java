package com.demo.travel.provider.impl;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.demo.travel.provider.AttractionProvider;
import com.demo.travel.provider.model.Attraction;
import com.demo.travel.provider.model.WalkingLevel;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 景点数据提供者：通过高德 MCP Server（Streamable HTTP）检索真实景点。
 * <p>
 * MCP 地址来自配置 {@code amap.mcp-url}，鉴权 key 单独配置在 {@code amap.key}（请求时由代码作为
 * query 参数拼接，因为 MCP SDK 重新 resolve 端点时会丢弃 baseUrl 自带查询串）；应用就绪后通过
 * ApplicationReadyEvent 异步预热连接（不阻塞启动，成功/失败均打日志）。地址或 key 为空、初始化失败
 * 或调用失败（重试 1 次仍失败）时，降级为北京骨架数据；MCP 正常返回但结果为空时返回空列表（不回退骨架）。
 */
@Slf4j
@Component
public class AmapProvider implements AttractionProvider {

    /** 骨架降级支持的城市。 */
    private static final String BEIJING = "北京";

    /** 骨架北京景点数据（均标注室外/步行强度，供规则引擎使用）。 */
    private static final List<Attraction> BEIJING_ATTRACTIONS = List.of(
            new Attraction("故宫博物院", "历史古迹", "北京市东城区景山前街4号", true, WalkingLevel.HIGH),
            new Attraction("天安门广场", "城市地标", "北京市东城区东长安街", true, WalkingLevel.LOW),
            new Attraction("颐和园", "园林", "北京市海淀区新建宫门路19号", true, WalkingLevel.MEDIUM),
            new Attraction("天坛公园", "历史古迹", "北京市东城区天坛东里甲1号", true, WalkingLevel.MEDIUM),
            new Attraction("香山公园", "山岳", "北京市海淀区买卖街40号", true, WalkingLevel.HIGH));

    /** 高德 MCP 文字检索工具名。 */
    private static final String TOOL_TEXT_SEARCH = "maps_text_search";

    /** 配置仅含主机时的默认 MCP 路径（对齐 SDK 的 DEFAULT_ENDPOINT）。 */
    private static final String DEFAULT_MCP_PATH = "/mcp";

    /** 文字检索关键词。 */
    private static final String SEARCH_KEYWORDS = "景点";

    /** 每次最多返回的景点数。 */
    private static final int MAX_ATTRACTIONS = 20;

    /** MCP 初始化失败后的冷却时间（毫秒），避免每次请求都为不可用服务等待超时。 */
    private static final long INIT_RETRY_COOLDOWN_MS = 60_000L;

    /** 地址中的 key 参数匹配（值为空视为未配置）。 */
    private static final Pattern KEY_PATTERN = Pattern.compile("key=([^&]*)");

    /** 未知类型兜底标签。 */
    private static final String DEFAULT_TYPE = "景点";

    /** typecode 前 4 位 → 类型标签。 */
    private static final Map<String, String> TYPE_LABELS = Map.of(
            "1101", "公园广场", "1102", "风景名胜",
            "1401", "博物馆", "1402", "展览馆", "1403", "美术馆",
            "1404", "图书馆", "1405", "科技馆", "1406", "天文馆");

    /** 室内景点 typecode 前缀（科教文化类 + 纪念馆/宗教场所）。 */
    private static final List<String> INDOOR_PREFIXES = List.of(
            "1401", "1402", "1403", "1404", "1405", "1406",
            "110204", "110205", "110206", "110207");

    /** 高步行强度关键词（匹配景点名称）。 */
    private static final String[] HIGH_WALK_WORDS = {"山", "长城", "登山"};

    /** 低步行强度关键词（匹配景点名称）。 */
    private static final String[] LOW_WALK_WORDS = {"广场", "博物馆", "纪念馆", "美术馆", "图书馆", "展览馆"};

    /** 高德 MCP Server 地址（日志需脱敏；兼容旧写法：地址内嵌 key 参数时不重复拼接）。 */
    @Value("${amap.mcp-url:}")
    private String mcpUrl;

    /** 高德 MCP Key：请求时作为 query 参数拼接（高德 MCP 鉴权方式）。 */
    @Value("${amap.key:}")
    private String amapKey;

    /** 单次 MCP 初始化/调用超时（毫秒）；正常配置下初始化仅 1–2 秒。 */
    @Value("${amap.timeout-ms:8000}")
    private long timeoutMs;

    /** 懒初始化的 MCP 同步客户端。 */
    private volatile McpSyncClient mcpClient;

    /** 上次初始化失败时间戳（0 表示未失败）。 */
    private volatile long initFailedAt;

    /**
     * 查询城市景点：优先走高德 MCP，不可用时降级北京骨架数据。
     *
     * @param city 城市名称
     * @return 景点列表；城市无数据时返回空列表
     */
    @Override
    public List<Attraction> listByCity(String city) {
        log.info("景点查询 入参: city={}", city);
        long startedAt = System.currentTimeMillis();
        List<Attraction> result;
        if (!mcpConfigured()) {
            log.info("景点 MCP 未配置（地址或 key 为空），使用北京骨架数据");
            result = skeleton(city);
        } else {
            List<Attraction> parsed = callSearchWithRetry(city);
            if (parsed == null) {
                log.warn("景点 MCP 不可用，降级北京骨架数据: city={}", city);
                result = skeleton(city);
            } else {
                result = parsed;
            }
        }
        log.info("景点查询 出参: city={}, count={}, elapsed={}ms",
                city, result.size(), System.currentTimeMillis() - startedAt);
        return result;
    }

    /**
     * 判断 MCP 是否已配置：地址非空，且独立 key 非空或地址内嵌 key（兼容旧写法）非空。
     *
     * @return true 表示可尝试连接
     */
    private boolean mcpConfigured() {
        if (!StringUtils.hasText(mcpUrl)) {
            return false;
        }
        if (StringUtils.hasText(amapKey)) {
            return true;
        }
        Matcher matcher = KEY_PATTERN.matcher(mcpUrl);
        return matcher.find() && StringUtils.hasText(matcher.group(1));
    }

    /**
     * 调用高德文字检索，失败重试 1 次。
     *
     * @param city 城市名称
     * @return 景点列表；成功解析返回列表（可能为空），失败返回 null
     */
    private List<Attraction> callSearchWithRetry(String city) {
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                McpSyncClient client = ensureClient();
                if (client == null) {
                    return null;
                }
                Map<String, Object> args = Map.of("keywords", SEARCH_KEYWORDS, "city", city);
                McpSchema.CallToolResult toolResult =
                        client.callTool(new McpSchema.CallToolRequest(TOOL_TEXT_SEARCH, args));
                if (toolResult == null || Boolean.TRUE.equals(toolResult.isError())) {
                    log.warn("景点 MCP 工具返回错误: attempt={}, result={}", attempt, toolResult);
                    continue;
                }
                String text = toolResult.content().stream()
                        .filter(McpSchema.TextContent.class::isInstance)
                        .map(content -> ((McpSchema.TextContent) content).text())
                        .findFirst()
                        .orElse(null);
                List<Attraction> attractions = parsePois(text);
                if (attractions == null) {
                    log.warn("景点 MCP 返回内容不可解析: attempt={}, text={}", attempt, text);
                    continue;
                }
                return attractions;
            } catch (Exception e) {
                log.warn("景点 MCP 调用异常: attempt={}, error={}", attempt, e.getMessage());
            }
        }
        return null;
    }

    /**
     * 懒初始化 MCP 客户端（双重检查 + 失败冷却；启动预热与请求兜底共用）。
     * <p>
     * MCP SDK 2.0.0 的 Streamable HTTP transport 内置 DEFAULT_ENDPOINT="/mcp"，发请求时用 URI.resolve
     * 重新拼接 baseUri，若 baseUri 自带查询串（如高德的 ?key=...）会被丢弃，服务端返回
     * INVALID_USER_KEY 且 SDK 一直等待响应直至超时。因此这里把地址拆成 base（协议+主机）
     * 与 endpoint（路径+查询串）分别传入，key 由 {@link #buildEndpoint} 统一拼接。
     *
     * @return 已初始化的客户端；初始化失败返回 null
     */
    private McpSyncClient ensureClient() {
        McpSyncClient client = mcpClient;
        if (client != null && client.isInitialized()) {
            return client;
        }
        if (System.currentTimeMillis() - initFailedAt < INIT_RETRY_COOLDOWN_MS) {
            return null;
        }
        synchronized (this) {
            if (mcpClient != null && mcpClient.isInitialized()) {
                return mcpClient;
            }
            try {
                URI uri = URI.create(mcpUrl);
                String base = uri.getScheme() + "://" + uri.getRawAuthority();
                String path = StringUtils.hasText(uri.getRawPath()) ? uri.getRawPath() : DEFAULT_MCP_PATH;
                String endpoint = buildEndpoint(path, uri.getRawQuery());
                HttpClientStreamableHttpTransport transport = HttpClientStreamableHttpTransport.builder(base)
                        .endpoint(endpoint)
                        .connectTimeout(Duration.ofMillis(timeoutMs))
                        .build();
                McpSyncClient created = McpClient.sync(transport)
                        .initializationTimeout(Duration.ofMillis(timeoutMs))
                        .requestTimeout(Duration.ofMillis(timeoutMs))
                        .build();
                created.initialize();
                McpSchema.ListToolsResult tools = created.listTools();
                log.info("景点 MCP 初始化成功: 地址={}, 工具={}", maskKey(mcpUrl),
                        tools.tools().stream().map(McpSchema.Tool::name).toList());
                mcpClient = created;
                initFailedAt = 0L;
            } catch (Exception e) {
                initFailedAt = System.currentTimeMillis();
                log.warn("景点 MCP 初始化失败: 地址={}, error={}", maskKey(mcpUrl), e.getMessage());
                return null;
            }
            return mcpClient;
        }
    }

    /**
     * 拼装 endpoint（路径 + 查询串）：独立配置的 key 作为 query 参数追加；地址已内嵌 key 参数时不重复追加。
     *
     * @param path  地址路径
     * @param query 地址原有查询串（可为 null）
     * @return endpoint 字符串
     */
    private String buildEndpoint(String path, String query) {
        boolean hasKeyParam = query != null && KEY_PATTERN.matcher(query).find();
        if (StringUtils.hasText(amapKey) && !hasKeyParam) {
            query = query == null ? "key=" + amapKey : query + "&key=" + amapKey;
        }
        return query == null ? path : path + "?" + query;
    }

    /**
     * 应用就绪后异步预热 MCP 连接：不阻塞启动、外部服务不可用也不影响启动；
     * 成功打印脱敏地址与工具清单，失败打印降级提示，启动日志即可确认连通性。
     */
    @EventListener(ApplicationReadyEvent.class)
    void warmUpOnStartup() {
        if (!mcpConfigured()) {
            log.info("景点 MCP 未配置（地址或 key 为空），跳过预热，景点数据走北京骨架降级");
            return;
        }
        Thread.ofVirtual().name("amap-mcp-warmup").start(this::ensureClient);
    }

    /**
     * 解析高德文字检索返回的文本内容。
     *
     * @param text MCP 返回的文本（高德查询结果 JSON）
     * @return 景点列表；非 JSON 或缺少 pois 字段返回 null（视为调用失败），合法 JSON 无景点返回空列表
     */
    static List<Attraction> parsePois(String text) {
        if (!StringUtils.hasText(text)) {
            return null;
        }
        JSONObject root;
        try {
            root = JSON.parseObject(text);
        } catch (Exception e) {
            return null;
        }
        if (root == null || !root.containsKey("pois")) {
            return null;
        }
        JSONArray pois = root.getJSONArray("pois");
        if (pois == null || pois.isEmpty()) {
            return List.of();
        }
        Map<String, Attraction> deduped = new LinkedHashMap<>();
        for (int i = 0; i < pois.size() && deduped.size() < MAX_ATTRACTIONS; i++) {
            JSONObject poi = pois.getJSONObject(i);
            if (poi == null) {
                continue;
            }
            String name = poi.getString("name");
            if (!StringUtils.hasText(name)) {
                continue;
            }
            String typecode = poi.getString("typecode");
            deduped.putIfAbsent(name.trim(), new Attraction(
                    name.trim(), typeLabel(typecode), poi.getString("address"),
                    isOutdoor(typecode), walkingLevel(name)));
        }
        return List.copyOf(deduped.values());
    }

    /**
     * typecode 前 4 位映射类型标签。
     *
     * @param typecode 高德 POI 类型码
     * @return 类型标签；未知返回“景点”
     */
    private static String typeLabel(String typecode) {
        if (typecode == null || typecode.length() < 4) {
            return DEFAULT_TYPE;
        }
        return TYPE_LABELS.getOrDefault(typecode.substring(0, 4), DEFAULT_TYPE);
    }

    /**
     * 按 typecode 推断是否室外；未知类型默认室外（降水规则宁可保守）。
     *
     * @param typecode 高德 POI 类型码
     * @return true 表示室外
     */
    private static boolean isOutdoor(String typecode) {
        if (typecode == null) {
            return true;
        }
        return INDOOR_PREFIXES.stream().noneMatch(typecode::startsWith);
    }

    /**
     * 按景点名称推断步行强度：含山/长城为 HIGH，含广场/场馆类为 LOW，其余 MEDIUM。
     *
     * @param name 景点名称
     * @return 步行强度
     */
    private static WalkingLevel walkingLevel(String name) {
        if (containsAny(name, HIGH_WALK_WORDS)) {
            return WalkingLevel.HIGH;
        }
        if (containsAny(name, LOW_WALK_WORDS)) {
            return WalkingLevel.LOW;
        }
        return WalkingLevel.MEDIUM;
    }

    /**
     * 判断文本是否包含任一关键词。
     *
     * @param text  文本
     * @param words 关键词
     * @return true 表示命中
     */
    private static boolean containsAny(String text, String[] words) {
        for (String word : words) {
            if (text.contains(word)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 骨架降级数据：仅北京有数据。
     *
     * @param city 城市名称
     * @return 景点列表
     */
    private static List<Attraction> skeleton(String city) {
        return BEIJING.equals(city) ? BEIJING_ATTRACTIONS : List.of();
    }

    /**
     * 日志脱敏：隐藏 URL 中的 key 参数。
     *
     * @param url MCP 地址
     * @return 脱敏后的地址
     */
    static String maskKey(String url) {
        return url == null ? null : url.replaceAll("key=[^&]*", "key=***");
    }

    /**
     * 应用关闭时释放 MCP 客户端。
     */
    @PreDestroy
    void close() {
        if (mcpClient != null) {
            try {
                mcpClient.closeGracefully();
            } catch (Exception e) {
                log.warn("景点 MCP 客户端关闭异常: {}", e.getMessage());
            }
        }
    }
}

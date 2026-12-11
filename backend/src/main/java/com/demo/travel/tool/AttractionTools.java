package com.demo.travel.tool;

import com.demo.travel.provider.AttractionProvider;
import com.demo.travel.provider.model.Attraction;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 景点工具：供模型查询候选景点（数据来自高德 MCP，未配置或不可用时回退北京骨架数据）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AttractionTools {

    /** 景点数据提供者。 */
    private final AttractionProvider attractionProvider;

    /**
     * 查询城市候选景点列表；无数据时返回提示。
     *
     * @param city 城市名称
     * @return 工具结果（含无数据提示）
     */
    @Tool(name = "searchAttractions", description = "查询城市的候选景点列表（数据来自高德地图，主流城市均可）")
    public AttractionToolResult searchAttractions(
            @ToolParam(description = "城市名称，例如：北京") String city) {
        log.info("tool.searchAttractions 入参: city={}", city);
        List<Attraction> attractions = attractionProvider.listByCity(city);
        String note = attractions.isEmpty() ? "未找到景点，请更换城市" : null;
        AttractionToolResult result = new AttractionToolResult(city, attractions, note);
        log.info("tool.searchAttractions 出参: {}", result);
        return result;
    }

    /**
     * 景点工具返回结果。
     *
     * @param city       城市名称
     * @param attractions 候选景点（可能为空）
     * @param note       附加提示（无数据时非空）
     */
    public record AttractionToolResult(String city, List<Attraction> attractions, String note) {
    }
}

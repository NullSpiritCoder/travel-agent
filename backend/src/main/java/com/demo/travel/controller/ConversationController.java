package com.demo.travel.controller;

import com.demo.travel.common.ApiResponse;
import com.demo.travel.common.ErrorCode;
import com.demo.travel.common.PlanException;
import com.demo.travel.config.AuthInterceptor;
import com.demo.travel.dto.CreateConversationRequest;
import com.demo.travel.dto.PinConversationRequest;
import com.demo.travel.dto.RenameConversationRequest;
import com.demo.travel.service.ConversationService;
import com.demo.travel.service.MessageService;
import com.demo.travel.vo.ConversationVO;
import com.demo.travel.vo.MessageVO;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 会话管理接口：新建、列表/关键词搜索、修改标题、置顶、删除、历史消息；均按登录用户隔离。
 */
@Slf4j
@RestController
@RequestMapping("/api/conversations")
@RequiredArgsConstructor
public class ConversationController {

    /** 会话业务。 */
    private final ConversationService conversationService;

    /** 消息业务。 */
    private final MessageService messageService;

    /**
     * 新建会话，标题由首条消息截断生成。
     *
     * @param request     创建请求
     * @param httpRequest HTTP 请求（取拦截器写入的当前用户）
     * @return 统一包装的新建会话信息
     */
    @PostMapping
    public ApiResponse<ConversationVO> create(@RequestBody CreateConversationRequest request,
                                              HttpServletRequest httpRequest) {
        Long userId = currentUserId(httpRequest);
        String firstMessage = request == null ? null : request.firstMessage();
        log.info("创建会话 入参: userId={}, firstMessage={}", userId, firstMessage);
        ConversationVO conversation = conversationService.create(userId, firstMessage);
        log.info("创建会话 出参: id={}, title={}", conversation.id(), conversation.title());
        return ApiResponse.success(conversation);
    }

    /**
     * 会话列表 / 标题关键词搜索：置顶优先，再按最后更新时间倒序。
     *
     * @param keyword     标题关键词（可为空，空时返回全部）
     * @param httpRequest HTTP 请求（取拦截器写入的当前用户）
     * @return 统一包装的会话列表
     */
    @GetMapping
    public ApiResponse<List<ConversationVO>> list(@RequestParam(required = false) String keyword,
                                                  HttpServletRequest httpRequest) {
        Long userId = currentUserId(httpRequest);
        List<ConversationVO> conversations = conversationService.listConversations(userId, keyword);
        log.info("会话列表 入参: userId={}, keyword={}, 出参: {} 条", userId, keyword, conversations.size());
        return ApiResponse.success(conversations);
    }

    /**
     * 修改会话标题。
     *
     * @param id          会话 ID
     * @param request     标题请求
     * @param httpRequest HTTP 请求（取拦截器写入的当前用户）
     * @return 统一包装的更新后会话信息
     */
    @PutMapping("/{id}/title")
    public ApiResponse<ConversationVO> rename(@PathVariable Long id,
                                              @RequestBody RenameConversationRequest request,
                                              HttpServletRequest httpRequest) {
        Long userId = currentUserId(httpRequest);
        String title = request == null ? null : request.title();
        log.info("修改会话标题 入参: userId={}, id={}, title={}", userId, id, title);
        ConversationVO conversation = conversationService.rename(userId, id, title);
        log.info("修改会话标题 出参: id={}, title={}", conversation.id(), conversation.title());
        return ApiResponse.success(conversation);
    }

    /**
     * 会话置顶 / 取消置顶。
     *
     * @param id          会话 ID
     * @param request     置顶请求
     * @param httpRequest HTTP 请求（取拦截器写入的当前用户）
     * @return 统一包装的更新后会话信息
     */
    @PutMapping("/{id}/pinned")
    public ApiResponse<ConversationVO> updatePinned(@PathVariable Long id,
                                                    @RequestBody PinConversationRequest request,
                                                    HttpServletRequest httpRequest) {
        Long userId = currentUserId(httpRequest);
        Boolean pinned = request == null ? null : request.pinned();
        if (pinned == null) {
            throw new PlanException(ErrorCode.BAD_REQUEST, "pinned 不能为空");
        }
        log.info("会话置顶 入参: userId={}, id={}, pinned={}", userId, id, pinned);
        ConversationVO conversation = conversationService.updatePinned(userId, id, pinned);
        log.info("会话置顶 出参: id={}, pinned={}", conversation.id(), conversation.pinned());
        return ApiResponse.success(conversation);
    }

    /**
     * 删除会话及其全部消息（不可恢复）。
     *
     * @param id          会话 ID
     * @param httpRequest HTTP 请求（取拦截器写入的当前用户）
     * @return 统一包装的空结果
     */
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id, HttpServletRequest httpRequest) {
        Long userId = currentUserId(httpRequest);
        log.info("删除会话 入参: userId={}, id={}", userId, id);
        conversationService.delete(userId, id);
        log.info("删除会话 出参: id={} 已删除", id);
        return ApiResponse.success(null);
    }

    /**
     * 查询会话历史消息，按创建时间升序。
     *
     * @param id          会话 ID
     * @param httpRequest HTTP 请求（取拦截器写入的当前用户）
     * @return 统一包装的消息列表
     */
    @GetMapping("/{id}/messages")
    public ApiResponse<List<MessageVO>> messages(@PathVariable Long id, HttpServletRequest httpRequest) {
        Long userId = currentUserId(httpRequest);
        conversationService.assertOwned(userId, id);
        List<MessageVO> messages = messageService.listByConversationId(id);
        log.info("会话消息 入参: userId={}, conversationId={}, 出参: {} 条", userId, id, messages.size());
        return ApiResponse.success(messages);
    }

    /**
     * 从请求属性中取出拦截器写入的当前登录用户 ID。
     *
     * @param httpRequest HTTP 请求
     * @return 用户 ID
     */
    private Long currentUserId(HttpServletRequest httpRequest) {
        return (Long) httpRequest.getAttribute(AuthInterceptor.ATTR_USER_ID);
    }
}

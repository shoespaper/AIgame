package com.gameneko.aigame.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameneko.aigame.application.PlayerSpace;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import com.gameneko.aigame.application.AccountService;
import com.gameneko.aigame.application.AccountService.Identity;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 在读取模型配置前校验会话，匿名访问只放行指定的账号操作和健康检查。 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
final class PlayerSessionFilter extends OncePerRequestFilter {
    static final String OWNER = "aigame.owner";
    private static final String HEADER = "X-AIgame-Player";
    private static final Set<String> PUBLIC = Set.of("/api/account/login", "/api/account/register");
    private final ObjectProvider<AccountService> accounts;
    private final PlayerSpace players;
    private final ObjectMapper mapper;

    /** 仅共享模式装配账号服务。
     * @param players 实例模式
     * @param mapper 会话状态序列化器
     * @param accounts 当前实例的账号服务提供器
     */
    PlayerSessionFilter(PlayerSpace players, ObjectMapper mapper, ObjectProvider<AccountService> accounts) {
        this.players = players;
        this.mapper = mapper;
        this.accounts = accounts;
    }

    /** 从服务端会话识别玩家，拒绝账号已切换的旧页面。
     * @param request 浏览器请求
     * @param response 响应
     * @param chain 后续业务过滤器
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        boolean get = "GET".equals(request.getMethod());
        boolean probe = "/actuator/health".equals(path) && "127.0.0.1".equals(request.getRemoteAddr());
        boolean sessionRoute = "/api/session".equals(path);
        if ((!players.shared() && !sessionRoute) || (get && ("/api/health".equals(path) || probe))) {
            chain.doFilter(request, response);
            return;
        }
        response.setHeader("Cache-Control", "no-store");
        if ("POST".equals(request.getMethod()) && PUBLIC.contains(path) && "account".equals(request.getHeader(HEADER))) {
            chain.doFilter(request, response);
            return;
        }
        HttpSession session = request.getSession(false);
        Identity identity = null;
        if (players.shared() && session != null && session.getAttribute(OWNER) instanceof Identity saved) {
            try {
                if (accounts.getObject().valid(saved)) identity = saved;
                else session.invalidate();
            } catch (DataAccessException unavailable) {
                response.setStatus(503);
                return;
            }
        }
        if (sessionRoute && get) {
            response.setContentType("application/json");
            mapper.writeValue(response.getOutputStream(), Map.of("shared", players.shared(),
                    "player", identity == null ? "" : identity.id().toString(),
                    "username", identity == null ? "" : identity.username()));
            return;
        }
        if (identity == null) {
            response.setStatus(401);
            return;
        }
        UUID owner = identity.id();
        boolean image = get && (path.matches("/api/image-libraries/[^/]+/assets/[^/]+/image")
                || path.matches("/api/games/[^/]+/scene-background/jobs/[^/]+/preview"));
        if (!owner.toString().equals(request.getHeader(HEADER))
                && !(image && ("player=" + owner).equals(request.getQueryString()))) {
            response.setHeader("X-AIgame-Session", "mismatch");
            response.setStatus(403);
            return;
        }
        if (sessionRoute) {
            if ("DELETE".equals(request.getMethod())) {
                session.invalidate();
                response.setStatus(204);
            } else response.setStatus(405);
            return;
        }
        try (PlayerSpace.AutoCloseableScope ignored = PlayerSpace.enter(owner)) {
            chain.doFilter(request, response);
        }
    }
}

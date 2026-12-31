package com.gameneko.aigame.api;

import com.gameneko.aigame.application.NarrativeRuntimeSettingsService;
import com.gameneko.aigame.application.NarrativeRuntimeSettingsService.Settings;
import com.gameneko.aigame.application.GameRequestException;
import com.gameneko.aigame.application.ModelSettingsScope;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/** 在业务请求入口冻结模型配置，未配置时仍允许读取回执和执行无需模型的操作。 */
@Component
final class ModelSettingsFilter extends OncePerRequestFilter {
    private final NarrativeRuntimeSettingsService service;

    /** 绑定本地设置。
     * @param service 当前文字模型配置
     */
    ModelSettingsFilter(NarrativeRuntimeSettingsService service) { this.service = service; }

    /** 跳过静态资源、只读查询和独立的设置操作。
     * @param request 当前 HTTP 请求
     */
    @Override protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !path.startsWith("/api/") || path.startsWith("/api/account/")
                || path.startsWith("/api/settings/") || "GET".equals(request.getMethod());
    }

    /** 将快照限定在本次业务请求内。
     * @param request 当前请求
     * @param response 当前响应
     * @param chain 后续过滤器及控制器
     */
    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Settings snapshot;
        try { snapshot = service.read(); }
        catch (GameRequestException unavailable) { snapshot = new Settings(false, List.of(), null, null, null, false); }
        try (ModelSettingsScope ignored = new ModelSettingsScope(snapshot)) {
            chain.doFilter(request, response);
        }
    }
}

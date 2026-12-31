package com.gameneko.aigame.api;

import com.gameneko.aigame.application.AccountService;
import com.gameneko.aigame.application.AccountService.Identity;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.SessionAttribute;

/** 共享服务的用户名账号入口。 */
@RestController
@RequestMapping("/api/account")
@ConditionalOnProperty(name = "aigame.mode", havingValue = "SHARED")
public final class AccountController {
    private final AccountService accounts;

    /** 注入账号服务。@param accounts 负责校验和持久化的服务 */
    public AccountController(AccountService accounts) { this.accounts = accounts; }

    /** 按操作读取必要字段，其他字段允许为空。
     * @param username 注册或登录用户名
     * @param password 登录密码或本次新密码
     * @param confirmation 新密码确认值
     * @param current 修改密码所需的现用密码
     * @param accepted 是否同意使用说明
     */
    public record Form(String username, String password, String confirmation, String current, boolean accepted) {
        /** 禁止调试输出包含登录凭据。 */
        @Override public String toString() { return "AccountForm"; }
    }

    /** 注册成功即可登录。@param form 注册资料 */
    @PostMapping("/register")
    public void register(@RequestBody Form form) {
        accounts.register(form.username(), form.password(), form.confirmation(), form.accepted());
    }

    /** 登录后重新建立会话，避免复用之前的会话标识。
     * @param form 用户名与密码
     * @param request 浏览器登录请求
     */
    @PostMapping("/login")
    public void login(@RequestBody Form form, HttpServletRequest request) {
        Identity identity = accounts.login(form.username(), form.password());
        HttpSession previous = request.getSession(false);
        if (previous != null) previous.invalidate();
        request.getSession(true).setAttribute(PlayerSessionFilter.OWNER, identity);
    }

    /** 修改已登录账号的密码。
     * @param identity 经会话过滤器验证的当前用户
     * @param form 旧密码与新密码
     * @param session 修改后须退出的当前会话
     */
    @PostMapping("/password")
    public void password(@SessionAttribute(PlayerSessionFilter.OWNER) Identity identity, @RequestBody Form form,
                         HttpSession session) {
        accounts.change(identity, form.current(), form.password(), form.confirmation());
        session.invalidate();
    }
}

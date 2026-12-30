package com.gameneko.aigame.api;

import com.gameneko.aigame.application.NarrativeRuntimeSettingsService;
import com.gameneko.aigame.application.NarrativeRuntimeSettingsService.Provider;
import com.gameneko.aigame.application.NarrativeRuntimeSettingsService.Settings;
import com.gameneko.aigame.narrative.RuntimeNarrativeProvider;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** 文字服务目录和独立检测入口，始终返回脱敏数据。 */
@RestController
@RequestMapping("/api/settings/narrative")
public final class NarrativeSettingsController {
    private final NarrativeRuntimeSettingsService settings;
    private final RuntimeNarrativeProvider runtime;

    /** 装配配置及真实调用入口。
     * @param settings 本地目录
     * @param runtime 检测及发现入口
     */
    public NarrativeSettingsController(NarrativeRuntimeSettingsService settings, RuntimeNarrativeProvider runtime) {
        this.settings = settings;
        this.runtime = runtime;
    }

    /** 获取脱敏的文字配置。 */
    @GetMapping public Settings get() { return settings.read().masked(); }

    /** 生成未保存服务商的稳定标识。 */
    @PostMapping("/id") public UUID newId() { return UUID.randomUUID(); }

    /** 原子保存目录和用途。
     * @param request 当前页面编辑的配置
     */
    @PutMapping public Settings put(@RequestBody Settings request) { return settings.write(request); }

    /** 拉取目录，不自动启用模型。
     * @param provider 当前服务表单
     */
    @PostMapping("/models") public List<String> models(@RequestBody Provider provider) {
        return runtime.discover(provider);
    }

    /** 检查请求。
     * @param provider 待检测服务
     * @param modelId 目标模型标识
     */
    public record Check(Provider provider, String modelId) {}

    /** 检查选中模型的结构化回复。
     * @param request 本次临时检测配置
     */
    @PostMapping("/check") public void check(@RequestBody Check request) {
        runtime.check(request.provider(), request.modelId());
    }
}

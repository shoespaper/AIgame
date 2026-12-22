package com.gameneko.aigame.api;

import com.gameneko.aigame.application.ImageGenerationClient.Picture;
import com.gameneko.aigame.application.ImageGenerationOptions;
import com.gameneko.aigame.application.ImageModelSettings;
import com.gameneko.aigame.application.SceneBackgroundService;
import com.gameneko.aigame.application.SceneBackgroundService.Asset;
import com.gameneko.aigame.application.SceneBackgroundService.Binding;
import com.gameneko.aigame.application.SceneBackgroundService.Generate;
import com.gameneko.aigame.application.SceneBackgroundService.Job;
import com.gameneko.aigame.application.SceneBackgroundService.Library;
import com.gameneko.aigame.application.SceneBackgroundService.Selection;
import com.gameneko.aigame.application.SceneBackgroundService.View;
import com.gameneko.aigame.content.WorldBookCatalog;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** 为生图模型设置和引擎中立的场景背景提供 HTTP 接口。 */
@RestController
@RequestMapping("/api")
public final class SceneBackgroundController {
    private static final String SCENE = "/games/{gameId}/scene-background";
    private final SceneBackgroundService backgrounds;
    private final ImageModelSettings settings;
    private final WorldBookCatalog worlds;

    /** 注入背景服务与生图模型设置。
     * @param backgrounds 场景、素材和生图任务服务
     * @param settings 生图模型设置服务
     * @param worlds 提供素材所属世界名称的世界书目录
     */
    public SceneBackgroundController(SceneBackgroundService backgrounds, ImageModelSettings settings, WorldBookCatalog worlds) {
        this.backgrounds = backgrounds;
        this.settings = settings;
        this.worlds = worlds;
    }

    /** 返回公开的生图模型设置及密钥配置状态。 */
    @GetMapping("/settings/image")
    public ImageModelSettings.View settings() { return settings.read().view(); }

    /** 保存生图模型设置。 @param change 玩家提交的模型配置 */
    @PutMapping("/settings/image")
    public ImageModelSettings.View configure(@RequestBody ImageModelSettings.Change change) { return settings.save(change); }

    /** 返回所选模型的高级参数选项与推荐值。
     * @param protocol 所选生图协议
     * @param model 可选的模型或接入点标识
     */
    @GetMapping("/settings/image/parameters")
    public ImageGenerationOptions.Profile parameters(@RequestParam ImageModelSettings.Protocol protocol,
                                                     @RequestParam(required = false) String model) {
        return ImageGenerationOptions.profile(protocol, model);
    }

    /** 列出各世界书已保存的图片素材，不按存档或剧情时段筛选。 */
    @GetMapping("/image-libraries")
    public List<Library> libraries() { return backgrounds.libraries(worlds.available()); }

    /** 获取素材库中已登记的原图。
     * @param libraryId 素材库标识
     * @param id 素材标识
     */
    @GetMapping("/image-libraries/{libraryId}/assets/{id}/image")
    public ResponseEntity<byte[]> libraryImage(@PathVariable UUID libraryId, @PathVariable UUID id) {
        return picture(backgrounds.libraryImage(libraryId, id), CacheControl.maxAge(1, TimeUnit.DAYS).cachePrivate());
    }

    /** 返回当前场景和素材库。 @param gameId 游戏存档标识 */
    @GetMapping(SCENE)
    public View view(@PathVariable String gameId) { return backgrounds.view(gameId); }

    /** 修改当前场景的类型或图片。
     * @param gameId 游戏存档标识
     * @param selection 玩家选择的类型与图片
     */
    @PutMapping(SCENE)
    public View select(@PathVariable String gameId, @RequestBody Selection selection) { return backgrounds.select(gameId, selection); }

    /** 启动一个生图任务。
     * @param gameId 游戏存档标识
     * @param request 已确认的绘图描述及去重标识
     */
    @PostMapping(SCENE + "/jobs")
    public Job generate(@PathVariable String gameId, @RequestBody Generate request) { return backgrounds.start(gameId, request); }

    /** 查询任务状态。 @param gameId 任务所属存档 @param id 生图任务标识 */
    @GetMapping(SCENE + "/jobs/{id}")
    public Job job(@PathVariable String gameId, @PathVariable UUID id) { return backgrounds.job(gameId, id); }

    /** 返回任务预览图片。 @param gameId 任务所属存档 @param id 生图任务标识 */
    @GetMapping(SCENE + "/jobs/{id}/preview")
    public ResponseEntity<byte[]> preview(@PathVariable String gameId, @PathVariable UUID id) {
        return picture(backgrounds.preview(gameId, id), CacheControl.noStore());
    }

    /** 保存并绑定生成图片。
     * @param gameId 任务所属存档
     * @param id 生图任务标识
     * @param binding 素材名称与绑定类型
     */
    @PutMapping(SCENE + "/jobs/{id}/asset")
    public Asset save(@PathVariable String gameId, @PathVariable UUID id, @RequestBody Binding binding) {
        return backgrounds.save(gameId, id, binding);
    }

    /** 修改素材类型或默认项。
     * @param gameId 使用该世界书的存档
     * @param id 素材标识
     * @param binding 玩家选择的名称、类型及默认项
     */
    @PutMapping(SCENE + "/assets/{id}")
    public Asset rebind(@PathVariable String gameId, @PathVariable UUID id, @RequestBody Binding binding) {
        return backgrounds.rebind(gameId, id, binding);
    }

    /** 返回本地素材图片。 @param gameId 使用该世界书的存档 @param id 素材标识 */
    @GetMapping(SCENE + "/assets/{id}/image")
    public ResponseEntity<byte[]> image(@PathVariable String gameId, @PathVariable UUID id) {
        return picture(backgrounds.image(gameId, id), CacheControl.maxAge(1, TimeUnit.DAYS).cachePrivate());
    }

    /** 以文件实际媒体类型返回已验证的图片。
     * @param picture 本地已验证的图片
     * @param cache 缓存策略
     */
    private static ResponseEntity<byte[]> picture(Picture picture, CacheControl cache) {
        return ResponseEntity.ok().header("X-Content-Type-Options", "nosniff").cacheControl(cache)
                .contentType(MediaType.parseMediaType(picture.mediaType())).body(picture.bytes());
    }
}

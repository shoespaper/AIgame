package com.gameneko.aigame.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameneko.aigame.application.ImageGenerationClient.Picture;
import com.gameneko.aigame.application.ImageModelSettings.Config;
import com.gameneko.aigame.application.port.GamePersistenceException;
import com.gameneko.aigame.application.port.GameRepository;
import com.gameneko.aigame.content.WorldBook;
import com.gameneko.aigame.narrative.SceneTypes;
import com.gameneko.aigame.narrative.NarrativeSnapshot.SceneHint;
import com.gameneko.aigame.engine.GameInstance;
import com.gameneko.aigame.engine.WorldState;
import com.gameneko.aigame.narrative.SceneDescription;
import com.gameneko.aigame.logging.DiagnosticLog;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** 管理每局场景、玩家触发的生图任务和按来源库引用的背景素材。 */
@Service
public final class SceneBackgroundService {
    private static final int MAX_SCENE_HINTS = 24;
    private static final int MAX_ACTIVE_JOBS = 3;
    private static final int MASK_PIXELS = 720 * 405;
    private static final int MAX_MASK_SEEDS = 128;
    /** 同库默认项缺失时按最早保存时间选择，时间相同则按稳定标识区分。 */
    private static final Comparator<Asset> SAVED_ORDER = Comparator
            .comparing(Asset::createdAt, Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(Asset::id);
    private final GameRepository games;
    private final ImageModelSettings settings;
    private final ImageGenerationClient client;
    private final ObjectMapper mapper;
    private final Path root;
    private final Set<Path> active = new HashSet<>();
    @Autowired
    private PlayerSpace players = PlayerSpace.local();

    /** 在发起操作的线程解析当前玩家的存储位置。 */
    private Path root() { return players.path(root, "scene-backgrounds"); }

    /** 注入游戏读取端口及生图和文件存储依赖。
     * @param games 读取权威游戏的端口
     * @param settings 独立生图设置
     * @param client 图片模型调用入口
     * @param mapper 本地元数据序列化器
     * @param root 图片、场景和任务数据目录
     */
    public SceneBackgroundService(GameRepository games, ImageModelSettings settings, ImageGenerationClient client,
                                  ObjectMapper mapper, @Value("${aigame.image.assets-directory:./data/scene-backgrounds}") String root) {
        this.games = games;
        this.settings = settings;
        this.client = client;
        this.mapper = mapper;
        this.root = Path.of(root).toAbsolutePath().normalize();
    }

    /** 同步终轮叙述的场景数据。旧修订的描写不能覆盖较新的场景。
     * @param instance 终轮叙述对应的游戏实例
     * @param description GM 可选的场景提议
     */
    public synchronized void observe(GameInstance<?> instance, SceneDescription description) {
        GameInstance<?> saved = games.load(instance.gameId()).orElse(instance);
        if (saved.revision() != instance.revision()) return;
        Scene previous = current(instance);
        if (description == null) return;
        boolean fresh = previous.gmType() == null;
        if (!fresh && !description.changed()) return;
        if (!fresh && previous.placeId().equals(description.revisitId())) return;
        Map<UUID, Scene> history = fresh ? previous.history() : archive(previous);
        Scene known = description.revisitId() == null ? null : history.get(description.revisitId());
        UUID context = fresh ? previous.id() : UUID.randomUUID();
        Scene next = known != null && sameLocation(known, instance)
                ? known.visit(context, history)
                : new Scene(context, previous.location(), previous.region(), description.type(), description.description(),
                        fresh ? previous.selectedType() : null, fresh ? previous.assetId() : null,
                        fresh ? previous.appliedPeriod() : null, description.skyVisible(), description.enclosed(),
                        fresh ? previous.manual() : null, fresh ? previous.placeId() : UUID.randomUUID(), history);
        write(scenePath(instance.gameId()), next);
    }

    /** 保存非嵌套的画面快照，使重访可恢复玩家选图。
     * @param scene 即将离开的画面
     */
    private static Map<UUID, Scene> archive(Scene scene) {
        Map<UUID, Scene> history = new LinkedHashMap<>(scene.history());
        history.remove(scene.placeId());
        if (scene.gmType() != null || scene.selectedType() != null || scene.assetId() != null || scene.manual() != null) {
            history.put(scene.placeId(), scene.visit(scene.id(), Map.of()));
        }
        if (history.size() > MAX_SCENE_HINTS) history.remove(history.keySet().iterator().next());
        return history;
    }

    /** 只向 GM 提供最近的画面引用，展示数据异常不阻断结算。
     * @param instance 当前叙事依据的权威游戏实例
     */
    public synchronized Map<UUID, SceneHint> knownScenes(GameInstance<?> instance) {
        String gameId = instance.gameId();
        Map<UUID, SceneHint> hints = new LinkedHashMap<>();
        try {
            Scene scene = read(scenePath(gameId), Scene.class);
            if (scene != null) {
                boolean currentLocation = sameLocation(scene, instance);
                for (Scene item : archive(scene).values()) {
                    String text = Objects.toString(item.description(), "");
                    int length = Math.min(text.codePointCount(0, text.length()), 32);
                    hints.put(item.placeId(), new SceneHint(item.location(), item.region(), typeOf(item),
                            text.substring(0, text.offsetByCodePoints(0, length)), currentLocation && item.placeId().equals(scene.placeId())));
                }
            }
        } catch (GamePersistenceException exception) {
            DiagnosticLog.sceneDisplayWriteFailed(gameId, exception);
        }
        return hints;
    }

    /** 读取场景、匹配结果和世界书的可用素材。
     * @param gameId 当前游戏存档标识
     */
    public synchronized View view(String gameId) {
        GameInstance<?> game = game(gameId);
        Scene scene = current(game);
        UUID libraryId = key(game.worldId());
        Index index = index(libraryId);
        String type = typeOf(scene);
        List<Asset> assets = availableAssets(libraryId, index);
        Period period = displayPeriod(scene, game.worldState());
        Match match = resolveBackground(scene, libraryId, index, assets, period);
        String description = "为视觉小说绘制可反复使用的宽幅环境背景。仅表现空间、材质、固定陈设与环境光。"
                + (scene.description() == null ? "" : scene.description().replaceFirst("[。！？.!?]+$", "") + "。")
                + "空景，无人物、生物、可移动道具、剧情线索、事件痕迹或文字。";
        Config config = settings.read();
        return new View(scene.id(), type, description, match.asset(), assets, index.defaults(), SceneTypes.LABELS, period,
                config.view().keyConfigured(), scene.skyVisible(), libraryId, match.libraryId(), scene.manual() != null, scene.placeId());
    }

    /** 纠正当前场景的视觉类型或手动应用已有素材。
     * @param gameId 当前游戏标识
     * @param update 当前场景标识、可空的人工类型和素材标识
     */
    public synchronized View select(String gameId, Selection update) {
        GameInstance<?> game = game(gameId);
        Scene scene = requireCurrent(game, update.sceneContextId());
        String type = update.sceneType() == null ? scene.selectedType() : requireType(update.sceneType());
        AssetRef manual = update.manual();
        if (manual != null) {
            if (manual.libraryId() == null || manual.assetId() == null || update.sceneType() != null) {
                throw GameRequestException.invalid("选择背景时请同时提供来源库和素材标识，不要同时修改场景类型。");
            }
            requireAsset(index(manual.libraryId()), manual.assetId());
            if (!Files.isRegularFile(assetFile(manual.libraryId(), manual.assetId()))) throw missing("背景图片已不存在。");
        }
        write(scenePath(gameId), new Scene(scene.id(), scene.location(), scene.region(), scene.gmType(),
                scene.description(), type, null, null, scene.skyVisible(), scene.enclosed(), manual, scene.placeId(), scene.history()));
        return view(gameId);
    }

    /** 按客户端请求 ID 去重后启动一个独立的生图任务。
     * @param gameId 任务所属游戏标识
     * @param request 玩家确认的场景、描述和请求 ID
     */
    public synchronized Job start(String gameId, Generate request) {
        GameInstance<?> game = game(gameId);
        if (request.requestId() == null) throw GameRequestException.invalid("缺少生图请求标识。");
        Path path = jobPath(gameId, request.requestId());
        Period period = periodOrBase(request.period());
        Job previous = read(path, Job.class);
        if (previous != null) {
            if (!Objects.equals(previous.sceneContextId(), request.sceneContextId())
                    || periodOrBase(previous.period()) != period
                    || previous.requestSky() != request.requestSky()
                    || !Objects.equals(previous.prompt(), request.prompt() == null ? null : request.prompt().strip())) {
                throw GameRequestException.invalid("这个生图请求标识已用于另一条请求。");
            }
            return job(gameId, request.requestId());
        }
        Scene origin = requireCurrent(game, request.sceneContextId());
        if (origin.enclosed() && period != Period.BASE) {
            throw GameRequestException.invalid("封闭场景使用通用底图，请刷新场景后再生成。");
        }
        UUID libraryId = key(game.worldId());
        Index index = index(libraryId);
        List<Asset> assets = availableAssets(libraryId, index);
        Asset existing = request.period() == null
                ? resolveBackground(origin, libraryId, index, assets, displayPeriod(origin, game.worldState())).asset()
                : matchType(origin, index, assets, period, SceneTypes.UNKNOWN.equals(typeOf(origin)));
        if (existing != null) {
            throw GameRequestException.invalid("当前场景已有可用背景。");
        }
        String prompt = requireText(request.prompt(), 2000, "绘图描述");
        Config config = settings.read();
        if (!config.view().keyConfigured()) throw GameRequestException.invalid("请先在设置中配置生图模型的 API Key。");
        players.requireModelBase(config.baseUrl());
        if (active.size() >= MAX_ACTIVE_JOBS) throw GameRequestException.invalid("当前生图任务较多，请稍后再试。");
        Config taskConfig = request.requestSky() ? config.withTransparentSky() : config;
        Job created = new Job(request.requestId(), game.worldId(), request.sceneContextId(), typeOf(origin),
                origin.location(), origin.region(), origin.placeId(), period, prompt, request.requestSky(), State.GENERATING, null, null, 0, 0, 0);
        write(path, created);
        active.add(path);
        String requestId = MDC.get("requestId");
        Thread.startVirtualThread(PlayerSpace.capture(() -> {
            if (requestId != null) MDC.put("requestId", requestId);
            MDC.put("gameId", gameId);
            try {
                DiagnosticLog.withAsyncModelCalls(() -> generate(path, created, taskConfig));
            } finally {
                MDC.clear();
            }
        }));
        return created;
    }

    /** 查询生图任务；服务器重启中断的任务不会重复调用模型。
     * @param gameId 任务所属游戏标识
     * @param id 客户端生图请求标识
     */
    public synchronized Job job(String gameId, UUID id) {
        Path path = jobPath(gameId, id);
        Job job = read(path, Job.class);
        if (job == null) throw missing("找不到该生图任务。");
        if (job.state() == State.GENERATING && !active.contains(path)) {
            return job.finish(State.FAILED, "生图任务已中断，请重新生成。", null, 0, 0, 0);
        }
        return job;
    }

    /** 读取已完成但尚未确认的图片。
     * @param gameId 任务所属游戏标识
     * @param id 生图任务标识
     */
    public synchronized Picture preview(String gameId, UUID id) {
        Job job = job(gameId, id);
        if (job.state() != State.READY) throw missing("预览图片尚未生成。");
        return picture(pendingFile(jobPath(gameId, id)), job.mediaType(), job.width(), job.height());
    }

    /** 将预览图片提交至发起世界的素材库，并且仅在原场景中应用。
     * @param gameId 发起任务的游戏标识
     * @param id 生图任务标识
     * @param binding 玩家选择的名称和绑定类型
     */
    public synchronized Asset save(String gameId, UUID id, Binding binding) {
        GameInstance<?> game = game(gameId);
        Job job = job(gameId, id);
        if (!game.worldId().equals(job.worldId()) || (job.state() != State.READY && job.state() != State.SAVED)) {
            throw missing("找不到可保存的生图结果。");
        }
        UUID libraryId = key(job.worldId());
        Index index = index(libraryId);
        UUID assetId = key(gameId + "/" + id);
        if (job.state() == State.SAVED) return requireAsset(index, assetId);
        Asset saved = index.assets().stream().filter(item -> item.id().equals(assetId)).findFirst().orElse(null);
        if (saved == null) {
            String type = requireType(binding.sceneType());
            String name = requireText(binding.name(), 100, "素材名称");
            Picture picture = picture(pendingFile(jobPath(gameId, id)), job.mediaType(), job.width(), job.height());
            Period period = binding.period() == null ? periodOrBase(job.period()) : binding.period();
            saved = new Asset(assetId, type, name, picture.mediaType(), picture.width(), picture.height(), Instant.now(),
                    job.location(), job.region(), job.placeId(), period, validateSkyMask(binding.skyMask(), picture));
            List<Asset> assets = new ArrayList<>(index.assets());
            assets.add(saved);
            Map<String, UUID> defaults = new LinkedHashMap<>(index.defaults());
            if (!SceneTypes.UNKNOWN.equals(type)) {
                if (binding.makeDefault()) defaults.put(defaultKey(type, period), assetId);
                else defaults.putIfAbsent(defaultKey(type, period), assetId);
            }
            storeBytes(assetFile(libraryId, assetId), picture.bytes());
            write(indexPath(libraryId), new Index(assets, defaults));
        }
        Scene scene = current(game);
        Period currentPeriod = displayPeriod(scene, game.worldState());
        if (scene.id().equals(job.sceneContextId()) && !assetId.equals(scene.assetId())
                && fitsPeriod(saved, currentPeriod)) {
            write(scenePath(gameId), new Scene(scene.id(), scene.location(), scene.region(), scene.gmType(),
                    scene.description(), saved.sceneType(), assetId, currentPeriod, scene.skyVisible(), scene.enclosed(), null, scene.placeId(), scene.history()));
        }
        Path path = jobPath(gameId, id);
        write(path, job.finish(State.SAVED, null, job.mediaType(), job.width(), job.height(), job.transparentPixels()));
        try {
            Files.deleteIfExists(pendingFile(path));
        } catch (IOException exception) {
            DiagnosticLog.sceneDisplayWriteFailed(gameId, exception);
        }
        return saved;
    }

    /** 更新素材的绑定和默认项，单次写入类型索引。
     * @param gameId 用于确定素材所属世界书的存档
     * @param id 稳定素材标识
     * @param binding 玩家指定的名称、类型和默认项
     */
    public synchronized Asset rebind(String gameId, UUID id, Binding binding) {
        GameInstance<?> game = game(gameId);
        UUID libraryId = key(game.worldId());
        Index index = index(libraryId);
        Asset original = requireAsset(index, id);
        String type = requireType(binding.sceneType());
        Period period = binding.period() == null ? periodOrBase(original.period()) : binding.period();
        Picture originalPicture = binding.skyMask() != null && binding.skyMask().mode() == SkyMode.ALPHA
                ? picture(assetFile(libraryId, id), original.mediaType(), original.width(), original.height()) : null;
        Asset updated = new Asset(id, type, requireText(binding.name(), 100, "素材名称"),
                original.mediaType(), original.width(), original.height(), original.createdAt(), original.location(),
                original.region(), original.placeId(), period, validateSkyMask(binding.skyMask(), originalPicture));
        List<Asset> assets = index.assets().stream().map(asset -> asset.id().equals(id) ? updated : asset).toList();
        Map<String, UUID> defaults = new LinkedHashMap<>(index.defaults());
        String oldKey = defaultKey(original.sceneType(), periodOrBase(original.period()));
        String key = defaultKey(type, period);
        if (!oldKey.equals(key) && defaults.remove(oldKey, id)) {
            assets.stream().filter(asset -> defaultKey(asset.sceneType(), periodOrBase(asset.period())).equals(oldKey)).min(SAVED_ORDER)
                    .ifPresent(asset -> defaults.put(oldKey, asset.id()));
        }
        if (!SceneTypes.UNKNOWN.equals(type)) {
            if (binding.makeDefault()) defaults.put(key, id);
            else defaults.putIfAbsent(key, id);
        }
        write(indexPath(libraryId), new Index(assets, defaults));
        Scene current = current(game);
        if (id.equals(current.assetId()) && !type.equals(typeOf(current))) {
            write(scenePath(gameId), new Scene(current.id(), current.location(), current.region(), current.gmType(),
                    current.description(), type, id, current.appliedPeriod(), current.skyVisible(), current.enclosed(),
                    current.manual(), current.placeId(), current.history()));
        }
        return updated;
    }

    /** 按已有素材索引列出所有非空库。世界书删除后仍可按库标识查看已保存的图片。
     * @param worlds 当前世界书目录，仅用于补充显示名称
     */
    public synchronized List<Library> libraries(List<WorldBook> worlds) {
        Path directory = root().resolve("worlds");
        if (Files.notExists(directory)) return List.of();
        Map<UUID, String> names = new LinkedHashMap<>();
        for (WorldBook world : worlds) names.put(key(world.id()), world.definition().nameHint());
        List<Library> libraries = new ArrayList<>();
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory)) {
            for (Path entry : entries) {
                if (!Files.isRegularFile(entry.resolve("index.json"))) continue;
                UUID libraryId;
                try {
                    libraryId = UUID.fromString(entry.getFileName().toString());
                } catch (IllegalArgumentException ignored) {
                    continue;
                }
                Index index = index(libraryId);
                List<Asset> assets = availableAssets(libraryId, index);
                if (!assets.isEmpty()) {
                    libraries.add(new Library(libraryId, names.get(libraryId), SceneTypes.LABELS, assets));
                }
            }
        } catch (IOException exception) {
            throw storage("list", exception);
        }
        return libraries;
    }

    /** 校验素材归属后读取原图，无需打开存档或创建场景。
     * @param libraryId 世界书对应的素材库标识
     * @param id 库内已登记的素材标识
     */
    public synchronized Picture libraryImage(UUID libraryId, UUID id) {
        Asset asset = requireAsset(index(libraryId), id);
        return picture(assetFile(libraryId, id), asset.mediaType(), asset.width(), asset.height());
    }

    /** 执行一次上游调用并落盘任务结果。
     * @param path 当前任务的元数据文件
     * @param job 正在生成的任务
     * @param config 提交时使用的模型配置
     */
    private void generate(Path path, Job job, Config config) {
        try {
            Picture picture = client.generate(config, job.prompt());
            storeBytes(pendingFile(path), picture.bytes());
            int count = job.requestSky() ? transparentPixels(picture) : 0;
            publishJob(path, job.finish(State.READY, null, picture.mediaType(), picture.width(), picture.height(), count));
        } catch (ImageGenerationClient.Failure failure) {
            publishJob(path, job.finish(State.FAILED, failure.getMessage(), null, 0, 0, 0));
        } catch (GamePersistenceException failure) {
            DiagnosticLog.sceneDisplayWriteFailed(null, failure);
        } finally {
            synchronized (this) { active.remove(path); }
        }
    }

    /** 发布任务状态，避免轮询在 Windows 上同时持有待替换的元数据文件。
     * @param path 任务元数据路径
     * @param result 本轮确认的任务状态
     */
    private synchronized void publishJob(Path path, Job result) { write(path, result); }

    /** 获取当前地点的场景，权威地点变化时创建新的标识。
     * @param game 当前已确认的游戏实例
     */
    private Scene current(GameInstance<?> game) {
        Path file = scenePath(game.gameId());
        Scene scene = read(file, Scene.class);
        String location = game.worldState().location();
        String region = game.worldState().currentRegion();
        if (scene != null && sameLocation(scene, game)) return scene;
        Scene next = new Scene(UUID.randomUUID(), location, region, null, null, null, null, null, false, false, null, UUID.randomUUID(),
                scene == null ? Map.of() : archive(scene));
        write(file, next);
        return next;
    }

    /** 确认客户端仍在指定场景。
     * @param game 当前权威游戏实例
     * @param id 客户端所见的场景标识
     */
    private Scene requireCurrent(GameInstance<?> game, UUID id) {
        Scene scene = current(game);
        if (!scene.id().equals(id)) throw new GameRequestException(GameRequestException.Code.REVISION_MISMATCH, "场景已切换，请刷新背景面板。");
        return scene;
    }

    /** 返回优先采用玩家选择的类型。
     * @param scene 用于匹配素材的当前场景
     */
    private static String typeOf(Scene scene) { return scene.selectedType() == null ? Objects.toString(scene.gmType(), SceneTypes.UNKNOWN) : scene.selectedType(); }

    /** 读取索引中有本地图片的素材。
     * @param libraryId 当前素材库标识
     * @param index 当前世界书的素材索引
     */
    private List<Asset> availableAssets(UUID libraryId, Index index) {
        return index.assets().stream().filter(asset -> Files.isRegularFile(assetFile(libraryId, asset.id()))).toList();
    }

    /** 优先使用本场景手选图，再查本世界，缺图时才跨库按精确类型和时段查找。
     * @param scene 当前场景及玩家选图
     * @param libraryId 本局世界书的素材库标识
     * @param index 本库索引
     * @param assets 本库仍可读取的图片清单
     * @param period 当前画面时段，封闭场景为通用底图
     */
    private Match resolveBackground(Scene scene, UUID libraryId, Index index, List<Asset> assets, Period period) {
        AssetRef manual = scene.manual();
        if (manual != null) {
            List<Asset> source = manual.libraryId().equals(libraryId) ? assets : index(manual.libraryId()).assets();
            Asset selected = source.stream().filter(asset -> asset.id().equals(manual.assetId())).findFirst().orElse(null);
            if (selected != null && Files.isRegularFile(assetFile(manual.libraryId(), selected.id()))) {
                return new Match(manual.libraryId(), selected);
            }
        }
        Asset local = matchBackground(scene, index, assets, period);
        String type = typeOf(scene);
        if (local != null || SceneTypes.UNKNOWN.equals(type)) return new Match(libraryId, local);
        return libraries(List.of()).stream().filter(library -> !library.id().equals(libraryId))
                .flatMap(library -> library.assets().stream()
                        .filter(asset -> type.equals(asset.sceneType()) && fitsPeriod(asset, period))
                        .map(asset -> new Match(library.id(), asset)))
                .min(Comparator.comparing((Match candidate) -> periodOrBase(candidate.asset().period()) != period)
                        .thenComparing(candidate -> candidate.asset().createdAt(), Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(Match::libraryId).thenComparing(candidate -> candidate.asset().id()))
                .orElse(new Match(libraryId, null));
    }

    /** 按玩家选择、同地点时段图和通用图、同类型时段图和通用图匹配背景。
     * @param scene 当前场景
     * @param index 当前世界书的素材索引
     * @param available 具有本地图片的素材
     * @param period 当前剧情对应的画面时段
     */
    private static Asset matchBackground(Scene scene, Index index, List<Asset> available, Period period) {
        Asset selected = available.stream().filter(asset -> asset.id().equals(scene.assetId())).findFirst().orElse(null);
        // 在玩家应用通用图的时段尊重其选择，其他时段仍优先匹配同地点差分。
        if (selected != null && fitsPeriod(selected, period)
                && (selected.period() == period || scene.appliedPeriod() == period)) return selected;
        Asset local = matchType(scene, index, available, period, true);
        if (local != null) return local;
        if (selected != null && periodOrBase(selected.period()) == Period.BASE) return selected;
        local = matchType(scene, index, available, Period.BASE, true);
        if (local != null) return local;
        Asset typed = matchType(scene, index, available, period, false);
        return typed != null ? typed : matchType(scene, index, available, Period.BASE, false);
    }

    /** 在指定时段查找同类型素材，优先使用该集合内的默认项。
     * @param scene 当前场景
     * @param index 当前世界书的素材索引
     * @param available 具有本地图片的素材
     * @param period 要精确匹配的画面时段
     * @param localOnly 是否限定到同一地点和区域
     */
    private static Asset matchType(Scene scene, Index index, List<Asset> available, Period period, boolean localOnly) {
        String type = typeOf(scene);
        if (!localOnly && SceneTypes.UNKNOWN.equals(type)) return null;
        UUID defaultId = index.defaults().get(defaultKey(type, period));
        return available.stream().filter(asset -> asset.sceneType().equals(type)
                && periodOrBase(asset.period()) == period
                && (!localOnly || scene.placeId().equals(asset.placeId())))
                .min(Comparator.comparing((Asset asset) -> !asset.id().equals(defaultId)).thenComparing(SAVED_ORDER))
                .orElse(null);
    }

    /** 封闭场景固定复用通用底图，其他场景按权威世界时间选择画面时段。
     * @param scene 当前画面的展示信息
     * @param world 已确认的世界状态
     */
    private static Period displayPeriod(Scene scene, WorldState world) {
        if (scene.enclosed()) return Period.BASE;
        if (world.period() != null) return world.period() == WorldState.Period.EVENING ? Period.NIGHT : Period.DAY;
        return switch (Objects.toString(world.time(), "").strip()) {
            case "黎明", "清晨", "拂晓" -> Period.DAWN;
            case "黄昏", "傍晚", "日落" -> Period.DUSK;
            case "夜晚", "晚上", "夜间", "深夜", "午夜" -> Period.NIGHT;
            default -> Period.DAY;
        };
    }

    /** 为空缺的素材或任务时段提供通用底图值。 @param period 可空画面时段 */
    private static Period periodOrBase(Period period) { return period == null ? Period.BASE : period; }

    /** 判断素材当前是否可用于场景。 @param asset 素材 @param period 当前剧情对应的画面时段 */
    private static boolean fitsPeriod(Asset asset, Period period) {
        return periodOrBase(asset.period()) == Period.BASE || asset.period() == period;
    }

    /** 将默认素材按类型和时段分开索引。 @param type 类型 ID @param period 画面时段 */
    private static String defaultKey(String type, Period period) { return period == Period.BASE ? type : type + ":" + period.name(); }

    /** 校验天空素材的透明方式和点选坐标。
     * @param mask 可空遮罩，空值表示直接复用原图
     * @param source 原图，只有透明模式要求提供
     */
    private static SkyMask validateSkyMask(SkyMask mask, Picture source) {
        if (mask == null) return null;
        if (mask.mode() == SkyMode.ALPHA) {
            if (transparentPixels(source) == 0) throw GameRequestException.invalid("原图没有透明区域，请使用点选天空。");
            return new SkyMask(SkyMode.ALPHA, null, null);
        }
        if (mask.mode() != SkyMode.COLOR || mask.tolerance() == null || mask.tolerance() < 0 || mask.tolerance() > 100
                || mask.seeds() == null || mask.seeds().isEmpty() || mask.seeds().size() > MAX_MASK_SEEDS
                || mask.seeds().stream().anyMatch(seed -> seed == null || seed < 0 || seed >= MASK_PIXELS)) {
            throw GameRequestException.invalid("天空选区无效，请重新点选。");
        }
        return new SkyMask(SkyMode.COLOR, mask.tolerance(), mask.seeds().stream().distinct().toList());
    }

    /** 统计原图中含半透明在内的非完全不透明像素。 @param source 原图文件的图片数据 */
    private static int transparentPixels(Picture source) {
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(source.bytes()));
            if (image == null || !image.getColorModel().hasAlpha()) return 0;
            int count = 0;
            int[] row = new int[image.getWidth()];
            for (int y = 0; y < image.getHeight(); y++) {
                image.getRGB(0, y, row.length, 1, row, 0, row.length);
                for (int pixel : row) {
                    if ((pixel >>> 24) < 255) count++;
                }
            }
            return count;
        } catch (IOException exception) {
            throw storage("read_alpha", exception);
        }
    }

    /** 核对已有展示场景所属地点。 @param scene 场景数据 @param game 当前权威实例 */
    private static boolean sameLocation(Scene scene, GameInstance<?> game) {
        return Objects.equals(scene.location(), game.worldState().location())
                && Objects.equals(scene.region(), game.worldState().currentRegion());
    }

    /** 按游戏标识读取权威实例。
     * @param id 游戏标识
     */
    private GameInstance<?> game(String id) {
        return games.load(id).orElseThrow(() -> new GameRequestException(GameRequestException.Code.SAVE_NOT_FOUND, "找不到这份游戏存档。"));
    }

    /** 从索引获取属于该世界书的素材。
     * @param index 当前世界书的素材索引
     * @param id 素材标识
     */
    private static Asset requireAsset(Index index, UUID id) {
        return index.assets().stream().filter(asset -> asset.id().equals(id)).findFirst()
                .orElseThrow(() -> missing("找不到这张场景背景。"));
    }

    /** 按库标识读取索引，缺失时返回空索引。
     * @param libraryId 素材库标识
     */
    private Index index(UUID libraryId) {
        return Objects.requireNonNullElseGet(read(indexPath(libraryId), Index.class),
                () -> new Index(List.of(), Map.of()));
    }

    /** 校验玩家指定的稳定场景类型。
     * @param type 待校验类型 ID
     */
    private static String requireType(String type) {
        if (type == null || !SceneTypes.LABELS.containsKey(type)) throw GameRequestException.invalid("请从场景目录选择类型。");
        return type;
    }

    /** 校验并整理表单文本。
     * @param text 可空的原始表单文本
     * @param limit 允许的最大字符长度
     * @param field 面向玩家的字段名
     */
    private static String requireText(String text, int limit, String field) {
        if (text == null || text.isBlank() || text.strip().length() > limit) throw GameRequestException.invalid(field + "需填写，最多 " + limit + " 个字符。");
        return text.strip();
    }

    /** 创建缺失资源的统一错误。
     * @param message 玩家可读提示
     */
    private static GameRequestException missing(String message) {
        return new GameRequestException(GameRequestException.Code.CONTENT_NOT_FOUND, message);
    }

    /** 将世界书、存档或任务标识转换为稳定的文件名。
     * @param id 原始业务标识
     */
    private static UUID key(String id) { return UUID.nameUUIDFromBytes(id.getBytes(StandardCharsets.UTF_8)); }

    /** 返回场景元数据路径。 @param id 游戏标识 */
    private Path scenePath(String id) { return root().resolve("games").resolve(key(id) + ".json"); }
    /** 返回生图任务的元数据路径。 @param id 游戏标识 @param task 生图请求标识 */
    private Path jobPath(String id, UUID task) { return root().resolve("jobs").resolve(key(id).toString()).resolve(task + ".json"); }
    /** 返回世界书索引路径。 @param id 素材库标识 */
    private Path indexPath(UUID id) { return root().resolve("worlds").resolve(id.toString()).resolve("index.json"); }
    /** 返回素材数据的路径。 @param id 素材库标识 @param asset 素材标识 */
    private Path assetFile(UUID id, UUID asset) { return indexPath(id).resolveSibling(asset + ".png"); }
    /** 返回预览数据的路径。 @param job 生图任务元数据路径 */
    private static Path pendingFile(Path job) { return job.resolveSibling(job.getFileName().toString().replace(".json", ".png")); }

    /** 读取可空的 JSON 元数据。 @param path 文件路径 @param type 目标数据类型 */
    private <T> T read(Path path, Class<T> type) {
        try {
            return Files.isRegularFile(path) ? mapper.readValue(path.toFile(), type) : null;
        } catch (IOException exception) {
            throw storage("read", exception);
        }
    }

    /** 持久化 JSON 元数据。 @param path 文件路径 @param value 待写入的数据 */
    private void write(Path path, Object value) {
        try {
            ImageStorageFiles.replace(path, mapper.writeValueAsBytes(value));
        } catch (IOException exception) {
            throw storage("write", exception);
        }
    }

    /** 持久化完整图片。 @param path 图片路径 @param bytes 已校验的图片字节 */
    private static void storeBytes(Path path, byte[] bytes) {
        try {
            ImageStorageFiles.replace(path, bytes);
        } catch (IOException exception) {
            throw storage("write_image", exception);
        }
    }

    /** 读取本地图片。 @param path 图片路径 @param format 媒体类型 @param width 像素宽度 @param height 像素高度 */
    private static Picture picture(Path path, String format, int width, int height) {
        if (!Files.isRegularFile(path)) throw missing("找不到本地图片文件。");
        try {
            return new Picture(Files.readAllBytes(path), format, width, height);
        } catch (IOException exception) {
            throw storage("read_image", exception);
        }
    }

    /** 封装文件错误。 @param operation 固定的操作标识 @param exception 底层 I/O 异常 */
    private static GamePersistenceException storage(String operation, IOException exception) {
        return new GamePersistenceException("场景背景数据读写失败", exception, "scene_background", null, operation, "store");
    }

    /** 单个游戏当前场景的展示元数据，appliedPeriod 记录玩家应用素材时的画面时段。 */
    private record Scene(UUID id, String location, String region, String gmType, String description, String selectedType,
                         UUID assetId, Period appliedPeriod, boolean skyVisible, boolean enclosed, AssetRef manual,
                         UUID placeId, Map<UUID, Scene> history) {
        /** 未登记过其他画面时从空索引开始。 */
        private Scene {
            history = history == null ? Map.of() : history;
            if (placeId == null) placeId = id;
        }

        /** 刷新访问标识，拒绝上次访问遗留的表单。
         * @param context 本次访问的上下文标识
         * @param previous 可重访的画面集合
         */
        private Scene visit(UUID context, Map<UUID, Scene> previous) {
            return new Scene(context, location, region, gmType, description, selectedType, assetId, appliedPeriod,
                    skyVisible, enclosed, manual, placeId, previous);
        }
    }
    /** 本场景手动引用的原始素材，库和图片标识共同确定来源。 */
    public record AssetRef(UUID libraryId, UUID assetId) {}
    /** 匹配结果包含取图所需的来源库，无图片时素材为空。 */
    private record Match(UUID libraryId, Asset asset) {}
    /** 单个世界的素材和默认项，分类名由固定目录提供。 */
    private record Index(List<Asset> assets, Map<String, UUID> defaults) {}
    /** 向界面返回当前场景、素材匹配和可用状态。画面时段 BASE 表示封闭场景，独立于剧情时间。 */
    public record View(UUID sceneContextId, String sceneType, String prompt, Asset background, List<Asset> assets,
                       Map<String, UUID> defaults, Map<String, String> typeLabels, Period period, boolean imageModelConfigured,
                       boolean skyVisible, UUID libraryId, UUID backgroundLibraryId, boolean manualSelection, UUID placeId) {}
    /** 独立于存档的图片素材库，世界书已不在目录时名称为空。 */
    public record Library(UUID id, String worldName, Map<String, String> typeLabels, List<Asset> assets) {}
    /** 素材 ID、场景类型与可展示的文件属性。 */
    public record Asset(UUID id, String sceneType, String name, String mediaType, int width, int height, Instant createdAt,
                        String location, String region, UUID placeId, Period period, SkyMask skyMask) {}
    /** 选择类型或手动引用素材，二者都为空时恢复自动匹配。 */
    public record Selection(UUID sceneContextId, String sceneType, AssetRef manual) {}
    /** 创建任务的去重信息和绘图输入。 */
    public record Generate(UUID requestId, UUID sceneContextId, String prompt, Period period, boolean requestSky) {}
    /** 保存或修改素材绑定的请求。 */
    public record Binding(String sceneType, String name, boolean makeDefault, Period period, SkyMask skyMask) {}
    /** 天空采用原图透明通道或点选结果，点选坐标为 720 × 405 网格中的行优先像素索引。 */
    public record SkyMask(SkyMode mode, Integer tolerance, List<Integer> seeds) {}
    /** 画面时段与权威世界时段分开，通用背景可跨时段显示。 */
    public enum Period { BASE, DAWN, DAY, DUSK, NIGHT }
    /** 决定如何在场景图背后显示天空。 */
    public enum SkyMode { ALPHA, COLOR }
    /** 生图任务的持久化状态和值。 */
    public record Job(UUID id, String worldId, UUID sceneContextId, String sceneType, String location, String region, UUID placeId,
                      Period period, String prompt, boolean requestSky, State state, String error, String mediaType,
                      int width, int height, int transparentPixels) {
        /** 写入任务状态，沿用发起时的场景绑定。
         * @param next 新任务状态
         * @param reason 可空的错误提示
         * @param format 可空的实际图片媒体类型
         * @param pixelWidth 图片像素宽度，无图时为零
         * @param pixelHeight 图片像素高度，无图时为零
         * @param count 含半透明的像素数，未请求透明天空时为零
         */
        private Job finish(State next, String reason, String format, int pixelWidth, int pixelHeight, int count) {
            return new Job(id, worldId, sceneContextId, sceneType, location, region, placeId, period, prompt, requestSky, next,
                    reason, format, pixelWidth, pixelHeight, count);
        }
    }
    /** 生图处理进度。 */
    public enum State { GENERATING, READY, FAILED, SAVED }
}

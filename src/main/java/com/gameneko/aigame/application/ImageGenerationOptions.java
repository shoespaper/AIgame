package com.gameneko.aigame.application;

import com.gameneko.aigame.application.ImageModelSettings.Protocol;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/** 定义文生单图的高级参数、模型选项和校验。
 * @param outputFormat 上游返回的图片格式，可空
 * @param background 背景透明通道模式，可空
 * @param responseFormat 火山方舟返回图片的传输方式，可空
 * @param watermark 火山方舟水印开关，可空
 * @param promptOptimization 火山方舟提示词优化模式，可空
 * @param aspectRatio 分辨率档位下建议的宽高比，可空
 * @param referenceImages 可选的火山方舟参考图片地址
 * @param quality OpenAI 出图质量，可空
 * @param outputCompression OpenAI JPEG 压缩质量百分比，可空
 */
public record ImageGenerationOptions(String outputFormat, String background, String responseFormat, Boolean watermark,
                                     String promptOptimization, String aspectRatio, List<String> referenceImages,
                                     String quality, Integer outputCompression) {
    private static final List<String> STANDARD_SIZES = List.of("1K", "1.5K", "2K");
    private static final List<String> RATIOS = List.of("16:9", "21:9", "3:2", "4:3", "1:1", "3:4", "2:3", "9:16");
    private static final List<String> OUTPUT_FORMATS = List.of("png", "jpeg");
    private static final List<String> BACKGROUNDS = List.of("opaque", "auto", "transparent");
    private static final List<String> RESPONSE_FORMATS = List.of("url", "b64_json");
    private static final List<String> STANDARD_OPTIMIZATION = List.of("standard");
    private static final List<String> FAST_OPTIMIZATION = List.of("standard", "fast");
    private static final Pattern PIXEL_SIZE = Pattern.compile("[1-9][0-9]{0,4}x[1-9][0-9]{0,4}");
    private static final long ARK_MIN_PIXELS = 921_600;
    private static final int MAX_REFERENCE_URL_LENGTH = 2048;

    /** 构建指定协议和模型可用的选项与推荐值。
     * @param protocol 选中的图片生成协议
     * @param model 模型标识，可为空
     */
    public static Profile profile(Protocol protocol, String model) {
        if (protocol == Protocol.OPENAI) {
            ImageGenerationOptions defaults = new ImageGenerationOptions("png", "opaque", null, null,
                    null, null, List.of(), "medium", null);
            return new Profile("1536x1024", List.of("1536x1024", "1024x1024", "1024x1536", "auto"), OUTPUT_FORMATS,
                    BACKGROUNDS, List.of(), List.of(), List.of(), 0, List.of("low", "medium", "high", "auto"), defaults);
        }
        ArkFamily family = ArkFamily.of(model);
        boolean legacy = family == ArkFamily.FOUR;
        List<String> sizes = legacy ? List.of("1K", "2K", "4K") : STANDARD_SIZES;
        List<String> backgrounds = switch (family) {
            case FOUR -> List.of();
            case FIVE_PRO, FIVE_FLASH -> List.of("opaque", "transparent");
            case FIVE_FIVE -> BACKGROUNDS;
        };
        List<String> optimizations = family == ArkFamily.FOUR || family == ArkFamily.FIVE_PRO
                ? FAST_OPTIMIZATION : STANDARD_OPTIMIZATION;
        ImageGenerationOptions defaults = new ImageGenerationOptions(legacy ? null : "png", legacy ? null : "opaque",
                "url", false, "standard", "16:9", List.of(), null, null);
        return new Profile(legacy ? "1K" : "1.5K", sizes, legacy ? List.of() : OUTPUT_FORMATS, backgrounds,
                RESPONSE_FORMATS, optimizations, RATIOS, legacy ? 14 : 10, List.of(), defaults);
    }

    /** 校验选中的尺寸，并对空值采用模型推荐档位。
     * @param protocol 图片生成协议
     * @param model 模型标识
     * @param size 输入的分辨率档位或宽高像素值
     */
    public static String validateSize(Protocol protocol, String model, String size) {
        Profile profile = profile(protocol, model);
        if (size == null || size.isBlank()) return profile.defaultSize();
        size = size.strip();
        if (profile.sizes().contains(size)) return size;
        if (!PIXEL_SIZE.matcher(size).matches()) throw GameRequestException.invalid("请选择模型支持的出图尺寸，或填写宽x高像素值。");
        if (protocol == Protocol.VOLCENGINE_ARK) {
            String[] dimensions = size.split("x");
            long width = Integer.parseInt(dimensions[0]);
            long height = Integer.parseInt(dimensions[1]);
            long pixels = width * height;
            long maxPixels = ArkFamily.of(model).maxPixels;
            if (pixels < ARK_MIN_PIXELS || pixels > maxPixels || width > 16 * height || height > 16 * width) {
                throw GameRequestException.invalid("该方舟模型要求总像素在 " + ARK_MIN_PIXELS + " 至 " + maxPixels
                        + " 之间，宽高比介于 1:16 和 16:1。");
            }
        }
        return size;
    }

    /** 校验高级参数和相互依赖的取值，对未填写项使用模型推荐值。
     * @param protocol 图片生成协议
     * @param model 模型标识
     * @param requested 用户提交的高级配置，可为空
     */
    public static ImageGenerationOptions validate(Protocol protocol, String model, ImageGenerationOptions requested) {
        Profile profile = profile(protocol, model);
        ImageGenerationOptions defaults = profile.defaults();
        if (requested == null) return defaults;
        String format = select(requested.outputFormat(), defaults.outputFormat(), profile.outputFormats(), "接口图片格式");
        String background = select(requested.background(), defaults.background(), profile.backgrounds(), "背景模式");
        if ("transparent".equals(background) && "jpeg".equals(format)) {
            throw GameRequestException.invalid("透明背景请选择 PNG。");
        }
        List<String> references = validateReferences(requested.referenceImages(), profile.maxReferenceImages());
        if ("transparent".equals(background) && protocol == Protocol.VOLCENGINE_ARK
                && ArkFamily.of(model) != ArkFamily.FIVE_FIVE && references.size() != 1) {
            throw GameRequestException.invalid("Seedream 5.0 的透明背景需要提供一张带透明通道的参考图。");
        }
        Integer compression = requested.outputCompression();
        if (compression != null && (protocol != Protocol.OPENAI || !"jpeg".equals(format) || compression < 0 || compression > 100)) {
            throw GameRequestException.invalid("JPEG 质量须为 0 至 100，适用于 OpenAI JPEG 输出。");
        }
        return new ImageGenerationOptions(format, background,
                select(requested.responseFormat(), defaults.responseFormat(), profile.responseFormats(), "返回方式"),
                defaults.watermark() == null ? null : Objects.requireNonNullElse(requested.watermark(), defaults.watermark()),
                select(requested.promptOptimization(), defaults.promptOptimization(), profile.promptOptimizations(), "提示词优化"),
                select(requested.aspectRatio(), defaults.aspectRatio(), profile.aspectRatios(), "构图比例"),
                references, select(requested.quality(), defaults.quality(), profile.qualities(), "出图质量"), compression);
    }

    /** 判断尺寸是否由像素宽高直接指定。
     * @param size 已校验的尺寸配置
     */
    public static boolean pixelSize(String size) { return PIXEL_SIZE.matcher(size).matches(); }

    /** 选择一个模型支持的值。
     * @param value 用户提供的选项，可为空
     * @param fallback 推荐选项，可为空
     * @param allowed 当前模型的可用选项
     * @param label 面向玩家的字段名
     */
    private static String select(String value, String fallback, List<String> allowed, String label) {
        if (value == null || value.isBlank()) return fallback;
        if (!allowed.contains(value)) throw GameRequestException.invalid("当前模型不支持此" + label + "。");
        return value;
    }

    /** 校验参考图的数量及地址格式，由方舟读取图片。
     * @param urls 玩家填写的可空参考图列表
     * @param max 当前模型支持的参考图上限
     */
    private static List<String> validateReferences(List<String> urls, int max) {
        if (urls == null || urls.isEmpty()) return List.of();
        if (urls.size() > max) throw GameRequestException.invalid("当前模型最多支持 " + max + " 张参考图。");
        return urls.stream().map(ImageGenerationOptions::referenceUrl).toList();
    }

    /** 整理单张参考图的远程地址。
     * @param text 玩家填写的图片地址
     */
    private static String referenceUrl(String text) {
        if (text == null || text.length() > MAX_REFERENCE_URL_LENGTH) throw GameRequestException.invalid("参考图片地址无效。");
        URI url;
        try { url = URI.create(text.strip()); }
        catch (IllegalArgumentException exception) { throw GameRequestException.invalid("参考图片地址无效。"); }
        if (url.getHost() == null || url.getRawUserInfo() != null
                || !("https".equalsIgnoreCase(url.getScheme()) || "http".equalsIgnoreCase(url.getScheme()))) {
            throw GameRequestException.invalid("参考图需要填写方舟可访问的 HTTP 或 HTTPS 图片地址。");
        }
        return url.toString();
    }

    /** 面向设置界面的可用参数列表与推荐值。 */
    public record Profile(String defaultSize, List<String> sizes, List<String> outputFormats, List<String> backgrounds,
                          List<String> responseFormats, List<String> promptOptimizations, List<String> aspectRatios,
                          int maxReferenceImages, List<String> qualities, ImageGenerationOptions defaults) {}

    /** 方舟文生图模型支持的尺寸和高级选项分组。 */
    private enum ArkFamily {
        FIVE_FIVE(8_294_400), FIVE_PRO(4_624_220), FIVE_FLASH(4_624_220), FOUR(16_777_216);

        private final long maxPixels;

        /** 定义该系列生成单张图片的总像素上限。 @param maxPixels 最大像素数 */
        ArkFamily(long maxPixels) { this.maxPixels = maxPixels; }

        /** 识别模型 ID，未声明系列的接入点采用 Seedream 5.5 的配置。
         * @param model 模型或推理接入点 ID，可为空
         */
        private static ArkFamily of(String model) {
            String id = Objects.toString(model, "").toLowerCase(Locale.ROOT);
            if (id.startsWith("doubao-seedream-4-0")) return FOUR;
            if (id.startsWith("doubao-seedream-5-0-pro")) return FIVE_PRO;
            if (id.startsWith("doubao-seedream-5-0-flash")) return FIVE_FLASH;
            return FIVE_FIVE;
        }
    }
}

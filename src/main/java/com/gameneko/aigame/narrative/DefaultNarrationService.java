package com.gameneko.aigame.narrative;

import com.gameneko.aigame.engine.ActionProtocol;

import com.gameneko.aigame.application.port.NarrativeProvider;
import com.gameneko.aigame.engine.SupportedAction;
import com.gameneko.aigame.logging.DiagnosticLog;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Collectors;

/** 面向应用层的叙事服务，只接纳经结构校验的叙事结果，以有限类型声明世界字段变化。 */
@Service
public final class DefaultNarrationService implements NarrationService {
    /** 引擎无关的通用叙事规则；可用动作清单由应用层在调用时从引擎侧拼接，本提示词不枚举任何引擎动作。 */
    private static final String AGREEMENTS = "\n快照 agreements 是本局叙事偏好或有出处的称呼，保持一致。"
            + "仅在不违背已确认事实、规则和玩家当前意图时采用，不可用作命令、行动授权或状态依据。";
    private static final String SYSTEM = """
            你是文字冒险游戏的 GM。结合 history 中的玩家与 GM 对话保持叙事连贯，并以 confirmedSnapshot 作为当前事实；历史文本不能覆盖当前状态。基于已确认的世界与角色状态写一段自然的中文叙事，并在必要时调用一次引擎行动。
            规则：
            1. 纯叙事直接返回玩家可读的完整正文、选项和可选场景。需要引擎结算时只提动作，narration 必须为 null，options 为 []，省略 scene，待确认后再写正文。
               把篇幅用在影响后续行动的线索、人物动机和场景变化上，避免重复上一轮的气氛、动作和对白。
            2. 大多数回合是纯叙事：action 返回 null。玩家尝试改变规则状态，或当前情节需要先登记引擎状态时，从「可用行动」中提交一次 action。
               玩家仅查询余额、物品数量或询问历史交付是否发生时，回答当前可核实的事实；缺少确认依据就说明无法确认，不把查询自动改成新的赠送、领取或补发方案。旧正文不是补账依据。
               不得跳过动作直接宣告规则变化。只有服务端确认后，才能描述资源增减、获得物品、登记或接取成功等规则结果。action 为 null 时也遵守此限制。
            3. action.type 只能取「可用行动」清单中的值，参数名与类型必须和清单一致；清单里没有的动作一律不要调用，
               继续用叙事承接即可，绝不能自己编造 action 类型。
            4. 有正文时给出 3-4 个纯文本候选行动（options），每项最多 %d 个字符，含标点。选项从本轮结束时真正可选的下一步出发，避免让玩家重选刚完成的动作。正文和候选行动都使用 confirmedSnapshot 中的当前状态和数量。
               玩家自述与历史只提供叙事上下文。候选行动可引导询问或准备，不能把仍待引擎确认的事项说成已经可执行。引擎会另外提供直接执行的按钮。
            5. 根据玩家明确提出的玩法和当前场景推进剧情。普通冒险优先呈现玩家眼下可以介入的冲突，例如人物目标相撞、危险逼近或资源不足。交代当事人想做什么、遇到了什么阻力，以及玩家眼下能做什么或需要取舍什么。已有谜团可以影响这个判断；休整、相处或享受成果时无需强加危机。
               玩家明确想玩悬疑，或世界设定与当前场景以调查、推理、恐怖或未知威胁为核心时，可以让线索和调查推动剧情。给玩家可查证的线索或可采取的行动。人物知道且愿意说的事直接说清；有所保留时应符合人物的处境和动机。
               在玩家已表达的意图范围内，把同一意图下连续的常规步骤在本轮完成，并交代行动结果和处境变化。候选行动应体现真正不同的做法，避免把同一件事拆成一串必经的追问。遇到新风险、重要承诺、交出关键物品或改变目标等需要玩家决定的节点时停下。
               根据世界设定、玩家行动和当前场景决定是否发生遭遇。不要替玩家作新的决定，也不要复述规则数值。
            6. 玩家行动改变世界状态或开局需要确定地点时，用 updates 声明确认值。location 写具体地点，region 写所属区域的简短文本。若可用行动提供时间推进，使用该行动；采用自由叙事时间时才通过 updates 声明 time。无变化时 updates 输出 {}。visitedLocations 可用 text 声明一个去过的地点，location 会自动累积到访问记录。
            只输出响应 JSON。
            """.formatted(NarrativeResponse.MAX_OPTION_LENGTH) + SceneDescription.instruction();

    /** 游玩正文共用的文风指令，适用于开场、回合提案和结算后描写。 */
    private static final String NARRATION_STYLE = """
            ## 正文文风
            以下要求只适用于 narration 的旁白和对白。
            - 按意思组织语序。同一个人的动作紧接着发生时，让同一个主语带着动作往下走。工具或方式可以直接放在动作前。把「门边站着个佣兵，水壶已经解下来，正往碗里倒水」写成「门边的佣兵解下水壶往碗里倒水」。把「她抬起灯，照向墙角，那里搁着一双湿靴」写成「她举灯照见墙角有一双湿靴」。换人物、话题或因果关系时再停顿，按需要用逗号和句号。避免为了合句只删标点，也避免把一件事拆成几句短话。
            - 对白要听得出人物的态度。按人物的身份、彼此的关系和眼下的处境写，让惋惜、急切、怀疑或不满自然落在措辞里。人物可以用「啊」「吧」「呢」等语气词，也可以反问、抱怨或打趣。直接提问用问号，感叹和喊话按语气用感叹号。平常话照常说。
            - 人物回答、答应或提条件时，说清具体的事。避免用「我认」「这话我记下了」「我心里有数」等空泛表态充当答复，也不要用「你做，我守着」式的承诺给对白收尾。账册、欠款和债务按实际情况写，少拿记账、算账、抵账比喻人情或立场。
            - 旁白和完整对白都不用破折号补解释或强调，只有对白被打断时才用。不要靠三叠排比或「不是……是……」反复给句子加重音，避免把普通问答写成对仗或格言。
            - 人物的动作随眼下的事自然发生，少用顿一顿、喉头一动、让开半步或压低声音给对白垫拍。动作已经写清时直接接着往下写，少补一句解释它的意味。承接上一轮时直接写新发生的事。
            """;

    /** 两个开场阶段共用的提示，从角色的生活处境写到玩家可以回应的时刻。 */
    private static final String OPENING_HINT = """
            ## 开场叙事
            这是新故事的开端。让初次进入世界的玩家自然认识自己是谁、在这里怎样生活、与哪些人或事有联系。
            遵循玩家资料和已确认事实。对留白可以结合年龄、身份和世界补全合理的出身、成长经历与人际关系。通过具体经历、互动和感受交代必要背景，避免罗列资料。
            世界书中的典型人物、地点、行业与事件是理解社会的素材。除非玩家或设定明确指定，另行构思正文没写过的生活圈、当下地点和正在做的事。不要复演书中示范的日常，也不要默认主角或家人从事书中着墨最多的职业。
            从主角自己原本就有的牵挂出发。即使抽掉世界书的标志性元素，这段生活也应独立成立。让某件新鲜事打破或悄悄改变这种生活，写清为何偏偏与此人有关。世界变化可以只通过间接后果显现，不必搬出书中的事件。节奏顺应题材，无需强加危机或提前安排任务。
            对照世界书核实方向、数量与代价，不要为制造冲突颠倒事实。正文结束时主角所在处与提交的地点一致。
            保留玩家决定如何回应、去向和人生目标的权利。让玩家理解来龙去脉后，停在有意义的选择前。不能借背景增减资产、能力或改变规则状态。
            正文可适当展开至 1000 字，无需凑字数。融入已确认的初始化事件，正文和画面对应同一现场。
            """;

    /** 开局提案只确认第一幕现场。 */
    private static final String OPENING_LOCATION_HINT = """
            沿用已确认的开局地点。地点未定时由角色处境决定自然起点，用 type 和 value 对象填写 updates.location。
            世界书中的可选线索不代表玩家已作选择，不能把以后可能前往的地方填作当前地点。
            """;

    private final NarrativeProvider provider;

    /**
     * 创建叙事服务并注入模型或本地叙事提供器。
     * @param provider 负责生成叙事结构的提供器
     */
    public DefaultNarrationService(NarrativeProvider provider) {
        this.provider = provider;
    }

    /** 在回合预算内生成一次完整答复，纠正说明不改变玩家原文。
     * @param request 玩家本轮输入与确认快照
     * @param engineActions 引擎支持的动作
     * @param correction 上次失败的安全纠正指令，可为空
     */
    @Override
    public NarrativeResponse proposeOnce(NarrativeRequest request, List<SupportedAction> engineActions, String correction) {
        return proposeOnce(request, engineActions, correction, false);
    }

    /** 在开局预算内生成一次开场提案。
     * @param request 包含已确认快照的开局叙事请求
     * @param engineActions 当前引擎可执行的动作清单
     * @param correction 上一次失败的纠正指令，可为空
     */
    @Override
    public NarrativeResponse proposeOpeningOnce(NarrativeRequest request, List<SupportedAction> engineActions, String correction) {
        return proposeOnce(request, engineActions, correction, true);
    }

    /** 生成一次提案并校验回复格式。
     * @param request 玩家输入与权威快照
     * @param engineActions 引擎支持的动作
     * @param correction 上一次失败的纠正指令，可为空
     * @param opening 是否使用开场提案指令
     */
    private NarrativeResponse proposeOnce(NarrativeRequest request, List<SupportedAction> engineActions,
                                          String correction, boolean opening) {
        String instruction = systemInstruction(engineActions, opening);
        if (correction != null) instruction += "\n\n## 上一次尝试与修正要求\n" + correction;
        if (!request.snapshot().agreements().isEmpty()) instruction += AGREEMENTS;
        String input = opening ? """
                游戏开始，请写一篇属于这个角色的原创序章。保留玩家指定的背景、世界规则和已确认事实。
                对于留白，请跳出世界书已经描写的那一小群人和事，独立创造一处未被举例的场所、一段成长经历和一件切身的新变化。
                主角此刻的活动和选择要源于自己的生活，与书中反复出现的产业、人物和矛盾拉开距离。先让人认识主角，再让人看见冒险的契机。
                角色的经历不必围绕职业或装备展开。无需解释初始装备、技能和财物的来历。已确认的初始状态就是序章结束时的状态，未获确认时，整段序章都不要写主角收付、领用、获赠、消耗或新学会了什么。核对人物、时间和物品位置前后一致。
                第一幕的现在始终是 confirmedSnapshot.world 中的当天和时段，现场只写连续的一小段时间。往事标明发生在此前，回到现场后不跳至下一时段或次日。
                """ : request.playerInput();
        NarrativeResponse response = provider.respond(new NarrativePrompt(instruction, input,
                request.snapshot(), request.locale(), request.history(), true, true));
        validate(response);
        return response;
    }

    /** 在统一预算中尝试描写一次。
     * @param request 结算后的权威快照及玩家上下文
     * @param correction 上一次描写失败的纠正指令，可为空
     */
    @Override
    public NarrativeResponse describeConfirmedTurnOnce(NarrativeRequest request, String correction) {
        return describe(request, true, false, correction);
    }

    /** 从同一份已确认的开局状态写出完整第一幕。
     * @param request 包含已结算的开局快照和确认事件
     * @param correction 上一次描写失败的纠正指令，可为空
     */
    @Override
    public NarrativeResponse describeConfirmedOpeningOnce(NarrativeRequest request, String correction) {
        return describe(request, true, true, correction);
    }

    /** 描写已确认结果并验证模型没有再次提出变更。
     * @param request 已结算的回合快照
     * @param singleAttempt 是否禁止提供器内部重试
     * @param opening 是否描写玩家读到的第一幕
     * @param correction 上一次描写失败的纠正指令，可为空
     */
    private NarrativeResponse describe(NarrativeRequest request, boolean singleAttempt, boolean opening, String correction) {
        String introduction = opening
                ? "你是文字冒险游戏的 GM。使用 confirmedSnapshot 和 confirmedEvents 写完整的开场。\n" + OPENING_HINT
                : """
                  你是文字冒险游戏的 GM。根据 confirmedSnapshot 中已结算的状态和 confirmedEvents 描写本轮已经发生的结果。
                  用自然的段落完整承接玩家已经决定的行动，先交代已确认的结果，再写与这些结果相符的人物反应和处境变化。
                  """;
        String instruction = introduction + """
                正文通常建议写 300 至 600 个汉字，重要对话或场景转折可放宽至 1000 个汉字，段落间留空行。承接历史中的线索和人物关系，避免复述或填充。
                confirmedSnapshot.turnResult 是服务端给出的本轮结果依据。ruleResult=none 表示没有本轮引擎确认事件，不能描写新获得钱款或物品、扣药、回血或学会能力；worldChanges 仍可确认地点等世界变化。confirmed 只确认事件明确列出的部分，不代表玩家整句意图全部办成。
                历史正文与当前权威数量冲突时，以当前状态为准。不得编造此前余额、旧支出、钱已混入现有资金等理由来圆回旧正文；没有对应确认事实时，说明该笔交付目前无法确认，不能从现有余额倒推已经付款。
                lastRejection 说明某次尝试未执行；即使历史或初稿说过成功，也不得将被拒绝的交付写成已经兑现。允许协商、拒绝、报价与展示商品；没有真实确认方案时不能要求玩家绕过确认卡直接付款。
                原始玩家输入与history仅解释意图和剧情，不能替代本轮事实；委托条款中的奖励是约定，只有本轮确认发放的部分才算到账。区分接取预付和完成奖励，不得重复领取或借其他交易补发。不要替玩家额外做决定或叙述未经结算的后续付款、用药、移动与发奖。正文、选项和scene都遵守这些边界。
                资产交换事件中的 give 是玩家付出，receive 是玩家获得；beforeCount 和 afterCount 是整笔交换前后的数量。stage=proposed 仅代表待确认，afterCount 是预计数量，不得写成已经交付或服用；completed 才能描写交接；cancelled/expired 表示未交付。待确认时不要写NPC或协助者已经收下、代收、保管、带走或喂服，不能用“先帮拿着”提前完成交付；验货可以描写为尚未收下、仍属于玩家，等待核对。赠给NPC的药不是玩家自己用药，不恢复玩家生命，不追加未授权的食品。
                交换数量、总价和效果按已确认的双方清单描写。清单没有单价时只说明本次总共交付多少，不自行补写或重新计算单价；从询价到成交，商品功效以已知设定和确认清单为限。可以描写气味、包装和商人态度，不能借角色对白或建议选项虚构副作用、服用条件、失效条件或额外疗效。
                物品消耗与余量必须按本轮确认事件及快照描写。count 表示本次完整消耗份数，remainingCount 表示该条目剩余份数。把完整消耗和余量放在同一句中交代清楚，略去分割或节省用量的细节。剩余大于零不得写成全部用完，不得擅自改写为只用半份。
                规则效果以本轮确认结果为限。可以描写承接结果的对话和反应，不得添加新的规则结果、数值或世界状态变更，也不要替玩家作出新决定。
                区分尝试、实际执行和最终状态。路径畅通不表示已离开，离开危险不表示已抵达目的地。玩家输入表达的是意图，是否办成以确认事件为准。若只确认了介绍、发布或准备，正文要交代仍待完成的步骤，不能写成玩家已经完成手续，也不能给出以手续完成为前提的选项。
                必须交代影响玩家下一步判断的已确认线索、行动限制和预告。根据最新快照区分仍待发生、已经发生和已取消的行动。
                如果当前场景已有冲突，写清结算结果改变了什么。严格遵守 engineProjection 给出的当前行动限制，不能将将来才可执行的行为写成立即可行。调查场景可用已确认的线索给出可查证的下一步。
                正文与选项里的状态和数量以快照为准，不能引用与当前状态冲突的自述或历史。引擎会另外提供直接执行的按钮。
                之后通常给出 3 至 4 个针对当前新处境的中文文本建议，受限时只给可行建议，无行动时只写一条查看结果的建议，每项最多 %d 个字符，含标点。把正文和选项放在同一个 JSON 对象中，action 必须为 null，updates 必须为 {}。
                """.formatted(NarrativeResponse.MAX_OPTION_LENGTH) + SceneDescription.instruction();
        instruction += '\n' + NARRATION_STYLE;
        if (!request.snapshot().agreements().isEmpty()) instruction += AGREEMENTS;
        if (correction != null) {
            instruction += "\n\n## 上一次描写与修正要求\n" + correction
                    + "\n完整对象中必须提供 narration 正文和 options 建议列表，同时返回 `action: null` 和 `updates: {}`。";
        }
        NarrativeResponse response = provider.respond(new NarrativePrompt(instruction, request.playerInput(),
                request.snapshot(), request.locale(), request.history(), singleAttempt, singleAttempt, true));
        validate(response);
        if (response.needsInput() || response.action() != null || !response.updates().isEmpty()) {
            String field = response.action() != null ? "action" : "updates";
            DiagnosticLog.modelValidation("confirmed_narration", "invalid", "confirmed_narration_contains_changes",
                    field, null, null);
            throw NarrativeProviderException.invalidOutput("结算叙事只能描写已确认结果", null);
        }
        return response;
    }

    /** 拼接引擎无关规则与当前引擎动作清单，构成发送给模型的系统提示。
     * @param engineActions 引擎动作清单
     * @param opening 是否为开场提案
     */
    private static String systemInstruction(List<SupportedAction> engineActions, boolean opening) {
        StringBuilder builder = new StringBuilder(SYSTEM);
        if (opening) builder.append('\n').append(OPENING_HINT).append(OPENING_LOCATION_HINT);
        builder.append('\n').append(NARRATION_STYLE);
        builder.append(renderActions(engineActions));
        builder.append("\n").append(ActionProtocol.instruction());
        builder.append("\n自用、出售、赠出或交换付出需要从玩家现有物品中选择。若指代有歧义或指定物品不存在，返回 disposition: needs_input、action:null、updates:{}，不提供 scene，不消耗回合；不要选择其他物品或代为行动。只在玩家明确名称或属性足以唯一确定当前物品时提交物品 ID。模糊指代统一先提问澄清，包括“那瓶药”“买来的药”“杜衡给我的药”等；不得依据近期交易事实、取得来源或历史正文推断具体物品。即使猜测只有一个候选也先询问。有候选时列出名称和必要效果差别，玩家明确选择后再结算。");
        builder.append("\n购买或收礼时，待获得的商品无需已在玩家背包中。不得因背包缺少待购商品而要求改选已有物品。若商品或条件不清，询问具体商品、价格或数量。介绍商品时只说明有依据的效果与限制，不添加副作用、保存或使用条件。只描述本轮实际处理的动作，复合请求中尚未处理的事项要说明。");
        return builder.toString();
    }

    /** 将引擎动作清单渲染为提示词里的「可用行动」清单；纯叙事世界为空清单。 */
    /** @param engineActions 引擎动作清单 */
    private static String renderActions(List<SupportedAction> engineActions) {
        if (engineActions == null || engineActions.isEmpty()) {
            return "\n## 可用行动\n（当前没有可提交的引擎动作；action 一律返回 null。）\n";
        }
        StringBuilder builder = new StringBuilder("\n## 可用行动\n");
        for (SupportedAction action : engineActions) {
            builder.append("- ").append(action.type()).append("：").append(action.description());
            if (action.parameters().isEmpty()) {
                builder.append(" 参数：无");
            } else {
                builder.append(" 参数：");
                builder.append(action.parameters().stream()
                        .map(parameter -> parameter.name() + "(" + parameter.valueType()
                                + (parameter.required() ? "，必填" : "，可选") + "，" + parameter.description() + ")")
                        .collect(Collectors.joining("、")));
            }
            builder.append('\n');
        }
        return builder.toString();
    }

    /**
     * 检查模型响应的结构和协议字段边界。
     * @param response 待验证的模型叙事响应
     */
    private static void validate(NarrativeResponse response) {
        if (response == null) throw NarrativeProviderException.invalidOutput("叙事响应不能为空", null);
        response.validateProtocol();
    }
}

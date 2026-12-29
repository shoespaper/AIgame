package com.gameneko.aigame;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gameneko.aigame.narrative.CharacterProposalModel;

/** 离线规则测试共用的 GM 建角回复。 */
public final class CharacterFixture {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 提供独立可修改的标准战斗样本。 */
    public static ObjectNode standard() {
        ObjectNode proposal = MAPPER.createObjectNode();
        proposal.putObject("attributes").put("strength", 14).put("dexterity", 12).put("intelligence", 8)
                .put("constitution", 12).put("wisdom", 9).put("charisma", 9);
        proposal.put("weapon", "短剑").put("armor", "皮背心").putArray("abilities");
        return proposal;
    }

    /** 提供高智力样本。 */
    public static ObjectNode scholar() {
        ObjectNode proposal = standard();
        proposal.withObject("/attributes").put("strength", 7).put("intelligence", 16).put("constitution", 11);
        return proposal;
    }

    /** 提供高敏捷样本。 */
    public static ObjectNode agile() {
        ObjectNode proposal = standard();
        proposal.withObject("/attributes").put("strength", 11).put("dexterity", 15);
        return proposal;
    }

    /** 仅替换模型传输，保留真实引擎校验。 */
    public static CharacterProposalModel model() {
        return new CharacterProposalModel((operation, instruction, input) -> standard(), MAPPER);
    }
}

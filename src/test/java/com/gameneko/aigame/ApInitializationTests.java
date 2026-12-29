package com.gameneko.aigame;

import com.gameneko.aigame.rulesets.ap.ApItem;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameneko.aigame.content.ClasspathContentCatalog;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class ApInitializationTests {
    private final ClasspathContentCatalog catalog = new ClasspathContentCatalog(
            new ObjectMapper(), new DefaultResourceLoader());
    private final ApRulesetRuntime runtime = new ApRulesetRuntime();

    @Test
    void initializesAttributesAndEquipmentFromProposal() {
        var state = runtime.initialize(new ApRulesetRuntime.ApInitializationRequest(
                "阿尔文", 16, "男", CharacterFixture.standard(), "adventure"), ApTemplateFixture.confirmed(catalog));

        assertEquals(14, state.strength());
        assertEquals(12, state.constitution());
        assertEquals(32, state.hpMax());
        assertEquals(10, state.spMax());
        assertEquals(15, state.player().inventory().copper());
        assertEquals(3, state.player().inventory().foodCount());
        assertEquals(2, state.player().inventory().items().stream().filter(item -> item.effects().requiresMissingHp()).mapToLong(ApItem::count).sum());
        assertEquals("短剑", state.player().inventory().require(state.equipment().weaponId()).name());
        assertNotNull(state.uniqueTalent());
        assertFalse(state.uniqueTalent().awakened());
    }

    @Test
    void difficultyChangesOnlyInitialResourcesInCharacterState() {
        var state = runtime.initialize(new ApRulesetRuntime.ApInitializationRequest(
                "旅人", 16, "未定", CharacterFixture.scholar(), "hard"), ApTemplateFixture.confirmed(catalog));

        assertEquals(16, state.intelligence());
        assertEquals(14, state.spMax());
        assertEquals(5, state.player().inventory().copper());
        assertEquals(2, state.player().inventory().foodCount());
        assertEquals(1, state.player().inventory().items().stream().filter(item -> item.effects().requiresMissingHp()).mapToLong(ApItem::count).sum());
    }

    @Test
    void worldCatalogExposesNamedAbilityDefinitionsForServerValidation() {
        var world = ApTemplateFixture.confirmed(catalog);

        assertEquals("skill", world.abilities().get("skill_offense").kind());
        assertEquals(2, world.abilities().get("skill_offense").apCost());
        assertEquals("spell", world.abilities().get("spring_light").kind());
    }
}

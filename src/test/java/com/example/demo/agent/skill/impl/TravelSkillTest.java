package com.example.demo.agent.skill.impl;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class TravelSkillTest {

    @Test
    void parseCapabilities_menuNumbersAndWords() {
        assertEquals(Set.of("guide"), TravelSkill.parseCapabilities("1"));
        assertEquals(Set.of("weather"), TravelSkill.parseCapabilities("查天气"));
        assertEquals(Set.of("ticket"), TravelSkill.parseCapabilities("3"));
        assertTrue(TravelSkill.parseCapabilities("全都要").contains("all"));
        assertTrue(TravelSkill.parseCapabilities("攻略和天气").contains("guide"));
        assertTrue(TravelSkill.parseCapabilities("攻略和天气").contains("weather"));
    }

    @Test
    void resolveCapabilities_readsStoredCsvNotMenuParser() {
        assertEquals(Set.of("ticket"), TravelSkill.resolveCapabilities("ticket"));
        assertEquals(Set.of("ticket", "weather"), TravelSkill.resolveCapabilities("ticket,weather"));
        assertEquals(Set.of("ticket"), TravelSkill.resolveCapabilities("3"));
    }
}

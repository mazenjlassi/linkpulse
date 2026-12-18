package com.linkpulse.url.service;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class ShortCodeGeneratorTest {

    private static final Pattern BASE62_SIX = Pattern.compile("^[0-9A-Za-z]{6}$");

    @Test
    void generatesSixCharacterBase62Codes() {
        ShortCodeGenerator generator = new ShortCodeGenerator(new Random(7));
        for (int i = 0; i < 2_000; i++) {
            assertThat(generator.generate()).matches(BASE62_SIX);
        }
    }

    @Test
    void codesArePracticallyUnique() {
        ShortCodeGenerator generator = new ShortCodeGenerator();
        Set<String> codes = new HashSet<>();
        for (int i = 0; i < 10_000; i++) {
            codes.add(generator.generate());
        }
        // 62^6 ~ 56.8 billion possibilities: 10k draws should essentially never collide.
        assertThat(codes).hasSizeGreaterThan(9_990);
    }

    @Test
    void isDeterministicForASeededSource() {
        ShortCodeGenerator first = new ShortCodeGenerator(new Random(42));
        ShortCodeGenerator second = new ShortCodeGenerator(new Random(42));
        assertThat(first.generate()).isEqualTo(second.generate());
    }
}

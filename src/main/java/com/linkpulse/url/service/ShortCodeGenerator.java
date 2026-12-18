package com.linkpulse.url.service;

import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.Random;

/**
 * Generates random Base62 short codes. With 6 characters the key space is 62^6 ≈ 56.8 billion,
 * so collision probability stays negligible even at large scale (and the database UNIQUE constraint
 * remains the final arbiter).
 */
@Component
public class ShortCodeGenerator {

    public static final int CODE_LENGTH = 6;
    private static final String ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";

    private final Random random;

    public ShortCodeGenerator() {
        this(new SecureRandom());
    }

    ShortCodeGenerator(Random random) {
        this.random = random;
    }

    public String generate() {
        StringBuilder builder = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            builder.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return builder.toString();
    }
}

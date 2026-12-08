package com.Alex.RiotTrackerApplication.collection;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

@Component
public class Pseudonymizer {

    private final String salt;

    public Pseudonymizer(@Value("${collection.pseudonym-salt:}") String salt) {
        this.salt = salt;
    }

    public String pseudonymOf(String puuid) {
        if (salt.isBlank()) {
            throw new IllegalStateException("collection.pseudonym-salt must be set");
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest((salt + puuid).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash).substring(0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}

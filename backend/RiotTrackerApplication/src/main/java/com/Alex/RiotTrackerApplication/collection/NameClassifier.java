package com.Alex.RiotTrackerApplication.collection;

import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

@Component
public class NameClassifier {

    private static final Pattern NORMAL = Pattern.compile("^[\\p{L}\\p{N}][\\p{L}\\p{N} ._'-]{1,15}$");

    public boolean isNormal(String name) {
        return name != null && NORMAL.matcher(name.trim()).matches();
    }

    public String sanitize(String name) {
        StringBuilder out = new StringBuilder();
        name.codePoints()
                .filter(cp -> Character.getType(cp) != Character.FORMAT)
                .forEach(out::appendCodePoint);
        return out.toString().trim();
    }
}

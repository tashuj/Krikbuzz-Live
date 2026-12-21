package com.krikbuzz.ai;

import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Anti-hallucination check: every number in model output must also appear in the facts we supplied.
 * If the model invents a figure, the answer is discarded and the deterministic version is used.
 */
public final class NumberGuard {
    private static final Pattern NUM = Pattern.compile("\\d+(?:\\.\\d+)?");

    private NumberGuard() {}

    public static Set<String> numbers(String s) {
        Set<String> out = new HashSet<>();
        Matcher m = NUM.matcher(s == null ? "" : s);
        while (m.find()) out.add(m.group());
        return out;
    }

    public static boolean grounded(String output, String facts) {
        return numbers(facts).containsAll(numbers(output));
    }
}

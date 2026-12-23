package com.krikbuzz.ai;

import java.util.HashSet;
import java.util.Map;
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

    private static final Map<String, String> WORDS = Map.ofEntries(
            Map.entry("two", "2"), Map.entry("three", "3"), Map.entry("four", "4"), Map.entry("five", "5"),
            Map.entry("six", "6"), Map.entry("seven", "7"), Map.entry("eight", "8"), Map.entry("nine", "9"),
            Map.entry("ten", "10"), Map.entry("twenty", "20"), Map.entry("thirty", "30"), Map.entry("forty", "40"),
            Map.entry("fifty", "50"), Map.entry("sixty", "60"), Map.entry("seventy", "70"), Map.entry("eighty", "80"),
            Map.entry("ninety", "90"), Map.entry("hundred", "100"));
    private static final Pattern WORD = Pattern.compile("\\b(" + String.join("|", WORDS.keySet()) + ")\\b", Pattern.CASE_INSENSITIVE);

    /** Digits in the output, plus numbers spelled as words ("fifty", "two"), so they cannot dodge the check. */
    static Set<String> allNumbers(String s) {
        Set<String> out = numbers(s);
        Matcher m = WORD.matcher(s == null ? "" : s);
        while (m.find()) out.add(WORDS.get(m.group(1).toLowerCase()));
        return out;
    }

    public static boolean grounded(String output, String facts) {
        return numbers(facts).containsAll(allNumbers(output));
    }
}

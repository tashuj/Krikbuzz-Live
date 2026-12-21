package com.krikbuzz.ai;

import java.text.Normalizer;
import java.util.List;
import java.util.regex.Pattern;

/** Deterministic first line of moderation: always on, zero latency, works without an LLM key. */
public final class Moderator {
    private Moderator() {}

    private static final List<Pattern> BLOCK = List.of(
        p("\\b(fuck\\w*|f+u*c+k+|sh+i*t+\\w*|bitch\\w*|bastard\\w*|asshole\\w*|dickhead|cunt\\w*|slut\\w*|whore\\w*|motherfucker\\w*|retard\\w*|faggot\\w*|nigg\\w+|wanker\\w*)\\b"),
        p("\\b(madarchod|maderchod|bhenchod|behenchod|chutiya\\w*|gandu|harami|randi|bhosdi\\w*|lund)\\b"),
        p("\\b(you|u|ur|you're|youre)\\s+(are|r|is)?\\s*(an?\\s+)?(idiot|moron|stupid|dumb|loser|trash|garbage|scum|pig|ugly|worthless)\\b"),
        p("\\b(idiot|moron|dumbass|scumbag)s?\\b"),
        p("\\b(kill|murder|stab|rape)\\s+(you|u|him|her|them|yourself|urself)\\b"),
        p("\\b(kys|kill\\s+yourself|go\\s+die|hope\\s+you\\s+die)\\b"),
        p("\\bi('?ll|\\s+will|\\s+am\\s+going\\s+to)\\s+(find|kill|hurt|destroy)\\b"));

    private static Pattern p(String re) { return Pattern.compile(re, Pattern.CASE_INSENSITIVE); }

    /** Lower-cases, strips accents and undoes common leetspeak so "f*ck" and "sh1t" are caught. */
    static String normalise(String text) {
        String t = Normalizer.normalize(text, Normalizer.Form.NFKD).replaceAll("\\p{M}", "").toLowerCase();
        t = t.replace('0', 'o').replace('1', 'i').replace('3', 'e').replace('4', 'a').replace('5', 's').replace('@', 'a').replace('$', 's');
        t = t.replaceAll("(?<=\\w)[*#_.\\-](?=\\w)", "");        // f*ck, f.u.c.k
        t = t.replaceAll("(.)\\1{2,}", "$1$1");                  // fuuuuck
        return t;
    }

    public static boolean isAbusive(String text) {
        String n = normalise(text);
        for (Pattern pt : BLOCK) if (pt.matcher(n).find() || pt.matcher(text).find()) return true;
        return false;
    }
}

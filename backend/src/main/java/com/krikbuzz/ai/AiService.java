package com.krikbuzz.ai;

import com.krikbuzz.config.AppProps;
import com.krikbuzz.domain.BallEntity;
import com.krikbuzz.sim.Scoreboard;
import java.util.Optional;
import org.springframework.stereotype.Service;

/** AI features with guardrails: LLM first (if configured), deterministic fallback always available. */
@Service
public class AiService {
    private final LlmClient llm;
    private final long timeoutMs;

    public AiService(LlmClient llm, AppProps props) { this.llm = llm; this.timeoutMs = props.llm().timeoutMs(); }

    public boolean llmAvailable() { return llm.available(); }

    public Optional<String> ask(String system, String user) { return llm.complete(system, user, timeoutMs); }

    // ---- M6a: commentary generated from this ball's data only ----

    public String commentary(BallEntity b) {
        String data = ballData(b);
        if (llm.available()) {
            Optional<String> out = llm.complete(
                "You are a cricket commentator. Write ONE short line (max 22 words) about the delivery described. "
                + "Use ONLY the facts given. Do not mention any number that is not in the data. No hashtags, no quotes.",
                data, timeoutMs);
            if (out.isPresent()) {
                String line = out.get().replaceAll("\\s+", " ").trim();
                if (line.length() > 200) line = line.substring(0, 200);
                // a truncated reply (e.g. just a name) is worse than the template
                if (line.split(" ").length >= 5 && NumberGuard.grounded(line, data)) return line;
            }
        }
        return fallbackCommentary(b);
    }

    static String ballData(BallEntity b) {
        return "over " + b.overNo + "." + b.ballInOver + ", batter " + b.batter + ", bowler " + b.bowler
                + ", runs off the bat " + b.runsBat + ", extras " + b.extras
                + (b.extraType != null ? " (" + b.extraType + ")" : "")
                + (b.wicket ? ", WICKET (" + b.wicketKind + ")" : "")
                + ", innings score " + b.innRuns + "/" + b.innWickets + " after " + Scoreboard.overs(b.innLegal) + " overs";
    }

    /** Template commentary built purely from the ball record: no shot direction, no invented context. */
    public static String fallbackCommentary(BallEntity b) {
        String bat = b.batter, bowl = b.bowler;
        if (b.wicket) return "OUT! " + bowl + " strikes, " + bat + " is gone (" + b.wicketKind + "). " + b.innRuns + "/" + b.innWickets + ".";
        if ("wide".equals(b.extraType)) return "Wide from " + bowl + ", one extra to the total.";
        if ("noball".equals(b.extraType))
            return "No-ball from " + bowl + (b.runsBat > 0 ? ", and " + bat + " adds " + b.runsBat + " off the bat." : ", an extra run.");
        int v = (int) (b.seq % 3);
        return switch (b.runsBat) {
            case 0 -> new String[]{"Dot ball. " + bowl + " keeps " + bat + " quiet.", bat + " defends, no run.", "No run, " + bowl + " on target."}[v];
            case 4 -> new String[]{"FOUR! " + bat + " finds the boundary off " + bowl + ".", bat + " picks up a boundary, 4 runs.", "That races away for 4, " + bat + " on the money."}[v];
            case 6 -> new String[]{"SIX! " + bat + " sends " + bowl + " over the rope.", bat + " clears the boundary for 6.", "Maximum! 6 runs for " + bat + "."}[v];
            case 1 -> bat + " takes a single off " + bowl + ".";
            default -> bat + " runs " + b.runsBat + " off " + bowl + ".";
        };
    }

    // ---- M5: moderation ----

    /** Returns true if the message may be posted. Local rules first, then the LLM (fail-open on errors). */
    public boolean allowMessage(String text) {
        if (Moderator.isAbusive(text)) return false;
        if (llm.available()) {
            Optional<String> v = llm.complete(
                "You moderate a cricket fan chat. Reply with exactly BLOCK if the message contains abuse, hate, slurs, "
                + "threats or harassment aimed at people. Reply with exactly ALLOW for normal cricket banter, "
                + "including criticising a shot or a decision.", text, Math.min(timeoutMs, 2500));
            if (v.isPresent() && v.get().trim().toUpperCase().startsWith("BLOCK")) return false;
        }
        return true;
    }
}

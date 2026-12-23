package com.krikbuzz;

import static org.junit.jupiter.api.Assertions.*;

import com.krikbuzz.ai.AiService;
import com.krikbuzz.ai.LlmClient;
import com.krikbuzz.ai.Moderator;
import com.krikbuzz.ai.NumberGuard;
import com.krikbuzz.config.AppProps;
import com.krikbuzz.domain.BallEntity;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class AiGuardrailsTest {
    private static AppProps props() {
        return new AppProps("x", 1, "*", "", null, null, new AppProps.Llm("", "gemini", "", 1000), null);
    }

    private static BallEntity ball(int runs) {
        BallEntity b = new BallEntity();
        b.seq = 7; b.overNo = 1; b.ballInOver = 2; b.batter = "Virat Kohli"; b.bowler = "Pat Cummins";
        b.runsBat = runs; b.legal = true; b.innRuns = 20; b.innLegal = 8;
        return b;
    }

    private record FakeLlm(String reply) implements LlmClient {
        public boolean available() { return true; }
        public Optional<String> complete(String s, String u, long t) { return Optional.ofNullable(reply); }
    }

    @Test void moderationBlocksAbuseAndLeetspeak() {
        assertTrue(Moderator.isAbusive("you are an idiot"));
        assertTrue(Moderator.isAbusive("f*ck this team"));
        assertTrue(Moderator.isAbusive("sh1t umpire"));
        assertTrue(Moderator.isAbusive("I will kill you"));
        assertTrue(Moderator.isAbusive("kys"));
        assertTrue(Moderator.isAbusive("tu chutiya hai"));
    }

    @Test void moderationAllowsNormalBanter() {
        assertFalse(Moderator.isAbusive("What a six by Kohli!"));
        assertFalse(Moderator.isAbusive("Terrible shot, should have left it"));
        assertFalse(Moderator.isAbusive("India will beat Australia today"));
        assertFalse(Moderator.isAbusive("Bumrah is unplayable, 3 wickets already"));
    }

    @Test void numberGuardRejectsInventedFigures() {
        assertTrue(NumberGuard.grounded("Kohli has 45 runs", "Batter Virat Kohli: 45 off 30"));
        assertFalse(NumberGuard.grounded("Kohli has 52 runs", "Batter Virat Kohli: 45 off 30"));
    }

    @Test void numberGuardCatchesNumbersSpelledAsWords() {
        assertFalse(NumberGuard.grounded("The innings reaches fifty for one", "score 26/1 after 3.0 overs"));
        assertTrue(NumberGuard.grounded("conceding two runs", "runs off the bat 2, score 26/1"));
    }

    @Test void onlyBoundariesAndWicketsUseTheLlm() {
        assertTrue(AiService.worthLlm(ball(4)));
        assertTrue(AiService.worthLlm(ball(6)));
        assertFalse(AiService.worthLlm(ball(0)));
        assertFalse(AiService.worthLlm(ball(1)));
        BallEntity w = ball(0); w.wicket = true;
        assertTrue(AiService.worthLlm(w));
    }

    @Test void truncatedCommentaryIsRejected() {
        assertFalse(AiService.endsCleanly("Kuldeep Yadav bowls to David Warner, who hits four runs off"));
        assertTrue(AiService.endsCleanly("Warner hits four runs off Kuldeep."));
    }

    @Test void commentaryMustMatchWicketFlag() {
        BallEntity dot = ball(0);
        assertFalse(AiService.consistent("Axar Patel gets Head stumped, scoreless.", dot));
        assertTrue(AiService.consistent("Starc bowls a dot ball to Rohit.", dot));
        dot.wicket = true;
        assertFalse(AiService.consistent("Starc bowls a dot ball to Rohit.", dot));
    }

    @Test void fallbackCommentaryUsesOnlyBallData() {
        String line = AiService.fallbackCommentary(ball(4));
        assertTrue(line.contains("Virat Kohli"));
        assertFalse(line.contains("\n"));
    }

    @Test void hallucinatedLlmCommentaryIsReplacedByFallback() {
        AiService ai = new AiService(new FakeLlm("Kohli smashes it for 6 to reach his 100!"), props());
        String line = ai.commentary(ball(4));
        assertFalse(line.contains("100"), "invented numbers must never reach the feed");
        assertTrue(line.contains("Virat Kohli"));
    }

    @Test void groundedLlmCommentaryIsUsed() {
        AiService ai = new AiService(new FakeLlm("Kohli drives for 4 off Cummins."), props());
        assertEquals("Kohli drives for 4 off Cummins.", ai.commentary(ball(4)));
    }

    @Test void llmFailureFallsBackWithoutThrowing() {
        AiService ai = new AiService(new FakeLlm(null), props());
        assertNotNull(ai.commentary(ball(0)));
    }
}

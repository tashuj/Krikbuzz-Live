package com.krikbuzz;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.krikbuzz.ai.AiService;
import com.krikbuzz.config.AppProps;
import com.krikbuzz.domain.BallEntity;
import com.krikbuzz.domain.ChatMessageEntity;
import com.krikbuzz.domain.MatchEntity;
import com.krikbuzz.repo.BallRepository;
import com.krikbuzz.repo.ChatRepository;
import com.krikbuzz.repo.MatchRepository;
import com.krikbuzz.repo.PredictionRepository;
import com.krikbuzz.security.AuthUser;
import com.krikbuzz.service.ChatService;
import com.krikbuzz.service.MatchService;
import com.krikbuzz.service.PredictionService;
import com.krikbuzz.web.ApiException;
import com.krikbuzz.web.RateLimitedException;
import com.krikbuzz.ws.Frames;
import com.krikbuzz.ws.MessageBus;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/** Pure unit tests: repositories and collaborators are Mockito mocks, no Spring context, no database. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ServiceMockTest {
    @Mock MatchRepository matches;
    @Mock BallRepository balls;
    @Mock PredictionRepository predictions;
    @Mock ChatRepository chats;
    @Mock AiService ai;
    @Mock MessageBus bus;
    @Mock Frames frames;
    @Mock MatchService matchService;

    MatchEntity match;

    @BeforeEach void setUp() {
        match = new MatchEntity();
        match.id = "demo"; match.oversLimit = 5; match.teamA = "India"; match.teamB = "Australia";
        when(matches.lockForRead("demo")).thenReturn(Optional.of(match));
    }

    private static BallEntity ball(int innings, int over, boolean inningsEnd) {
        BallEntity b = new BallEntity();
        b.innings = innings; b.overNo = over; b.inningsEnd = inningsEnd;
        return b;
    }

    private PredictionService predictionService() { return new PredictionService(matches, balls, predictions); }

    @Test void predictionForAnOverThatAlreadyStartedIsLocked() {
        when(balls.findFirstByMatchIdOrderBySeqDesc("demo")).thenReturn(Optional.of(ball(1, 2, false)));
        ApiException e = assertThrows(ApiException.class, () -> predictionService().submit(1L, "demo", 1, 2, "0-5"));
        assertEquals("over_locked", e.code);
        verify(predictions, never()).saveAndFlush(any());
    }

    @Test void predictionForAFutureOverIsStored() {
        when(balls.findFirstByMatchIdOrderBySeqDesc("demo")).thenReturn(Optional.of(ball(1, 2, false)));
        when(predictions.existsByUserIdAndMatchIdAndInningsAndOverNo(anyLong(), anyString(), anyInt(), anyInt())).thenReturn(false);
        var out = predictionService().submit(7L, "demo", 1, 3, "6-10");
        assertEquals("6-10", out.get("bucket"));
        verify(predictions).saveAndFlush(any());
    }

    @Test void secondPredictionForTheSameOverIsRejected() {
        when(balls.findFirstByMatchIdOrderBySeqDesc("demo")).thenReturn(Optional.empty());
        when(predictions.existsByUserIdAndMatchIdAndInningsAndOverNo(7L, "demo", 1, 0)).thenReturn(true);
        ApiException e = assertThrows(ApiException.class, () -> predictionService().submit(7L, "demo", 1, 0, "0-5"));
        assertEquals("already_predicted", e.code);
    }

    @Test void invalidBucketAndOutOfRangeOverAreBadRequests() {
        assertEquals("invalid_bucket", assertThrows(ApiException.class, () -> predictionService().submit(1L, "demo", 1, 0, "7-9")).code);
        assertEquals("invalid_over", assertThrows(ApiException.class, () -> predictionService().submit(1L, "demo", 1, 99, "0-5")).code);
    }

    @Test void finishedInningsLocksItsOversButNextInningsOpens() {
        when(balls.findFirstByMatchIdOrderBySeqDesc("demo")).thenReturn(Optional.of(ball(1, 4, true)));
        assertEquals("over_locked", assertThrows(ApiException.class, () -> predictionService().submit(1L, "demo", 1, 4, "0-5")).code);
        assertDoesNotThrow(() -> predictionService().submit(1L, "demo", 2, 0, "0-5"));
    }

    private ChatService chatService() {
        AppProps props = new AppProps("x", 1, "*", "", null, null, null, new AppProps.Chat(5, 10));
        return new ChatService(chats, ai, bus, frames, matchService, props);
    }

    private final AuthUser fan = new AuthUser(3, "Fan", "f@t.io", "fan");

    @Test void moderationRunsAfterTheRateLimitAndBlockedMessagesAreNotStored() {
        when(ai.allowMessage("rude")).thenReturn(false);
        ApiException e = assertThrows(ApiException.class, () -> chatService().post(fan, "demo", "rude"));
        assertEquals(422, e.status.value());
        verify(chats, never()).save(any());
        verify(bus, never()).publish(anyString(), anyString());
    }

    @Test void sixthMessageInTheWindowIsRateLimitedWithoutCallingTheModerator() {
        when(ai.allowMessage(anyString())).thenReturn(true);
        when(frames.chat(any(ChatMessageEntity.class))).thenReturn(java.util.Map.of());
        when(frames.json(any())).thenReturn("{}");
        ChatService svc = chatService();
        for (int i = 0; i < 5; i++) svc.post(fan, "demo", "hi " + i);
        assertThrows(RateLimitedException.class, () -> svc.post(fan, "demo", "hi 6"));
        verify(ai, times(5)).allowMessage(anyString());
        verify(chats, times(5)).save(any());
        verify(bus, times(5)).publish(eq("demo"), anyString());
    }
}

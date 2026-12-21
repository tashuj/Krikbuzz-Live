package com.krikbuzz.service;

import com.krikbuzz.ai.AiService;
import com.krikbuzz.domain.BallEntity;
import com.krikbuzz.repo.BallRepository;
import com.krikbuzz.ws.Frames;
import com.krikbuzz.ws.MessageBus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Fire-and-forget AI work on a separate thread pool. Failures are logged, never propagated. */
@Component
public class AiJobs {
    private static final Logger log = LoggerFactory.getLogger(AiJobs.class);
    private final BallRepository balls;
    private final AiService ai;
    private final MessageBus bus;
    private final Frames frames;
    private final SummaryService summaries;

    public AiJobs(BallRepository balls, AiService ai, MessageBus bus, Frames frames, SummaryService summaries) {
        this.balls = balls; this.ai = ai; this.bus = bus; this.frames = frames; this.summaries = summaries;
    }

    @Async("aiExecutor")
    @Transactional
    public void commentary(String matchId, long seq) {
        try {
            BallEntity b = balls.findByMatchIdAndSeq(matchId, seq).orElse(null);
            if (b == null) return;
            String line = ai.commentary(b);
            balls.updateCommentary(matchId, seq, line);
            bus.publish(matchId, frames.json(frames.commentary(matchId, seq, line)));
        } catch (Exception e) {
            log.warn("Commentary job failed for {}#{}: {}", matchId, seq, e.toString());
        }
    }

    @Async("aiExecutor")
    public void summary(String matchId, int innings) {
        try {
            bus.publish(matchId, frames.json(summaries.generate(matchId, innings)));
        } catch (Exception e) {
            log.warn("Summary job failed for {} innings {}: {}", matchId, innings, e.toString());
        }
    }
}

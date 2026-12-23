package com.krikbuzz.push;

import com.krikbuzz.repo.BallRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/** Wicket notifications run on their own pool, after the ball has been committed and broadcast. */
@Component
public class PushJobs {
    private static final Logger log = LoggerFactory.getLogger(PushJobs.class);
    private final BallRepository balls;
    private final PushSender sender;

    public PushJobs(BallRepository balls, PushSender sender) { this.balls = balls; this.sender = sender; }

    @Async("pushExecutor")
    public void wicket(String matchId, long seq) {
        try {
            balls.findByMatchIdAndSeq(matchId, seq).ifPresent(b -> {
                int n = sender.broadcast(matchId, PushSender.wicketPayload(b));
                if (n > 0) log.info("Wicket push delivered to {} subscriber(s)", n);
            });
        } catch (Exception e) {
            log.warn("Wicket push job failed: {}", e.toString());
        }
    }
}

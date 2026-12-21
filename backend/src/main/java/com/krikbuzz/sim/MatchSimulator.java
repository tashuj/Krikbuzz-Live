package com.krikbuzz.sim;

import com.krikbuzz.config.AppProps;
import com.krikbuzz.domain.BallEntity;
import com.krikbuzz.repo.BallRepository;
import com.krikbuzz.service.MatchEngine;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Drives the always-live `demo` match: one ball every SIM_INTERVAL_MS, a short break between innings,
 * then the next innings (and the next round) forever. State lives in the DB, so a restart just resumes.
 * With two instances run this on one of them only (SIMULATOR_ENABLED=false on the other).
 */
@Component
public class MatchSimulator {
    public static final String DEMO = "demo";
    private static final Logger log = LoggerFactory.getLogger(MatchSimulator.class);

    private final MatchEngine engine;
    private final BallRepository balls;
    private final AppProps.Sim cfg;
    private final AtomicBoolean running;

    public MatchSimulator(MatchEngine engine, BallRepository balls, AppProps props) {
        this.engine = engine; this.balls = balls; this.cfg = props.sim(); this.running = new AtomicBoolean(props.sim().enabled());
    }

    public boolean isRunning() { return running.get(); }
    public void setRunning(boolean r) { running.set(r); }

    @Scheduled(fixedDelayString = "${app.sim.interval-ms:2500}", initialDelay = 3000)
    void tick() {
        if (!running.get()) return;
        try {
            Optional<BallEntity> last = balls.findFirstByMatchIdOrderBySeqDesc(DEMO);
            if (last.isPresent() && last.get().inningsEnd
                    && Duration.between(last.get().createdAt, Instant.now()).toMillis() < cfg.inningsBreakMs()) return; // innings break
            engine.bowlNext(DEMO);
        } catch (Exception e) {
            log.warn("Simulator tick failed: {}", e.toString());
        }
    }
}

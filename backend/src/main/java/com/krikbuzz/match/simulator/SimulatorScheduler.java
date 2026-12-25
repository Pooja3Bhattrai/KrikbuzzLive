package com.krikbuzz.match.simulator;

import com.krikbuzz.common.SchedulingConfig;
import com.krikbuzz.match.MatchRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.Scheduled;

/** Asks "is a ball due?" several times a second. How often balls happen is decided in SimulatorService. */
@Configuration
@ConditionalOnProperty("krikbuzz.simulator.enabled")
public class SimulatorScheduler {
    private static final Logger log = LoggerFactory.getLogger(SimulatorScheduler.class);

    private final MatchRepository matches;
    private final SimulatorService simulator;
    private boolean failing;

    public SimulatorScheduler(MatchRepository matches, SimulatorService simulator) {
        this.matches = matches;
        this.simulator = simulator;
    }

    @Scheduled(fixedDelay = 200, scheduler = SchedulingConfig.SIMULATOR)
    void tick() {
        try {
            matches.findLiveSimulatedIds().forEach(simulator::bowlIfDue);
            if (failing) {
                log.info("Simulator recovered");
                failing = false;
            }
        } catch (RuntimeException e) {
            // Retried on the next tick. Logged once per outage, not five times a second.
            if (!failing) {
                log.error("Simulator cannot bowl; will keep retrying", e);
                failing = true;
            }
        }
    }
}

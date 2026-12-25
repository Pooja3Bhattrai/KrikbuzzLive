package com.krikbuzz.summary;

import io.swagger.v3.oas.annotations.Operation;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SummaryController {
    /** @param summary null until an innings has finished */
    public record LatestSummary(SummaryView summary) { }

    private final SummaryService summaries;

    SummaryController(SummaryService summaries) {
        this.summaries = summaries;
    }

    @Operation(summary = "Summary of the innings that finished last")
    @GetMapping("/api/matches/{id}/summary")
    public LatestSummary latest(@PathVariable String id) {
        return new LatestSummary(summaries.latest(id).orElse(null));
    }
}

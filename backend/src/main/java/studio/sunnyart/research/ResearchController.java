package studio.sunnyart.research;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import studio.sunnyart.common.PageResponse;
import studio.sunnyart.research.ResearchDtos.EventPage;
import studio.sunnyart.research.ResearchDtos.ExecutionResponse;
import studio.sunnyart.research.ResearchDtos.QuestionResponse;
import studio.sunnyart.research.ResearchDtos.StartResearchRequest;
import studio.sunnyart.research.ResearchDtos.StartResearchResponse;
import studio.sunnyart.research.ResearchDtos.StatusResponse;
import studio.sunnyart.security.CurrentUser;

@RestController
@RequestMapping("/api/v1")
class ResearchController {

    private final ResearchService service;
    private final EventRepository events;
    private final SseHub sse;

    ResearchController(ResearchService service, EventRepository events, SseHub sse) {
        this.service = service;
        this.events = events;
        this.sse = sse;
    }

    @GetMapping("/projects/{projectId}/questions")
    PageResponse<QuestionResponse> questions(CurrentUser user, @PathVariable UUID projectId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return service.questions(user.id(), projectId, page, size);
    }

    @PostMapping("/projects/{projectId}/research")
    ResponseEntity<StartResearchResponse> start(CurrentUser user, @PathVariable UUID projectId,
            @Valid @RequestBody StartResearchRequest request) {
        StartResearchResponse started = service.start(user.id(), projectId, request);
        return ResponseEntity.accepted().location(URI.create("/api/v1/research/" + started.researchId()))
                .body(started);
    }

    @GetMapping("/projects/{projectId}/research")
    PageResponse<ExecutionResponse> list(CurrentUser user, @PathVariable UUID projectId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return service.list(user.id(), projectId, page, size);
    }

    @GetMapping("/research/{researchId}")
    ExecutionResponse get(CurrentUser user, @PathVariable UUID researchId) {
        return service.get(user.id(), researchId);
    }

    @GetMapping("/research/{researchId}/status")
    StatusResponse status(CurrentUser user, @PathVariable UUID researchId) {
        return service.require(user.id(), researchId).toStatus();
    }

    @GetMapping(path = "/research/{researchId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter stream(CurrentUser user, @PathVariable UUID researchId,
            @RequestHeader(name = "Last-Event-ID", defaultValue = "0") long lastEventId,
            HttpServletResponse response) {
        service.require(user.id(), researchId);
        response.setHeader("X-Accel-Buffering", "no"); // nginx must not buffer the stream
        return sse.subscribe(user.id(), researchId, lastEventId);
    }

    /** Polling fallback for clients that cannot keep the stream open. */
    @GetMapping(path = "/research/{researchId}/events", produces = MediaType.APPLICATION_JSON_VALUE)
    EventPage eventPage(CurrentUser user, @PathVariable UUID researchId,
            @RequestParam(defaultValue = "0") @Min(0) long after) {
        service.require(user.id(), researchId);
        return new EventPage(events.after(researchId, after, true, 500).stream()
                .map(EventRepository.ProcessingEvent::toPublic).toList());
    }

    @PostMapping("/research/{researchId}/cancel")
    ResponseEntity<ExecutionResponse> cancel(CurrentUser user, @PathVariable UUID researchId) {
        return ResponseEntity.accepted().body(service.cancel(user.id(), researchId));
    }
}

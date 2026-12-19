package studio.sunnyart.research;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import studio.sunnyart.common.Ids;
import studio.sunnyart.common.InvalidRequestException;
import studio.sunnyart.common.LimitExceededException;
import studio.sunnyart.common.PageResponse;
import studio.sunnyart.common.ResourceNotFoundException;
import studio.sunnyart.project.ProjectService;
import studio.sunnyart.research.ResearchDtos.ExecutionResponse;
import studio.sunnyart.research.ResearchDtos.QuestionResponse;
import studio.sunnyart.research.ResearchDtos.StartResearchRequest;
import studio.sunnyart.research.ResearchDtos.StartResearchResponse;
import tools.jackson.databind.json.JsonMapper;

@Service
class ResearchService {

    private static final String RESOURCE = "Research";

    private final ProjectService projects;
    private final ExecutionRepository executions;
    private final ExecutionStateMachine stateMachine;
    private final ExecutionConfigFactory configs;
    private final ResearchDispatcher dispatcher;
    private final ResearchProperties properties;
    private final JdbcClient jdbc;
    private final JsonMapper json;

    ResearchService(ProjectService projects, ExecutionRepository executions, ExecutionStateMachine stateMachine,
            ExecutionConfigFactory configs, ResearchDispatcher dispatcher, ResearchProperties properties,
            JdbcClient jdbc, JsonMapper json) {
        this.projects = projects;
        this.executions = executions;
        this.stateMachine = stateMachine;
        this.configs = configs;
        this.dispatcher = dispatcher;
        this.properties = properties;
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Execution row and outbox message commit together (ADR-002 rule 1). */
    @Transactional
    public StartResearchResponse start(UUID ownerId, UUID projectId, StartResearchRequest request) {
        projects.get(ownerId, projectId);
        boolean hasText = request.question() != null && !request.question().isBlank();
        if (hasText == (request.questionId() != null)) {
            throw new InvalidRequestException("question", "give either question or questionId");
        }
        if (executions.lockUserAndCountActive(ownerId) >= properties.maxActivePerUser()) {
            throw new LimitExceededException("You already have " + properties.maxActivePerUser()
                    + " research runs in progress. Wait for one to finish or cancel it.");
        }
        UUID questionId = hasText ? createQuestion(projectId, request.question().strip())
                : requireQuestion(projectId, request.questionId());
        if (request.parentExecutionId() != null
                && !executions.existsInProject(request.parentExecutionId(), projectId)) {
            throw new ResourceNotFoundException(RESOURCE);
        }
        UUID id = Ids.newId();
        UUID correlationId = Ids.newId();
        executions.insert(id, projectId, questionId, ownerId,
                json.writeValueAsString(configs.create(request.limits())), request.parentExecutionId(),
                correlationId);
        dispatcher.dispatch(id, projectId, ownerId, correlationId, 1);
        return new StartResearchResponse(id, questionId, ExecutionStatus.PENDING);
    }

    /**
     * A run no worker holds is cancelled at once; otherwise the request is recorded and the
     * worker stops at its next step (the watchdog forces it after the grace period).
     */
    @Transactional
    public ExecutionResponse cancel(UUID ownerId, UUID id) {
        Execution execution = executions.lockOwned(ownerId, id)
                .orElseThrow(() -> new ResourceNotFoundException(RESOURCE));
        if (!execution.status().terminal()) {
            boolean notStarted = execution.status() != ExecutionStatus.RUNNING && !executions.hasOpenRun(id);
            if (notStarted) {
                stateMachine.cancelled(id);
            } else if (execution.cancelRequestedAt() == null) {
                jdbc.sql("""
                                UPDATE app.research_execution SET cancel_requested_at = now(), version = version + 1
                                WHERE id = ?
                                """)
                        .param(id).update();
            }
        }
        return get(ownerId, id);
    }

    @Transactional(readOnly = true)
    public ExecutionResponse get(UUID ownerId, UUID id) {
        return require(ownerId, id).toResponse();
    }

    Execution require(UUID ownerId, UUID id) {
        return executions.findOwned(ownerId, id).orElseThrow(() -> new ResourceNotFoundException(RESOURCE));
    }

    @Transactional(readOnly = true)
    public PageResponse<ExecutionResponse> list(UUID ownerId, UUID projectId, int page, int size) {
        projects.get(ownerId, projectId);
        long total = executions.countOwned(ownerId, projectId);
        List<ExecutionResponse> items = executions.listOwned(ownerId, projectId, size, page * size)
                .stream().map(Execution::toResponse).toList();
        return new PageResponse<>(items, page, size, total, (int) ((total + size - 1) / size));
    }

    @Transactional(readOnly = true)
    public PageResponse<QuestionResponse> questions(UUID ownerId, UUID projectId, int page, int size) {
        projects.get(ownerId, projectId);
        long total = jdbc.sql("SELECT count(*) FROM app.research_question WHERE project_id = ?")
                .param(projectId).query(Long.class).single();
        List<QuestionResponse> items = jdbc.sql("""
                        SELECT id, text, created_at FROM app.research_question WHERE project_id = ?
                        ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?
                        """)
                .params(projectId, size, page * size)
                .query((rs, row) -> new QuestionResponse(rs.getObject("id", UUID.class), rs.getString("text"),
                        rs.getTimestamp("created_at").toInstant()))
                .list();
        return new PageResponse<>(items, page, size, total, (int) ((total + size - 1) / size));
    }

    private UUID createQuestion(UUID projectId, String text) {
        UUID id = Ids.newId();
        jdbc.sql("INSERT INTO app.research_question (id, project_id, text, created_at) VALUES (?, ?, ?, now())")
                .params(id, projectId, text).update();
        return id;
    }

    private UUID requireQuestion(UUID projectId, UUID questionId) {
        return jdbc.sql("SELECT id FROM app.research_question WHERE id = ? AND project_id = ?")
                .params(questionId, projectId).query(UUID.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Question"));
    }
}

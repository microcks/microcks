/*
 * Copyright The Microcks Authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *  http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.microcks.service.workflow;

import io.microcks.domain.Request;
import io.microcks.domain.Response;
import io.microcks.domain.workflow.WorkflowModel.WorkflowRunStatus;
import io.microcks.domain.workflow.WorkflowModel.WorkflowStepResult;
import io.microcks.domain.workflow.WorkflowModel.WorkflowStepStatus;
import io.microcks.domain.workflow.WorkflowResult;
import io.microcks.repository.RequestRepository;
import io.microcks.repository.ResponseRepository;
import io.microcks.repository.workflow.WorkflowResultRepository;
import io.microcks.repository.workflow.WorkflowRunFilter;
import io.microcks.service.workflow.view.WorkflowLastResult;
import io.microcks.service.workflow.view.WorkflowRunCounts;
import io.microcks.service.workflow.view.WorkflowRunSummary;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Service bean around the runs of workflows, as {@code TestService} is around tests: it records what the runner reports
 * back for a run, ends as failed the runs it stopped reporting on, and reads the runs history. Runs are launched by
 * {@link WorkflowRunnerService}.
 * <p>
 * A run the runner stopped reporting on, whatever the reason (the minion restarted, lost its way to Microcks, ...)
 * would stay in progress for ever, and so would the Mock URL calls waiting for it. The delay is
 * {@code workflow.runs.report-timeout}, in seconds; it must be longer than what the minion goes without reporting: the
 * longest wait of a retry plus the time a step waits for its response.
 * @author SebastienDegodez
 */
@ApplicationScoped
public class WorkflowRunService {

   /** The reason a run that was not reported on is failed with. */
   public static final String NOT_REPORTED_MESSAGE = "The Arazzo minion stopped reporting";

   private static final Logger log = LoggerFactory.getLogger(WorkflowRunService.class);

   private final WorkflowResultRepository workflowResultRepository;
   private final RequestRepository requestRepository;
   private final ResponseRepository responseRepository;
   private final WorkflowMockCoherenceService workflowMockCoherenceService;
   private final long reportTimeoutSeconds;

   /**
    * Build a new WorkflowRunService with its required dependencies.
    * @param workflowResultRepository     The repository of the runs
    * @param requestRepository            The repository the requests of the steps are stored in
    * @param responseRepository           The repository the responses of the steps are stored in
    * @param workflowMockCoherenceService The service telling which example the mocks lack when a step fails
    * @param reportTimeoutSeconds         How long a run may go without a report, in seconds
    */
   @Inject
   public WorkflowRunService(WorkflowResultRepository workflowResultRepository, RequestRepository requestRepository,
         ResponseRepository responseRepository, WorkflowMockCoherenceService workflowMockCoherenceService,
         @ConfigProperty(name = "workflow.runs.report-timeout", defaultValue = "600") long reportTimeoutSeconds) {
      this.workflowResultRepository = workflowResultRepository;
      this.requestRepository = requestRepository;
      this.responseRepository = responseRepository;
      this.workflowMockCoherenceService = workflowMockCoherenceService;
      this.reportTimeoutSeconds = reportTimeoutSeconds;
   }

   /**
    * @param runId The id of a run
    * @return The run, empty if it does not exist
    */
   public Optional<WorkflowResult> getRun(String runId) {
      return workflowResultRepository.findByIdOptional(runId);
   }

   /**
    * List a page of the runs of the workflows of a document, newest first. The history page, the recent runs of a
    * workflow and the last result of each workflow all read this same query.
    * @param documentId The id of the workflow document
    * @param filter     The filters the listed runs match
    * @param page       The page to list, from 0
    * @param size       The number of runs in a page
    * @return The runs of that page, newest first
    */
   public List<WorkflowRunSummary> getRuns(String documentId, WorkflowRunFilter filter, int page, int size) {
      return workflowResultRepository.findByDocumentIdAndFilter(documentId, filter, page, size).stream()
            .map(WorkflowRunService::summary).toList();
   }

   /**
    * Count the runs of the workflows of a document that match filters.
    * @param documentId The id of the workflow document
    * @param filter     The filters the counted runs match
    * @return How many runs match, and how many of them passed and failed
    */
   public WorkflowRunCounts countRuns(String documentId, WorkflowRunFilter filter) {
      return new WorkflowRunCounts(workflowResultRepository.countByDocumentIdAndFilter(documentId, filter),
            countEnded(documentId, filter, WorkflowRunStatus.SUCCESS),
            countEnded(documentId, filter, WorkflowRunStatus.FAILURE));
   }

   /**
    * @param documentId The id of a document
    * @param workflowId The id of a workflow of that document
    * @return The last run of that workflow; null when it never ran
    */
   public WorkflowRunSummary getLastRun(String documentId, String workflowId) {
      return getRuns(documentId, new WorkflowRunFilter(workflowId, null, null), 0, 1).stream().findFirst().orElse(null);
   }

   /**
    * @param lastRun The last run of a workflow; null when it never ran
    * @return How that run went
    */
   public static WorkflowLastResult lastResult(WorkflowRunSummary lastRun) {
      if (lastRun == null) {
         return WorkflowLastResult.NEVER_RUN;
      }
      return switch (lastRun.status()) {
         case SUCCESS -> WorkflowLastResult.PASSED;
         case FAILURE -> WorkflowLastResult.FAILED;
         case IN_PROGRESS -> WorkflowLastResult.IN_PROGRESS;
      };
   }

   /**
    * Record a step of a run, as the minion reports it when the step ends.
    * @param runId    The id of the run
    * @param step     The step, at the place the minion gives it in the execution order
    * @param request  The request the step sent; null when it sent none
    * @param response The response the step received; null when it received none
    * @return The run, empty if it does not exist
    */
   public Optional<WorkflowResult> recordStep(String runId, WorkflowStepResult step, Request request,
         Response response) {
      return workflowResultRepository.findByIdOptional(runId).map(run -> {
         refuseIfEnded(run);
         String testCaseId = request == null ? null : runId + "-" + step.index();
         // The index the minion gives is the execution order: a step reported again keeps its slot.
         List<WorkflowStepResult> steps = new ArrayList<>(
               run.getSteps().stream().filter(recorded -> recorded.index() != step.index()).toList());
         steps.add(new WorkflowStepResult(step.index(), step.stepId(), step.operation(), step.status(),
               step.statusCode(), step.elapsedTime(), step.criteria(), step.outputs(), testCaseId, step.message(),
               step.requestUrl(), step.parameters(), step.outputOrigins()));
         steps.sort(Comparator.comparingInt(WorkflowStepResult::index));
         run.setSteps(steps);
         run.setLastReportDate(new Date());
         workflowMockCoherenceService.missingExample(run, step).ifPresent(run::setMissingExample);
         replaceIfStillInProgress(run);
         if (request != null) {
            storeExchange(testCaseId, request, response);
         }
         return run;
      });
   }

   /**
    * The request and response of a step are stored as those of tests, under the run and the index of the step; so are
    * the call a session received for a step of its verification.
    */
   public void storeExchange(String testCaseId, Request request, Response response) {
      request.setTestCaseId(testCaseId);
      if (response != null) {
         response.setTestCaseId(testCaseId);
         request.setResponseId(responseRepository.save(response).getId());
      }
      requestRepository.save(request);
   }

   /**
    * Record the end of a run, as the minion reports it.
    * @param runId       The id of the run
    * @param status      How the run ended
    * @param outputs     The outputs of the workflow, by name
    * @param elapsedTime How long the run took, in milliseconds
    * @param message     Why the run failed when no step tells it; null otherwise
    * @return The run, empty if it does not exist
    */
   public Optional<WorkflowResult> recordOutcome(String runId, WorkflowRunStatus status, Map<String, Object> outputs,
         long elapsedTime, String message) {
      return workflowResultRepository.findByIdOptional(runId).map(run -> {
         refuseIfEnded(run);
         run.setStatus(status);
         run.setOutputs(outputs);
         run.setElapsedTime(elapsedTime);
         run.setMessage(message);
         judgeExample(run);
         replaceIfStillInProgress(run);
         return run;
      });
   }

   /**
    * End as failed the runs in progress that got no report for longer than {@code workflow.runs.report-timeout}.
    * @param now The date to count the timeout from
    * @return How many runs were failed
    */
   public int failStalledRuns(Date now) {
      Date cutoff = new Date(now.getTime() - reportTimeoutSeconds * 1000L);
      int failed = 0;
      for (WorkflowResult stalled : workflowResultRepository.findInProgressNotReportedSince(cutoff)) {
         WorkflowResult run = workflowResultRepository.failIfNotReportedSince(stalled.getId(), cutoff,
               NOT_REPORTED_MESSAGE);
         if (run != null) {
            failed++;
            if (run.getExample() != null) {
               judgeExample(run);
               workflowResultRepository.save(run);
            }
            log.warn("Run [{}] of workflow {} got no report for {} seconds and has been failed", run.getId(),
                  run.getWorkflowId(), reportTimeoutSeconds);
         }
      }
      return failed;
   }

   /** Once a run ended, the example it plays is judged on it; the run keeps its own result. */
   static void judgeExample(WorkflowResult run) {
      if (run.getExample() != null) {
         run.setExample(WorkflowExampleJudge.judge(run.getExample(), run));
      }
   }

   /** The run is written only if it is still in progress, as the expiry may have ended it since it was read. */
   private void replaceIfStillInProgress(WorkflowResult run) {
      if (!workflowResultRepository.replaceIfInProgress(run)) {
         throw new WorkflowRunEndedException(run.getId());
      }
   }

   /** A run takes reports while it is in progress; once it ended, they change nothing. */
   private static void refuseIfEnded(WorkflowResult run) {
      if (run.getStatus() != WorkflowRunStatus.IN_PROGRESS) {
         throw new WorkflowRunEndedException(run.getId());
      }
   }

   /** The runs that ended so among those the filters keep: none when the filters keep another result. */
   private long countEnded(String documentId, WorkflowRunFilter filter, WorkflowRunStatus result) {
      if (filter.result() != null && filter.result() != result) {
         return 0;
      }
      return workflowResultRepository.countByDocumentIdAndFilter(documentId,
            new WorkflowRunFilter(filter.workflowId(), filter.target(), result));
   }

   /**
    * The history shows a failed run with the step it failed at: its last failed step, as the attempts of a retried step
    * before it fail too. A run that passed failed at no step, even when some attempts of a retried step failed.
    */
   private static WorkflowRunSummary summary(WorkflowResult run) {
      String failedStepId = run.getStatus() != WorkflowRunStatus.FAILURE ? null
            : run.getSteps().stream().filter(step -> step.status() == WorkflowStepStatus.FAILED)
                  .map(WorkflowStepResult::stepId).reduce((first, last) -> last).orElse(null);
      return new WorkflowRunSummary(run.getId(), run.getNumber(), run.getWorkflowId(), run.getTarget(), run.getStatus(),
            failedStepId, run.getStartedDate(), run.getElapsedTime(),
            run.getExample() == null ? null : run.getExample().name(),
            run.getExample() == null ? null : run.getExample().verdict(), run.getOrigin());
   }
}

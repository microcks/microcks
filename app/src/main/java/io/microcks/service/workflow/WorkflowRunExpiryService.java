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

import io.microcks.domain.workflow.WorkflowResult;
import io.microcks.repository.workflow.WorkflowResultRepository;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Date;

/**
 * Ends as failed the runs the Arazzo minion stopped reporting on, whatever the reason (the minion restarted, lost its
 * way to Microcks, ...): they would stay in progress for ever, and so would the Mock URL calls waiting for them. The
 * delay is {@code workflow.runs.report-timeout}, in seconds; it must be longer than what the minion goes without
 * reporting: the longest wait of a retry plus the time a step waits for its response.
 * @author SebastienDegodez
 */
@ApplicationScoped
public class WorkflowRunExpiryService {

   /** The reason a run that was not reported on is failed with. */
   public static final String MESSAGE = "The Arazzo minion stopped reporting";

   private static final Logger log = LoggerFactory.getLogger(WorkflowRunExpiryService.class);

   private final WorkflowResultRepository workflowResultRepository;
   private final long reportTimeoutSeconds;

   /**
    * Build a new WorkflowRunExpiryService with its required dependencies.
    * @param workflowResultRepository The repository of the runs
    * @param reportTimeoutSeconds     How long a run may go without a report, in seconds
    */
   @Inject
   public WorkflowRunExpiryService(WorkflowResultRepository workflowResultRepository,
         @ConfigProperty(name = "workflow.runs.report-timeout", defaultValue = "600") long reportTimeoutSeconds) {
      this.workflowResultRepository = workflowResultRepository;
      this.reportTimeoutSeconds = reportTimeoutSeconds;
   }

   /**
    * End as failed the runs in progress that got no report for longer than the timeout.
    * @param now The date to count the timeout from
    * @return How many runs were failed
    */
   public int failStalledRuns(Date now) {
      Date cutoff = new Date(now.getTime() - reportTimeoutSeconds * 1000L);
      int failed = 0;
      for (WorkflowResult stalled : workflowResultRepository.findInProgressNotReportedSince(cutoff)) {
         WorkflowResult run = workflowResultRepository.failIfNotReportedSince(stalled.getId(), cutoff, MESSAGE);
         if (run != null) {
            failed++;
            if (run.getExample() != null) {
               run.setExample(WorkflowExampleJudge.judge(run.getExample(), run));
               workflowResultRepository.save(run);
            }
            log.warn("Run [{}] of workflow {} got no report for {} seconds and has been failed", run.getId(),
                  run.getWorkflowId(), reportTimeoutSeconds);
         }
      }
      return failed;
   }
}

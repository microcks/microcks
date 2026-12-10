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
import io.microcks.domain.workflow.WorkflowModel.WorkflowRunStatus;
import io.microcks.repository.workflow.WorkflowResultRepository;
import io.microcks.service.arazzo.ArazzoRunService;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Runs the minion stopped reporting on, which would stay in progress for ever.
 *
 * <pre>
 * Feature: Ending the runs the minion stopped reporting on (workflow.runs.report-timeout, 10 minutes by default)
 *   Scenario: A run that got no report for longer than the timeout fails, with the reason
 *   Scenario: A run that reported within the timeout stays in progress
 *   Scenario: A run that ended is left as it is
 *   Scenario: A report arriving once the run was ended is refused
 *   Scenario: A report read before the expiry does not replace the failure it wrote
 * </pre>
 * 
 * @author SebastienDegodez
 */
@QuarkusTest
class WorkflowRunExpiryServiceTest {

   private static final long MINUTE = 60_000L;

   @Inject
   private WorkflowRunExpiryService service;

   @Inject
   private ArazzoRunService arazzoRunService;

   @Inject
   private WorkflowResultRepository repository;

   @Test
   void aRunThatGotNoReportForLongerThanTheTimeoutFailsWithTheReason() {
      WorkflowResult stalled = aRun(WorkflowRunStatus.IN_PROGRESS, 11 * MINUTE);

      assertEquals(1, service.failStalledRuns(new Date()));

      WorkflowResult failed = reload(stalled);
      assertEquals(WorkflowRunStatus.FAILURE, failed.getStatus());
      assertEquals("The Arazzo minion stopped reporting", failed.getMessage());
   }

   @Test
   void aRunThatReportedWithinTheTimeoutStaysInProgress() {
      WorkflowResult running = aRun(WorkflowRunStatus.IN_PROGRESS, 9 * MINUTE);

      assertEquals(0, service.failStalledRuns(new Date()));

      assertEquals(WorkflowRunStatus.IN_PROGRESS, reload(running).getStatus());
   }

   @Test
   void aRunThatEndedIsLeftAsItIs() {
      WorkflowResult ended = aRun(WorkflowRunStatus.SUCCESS, 60 * MINUTE);

      assertEquals(0, service.failStalledRuns(new Date()));

      WorkflowResult kept = reload(ended);
      assertEquals(WorkflowRunStatus.SUCCESS, kept.getStatus());
      assertNull(kept.getMessage());
   }

   @Test
   void aReportArrivingOnceTheRunWasEndedIsRefused() {
      WorkflowResult stalled = aRun(WorkflowRunStatus.IN_PROGRESS, 11 * MINUTE);
      service.failStalledRuns(new Date());

      assertThrows(WorkflowRunEndedException.class,
            () -> arazzoRunService.recordOutcome(stalled.getId(), WorkflowRunStatus.SUCCESS, null, 1, null));
      assertEquals(WorkflowRunStatus.FAILURE, reload(stalled).getStatus());
   }

   @Test
   void aReportReadBeforeTheExpiryDoesNotReplaceTheFailure() {
      WorkflowResult stalled = aRun(WorkflowRunStatus.IN_PROGRESS, 11 * MINUTE);
      WorkflowResult readBeforeTheExpiry = reload(stalled);
      service.failStalledRuns(new Date());
      readBeforeTheExpiry.setStatus(WorkflowRunStatus.SUCCESS);
      readBeforeTheExpiry.setMessage(null);

      assertFalse(repository.replaceIfInProgress(readBeforeTheExpiry));

      WorkflowResult kept = reload(stalled);
      assertEquals(WorkflowRunStatus.FAILURE, kept.getStatus());
      assertEquals(WorkflowRunExpiryService.MESSAGE, kept.getMessage());
   }

   private WorkflowResult aRun(WorkflowRunStatus status, long silentFor) {
      WorkflowResult run = new WorkflowResult();
      run.setDocumentId("6719f0c2a1b2c3d4e5f60001");
      run.setWorkflowId("readThenReprice");
      run.setStatus(status);
      run.setStartedDate(new Date(System.currentTimeMillis() - silentFor - MINUTE));
      run.setLastReportDate(new Date(System.currentTimeMillis() - silentFor));
      return repository.saveNumbered(run);
   }

   private WorkflowResult reload(WorkflowResult run) {
      return repository.findByIdOptional(run.getId()).orElseThrow();
   }
}

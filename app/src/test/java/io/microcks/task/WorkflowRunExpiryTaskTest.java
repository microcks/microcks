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
package io.microcks.task;

import io.microcks.domain.workflow.WorkflowResult;
import io.microcks.domain.workflow.WorkflowModel.WorkflowRunStatus;
import io.microcks.repository.workflow.WorkflowResultRepository;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.util.Date;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The task that ends the runs the minion stopped reporting on, with the delay of {@code workflow.runs.report-timeout}.
 *
 * <pre>
 * Feature: Expiring runs on a schedule
 *   Scenario: The task fails the runs silent for longer than the configured timeout, and only those
 * </pre>
 * 
 * @author SebastienDegodez
 */
@QuarkusTest
@TestProfile(WorkflowRunExpiryTaskTest.ShortTimeout.class)
class WorkflowRunExpiryTaskTest {

   /** A run may go 60 seconds without a report. */
   public static class ShortTimeout implements QuarkusTestProfile {

      @Override
      public Map<String, String> getConfigOverrides() {
         return Map.of("workflow.runs.report-timeout", "60");
      }
   }

   @Inject
   private WorkflowRunExpiryTask task;

   @Inject
   private WorkflowResultRepository repository;

   @Test
   void theTaskFailsTheRunsSilentForLongerThanTheConfiguredTimeoutAndOnlyThose() {
      WorkflowResult silent = aRun(90_000L);
      WorkflowResult reporting = aRun(30_000L);

      task.failStalledRuns();

      assertEquals(WorkflowRunStatus.FAILURE, repository.findByIdOptional(silent.getId()).orElseThrow().getStatus());
      assertEquals(WorkflowRunStatus.IN_PROGRESS,
            repository.findByIdOptional(reporting.getId()).orElseThrow().getStatus());
   }

   private WorkflowResult aRun(long silentFor) {
      WorkflowResult run = new WorkflowResult();
      run.setDocumentId("6719f0c2a1b2c3d4e5f60001");
      run.setStatus(WorkflowRunStatus.IN_PROGRESS);
      run.setStartedDate(new Date(System.currentTimeMillis() - silentFor));
      run.setLastReportDate(new Date(System.currentTimeMillis() - silentFor));
      return repository.saveNumbered(run);
   }
}

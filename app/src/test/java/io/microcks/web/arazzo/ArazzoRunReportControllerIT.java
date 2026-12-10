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
package io.microcks.web.arazzo;

import io.microcks.domain.workflow.WorkflowResult;
import io.microcks.domain.workflow.WorkflowModel.WorkflowRunStatus;
import io.microcks.repository.workflow.WorkflowResultRepository;
import io.microcks.web.AbstractBaseIT;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.RestAssured;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * What Microcks answers to the reports of the minion about a run.
 *
 * <pre>
 * Feature: Reports of a run
 *   Scenario: An outcome without status is refused with 400
 *   Scenario: An outcome with a status Microcks does not know is refused with 400
 *   Scenario: An outcome saying the run is still in progress is refused with 400
 *   Scenario: A step reported for a run that ended is refused with 409 and changes nothing
 *   Scenario: An outcome reported for a run that ended is refused with 409 and changes nothing
 *   Scenario: A report of an unknown run is not found
 * </pre>
 * 
 * @author SebastienDegodez
 */
@QuarkusTest
class ArazzoRunReportControllerIT extends AbstractBaseIT {

   private static final String STEP = "{\"index\": 0, \"stepId\": \"readPastry\", \"status\": \"PASSED\","
         + " \"operation\": {\"sourceName\": \"pastryApi\", \"operationId\": \"GetPastryByName\", \"method\": \"GET\","
         + " \"path\": \"/pastry/{name}\"}, \"statusCode\": 200, \"elapsedTime\": 3,"
         + " \"criteria\": [], \"outputs\": {}, \"parameters\": []}";

   @Inject
   private WorkflowResultRepository workflowResultRepository;

   @Test
   void anOutcomeWithoutStatusIsRefused() {
      WorkflowResult run = aRun(WorkflowRunStatus.IN_PROGRESS);

      assertEquals(400, postOutcome(run, "{\"outputs\": {}, \"elapsedTime\": 1}"));
      assertEquals(WorkflowRunStatus.IN_PROGRESS, reload(run).getStatus());
   }

   @ParameterizedTest
   @ValueSource(strings = { "BROKEN", "success", "IN_PROGRESS" })
   void anOutcomeWhoseStatusIsNotAnEndOfRunIsRefused(String status) {
      WorkflowResult run = aRun(WorkflowRunStatus.IN_PROGRESS);

      assertEquals(400, postOutcome(run, "{\"status\": \"" + status + "\", \"outputs\": {}, \"elapsedTime\": 1}"));
      assertEquals(WorkflowRunStatus.IN_PROGRESS, reload(run).getStatus());
   }

   @Test
   void aStepReportedForARunThatEndedIsRefusedAndChangesNothing() {
      WorkflowResult run = aRun(WorkflowRunStatus.FAILURE);

      int status = RestAssured.given().contentType("application/json").body(STEP).when()
            .post("/api/workflows/runs/" + run.getId() + "/steps").statusCode();

      assertEquals(409, status);
      assertEquals(List.of(), reload(run).getSteps());
   }

   @Test
   void anOutcomeReportedForARunThatEndedIsRefusedAndChangesNothing() {
      WorkflowResult run = aRun(WorkflowRunStatus.FAILURE);

      assertEquals(409, postOutcome(run, "{\"status\": \"SUCCESS\", \"outputs\": {\"a\": 1}, \"elapsedTime\": 7}"));

      WorkflowResult kept = reload(run);
      assertEquals(WorkflowRunStatus.FAILURE, kept.getStatus());
      assertNull(kept.getOutputs());
   }

   @Test
   void aReportOfAnUnknownRunIsNotFound() {
      int status = RestAssured.given().contentType("application/json").body(STEP).when()
            .post("/api/workflows/runs/6719f0c2a1b2c3d4e5f60000/steps").statusCode();

      assertEquals(404, status);
   }

   private WorkflowResult aRun(WorkflowRunStatus status) {
      WorkflowResult run = new WorkflowResult();
      run.setDocumentId("6719f0c2a1b2c3d4e5f60001");
      run.setWorkflowId("readThenReprice");
      run.setStatus(status);
      run.setStartedDate(new Date());
      run.setLastReportDate(new Date());
      run.setMessage(null);
      run.setOutputs(null);
      return workflowResultRepository.saveNumbered(run);
   }

   private WorkflowResult reload(WorkflowResult run) {
      return workflowResultRepository.findByIdOptional(run.getId()).orElseThrow();
   }

   private static int postOutcome(WorkflowResult run, String body) {
      return RestAssured.given().contentType("application/json").body(body).when()
            .post("/api/workflows/runs/" + run.getId() + "/outcome").statusCode();
   }
}

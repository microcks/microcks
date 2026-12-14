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
package io.microcks.web.workflow;

import jakarta.ws.rs.core.Response;
import jakarta.inject.Inject;
import io.quarkus.test.junit.QuarkusTest;
import io.microcks.service.arazzo.ArazzoMinionClient;
import org.junit.jupiter.api.BeforeEach;
import io.quarkus.test.junit.QuarkusMock;
import io.microcks.domain.workflow.WorkflowDocument;
import io.microcks.domain.workflow.WorkflowResult;
import io.microcks.domain.workflow.WorkflowModel.WorkflowRunStatus;
import io.microcks.service.workflow.WorkflowDocumentService;
import io.microcks.service.ArtifactInfo;
import io.microcks.service.arazzo.RecordingMinionClient;
import io.microcks.service.ServiceService;
import io.microcks.service.workflow.WorkflowRunService;
import io.microcks.service.workflow.WorkflowRunnerService;
import io.microcks.web.arazzo.ArazzoRunReportController;
import io.microcks.web.workflow.dto.WorkflowRunLaunchDTO;
import io.microcks.web.arazzo.dto.ArazzoRunOutcomeDTO;
import io.microcks.web.arazzo.dto.ArazzoStepReportDTO;
import io.microcks.web.arazzo.ArazzoMinionContractTest;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests of the run endpoints as the UI and the Arazzo minion call them, on the run use case with the minion at its
 * boundary.
 * @author SebastienDegodez
 */
@QuarkusTest
class WorkflowRunControllerTest {

   private final RecordingMinionClient minion = new RecordingMinionClient();

   /** The minion stays at the boundary: runs are recorded, not executed. */
   @BeforeEach
   void recordTheRunsHandedToTheMinion() {
      minion.reset();
      QuarkusMock.installMockForType(minion, ArazzoMinionClient.class);
   }

   private static final String FIXTURES = "/io/microcks/service/arazzo/";
   private static final ObjectMapper JSON = new ObjectMapper();

   @Inject
   private WorkflowRunnerService workflowRunnerService;

   @Inject
   private WorkflowRunService workflowRunService;

   @Inject
   private WorkflowDocumentService arazzoDocumentService;

   @Inject
   private ServiceService serviceService;

   @Test
   void aLaunchedRunIsCreatedAtItsUrlThenRecordedAsTheMinionReportsIt() throws Exception {
      WorkflowRunController controller = new WorkflowRunController(workflowRunnerService, workflowRunService);
      ArazzoRunReportController reports = new ArazzoRunReportController(workflowRunService);
      WorkflowDocument document = pastryScenariosAreImported("pastry-scenarios.arazzo.yaml");

      Response launched = controller.launchRun(document.getId(), "readThenReprice",
            new WorkflowRunLaunchDTO(Map.of("pastry", "Eclair Cafe", "newPrice", 2.6), 10000L));

      WorkflowResult run = (WorkflowResult) launched.getEntity();
      assertEquals(201, launched.getStatus());
      assertEquals(URI.create("/api/workflows/runs/" + run.getId()), URI.create(launched.getLocation().getPath()));
      assertEquals(204, reports.reportStep(run.getId(), contract("passedStep", ArazzoStepReportDTO.class)).getStatus());
      assertEquals(204,
            reports.reportOutcome(run.getId(), contract("runOutcome", ArazzoRunOutcomeDTO.class)).getStatus());
      WorkflowResult reported = (WorkflowResult) controller.getRun(run.getId()).getEntity();
      assertEquals(WorkflowRunStatus.SUCCESS, reported.getStatus());
      assertEquals("readPastry " + run.getId() + "-0",
            reported.getSteps().get(0).stepId() + " " + reported.getSteps().get(0).testCaseId());
   }

   @Test
   void aWorkflowThatCannotRunIsABadRequestWithItsReason() throws Exception {
      WorkflowRunController controller = new WorkflowRunController(workflowRunnerService, workflowRunService);
      WorkflowDocument document = pastryScenariosAreImported("pastry-delete.arazzo.yaml");

      Response refused = controller.launchRun(document.getId(), "readThenReprice",
            new WorkflowRunLaunchDTO(Map.of(), null));

      assertEquals(400, refused.getStatus());
      assertEquals("Workflow readThenReprice cannot run: Operation DeletePastry not found in API Pastry - 2.0 2.0.0",
            refused.getEntity());
   }

   /** S8: a run missing an input is a bad request naming the input. */
   @Test
   void aRunMissingAnInputIsABadRequestNamingIt() throws Exception {
      WorkflowRunController controller = new WorkflowRunController(workflowRunnerService, workflowRunService);
      WorkflowDocument document = pastryScenariosAreImported("pastry-scenarios.arazzo.yaml");

      Response refused = controller.launchRun(document.getId(), "readThenReprice",
            new WorkflowRunLaunchDTO(Map.of("pastry", "Eclair Cafe"), null));

      assertEquals(400, refused.getStatus());
      assertEquals("Missing input: newPrice", refused.getEntity());
   }

   @Test
   void anUnknownDocumentOrRunIsNotFoundAndAnUnknownWorkflowIsABadRequest() throws Exception {
      WorkflowRunController controller = new WorkflowRunController(workflowRunnerService, workflowRunService);
      ArazzoRunReportController reports = new ArazzoRunReportController(workflowRunService);
      WorkflowDocument document = pastryScenariosAreImported("pastry-scenarios.arazzo.yaml");

      assertEquals(404,
            controller.launchRun("unknown", "readThenReprice", new WorkflowRunLaunchDTO(Map.of(), null)).getStatus());
      Response refused = controller.launchRun(document.getId(), "unknown", new WorkflowRunLaunchDTO(Map.of(), null));
      assertEquals("400 text/plain Unknown workflow: unknown",
            refused.getStatus() + " " + refused.getMediaType() + " " + refused.getEntity());
      assertEquals(404, controller.getRun("unknown").getStatus());
      assertEquals(404, reports.reportStep("unknown", contract("passedStep", ArazzoStepReportDTO.class)).getStatus());
      assertEquals(404,
            reports.reportOutcome("unknown", contract("runOutcome", ArazzoRunOutcomeDTO.class)).getStatus());
   }

   @Test
   void aRunIsLaunchedAgainstTheImplementationsGivenForItsSources() throws Exception {
      WorkflowRunController controller = new WorkflowRunController(workflowRunnerService, workflowRunService);
      WorkflowDocument document = pastryScenariosAreImported("pastry-scenarios.arazzo.yaml");

      Response launched = controller.launchRun(document.getId(), "readThenReprice",
            new WorkflowRunLaunchDTO(Map.of("pastry", "Eclair Cafe", "newPrice", 2.6), null,
                  Map.of("pastryApi", "http://localhost:8080"), null));

      WorkflowResult run = (WorkflowResult) launched.getEntity();
      assertEquals(201, launched.getStatus());
      assertEquals("IMPLEMENTATIONS pastryApi http://localhost:8080",
            run.getTarget() + " " + run.getSources().get(0).sourceName() + " " + run.getSources().get(0).baseUrl());
   }

   @Test
   void aRunWithAnUnknownSecretIsABadRequestWithItsReason() throws Exception {
      WorkflowRunController controller = new WorkflowRunController(workflowRunnerService, workflowRunService);
      WorkflowDocument document = pastryScenariosAreImported("pastry-scenarios.arazzo.yaml");

      Response refused = controller.launchRun(document.getId(), "readThenReprice",
            new WorkflowRunLaunchDTO(Map.of("pastry", "Eclair Cafe", "newPrice", 2.6), null,
                  Map.of("pastryApi", "http://localhost:8080"), "unknown-secret"));

      assertEquals(400, refused.getStatus());
      assertEquals("Secret 'unknown-secret' not found. Please ensure the secret exists before running the workflow.",
            refused.getEntity());
   }

   private static <T> T contract(String part, Class<T> type) throws IOException {
      return JSON.treeToValue(ArazzoMinionContractTest.contract().get(part), type);
   }

   private WorkflowDocument pastryScenariosAreImported(String fixture) throws Exception {
      File contract = new File(
            WorkflowRunControllerTest.class.getResource(FIXTURES + "api-pastry-2.0.openapi.yaml").toURI());
      serviceService.importServiceDefinition(contract, null, new ArtifactInfo("api-pastry-2.0.openapi.yaml", true));
      WorkflowDocument imported = arazzoDocumentService.importArazzoDocument(fixture(fixture));
      arazzoDocumentService.importWorkflowMetadata(fixture("pastry.arazzo-metadata.yaml"));
      return arazzoDocumentService.getDocument(imported.getId()).orElseThrow();
   }

   private static String fixture(String fileName) throws IOException {
      try (InputStream stream = WorkflowRunControllerTest.class.getResourceAsStream(FIXTURES + fileName)) {
         return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
      }
   }
}

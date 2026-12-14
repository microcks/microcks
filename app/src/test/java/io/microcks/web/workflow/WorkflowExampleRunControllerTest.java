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

import org.junit.jupiter.api.BeforeEach;
import io.quarkus.test.junit.QuarkusMock;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import io.microcks.domain.workflow.WorkflowDocument;
import io.microcks.service.workflow.view.WorkflowExampleLaunch;
import io.microcks.domain.workflow.WorkflowResult;
import io.microcks.service.workflow.WorkflowDocumentService;
import io.microcks.service.arazzo.ArazzoMinionClient;
import io.microcks.service.ArtifactInfo;
import io.microcks.service.arazzo.RecordingMinionClient;
import io.microcks.service.ServiceService;
import io.microcks.service.workflow.WorkflowRunService;
import io.microcks.service.workflow.WorkflowRunnerService;
import io.microcks.web.workflow.dto.WorkflowRunLaunchDTO;

import org.junit.jupiter.api.Test;
import jakarta.ws.rs.core.Response;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests of the endpoints playing the recorded examples of a workflow, as the run dialog and a CI call them, on the run
 * use case with the minion at its boundary.
 * @author SebastienDegodez
 */
@QuarkusTest
class WorkflowExampleRunControllerTest {

   private static final String FIXTURES = "/io/microcks/service/arazzo/";
   private static final String EXAMPLES = "examples.arazzo-examples.yaml";

   @Inject
   private WorkflowRunnerService workflowRunnerService;

   @Inject
   private WorkflowRunService workflowRunService;

   @Inject
   private WorkflowDocumentService arazzoDocumentService;

   @Inject
   private ServiceService serviceService;

   private final RecordingMinionClient minion = new RecordingMinionClient();

   /** The minion stays at the boundary: runs are recorded, not executed. */
   @BeforeEach
   void recordTheRunsHandedToTheMinion() {
      minion.reset();
      QuarkusMock.installMockForType(minion, ArazzoMinionClient.class);
   }

   @Test
   void aRunNamingAnExamplePlaysItWithItsInputs() throws Exception {
      WorkflowRunController controller = new WorkflowRunController(workflowRunnerService, workflowRunService);
      WorkflowDocument document = pastryScenariosWithExamples("recorded");

      Response launched = controller.launchRun(document.getId(), "readThenReprice",
            new WorkflowRunLaunchDTO(Map.of("pastry", "Ignored"), 10000L, null, null, null, null, "eclair-repriced"));

      WorkflowResult run = (WorkflowResult) launched.getEntity();
      assertEquals(201, launched.getStatus());
      assertEquals("eclair-repriced", run.getExample().name());
      assertEquals(Map.of("pastry", "Eclair Cafe", "newPrice", 2.6), minion.requests().get(0).inputs());
   }

   @Test
   void aRunNamingAnUnknownExampleIsABadRequestWithItsReason() throws Exception {
      WorkflowRunController controller = new WorkflowRunController(workflowRunnerService, workflowRunService);
      WorkflowDocument document = pastryScenariosWithExamples("recorded");

      Response refused = controller.launchRun(document.getId(), "readThenReprice",
            new WorkflowRunLaunchDTO(Map.of(), null, null, null, null, null, "eclair-flambe"));

      assertEquals(400, refused.getStatus());
      assertEquals("Workflow readThenReprice has no example eclair-flambe", refused.getEntity());
   }

   @Test
   void runningAllExamplesAnswersHowEachRunWasLaunched() throws Exception {
      WorkflowRunController controller = new WorkflowRunController(workflowRunnerService, workflowRunService);
      WorkflowDocument document = pastryScenariosWithExamples("missing-input");

      Response launched = controller.launchExampleRuns(document.getId(), "readThenReprice", new WorkflowRunLaunchDTO(
            null, 5000L, Map.of("pastryApi", "http://localhost:8080"), null, null, true, null));

      assertEquals(200, launched.getStatus());
      assertEquals(
            List.of("eclair-repriced 1 null", "millefeuille-repriced 2 null",
                  "eclair-without-price null Missing input: newPrice"),
            ((List<?>) launched.getEntity()).stream().map(WorkflowExampleLaunch.class::cast)
                  .map(launch -> launch.example() + " " + launch.number() + " " + launch.refusal()).toList());
      assertEquals(List.of("http://localhost:8080 true 5000", "http://localhost:8080 true 5000"),
            minion.requests().stream().map(request -> request.sources().get("pastryApi").baseUrl() + " "
                  + request.validateSchema() + " " + request.timeoutMS()).toList());
   }

   @Test
   void runningAllExamplesOfAnUnknownDocumentIsNotFoundAndOfAnUnknownWorkflowIsABadRequest() throws Exception {
      WorkflowRunController controller = new WorkflowRunController(workflowRunnerService, workflowRunService);
      WorkflowDocument document = pastryScenariosWithExamples("recorded");

      assertEquals(404, controller.launchExampleRuns("unknown", "readThenReprice", new WorkflowRunLaunchDTO(null, null))
            .getStatus());
      Response refused = controller.launchExampleRuns(document.getId(), "readTwice",
            new WorkflowRunLaunchDTO(null, null));
      assertEquals("400 text/plain Unknown workflow: readTwice",
            refused.getStatus() + " " + refused.getMediaType() + " " + refused.getEntity());
   }

   private WorkflowDocument pastryScenariosWithExamples(String examples) throws Exception {
      File contract = new File(
            WorkflowExampleRunControllerTest.class.getResource(FIXTURES + "api-pastry-2.0.openapi.yaml").toURI());
      serviceService.importServiceDefinition(contract, null, new ArtifactInfo("api-pastry-2.0.openapi.yaml", true));
      WorkflowDocument document = arazzoDocumentService.importArazzoDocument(fixture("pastry-scenarios.arazzo.yaml"));
      arazzoDocumentService.importWorkflowMetadata(fixture("pastry.arazzo-metadata.yaml"));
      arazzoDocumentService.importWorkflowExamples(exampleOf(examples));
      return document;
   }

   private static String fixture(String fileName) throws IOException {
      try (InputStream stream = WorkflowExampleRunControllerTest.class.getResourceAsStream(FIXTURES + fileName)) {
         return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
      }
   }

   private static String exampleOf(String example) throws IOException {
      String marker = "# example: " + example + " ";
      return Arrays.stream(fixture(EXAMPLES).split("\n---\n")).filter(document -> document.contains(marker)).findFirst()
            .orElseThrow(() -> new IllegalArgumentException(example + " is not in " + EXAMPLES));
   }
}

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

import io.microcks.domain.Request;
import io.microcks.domain.Response;
import io.microcks.domain.workflow.WorkflowDocument;
import io.microcks.domain.workflow.WorkflowResult;
import io.microcks.domain.workflow.WorkflowSession;
import io.microcks.domain.workflow.WorkflowSessionRecordedCall;
import io.microcks.domain.workflow.WorkflowModel.WorkflowStepResult;
import io.microcks.domain.workflow.WorkflowModel.WorkflowStepStatus;
import io.microcks.repository.RequestRepository;
import io.microcks.repository.ResponseRepository;
import io.microcks.repository.ServiceStateRepository;
import io.microcks.repository.workflow.WorkflowDocumentRepository;
import io.microcks.repository.workflow.WorkflowExampleRepository;
import io.microcks.repository.workflow.WorkflowResourceRepository;
import io.microcks.repository.workflow.WorkflowResultRepository;
import io.microcks.repository.workflow.WorkflowSessionRecordedCallRepository;
import io.microcks.repository.workflow.WorkflowSessionRepository;
import io.microcks.service.workflow.WorkflowDocumentService;
import io.microcks.web.AbstractBaseIT;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.RestAssured;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Integration tests of the deletion of an Arazzo document, which takes with it everything Microcks keeps for it, as the
 * deletion of an API does.
 *
 * <pre>
 * Feature: Deleting an Arazzo document
 *   Scenario: A deleted document is gone
 *   Scenario: Its raw contract is deleted with it
 *   Scenario: Its examples are deleted with it
 *   Scenario: Its runs and the exchanges of their steps are deleted with it
 *   Scenario: Its sessions and the calls they recorded are deleted with it
 *   Scenario: The state its sessions kept for the mocks is deleted with it
 *   Scenario: The documents of another title or version are left as they are
 *   Scenario: An unknown document is not found
 *   Scenario: A report of a run of the deleted document is not found
 * </pre>
 * 
 * @author SebastienDegodez
 */
@QuarkusTest
class ArazzoDocumentDeleteIT extends AbstractBaseIT {

   private static final String FIXTURES = "/io/microcks/service/arazzo/";

   @Inject
   private WorkflowDocumentService arazzoDocumentService;

   @Inject
   private WorkflowDocumentRepository workflowDocumentRepository;

   @Inject
   private WorkflowResourceRepository workflowResourceRepository;

   @Inject
   private WorkflowExampleRepository workflowExampleRepository;

   @Inject
   private WorkflowResultRepository workflowResultRepository;

   @Inject
   private WorkflowSessionRepository workflowSessionRepository;

   @Inject
   private WorkflowSessionRecordedCallRepository workflowSessionRecordedCallRepository;

   @Inject
   private RequestRepository requestRepository;

   @Inject
   private ResponseRepository responseRepository;

   @Inject
   private ServiceStateRepository serviceStateRepository;

   private WorkflowDocument pastry;
   private WorkflowDocument fulfilment;

   @BeforeEach
   void twoDocumentsAreImportedWithEverythingKeptForThem() throws Exception {
      pastry = arazzoDocumentService.importArazzoDocument(fixture("pastry-scenarios.arazzo.yaml"),
            "pastry.arazzo.yaml");
      fulfilment = arazzoDocumentService.importArazzoDocument(fixture("order-fulfilment.arazzo.yaml"));
      arazzoDocumentService.importWorkflowExamples(examples());
      keepARunASessionAndACall(pastry);
      keepARunASessionAndACall(fulfilment);
   }

   @Test
   void aDeletedDocumentIsGone() {
      assertEquals(204, delete(pastry.getId()));

      assertEquals(List.of("Order fulfilment"),
            workflowDocumentRepository.listAll().stream().map(WorkflowDocument::getTitle).toList());
   }

   @Test
   void itsRawContractIsDeletedWithIt() {
      delete(pastry.getId());

      assertEquals(List.of(fulfilment.getId()),
            workflowResourceRepository.listAll().stream().map(resource -> resource.getDocumentId()).toList());
   }

   @Test
   void itsExamplesAreDeletedWithIt() {
      assertEquals(3, workflowExampleRepository.count());

      delete(pastry.getId());

      assertEquals(0, workflowExampleRepository.count());
   }

   @Test
   void itsRunsAndTheExchangesOfTheirStepsAreDeletedWithIt() {
      delete(pastry.getId());

      assertEquals(List.of(fulfilment.getId()),
            workflowResultRepository.listAll().stream().map(WorkflowResult::getDocumentId).toList());
      assertEquals(1, requestRepository.count());
      assertEquals(1, responseRepository.count());
   }

   @Test
   void itsSessionsAndTheCallsTheyRecordedAreDeletedWithIt() {
      delete(pastry.getId());

      assertEquals(List.of(fulfilment.getId()),
            workflowSessionRepository.listAll().stream().map(WorkflowSession::getDocumentId).toList());
      assertEquals(1, workflowSessionRecordedCallRepository.count());
   }

   @Test
   void theStateItsSessionsKeptForTheMocksIsDeletedWithIt() {
      assertEquals(2, serviceStateRepository.count());

      delete(pastry.getId());

      assertEquals(List.of("workflow-session:" + sessionOf(fulfilment).getId() + ":step"),
            serviceStateRepository.listAll().stream().map(state -> state.getKey()).toList());
   }

   @Test
   void theDocumentsOfAnotherTitleOrVersionAreLeftAsTheyAre() throws Exception {
      WorkflowDocument newer = arazzoDocumentService
            .importArazzoDocument(fixture("pastry-scenarios.arazzo.yaml").replace("version: 1.0.0", "version: 2.0.0"));

      delete(pastry.getId());

      assertEquals(Set.of(fulfilment.getId(), newer.getId()),
            workflowDocumentRepository.listAll().stream().map(WorkflowDocument::getId).collect(Collectors.toSet()));
   }

   @Test
   void anUnknownDocumentIsNotFound() {
      assertEquals(404, delete("6719f0c2a1b2c3d4e5f60000"));
      assertEquals(2, workflowDocumentRepository.count());
   }

   @Test
   void aReportOfARunOfTheDeletedDocumentIsNotFound() {
      String runId = workflowResultRepository.listAll().stream()
            .filter(run -> run.getDocumentId().equals(pastry.getId())).findFirst().orElseThrow().getId();
      delete(pastry.getId());

      int status = RestAssured.given().contentType("application/json")
            .body("{\"status\": \"SUCCESS\", \"outputs\": {}, \"elapsedTime\": 1}").when()
            .post("/api/workflows/runs/" + runId + "/outcome").statusCode();

      assertEquals(404, status);
   }

   private WorkflowSession sessionOf(WorkflowDocument document) {
      return workflowSessionRepository.listAll().stream()
            .filter(session -> session.getDocumentId().equals(document.getId())).findFirst().orElseThrow();
   }

   private static int delete(String documentId) {
      return RestAssured.given().when().delete("/api/workflows/documents/" + documentId).statusCode();
   }

   /** A run with a step that kept its exchange, a session with a call it recorded. */
   private void keepARunASessionAndACall(WorkflowDocument document) {
      WorkflowResult run = new WorkflowResult();
      run.setDocumentId(document.getId());
      run.setDocumentTitle(document.getTitle());
      run.setDocumentVersion(document.getVersion());
      run.setWorkflowId(document.workflowIds().get(0));
      run.setStartedDate(new Date());
      run = workflowResultRepository.save(run);
      String testCaseId = run.getId() + "-0";
      Request request = new Request();
      request.setTestCaseId(testCaseId);
      Response response = new Response();
      response.setTestCaseId(testCaseId);
      responseRepository.save(response);
      requestRepository.save(request);
      run.setSteps(List.of(new WorkflowStepResult(0, "step", null, WorkflowStepStatus.PASSED, 200, 1, List.of(),
            Map.of(), testCaseId, null, null, List.of(), Map.of())));
      workflowResultRepository.save(run);

      WorkflowSession session = new WorkflowSession();
      session.setDocumentId(document.getId());
      session.setWorkflowId(document.workflowIds().get(0));
      session.setOpenedDate(new Date());
      session.setExpireAt(new Date(System.currentTimeMillis() + 3_600_000L));
      session = workflowSessionRepository.save(session);
      WorkflowSessionRecordedCall call = new WorkflowSessionRecordedCall();
      call.setSessionId(session.getId());
      call.setExpireAt(session.getExpireAt());
      workflowSessionRecordedCallRepository.save(call);
      serviceStateRepository.upsert("service-" + document.getId(), "workflow-session:" + session.getId() + ":step",
            "{}", session.getExpireAt());
   }

   private static String examples() throws IOException {
      return fixture("examples.arazzo-examples.yaml").split("\n---\n")[0].replace("# WorkflowExamples", "#");
   }

   private static String fixture(String fileName) throws IOException {
      try (InputStream stream = ArazzoDocumentDeleteIT.class.getResourceAsStream(FIXTURES + fileName)) {
         return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
      }
   }
}

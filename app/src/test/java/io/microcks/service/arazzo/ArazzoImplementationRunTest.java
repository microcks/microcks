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
package io.microcks.service.arazzo;

import io.microcks.service.workflow.WorkflowDocumentService;
import io.microcks.service.workflow.WorkflowRunService;
import io.microcks.service.workflow.WorkflowRunnerService;

import io.microcks.service.ArtifactInfo;
import io.microcks.service.ServiceService;
import jakarta.inject.Inject;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.BeforeEach;
import io.quarkus.test.junit.QuarkusMock;
import io.microcks.domain.workflow.WorkflowDocument;
import io.microcks.domain.Secret;
import io.microcks.domain.workflow.WorkflowResult;
import io.microcks.domain.workflow.WorkflowModel.WorkflowRunTarget;
import io.microcks.domain.workflow.WorkflowModel.WorkflowSourceTarget;
import io.microcks.repository.SecretRepository;
import io.microcks.repository.ServiceRepository;
import io.microcks.repository.workflow.WorkflowResultRepository;
import io.microcks.service.workflow.WorkflowRunImplementations;
import io.microcks.service.workflow.WorkflowRunRefusedException;
import io.microcks.test.workflow.WorkflowRunRequest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Acceptance tests of running an Arazzo workflow against implementation endpoints, entering through the run use case,
 * with the Arazzo minion standing at its boundary: one base URL per source description, and an optional secret whose
 * authorization the minion applies to every call.
 * @author SebastienDegodez
 */
@QuarkusTest
class ArazzoImplementationRunTest {

   private static final String FIXTURES = "/io/microcks/service/arazzo/";
   private static final String CUSTOMERS = "https://customers.staging.example";
   private static final String ORDERS = "https://orders.staging.example";
   private static final String PASTRY_IMPLEMENTATION = "http://localhost:8080";
   /** The inputs each workflow needs to be launched. */
   private static final Map<String, Map<String, Object>> INPUTS = Map.of("placeOrder", Map.of("customerId", "c-42"),
         "readThenReprice", Map.of("pastry", "Eclair Cafe", "newPrice", 2.6), "searchThenRead",
         Map.of("name", "Laurent"));

   @Inject
   private WorkflowRunnerService workflowRunnerService;

   @Inject
   private WorkflowRunService workflowRunService;

   @Inject
   private WorkflowDocumentService arazzoDocumentService;

   @Inject
   private ServiceService serviceService;

   @Inject
   private ServiceRepository serviceRepository;

   @Inject
   private SecretRepository secretRepository;

   @Inject
   private WorkflowResultRepository workflowResultRepository;

   private final RecordingMinionClient minion = new RecordingMinionClient();

   /** The minion stays at the boundary: runs are recorded, not executed. */
   @BeforeEach
   void recordTheRunsHandedToTheMinion() {
      minion.reset();
      QuarkusMock.installMockForType(minion, ArazzoMinionClient.class);
   }

   @Test
   void eachStepCallsTheBaseUrlSetForItsSource() throws Exception {
      WorkflowDocument document = orderFulfilmentIsImportedAndLinked();

      WorkflowResult run = launch(document, "placeOrder",
            new WorkflowRunImplementations(baseUrls("customerApi", CUSTOMERS, "orderApi", ORDERS), null));

      assertEquals(
            Map.of("customerApi",
                  new WorkflowRunRequest.Source(CUSTOMERS,
                        Map.of("SearchCustomers", new WorkflowRunRequest.Operation("GET", "/customers"), "GetCustomer",
                              new WorkflowRunRequest.Operation("GET", "/customers/{id}"))),
                  "orderApi",
                  new WorkflowRunRequest.Source(ORDERS,
                        Map.of("CreateOrder",
                              new WorkflowRunRequest.Operation("POST", "/orders", List.of("application/json"))))),
            minion.requests().get(0).sources());
      assertNull(minion.requests().get(0).secret());
      assertEquals(WorkflowRunTarget.IMPLEMENTATIONS, run.getTarget());
   }

   /** A source the workflow does not call needs no base URL: the run leaves it out. */
   @Test
   void aSourceTheWorkflowDoesNotCallNeedsNoBaseUrl() throws Exception {
      WorkflowDocument document = orderFulfilmentIsImportedAndLinked();

      WorkflowResult run = launch(document, "searchThenRead",
            new WorkflowRunImplementations(Map.of("customerApi", CUSTOMERS), null));

      assertEquals(List.of("customerApi"), List.copyOf(minion.requests().get(0).sources().keySet()));
      assertEquals(CUSTOMERS, minion.requests().get(0).sources().get("customerApi").baseUrl());
      assertEquals(List.of("customerApi"), run.getSources().stream().map(WorkflowSourceTarget::sourceName).toList());
   }

   /** A base URL given for a source the workflow does not call is still accepted, as before. */
   @Test
   void aBaseUrlForASourceTheWorkflowDoesNotCallIsAccepted() throws Exception {
      WorkflowDocument document = orderFulfilmentIsImportedAndLinked();

      WorkflowResult run = launch(document, "searchThenRead",
            new WorkflowRunImplementations(baseUrls("customerApi", CUSTOMERS, "orderApi", ORDERS), null));

      assertEquals(WorkflowRunTarget.IMPLEMENTATIONS, run.getTarget());
      assertEquals(CUSTOMERS, minion.requests().get(0).sources().get("customerApi").baseUrl());
   }

   @Test
   void aSelectedSecretAuthenticatesEveryCall() throws Exception {
      WorkflowDocument document = pastryScenariosAreImportedAndLinked();
      Secret secret = secretIsDefined("pastry-staging-token", "s3cr3t-t0k3n", "X-Pastry-Token");

      WorkflowResult run = launch(document, "readThenReprice",
            new WorkflowRunImplementations(Map.of("pastryApi", PASTRY_IMPLEMENTATION), "pastry-staging-token"));

      assertEquals(new WorkflowRunRequest.Secret("pastry-staging-token", null, null, "s3cr3t-t0k3n", "X-Pastry-Token"),
            minion.requests().get(0).secret());
      WorkflowResult stored = workflowResultRepository.findByIdOptional(run.getId()).orElseThrow();
      assertEquals(secret.getId() + " pastry-staging-token",
            stored.getSecretRef().getSecretId() + " " + stored.getSecretRef().getName());
   }

   @Test
   void aSecretWithUsernameAndPasswordIsHandedWithThem() throws Exception {
      WorkflowDocument document = pastryScenariosAreImportedAndLinked();
      Secret secret = new Secret();
      secret.setName("pastry-staging-basic");
      secret.setUsername("baker");
      secret.setPassword("croissant");
      secret.setCaCertPem("-----BEGIN CERTIFICATE-----");
      secretRepository.save(secret);

      launch(document, "readThenReprice",
            new WorkflowRunImplementations(Map.of("pastryApi", PASTRY_IMPLEMENTATION), "pastry-staging-basic"));

      assertEquals(new WorkflowRunRequest.Secret("pastry-staging-basic", "baker", "croissant", null, null),
            minion.requests().get(0).secret());
   }

   @Test
   void theRunRecordsWhichImplementationItTargeted() throws Exception {
      WorkflowDocument document = pastryScenariosAreImportedAndLinked();

      WorkflowResult run = launch(document, "readThenReprice",
            new WorkflowRunImplementations(Map.of("pastryApi", PASTRY_IMPLEMENTATION), null));

      WorkflowResult opened = workflowRunService.getRun(run.getId()).orElseThrow();
      String serviceId = serviceRepository.findByNameAndVersion("API Pastry - 2.0", "2.0.0").getId();
      assertEquals(WorkflowRunTarget.IMPLEMENTATIONS, opened.getTarget());
      assertEquals(
            List.of(
                  new WorkflowSourceTarget("pastryApi", serviceId, "API Pastry - 2.0", "2.0.0", PASTRY_IMPLEMENTATION)),
            opened.getSources());
      assertNull(opened.getSecretRef());
   }

   @Test
   void theTrailingSlashesOfABaseUrlAreLeftOut() throws Exception {
      WorkflowDocument document = pastryScenariosAreImportedAndLinked();

      WorkflowResult run = launch(document, "readThenReprice",
            new WorkflowRunImplementations(Map.of("pastryApi", " http://localhost:8080/api// "), null));

      assertEquals("http://localhost:8080/api", run.getSources().get(0).baseUrl());
      assertEquals("http://localhost:8080/api", minion.requests().get(0).sources().get("pastryApi").baseUrl());
   }

   @ParameterizedTest
   @CsvSource(delimiter = '|', value = {
         "orderApi | https://orders.staging.example | | Workflow placeOrder cannot run against implementations: "
               + "no base URL for source customerApi",
         "customerApi | '  ' | | Workflow placeOrder cannot run against implementations: "
               + "no base URL for source customerApi",
         "customerApi | customers.staging.example | | Workflow placeOrder cannot run against implementations: "
               + "the base URL of source customerApi is not an absolute http or https URL: customers.staging.example",
         "customerApi | ftp://customers.staging.example | | Workflow placeOrder cannot run against implementations: "
               + "the base URL of source customerApi is not an absolute http or https URL: "
               + "ftp://customers.staging.example",
         "customerApi | https://customers.staging.example | unknown-secret | Secret 'unknown-secret' not found. "
               + "Please ensure the secret exists before running the workflow." })
   void aRunAgainstImplementationsThatCannotReachThemIsRefused(String sourceName, String baseUrl, String secretName,
         String reason) throws Exception {
      WorkflowDocument document = orderFulfilmentIsImportedAndLinked();
      Map<String, String> baseUrls = baseUrls(sourceName, baseUrl, "orderApi", ORDERS);

      WorkflowRunRefusedException refused = assertThrows(WorkflowRunRefusedException.class,
            () -> workflowRunnerService.launchRun(document.getId(), "placeOrder", INPUTS.get("placeOrder"), 10000L,
                  new WorkflowRunImplementations(baseUrls, secretName)));

      assertEquals(reason, refused.getMessage());
      assertEquals(List.of(), workflowResultRepository.listAll());
      assertEquals(List.of(), minion.requests());
   }

   @Test
   void aRunAgainstImplementationsWithoutBaseUrlsIsRefused() throws Exception {
      WorkflowDocument document = pastryScenariosAreImportedAndLinked();

      WorkflowRunRefusedException refused = assertThrows(WorkflowRunRefusedException.class,
            () -> launch(document, "readThenReprice", new WorkflowRunImplementations(null, null)));

      assertEquals("Workflow readThenReprice cannot run against implementations: no base URL for source pastryApi",
            refused.getMessage());
   }

   /** A base URL given for a source the document does not link is refused, as in a mixed run, not ignored. */
   @Test
   void aRunAgainstImplementationsNamingAnUnknownSourceIsRefused() throws Exception {
      WorkflowDocument document = pastryScenariosAreImportedAndLinked();
      Map<String, String> baseUrls = baseUrls("pastryApi", "https://pastry.staging.example", "nope",
            "https://nope.staging.example");

      WorkflowRunRefusedException refused = assertThrows(WorkflowRunRefusedException.class,
            () -> launch(document, "readThenReprice", new WorkflowRunImplementations(baseUrls, null)));

      assertEquals("Workflow readThenReprice cannot run: nope is not a linked source of API Pastry scenarios 1.0.0",
            refused.getMessage());
      assertEquals(List.of(), workflowResultRepository.listAll());
      assertEquals(List.of(), minion.requests());
   }

   @Test
   void aRunAgainstTheMocksIsLaunchedWithoutImplementations() throws Exception {
      WorkflowDocument document = pastryScenariosAreImportedAndLinked();

      WorkflowResult run = launch(document, "readThenReprice", null);

      assertEquals(WorkflowRunTarget.MOCKS, run.getTarget());
      assertEquals("/rest/API+Pastry+-+2.0/2.0.0", minion.requests().get(0).sources().get("pastryApi").baseUrl());
   }

   private WorkflowResult launch(WorkflowDocument document, String workflowId,
         WorkflowRunImplementations implementations) throws WorkflowRunRefusedException {
      return workflowRunnerService
            .launchRun(document.getId(), workflowId, INPUTS.get(workflowId), 10000L, implementations).orElseThrow();
   }

   private static Map<String, String> baseUrls(String sourceName, String baseUrl, String otherName,
         String otherBaseUrl) {
      Map<String, String> baseUrls = new LinkedHashMap<>();
      baseUrls.put(sourceName, baseUrl);
      baseUrls.put(otherName, otherBaseUrl);
      return baseUrls;
   }

   private Secret secretIsDefined(String name, String token, String tokenHeader) {
      Secret secret = new Secret();
      secret.setName(name);
      secret.setDescription("Token of the staging implementation of API Pastry");
      secret.setToken(token);
      secret.setTokenHeader(tokenHeader);
      return secretRepository.save(secret);
   }

   private WorkflowDocument orderFulfilmentIsImportedAndLinked() throws Exception {
      apiIsImported("customer-api.openapi.yaml");
      apiIsImported("order-api.openapi.yaml");
      WorkflowDocument imported = arazzoDocumentService.importArazzoDocument(fixture("order-fulfilment.arazzo.yaml"));
      arazzoDocumentService.importWorkflowMetadata(fixture("order-fulfilment.arazzo-metadata.yaml"));
      return arazzoDocumentService.getDocument(imported.getId()).orElseThrow();
   }

   private WorkflowDocument pastryScenariosAreImportedAndLinked() throws Exception {
      apiIsImported("api-pastry-2.0.openapi.yaml");
      WorkflowDocument imported = arazzoDocumentService.importArazzoDocument(fixture("pastry-scenarios.arazzo.yaml"));
      arazzoDocumentService.importWorkflowMetadata(fixture("pastry.arazzo-metadata.yaml"));
      return arazzoDocumentService.getDocument(imported.getId()).orElseThrow();
   }

   private void apiIsImported(String fileName) throws Exception {
      File contract = new File(ArazzoImplementationRunTest.class.getResource(FIXTURES + fileName).toURI());
      serviceService.importServiceDefinition(contract, null, new ArtifactInfo(fileName, true));
   }

   private static String fixture(String fileName) throws IOException {
      try (InputStream stream = ArazzoImplementationRunTest.class.getResourceAsStream(FIXTURES + fileName)) {
         return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
      }
   }
}

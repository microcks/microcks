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

import io.microcks.web.AbstractBaseIT;
import io.microcks.testsupport.http.ResponseEntity;
import io.restassured.RestAssured;
import io.microcks.testsupport.http.HttpStatus;
import io.microcks.testsupport.http.HttpHeaders;
import io.microcks.service.workflow.view.WorkflowSourceLink;
import io.microcks.service.workflow.view.WorkflowStatus;
import io.microcks.domain.Service;
import io.microcks.repository.workflow.WorkflowDocumentRepository;
import io.microcks.repository.workflow.WorkflowExampleRepository;
import io.microcks.service.workflow.WorkflowDocumentService;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Integration tests of the import of WorkflowMetadata and WorkflowExamples through the artifact upload endpoint, as
 * secondary artifacts.
 * @author SebastienDegodez
 */
@QuarkusTest
class ArazzoMetadataUploadIT extends AbstractBaseIT {

   private static final String FIXTURES = "target/test-classes/io/microcks/service/arazzo/";

   @Inject
   private WorkflowDocumentService arazzoDocumentService;

   @Inject
   private WorkflowDocumentRepository workflowDocumentRepository;


   @Inject
   private WorkflowExampleRepository workflowExampleRepository;

   @AfterEach
   void deleteDocumentsAndMetadata() {
      workflowDocumentRepository.deleteAll();
      workflowExampleRepository.deleteAll();
      // Order API is missing at the start of each test.
      Service orderApi = serviceRepository.findByNameAndVersion("Order API", "1.0.0");
      if (orderApi != null) {
         serviceRepository.delete(orderApi);
      }
   }

   @Test
   void uploadingAnWorkflowMetadataAsASecondaryArtifactLinksTheSourcesOfItsDocument() {
      uploadArtifactFile(FIXTURES + "customer-api.openapi.yaml", true);
      uploadArtifactFile(FIXTURES + "order-fulfilment.arazzo.yaml", true);

      ResponseEntity<String> response = upload("order-fulfilment.arazzo-metadata.yaml");

      assertEquals(201, response.getStatusCode().value());
      assertEquals("Order fulfilment:1.0.0", response.getBody());
      assertEquals(List.of("customerApi -> Customer API 1.0.0: linked", "orderApi -> Order API 1.0.0: not linked"),
            arazzoDocumentService.getSourceLinks("Order fulfilment", "1.0.0").stream()
                  .map(ArazzoMetadataUploadIT::describe).toList());
      assertEquals(List.of("searchThenRead: runnable", "placeOrder: not runnable [API Order API 1.0.0 not found]"),
            arazzoDocumentService.getWorkflowStatuses("Order fulfilment", "1.0.0").stream()
                  .map(ArazzoMetadataUploadIT::describe).toList());
   }

   @Test
   void uploadingTheMissingApiLaterMakesItsWorkflowsRunnable() {
      uploadArtifactFile(FIXTURES + "customer-api.openapi.yaml", true);
      uploadArtifactFile(FIXTURES + "order-fulfilment.arazzo.yaml", true);
      upload("order-fulfilment.arazzo-metadata.yaml");

      uploadArtifactFile(FIXTURES + "order-api.openapi.yaml", true);

      assertEquals(List.of("searchThenRead: runnable", "placeOrder: runnable"), arazzoDocumentService
            .getWorkflowStatuses("Order fulfilment", "1.0.0").stream().map(ArazzoMetadataUploadIT::describe).toList());
   }

   @Test
   void uploadingExamplesBeforeTheirDocumentIsRefusedAndAfterIsAccepted() {
      ResponseEntity<String> refused = upload("recorded-examples.arazzo-examples.yaml");

      assertEquals(400, refused.getStatusCode().value());
      assertEquals(0, workflowExampleRepository.count());

      uploadArtifactFile(FIXTURES + "recorded-examples.arazzo.yaml", true);
      ResponseEntity<String> accepted = upload("recorded-examples.arazzo-examples.yaml");

      assertEquals(201, accepted.getStatusCode().value());
      assertEquals("Pastry examples:1.0.0", accepted.getBody());
      assertEquals(2, workflowExampleRepository.count());
   }

   @Test
   void uploadingAnWorkflowMetadataBeforeItsDocumentIsRefused() {
      ResponseEntity<String> refused = upload("order-fulfilment.arazzo-metadata.yaml");

      assertEquals(400, refused.getStatusCode().value());
      assertEquals("Import the Arazzo document Order fulfilment 1.0.0 before its metadata", refused.getBody());
   }

   private ResponseEntity<String> upload(String fixture) {
      io.restassured.response.Response response = RestAssured.given().multiPart("file", new File(FIXTURES + fixture))
            .when().post("/api/artifact/upload");
      return new ResponseEntity<>(new HttpStatus(response.statusCode()), new HttpHeaders(), response.asString());
   }

   private static String describe(WorkflowSourceLink link) {
      return link.sourceName() + " -> " + link.apiName() + " " + link.apiVersion() + ": "
            + (link.linked() ? "linked" : "not linked");
   }

   private static String describe(WorkflowStatus status) {
      return status.workflowId() + ": " + (status.runnable() ? "runnable" : "not runnable " + status.reasons());
   }
}

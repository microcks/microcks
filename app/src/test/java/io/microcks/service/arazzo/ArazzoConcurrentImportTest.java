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

import io.microcks.domain.workflow.WorkflowDocument;
import io.microcks.repository.workflow.WorkflowDocumentRepository;
import io.microcks.repository.workflow.WorkflowResourceRepository;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The import of one document by several requests at the same time.
 *
 * <pre>
 * Feature: Importing the same Arazzo document at the same time
 *   Scenario: Simultaneous imports end in one document
 *     Given a document that is not imported yet
 *     When six requests import it at the same instant
 *     Then every request gets the document, and Microcks keeps one document with one raw contract
 * </pre>
 * 
 * @author SebastienDegodez
 */
@QuarkusTest
class ArazzoConcurrentImportTest {

   private static final int IMPORTS = 6;

   @Inject
   private WorkflowDocumentService service;

   @Inject
   private WorkflowDocumentRepository documents;

   @Inject
   private WorkflowResourceRepository resources;

   @Test
   void simultaneousImportsOfADocumentEndInOneDocument() throws Exception {
      String content = fixture("pastry.arazzo.yaml");
      CountDownLatch start = new CountDownLatch(1);
      ExecutorService executor = Executors.newFixedThreadPool(IMPORTS);
      List<String> ids = new ArrayList<>();
      try {
         List<Future<WorkflowDocument>> imports = new ArrayList<>();
         for (int i = 0; i < IMPORTS; i++) {
            imports.add(executor.submit(() -> {
               start.await();
               return service.importArazzoDocument(content);
            }));
         }
         start.countDown();
         for (Future<WorkflowDocument> imported : imports) {
            ids.add(imported.get().getId());
         }
      } finally {
         executor.shutdownNow();
      }

      assertEquals(1, documents.count());
      assertEquals(1, resources.count());
      assertEquals(1, ids.stream().distinct().count());
   }

   private static String fixture(String fileName) throws IOException {
      try (InputStream stream = ArazzoConcurrentImportTest.class
            .getResourceAsStream("/io/microcks/service/arazzo/" + fileName)) {
         return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
      }
   }
}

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
package io.microcks.repository.workflow;

import io.microcks.domain.workflow.WorkflowResult;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The numbering of the runs of a document, which runs started at the same time must not share.
 *
 * <pre>
 * Feature: Numbering the runs of a document
 *   Scenario: Runs saved at the same time get a number each
 *     Given a document
 *     When twelve runs of it are saved at the same instant
 *     Then they are numbered 1 to 12, once each
 *   Scenario: The runs of another document are numbered on their own
 * </pre>
 * 
 * @author SebastienDegodez
 */
@QuarkusTest
class WorkflowResultNumberingTest {

   private static final int RUNS = 12;

   @Inject
   private WorkflowResultRepository repository;

   @Test
   void runsSavedAtTheSameTimeGetANumberEach() throws Exception {
      List<Long> numbers = saveAtTheSameInstant("document-a", RUNS);

      assertEquals(rangeTo(RUNS), numbers.stream().sorted().toList());
   }

   @Test
   void theRunsOfAnotherDocumentAreNumberedOnTheirOwn() {
      repository.saveNumbered(run("document-a"));

      assertEquals(1L, repository.saveNumbered(run("document-b")).getNumber());
      assertEquals(2L, repository.saveNumbered(run("document-a")).getNumber());
   }

   private List<Long> saveAtTheSameInstant(String documentId, int count) throws Exception {
      CountDownLatch start = new CountDownLatch(1);
      ExecutorService executor = Executors.newFixedThreadPool(count);
      try {
         List<Future<Long>> saved = new ArrayList<>();
         for (int i = 0; i < count; i++) {
            saved.add(executor.submit(() -> {
               start.await();
               return repository.saveNumbered(run(documentId)).getNumber();
            }));
         }
         start.countDown();
         List<Long> numbers = new ArrayList<>();
         for (Future<Long> future : saved) {
            numbers.add(future.get());
         }
         return numbers;
      } finally {
         executor.shutdownNow();
      }
   }

   private static List<Long> rangeTo(int last) {
      return LongStream.rangeClosed(1, last).boxed().toList();
   }

   private static WorkflowResult run(String documentId) {
      WorkflowResult run = new WorkflowResult();
      run.setDocumentId(documentId);
      run.setStartedDate(new Date());
      return run;
   }
}

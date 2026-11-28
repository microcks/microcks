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
package io.microcks.web;

import io.microcks.service.SpanStorageService;
import io.microcks.util.tracing.CommonEvents;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.sdk.trace.data.EventData;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.specification.RequestSpecification;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Optional;
import java.util.stream.Collectors;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Acceptance tests of S29 on the side of the mocks: a REST mock invocation whose W3C baggage says it comes from a
 * workflow run records which run, workflow, step and attempt on its span and on its invocation_received event, which
 * Live Traces show. Any other baggage, or none, leaves the invocation as it was; a malformed one is ignored.
 * @author SebastienDegodez
 */
@QuarkusTest
class RestControllerLiveTracesTest {

   private static final String RUN_OF_READ_PASTRY = "workflow.attempt=2, workflow.id=readThenReprice, "
         + "workflow.run.id=6719f0c2a1b2c3d4e5f60718, workflow.step.id=readPastry, workflow.via=run";

   @Inject
   private SpanStorageService spanStorageService;

   @BeforeEach
   void forgetTheTracesOfTheOtherTests() {
      spanStorageService.clearAll();
   }

   @ParameterizedTest
   @CsvSource(delimiter = '|', nullValues = "null", value = {
         // The baggage of a call of the minion.
         "microcks-workflow-run=6719f0c2a1b2c3d4e5f60718,microcks-workflow-id=readThenReprice,"
               + "microcks-workflow-step=readPastry,microcks-workflow-attempt=2 | " + RUN_OF_READ_PASTRY,
         // The entries of the run after those of the step itself, with spaces and properties.
         "tenant=bakery , microcks-workflow-run = 6719f0c2a1b2c3d4e5f60718;origin=minion, "
               + "microcks-workflow-id=readThenReprice,microcks-workflow-step=readPastry,"
               + "microcks-workflow-attempt=2 | " + RUN_OF_READ_PASTRY,
         // Percent-encoded values.
         "microcks-workflow-run=run%201,microcks-workflow-id=read%20pastry%3Bfast,"
               + "microcks-workflow-step=read%2Conce,microcks-workflow-attempt=1 | workflow.attempt=1, "
               + "workflow.id=read pastry;fast, workflow.run.id=run 1, workflow.step.id=read,once, "
               + "workflow.via=run",
         // A run without the other entries is still a run.
         "microcks-workflow-run=6719f0c2a1b2c3d4e5f60718 | workflow.run.id=6719f0c2a1b2c3d4e5f60718, workflow.via=run",
         // An attempt that is not a positive number is left out.
         "microcks-workflow-run=r1,microcks-workflow-attempt=two | workflow.run.id=r1, workflow.via=run",
         "microcks-workflow-run=r1,microcks-workflow-attempt=0 | workflow.run.id=r1, workflow.via=run",
         // An unrelated baggage, or none: nothing.
         "tenant=bakery,userId=alice | ''", "null | ''",
         // Entries of a workflow without a run: nothing.
         "microcks-workflow-id=readThenReprice,microcks-workflow-step=readPastry | ''",
         // Malformed baggages are ignored.
         "microcks-workflow-run | ''", "'=,;;=' | ''", "microcks-workflow-run= | ''" })
   void aMockInvocationTellsLiveTracesTheWorkflowRunItsBaggageNames(String baggage, String attributes) {
      RequestSpecification request = given();
      if (baggage != null) {
         request.header("baggage", baggage);
      }

      request.when().get("/rest/API+Pastry+-+2.0/2.0.0/pastry").then().statusCode(404);

      SpanData span = awaitTheInvocationSpan();
      assertEquals(attributes, workflow(span.getAttributes()));
      assertEquals(attributes, workflow(invocationReceived(span).getAttributes()));
   }

   @Test
   void theRunIsReadAcrossSeveralBaggageHeaders() {
      given().header("baggage", "tenant=bakery")
            .header("Baggage", "microcks-workflow-run=r1,microcks-workflow-id=w1")
            .when().get("/rest/API+Pastry+-+2.0/2.0.0/pastry").then().statusCode(404);

      assertEquals("workflow.id=w1, workflow.run.id=r1, workflow.via=run",
            workflow(awaitTheInvocationSpan().getAttributes()));
   }

   /** The span of the REST invocation Live Traces stored, which spans are exported asynchronously. */
   private SpanData awaitTheInvocationSpan() {
      for (int attempt = 0; attempt < 50; attempt++) {
         Optional<SpanData> span = spanStorageService.getAllTraceIds().stream()
               .flatMap(traceId -> spanStorageService.getSpansForTrace(traceId).stream())
               .filter(candidate -> candidate.getEvents().stream()
                     .anyMatch(event -> event.getName().equals(CommonEvents.INVOCATION_RECEIVED.getEventName())))
               .findFirst();
         if (span.isPresent()) {
            return span.get();
         }
         try {
            Thread.sleep(100);
         } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
         }
      }
      throw new AssertionError("No invocation was stored for Live Traces");
   }

   private static EventData invocationReceived(SpanData span) {
      return span.getEvents().stream()
            .filter(event -> event.getName().equals(CommonEvents.INVOCATION_RECEIVED.getEventName())).findFirst()
            .orElseThrow();
   }

   /** The workflow attributes, sorted by key. */
   private static String workflow(Attributes attributes) {
      return attributes.asMap().entrySet().stream().filter(entry -> entry.getKey().getKey().startsWith("workflow."))
            .map(entry -> entry.getKey().getKey() + "=" + entry.getValue()).sorted().collect(Collectors.joining(", "));
   }
}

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
package io.microcks.minion.arazzo;

import io.microcks.minion.arazzo.runner.HttpCall;
import io.microcks.minion.arazzo.runner.HttpOutcome;

import io.opentelemetry.sdk.trace.SdkTracerProvider;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The calls of a run carry its trace to the called API, next to the baggage naming the run, the step and the attempt.
 * @author SebastienDegodez
 */
class TracingHttpTransportTest {

   private static final String BAGGAGE = "microcks-workflow-run=r1,microcks-workflow-id=readThenReprice,"
         + "microcks-workflow-step=reprice,microcks-workflow-attempt=2";

   @Test
   void aCallCarriesTheTraceOfTheRunAndKeepsItsBaggage() throws Exception {
      List<HttpCall> sent = new ArrayList<>();
      TracingHttpTransport transport = new TracingHttpTransport((call, timeout) -> {
         sent.add(call);
         return new HttpOutcome(200, Map.of(), "{}");
      }, SdkTracerProvider.builder().build().get("test"));

      HttpOutcome outcome = transport.send(
            new HttpCall("PATCH", URI.create("http://localhost:8080/rest/API/1.0/pastry/Eclair"),
                  Map.of("baggage", BAGGAGE, "Content-Type", "application/json"), "{\"price\":2.6}"),
            Duration.ofSeconds(1));

      assertEquals(200, outcome.status());
      Map<String, String> headers = sent.get(0).headers();
      assertTrue(headers.get("traceparent").matches("00-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}"),
            headers.get("traceparent"));
      assertEquals(BAGGAGE, headers.get("baggage"));
      assertEquals("application/json", headers.get("Content-Type"));
      assertEquals("{\"price\":2.6}", sent.get(0).body());
   }

   @Test
   void theBaggageOfACallNamesTheAttributesOfItsSpanAsMicrocksNamesThem() {
      assertEquals(Map.of("workflow.run.id", "r1", "workflow.id", "readThenReprice", "workflow.step.id", "reprice",
            "workflow.attempt", "2"), TracingHttpTransport.workflowAttributes(Map.of("Baggage", BAGGAGE)));
      assertEquals(Map.of(), TracingHttpTransport.workflowAttributes(Map.of()));
   }
}

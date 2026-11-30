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
import io.microcks.minion.arazzo.runner.HttpTransport;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;

import java.io.IOException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sends the request of a step in a client span of the run's trace, and carries that trace to the called API with the
 * W3C traceparent header, next to the baggage that names the run, the workflow, the step and the attempt.
 * @author SebastienDegodez
 */
public class TracingHttpTransport implements HttpTransport {

   private static final Pattern BAGGAGE_ENTRY = Pattern.compile("microcks-workflow-([a-z]+)=([^,;\\s]+)");

   /** The span attribute of each baggage entry, named as Microcks names them on the spans of its mocks. */
   private static final Map<String, String> ATTRIBUTES = Map.of("run", "workflow.run.id", "id", "workflow.id", "step",
         "workflow.step.id", "attempt", "workflow.attempt");

   private final HttpTransport delegate;
   private final Tracer tracer;

   /**
    * @param delegate Sends the requests
    * @param tracer   Records the span of each request
    */
   public TracingHttpTransport(HttpTransport delegate, Tracer tracer) {
      this.delegate = delegate;
      this.tracer = tracer;
   }

   @Override
   public HttpOutcome send(HttpCall call, Duration timeout) throws IOException {
      Span span = tracer.spanBuilder(call.method() + " " + call.uri().getPath()).setSpanKind(SpanKind.CLIENT)
            .setAttribute("http.request.method", call.method()).setAttribute("url.full", call.uri().toString())
            .startSpan();
      workflowAttributes(call.headers()).forEach(span::setAttribute);
      try (Scope scope = span.makeCurrent()) {
         Map<String, String> headers = new LinkedHashMap<>(call.headers());
         W3CTraceContextPropagator.getInstance().inject(Context.current(), headers, Map::put);
         HttpOutcome outcome = delegate.send(new HttpCall(call.method(), call.uri(), headers, call.body()), timeout);
         span.setAttribute("http.response.status_code", outcome.status());
         if (outcome.status() >= 500) {
            span.setStatus(StatusCode.ERROR);
         }
         return outcome;
      } catch (IOException ioe) {
         span.recordException(ioe);
         span.setStatus(StatusCode.ERROR, ioe.getMessage());
         throw ioe;
      } finally {
         span.end();
      }
   }

   /** The run, workflow, step and attempt the baggage of a call names, as span attributes. */
   static Map<String, String> workflowAttributes(Map<String, String> headers) {
      Map<String, String> attributes = new LinkedHashMap<>();
      String baggage = headers.entrySet().stream().filter(header -> "baggage".equalsIgnoreCase(header.getKey()))
            .map(Map.Entry::getValue).findFirst().orElse("");
      Matcher entry = BAGGAGE_ENTRY.matcher(baggage);
      while (entry.find()) {
         String attribute = ATTRIBUTES.get(entry.group(1));
         if (attribute != null) {
            attributes.put(attribute, entry.group(2));
         }
      }
      return attributes;
   }
}

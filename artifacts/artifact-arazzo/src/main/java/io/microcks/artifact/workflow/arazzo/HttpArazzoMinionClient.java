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
package io.microcks.artifact.workflow.arazzo;

import io.microcks.test.workflow.WorkflowRunException;
import io.microcks.test.workflow.WorkflowRunRequest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Hands workflow runs to the workflow minion over HTTP, on its POST /api/runs endpoint.
 * @author SebastienDegodez
 */
public class HttpArazzoMinionClient {

   private final String workflowMinionUrl;
   private final ObjectMapper objectMapper = new ObjectMapper();
   private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

   /**
    * @param workflowMinionUrl The URL of the workflow minion
    */
   public HttpArazzoMinionClient(String workflowMinionUrl) {
      this.workflowMinionUrl = workflowMinionUrl;
   }

   /**
    * @param request The run to execute
    * @throws WorkflowRunException if the minion does not receive it
    */
   public void launch(WorkflowRunRequest request) throws WorkflowRunException {
      String endpoint = workflowMinionUrl.endsWith("/") ? workflowMinionUrl + "api/runs"
            : workflowMinionUrl + "/api/runs";
      try {
         String body = objectMapper.writeValueAsString(request);
         HttpRequest post = HttpRequest.newBuilder(URI.create(endpoint)).timeout(Duration.ofSeconds(30))
               .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build();
         HttpResponse<String> response = httpClient.send(post, HttpResponse.BodyHandlers.ofString());
         if (response.statusCode() >= 300) {
            String message = response.body() == null || response.body().isBlank()
                  ? "The workflow minion at " + workflowMinionUrl + " did not receive the run"
                  : response.body();
            throw new WorkflowRunException(message, new IOException("Answered with status " + response.statusCode()));
         }
      } catch (JsonProcessingException jpe) {
         throw new WorkflowRunException("The run cannot be written as JSON", jpe);
      } catch (IOException ioe) {
         throw new WorkflowRunException("The workflow minion at " + workflowMinionUrl + " did not receive the run",
               ioe);
      } catch (InterruptedException ie) {
         Thread.currentThread().interrupt();
         throw new WorkflowRunException("Interrupted while handing the run to the workflow minion", ie);
      }
   }
}

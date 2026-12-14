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
package io.microcks.test.workflow;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Map;

/**
 * A workflow run request, as Microcks posts it to the workflow minion.
 * @param runId            The id of the run in Microcks, to report its steps and its end to
 * @param workflowId       The workflow to run
 * @param workflowDocument The workflow document, as imported in Microcks
 * @param inputs           The inputs of the workflow, by name
 * @param sources          Where to call the operations of each linked source description, by source name
 * @param timeoutMS        How long a step waits for its response, in milliseconds
 * @param secret           The secret whose authorization every call carries; null for none
 * @param validateSchema   Whether each response is validated against the OpenAPI schema of its operation
 * @author SebastienDegodez
 */
public record WorkflowRunRequest(String runId, String workflowId,
      @JsonProperty("arazzoDocument") String workflowDocument, Map<String, Object> inputs, Map<String, Source> sources,
      long timeoutMS, @JsonInclude(JsonInclude.Include.NON_NULL) Secret secret, boolean validateSchema) {

   /** A run whose calls carry no secret and whose responses are only checked by the success criteria of their steps. */
   public WorkflowRunRequest(String runId, String workflowId, String workflowDocument, Map<String, Object> inputs,
         Map<String, Source> sources, long timeoutMS) {
      this(runId, workflowId, workflowDocument, inputs, sources, timeoutMS, null, false);
   }

   /** A run whose responses are only checked by the success criteria of their steps. */
   public WorkflowRunRequest(String runId, String workflowId, String workflowDocument, Map<String, Object> inputs,
         Map<String, Source> sources, long timeoutMS, Secret secret) {
      this(runId, workflowId, workflowDocument, inputs, sources, timeoutMS, secret, false);
   }

   /** A run whose calls carry no secret. */
   public WorkflowRunRequest(String runId, String workflowId, String workflowDocument, Map<String, Object> inputs,
         Map<String, Source> sources, long timeoutMS, boolean validateSchema) {
      this(runId, workflowId, workflowDocument, inputs, sources, timeoutMS, null, validateSchema);
   }

   /**
    * The authorization a secret of Microcks defines, as contract tests apply it: Basic with a username and password, or
    * a token in a dedicated header.
    * @param name        The name of the secret in Microcks
    * @param username    The username of Basic authentication; null for none
    * @param password    The password of Basic authentication; null for none
    * @param token       The token; null for none
    * @param tokenHeader The header carrying the token; null for Authorization
    */
   public record Secret(String name, String username, String password, String token, String tokenHeader) {
   }

   /**
    * Where to call the operations of a source description.
    * @param baseUrl                The base URL of the operations: relative to Microcks for its mocks
    * @param operations             The method and path of each operation of the linked API, by operationId
    * @param openApiContract        The OpenAPI contract of the linked API, when the responses are validated against it;
    *                               null otherwise
    * @param openApiContractBaseUrl The URL the relative references of the contract resolve against, sent with the
    *                               contract; null otherwise
    */
   public record Source(String baseUrl, Map<String, Operation> operations, String openApiContract,
         String openApiContractBaseUrl) {

      /** A source whose responses are not validated against a contract. */
      public Source(String baseUrl, Map<String, Operation> operations) {
         this(baseUrl, operations, null);
      }

      /** A source whose contract has no base URL to resolve its relative references against. */
      public Source(String baseUrl, Map<String, Operation> operations, String openApiContract) {
         this(baseUrl, operations, openApiContract, null);
      }
   }

   /**
    * @param method            The HTTP method of an operation
    * @param path              Its path template
    * @param requestMediaTypes The media types the linked API accepts for the request body of the operation, as its
    *                          contract declares them; empty when it declares none or when the API has no contract
    */
   public record Operation(String method, String path, List<String> requestMediaTypes) {

      /** An operation whose contract declares no media type for its request body. */
      public Operation(String method, String path) {
         this(method, path, List.of());
      }
   }
}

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

import java.util.Map;

/**
 * What a format-specific runner needs to build a run request for the workflow minion.
 * @param runId             The id of the run in Microcks
 * @param workflowId        The workflow to run
 * @param workflowDocument  The workflow document as imported in Microcks
 * @param inputs            The inputs of the run, by name
 * @param sources           Where to call each linked source description
 * @param timeoutMS         How long a step waits for its response, in milliseconds
 * @param secret            The secret whose authorization every call carries; null for none
 * @param validateSchema    Whether each response is validated against the OpenAPI schema of its operation
 * @param workflowMinionUrl The URL of the workflow minion the run is handed to
 * @author laurent
 */
public record WorkflowRunnerContext(String runId, String workflowId, String workflowDocument,
      Map<String, Object> inputs, Map<String, WorkflowRunRequest.Source> sources, long timeoutMS,
      WorkflowRunRequest.Secret secret, boolean validateSchema, String workflowMinionUrl) {
}

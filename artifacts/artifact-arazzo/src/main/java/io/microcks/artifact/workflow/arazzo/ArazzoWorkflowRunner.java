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

import io.microcks.artifact.arazzo.ArazzoArtifactReadException;
import io.microcks.artifact.arazzo.ArazzoArtifactReader;
import io.microcks.artifact.arazzo.ArazzoDocumentReader;
import io.microcks.artifact.arazzo.ArazzoStep;
import io.microcks.artifact.arazzo.ArazzoWorkflowReader;
import io.microcks.test.workflow.WorkflowRunException;
import io.microcks.test.workflow.WorkflowRunRequest;
import io.microcks.test.workflow.WorkflowRunner;
import io.microcks.test.workflow.WorkflowRunnerContext;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Runner for Arazzo workflows.
 * @author laurent
 */
public class ArazzoWorkflowRunner implements WorkflowRunner {

   private static final String NOT_AN_ARAZZO_DOCUMENT = "Not an Arazzo document: it declares no arazzo version";

   private String workflowMinionUrl;

   @Override
   public void checkRunnable(String workflowDocument, String workflowId) throws WorkflowRunException {
      JsonNode parsed = parse(workflowDocument);
      if (!ArazzoDocumentReader.isArazzoDocument(parsed)) {
         throw new WorkflowRunException(NOT_AN_ARAZZO_DOCUMENT);
      }
      List<String> asyncSteps = ArazzoWorkflowReader
            .workflow(parsed, workflowId).map(workflow -> workflow.steps().stream()
                  .filter(step -> step.messaging() != null).map(ArazzoStep::stepId).toList())
            .orElseThrow(() -> new WorkflowRunException("Unknown workflow: " + workflowId));
      if (!asyncSteps.isEmpty()) {
         throw new WorkflowRunException(
               "Async steps cannot be run yet: " + asyncSteps.stream().collect(Collectors.joining(", ")));
      }
   }

   @Override
   public void setWorkflowMinionUrl(String workflowMinionUrl) {
      this.workflowMinionUrl = workflowMinionUrl;
   }

   @Override
   public void launch(WorkflowRunnerContext context) throws WorkflowRunException {
      checkRunnable(context.workflowDocument(), context.workflowId());
      WorkflowRunRequest request = new WorkflowRunRequest(context.runId(), context.workflowId(),
            context.workflowDocument(), context.inputs(), context.sources(), context.timeoutMS(), context.secret(),
            context.validateSchema());
      if (workflowMinionUrl == null || workflowMinionUrl.isBlank()) {
         throw new WorkflowRunException("Workflow minion URL is missing");
      }
      try {
         new HttpArazzoMinionClient(workflowMinionUrl).launch(request);
      } catch (ArazzoMinionException ame) {
         throw new WorkflowRunException(ame.getMessage(), ame.getCause());
      }
   }

   private JsonNode parse(String content) throws WorkflowRunException {
      try {
         return ArazzoArtifactReader.parse(content);
      } catch (ArazzoArtifactReadException are) {
         throw new WorkflowRunException(are.getMessage(), are);
      }
   }
}

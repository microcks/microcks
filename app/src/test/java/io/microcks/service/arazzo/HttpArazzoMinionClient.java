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

import io.microcks.test.workflow.WorkflowRunRequest;

/**
 * Legacy test adapter to the workflow-minion HTTP client now living in artifact-arazzo.
 * @author SebastienDegodez
 */
public class HttpArazzoMinionClient extends ArazzoMinionClient {

   private final io.microcks.artifact.workflow.arazzo.HttpArazzoMinionClient delegate;

   public HttpArazzoMinionClient(String workflowMinionUrl) {
      System.setProperty("workflow-minion.url", workflowMinionUrl);
      this.delegate = new io.microcks.artifact.workflow.arazzo.HttpArazzoMinionClient(workflowMinionUrl);
   }

   @Override
   public void launch(WorkflowRunRequest request) throws ArazzoMinionException {
      try {
         delegate.launch(request);
      } catch (io.microcks.artifact.workflow.arazzo.ArazzoMinionException ame) {
         String message = ame.getMessage() == null ? null
               : ame.getMessage().replace("workflow minion", "Arazzo minion");
         throw new ArazzoMinionException(message, ame.getCause());
      }
   }
}

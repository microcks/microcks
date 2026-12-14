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

/**
 * Format-specific runner that checks a workflow can be run and launches it against the workflow minion.
 * @author laurent
 */
public interface WorkflowRunner {

   /**
    * Check a workflow can run from the content of its imported document.
    * @param workflowDocument The workflow document as imported in Microcks
    * @param workflowId       The workflow to run
    * @throws WorkflowRunException if the workflow cannot run
    */
   void checkRunnable(String workflowDocument, String workflowId) throws WorkflowRunException;

   /**
    * Sets the base URL of the workflow minion this runner launches runs to.
    * @param workflowMinionUrl The workflow minion base URL
    */
   default void setWorkflowMinionUrl(String workflowMinionUrl) {
      // Optional for implementations that do not launch through the workflow minion.
   }

   /**
    * Builds the run request and hands it to the workflow minion.
    * @param context What the runner needs to build and launch the request
    * @throws WorkflowRunException if the request cannot be prepared or launched
    */
   void launch(WorkflowRunnerContext context) throws WorkflowRunException;
}

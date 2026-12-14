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

import io.microcks.domain.workflow.WorkflowModel.WorkflowFormat;

import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;

/**
 * Factory for retrieving format-specific workflow runners contributed through {@link ServiceLoader}.
 * @author laurent
 */
public final class WorkflowRunnerFactory {

   private WorkflowRunnerFactory() {
      // Utility class.
   }

   /**
    * @param format The format of the workflow document
    * @return The workflow runner for that format
    * @throws WorkflowRunException if no runner is registered for this format
    */
   public static WorkflowRunner getWorkflowRunner(WorkflowFormat format) throws WorkflowRunException {
      if (format == null) {
         throw new WorkflowRunException("Workflow format is missing");
      }
      for (WorkflowRunnerProvider provider : providers()) {
         if (provider.format() == format) {
            return provider.create();
         }
      }
      throw new WorkflowRunException("No workflow runner is registered for format " + format);
   }

   private static List<WorkflowRunnerProvider> providers() {
      List<WorkflowRunnerProvider> providers = new ArrayList<>();
      ServiceLoader.load(WorkflowRunnerProvider.class).forEach(providers::add);
      return providers;
   }
}

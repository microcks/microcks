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

import io.microcks.domain.workflow.WorkflowModel.WorkflowFormat;
import io.microcks.test.workflow.WorkflowRunner;
import io.microcks.test.workflow.WorkflowRunnerProvider;

/**
 * Provider of the Arazzo workflow runner.
 * @author laurent
 */
public class ArazzoWorkflowRunnerProvider implements WorkflowRunnerProvider {

   @Override
   public WorkflowFormat format() {
      return WorkflowFormat.ARAZZO;
   }

   @Override
   public WorkflowRunner create() {
      return new ArazzoWorkflowRunner();
   }
}

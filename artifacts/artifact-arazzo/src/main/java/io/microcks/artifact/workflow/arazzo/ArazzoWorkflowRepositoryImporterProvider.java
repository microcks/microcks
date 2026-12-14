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

import io.microcks.artifact.workflow.WorkflowImportException;
import io.microcks.artifact.workflow.WorkflowRepositoryImporter;
import io.microcks.artifact.workflow.WorkflowRepositoryImporterProvider;

/**
 * Provider detecting Arazzo workflow artifacts.
 * @author laurent
 */
public class ArazzoWorkflowRepositoryImporterProvider implements WorkflowRepositoryImporterProvider {

   /** A RegExp for detecting a root key containing the Arazzo version declaration. */
   public static final String ARAZZO_REGEXP = "^\\{?\\s*[\"']?arazzo[\"']?\\s*:.*";
   /** A RegExp for detecting workflow overlays (WorkflowMetadata/WorkflowExamples). */
   public static final String WORKFLOW_KIND_REGEXP = "^\\{?\\s*[\"']?kind[\"']?\\s*:\\s*[\"']?Workflow(Metadata|Examples)[\"']?.*";

   @Override
   public int priority() {
      return 10;
   }

   @Override
   public boolean accepts(String line) {
      return line.matches(ARAZZO_REGEXP) || line.matches(WORKFLOW_KIND_REGEXP);
   }

   @Override
   public WorkflowRepositoryImporter create(String content) throws WorkflowImportException {
      return new ArazzoWorkflowRepositoryImporter(content);
   }
}

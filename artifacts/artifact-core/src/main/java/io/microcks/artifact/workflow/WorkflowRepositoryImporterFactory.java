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
package io.microcks.artifact.workflow;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.ServiceLoader;

/**
 * Factory for building/retrieving workflow repository importer implementations. Importers are contributed by workflow
 * format modules as {@link WorkflowRepositoryImporterProvider} discovered through {@link ServiceLoader}. The first
 * lines of the artifact are submitted to providers by ascending priority.
 * @author laurent
 */
public class WorkflowRepositoryImporterFactory {

   /** A simple logger for diagnostic messages. */
   private static final Logger log = LoggerFactory.getLogger(WorkflowRepositoryImporterFactory.class);

   private WorkflowRepositoryImporterFactory() {
      // Private constructor to hide the implicit one as it's a utility class.
   }

   /**
    * Create the right WorkflowRepositoryImporter implementation depending on workflow artifact type.
    * @param workflowArtifactContent The content of the workflow artifact
    * @return An instance of WorkflowRepositoryImporter implementation
    * @throws WorkflowImportException in case no importer can handle this artifact
    */
   public static WorkflowRepositoryImporter getWorkflowRepositoryImporter(String workflowArtifactContent)
         throws WorkflowImportException {
      if (workflowArtifactContent == null || workflowArtifactContent.isBlank()) {
         throw new WorkflowImportException("Workflow artifact content is empty");
      }

      List<WorkflowRepositoryImporterProvider> providers = loadProviders();
      if (providers.isEmpty()) {
         throw new WorkflowImportException("No workflow repository importer provider is registered");
      }

      try (BufferedReader reader = new BufferedReader(new StringReader(workflowArtifactContent))) {
         String line;
         while ((line = reader.readLine()) != null) {
            String rawLine = line;
            line = line.trim();
            for (WorkflowRepositoryImporterProvider provider : providers) {
               if (provider.accepts(line, rawLine)) {
                  log.info("Workflow artifact recognized by {}", provider.getClass().getSimpleName());
                  return provider.create(workflowArtifactContent);
               }
            }
         }
      } catch (IOException ioe) {
         // Should never happen with StringReader.
         throw new WorkflowImportException("Cannot read workflow artifact content", ioe);
      }

      throw new WorkflowImportException("No workflow repository importer found for artifact content");
   }

   private static List<WorkflowRepositoryImporterProvider> loadProviders() {
      List<WorkflowRepositoryImporterProvider> providers = new ArrayList<>();
      ServiceLoader.load(WorkflowRepositoryImporterProvider.class).forEach(providers::add);
      providers.sort(Comparator.comparingInt(WorkflowRepositoryImporterProvider::priority));
      return providers;
   }
}

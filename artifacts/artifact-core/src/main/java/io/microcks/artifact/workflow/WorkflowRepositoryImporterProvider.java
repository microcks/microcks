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

/**
 * Service provider interface contributed by each workflow format module to be discovered by the
 * {@link WorkflowRepositoryImporterFactory} through {@link java.util.ServiceLoader}. Implementations must be declared
 * in <code>META-INF/services/io.microcks.artifact.workflow.WorkflowRepositoryImporterProvider</code>.
 * @author laurent
 */
public interface WorkflowRepositoryImporterProvider {

   /**
    * Get the detection priority. Providers are evaluated by ascending priority for each line of the artifact.
    * @return The priority (lower is evaluated first)
    */
   int priority();

   /**
    * Tell if this provider recognizes the workflow format from a trimmed line of its content.
    * @param line A trimmed line from the beginning of the artifact
    * @return True if the line is a marker of the format handled by this provider
    */
   boolean accepts(String line);

   /**
    * Tell if this provider recognizes the workflow format, with access to the line as read (not trimmed, possibly
    * starting with a byte order mark). Defaults to {@link #accepts(String)}; override it when indentation matters.
    * @param line    A trimmed line from the beginning of the artifact
    * @param rawLine The same line, as read from the artifact
    * @return True if the line is a marker of the format handled by this provider
    */
   default boolean accepts(String line, String rawLine) {
      return accepts(line);
   }

   /**
    * Create an importer for this workflow format.
    * @param content The artifact content as YAML or JSON
    * @return A new workflow repository importer
    */
   WorkflowRepositoryImporter create(String content) throws WorkflowImportException;
}

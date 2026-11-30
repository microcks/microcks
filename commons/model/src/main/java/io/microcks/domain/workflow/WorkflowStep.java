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
package io.microcks.domain.workflow;

import java.util.List;
import java.util.Map;

/**
 * A step of a workflow, as Microcks keeps it to function: its id, the operation it calls and what a session needs to
 * answer the call, expressions being kept as they were written.
 * @param stepId           The id of the step in its workflow
 * @param operation        The operation the step calls, as its document declares it
 * @param parameters       The parameters the step sends with its call
 * @param bodyReplacements The value, an expression or a literal, each place of the body of the request is replaced
 *                         with, by the place; empty when the step replaces nothing
 * @param outputs          The expression each output of the step is read with, by output name
 * @author SebastienDegodez
 */
public record WorkflowStep(String stepId, WorkflowStepOperation operation, List<WorkflowStepParameter> parameters,
      Map<String, String> bodyReplacements, Map<String, String> outputs) {

   /** A step that keeps what a session needs; nothing when it is not given. */
   public WorkflowStep {
      parameters = parameters == null ? List.of() : parameters;
      bodyReplacements = bodyReplacements == null ? Map.of() : bodyReplacements;
      outputs = outputs == null ? Map.of() : outputs;
   }
}

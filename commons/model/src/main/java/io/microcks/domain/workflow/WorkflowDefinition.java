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

/**
 * A workflow of a document, as Microcks deduces it when the document is imported: its id and its steps in order.
 * @param workflowId The id of the workflow in its document
 * @param steps      The steps of the workflow, in the order of the document
 * @author SebastienDegodez
 */
public record WorkflowDefinition(String workflowId, List<WorkflowStep> steps) {
}

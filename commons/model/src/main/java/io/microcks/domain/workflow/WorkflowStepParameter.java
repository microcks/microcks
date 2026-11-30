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

/**
 * A parameter a workflow step sends with its call.
 * @param name  The name of the parameter
 * @param in    Where the parameter goes in the call: path, query, header or cookie
 * @param value The value of the parameter, a literal or an expression the format evaluates, kept as it was written
 * @author SebastienDegodez
 */
public record WorkflowStepParameter(String name, String in, String value) {
}

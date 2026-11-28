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

import io.microcks.domain.ServiceRef;

/**
 * A source description of a workflow document, as Microcks deduced it when importing the document.
 * @param url     The url of the contract of the source, resolved against the repository the document was imported from
 *                when it was a relative one; null when the document was not imported from a repository, its declared
 *                url being read then
 * @param service The Microcks API the source is linked to; null when it is linked to none
 * @author SebastienDegodez
 */
public record WorkflowSource(String url, ServiceRef service) {
}

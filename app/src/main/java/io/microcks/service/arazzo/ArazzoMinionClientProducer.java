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
package io.microcks.service.arazzo;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Produces the client handing runs to the Arazzo minion. Produced as its interface so that tests can put the minion at
 * their boundary (QuarkusMock), as Spring's {@code @Primary} test beans did in 1.x.
 * @author SebastienDegodez
 */
public class ArazzoMinionClientProducer {

   @Produces
   @ApplicationScoped
   ArazzoMinionClient arazzoMinionClient(@ConfigProperty(name = "workflow-minion.url") String arazzoMinionUrl) {
      return new HttpArazzoMinionClient(arazzoMinionUrl);
   }
}

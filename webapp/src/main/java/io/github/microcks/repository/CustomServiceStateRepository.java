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

package io.github.microcks.repository;

import java.util.Date;

/**
 * Custom repository interface for ServiceState domain objects.
 * @author laurent
 */
public interface CustomServiceStateRepository {

   /**
    * Atomically create or update the state identified by serviceId and key. Last write wins.
    * @param serviceId The unique identifier of Service this state relates to
    * @param key       The key the value is stored for
    * @param value     The value to store
    * @param expireAt  The expiration date of this state
    */
   void upsert(String serviceId, String key, String value, Date expireAt);

   /**
    * Remove the duplicated states sharing the same serviceId and key, keeping the one that expires last.
    * @return The number of removed states
    */
   long removeDuplicates();
}
